package io.github.gmalfray.homing.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import io.github.gmalfray.homing.data.ErrorReport
import java.io.ByteArrayInputStream
import java.io.File
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Remet un APK à Android. Séparé de [Updater] pour que celui-ci se teste sans appareil. */
interface ApkInstaller {
    /** Raison pour laquelle cet APK ne peut pas remplacer l'app installée, ou null s'il convient. */
    fun refusal(apk: File): String?

    /** Demande l'installation. [onFailure] peut être appelé après coup, si Android refuse. */
    suspend fun install(apk: File, onFailure: (String) -> Unit)
}

/**
 * Installation par une session d'Android. Une app ordinaire ne peut pas installer sans accord : Android demande
 * d'autoriser Homing à le faire, puis de confirmer. Depuis Android 12, il peut se passer de cette confirmation, car
 * Homing se remplace lui-même.
 */
class SessionInstaller(private val context: Context) : ApkInstaller {
    private val packages get() = context.packageManager
    private var onFailure: (String) -> Unit = {}

    private val results by lazy {
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = handle(intent)
        }.also {
            ContextCompat.registerReceiver(context, it, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    /**
     * Copie signée avec la clé d'essai d'un ordinateur de développement : Android refuserait de la remplacer par
     * une version publiée, signée autrement.
     */
    val testBuild: Boolean by lazy {
        certificates(installed()).any { bytes ->
            runCatching {
                val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate
                "CN=Android Debug" in cert.subjectX500Principal.name
            }.getOrDefault(false)
        }
    }

    /** Faux tant qu'Android n'a pas reçu l'accord d'installer des apps depuis Homing ; il le demandera. */
    val allowed: Boolean get() = runCatching { packages.canRequestPackageInstalls() }.getOrDefault(true)

    @Suppress("DEPRECATION") // L'équivalent récent ne lit pas la signature d'un fichier APK sur toutes les versions d'Android.
    override fun refusal(apk: File): String? {
        val info = packages.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES) ?: return "Le fichier reçu n'est pas une application lisible."
        val own = installed()
        val signed = certificates(info)
        return when {
            info.packageName != context.packageName -> "Le fichier reçu n'est pas Homing."
            PackageInfoCompat.getLongVersionCode(info) <= PackageInfoCompat.getLongVersionCode(own) -> "Cette version n'est pas plus récente que celle installée."
            // Signature illisible : Android tranchera à l'installation.
            signed.isNotEmpty() && signed.none { a -> certificates(own).any { it.contentEquals(a) } } -> SIGNATURE
            else -> null
        }
    }

    override suspend fun install(apk: File, onFailure: (String) -> Unit) {
        this.onFailure = onFailure
        results
        withContext(Dispatchers.IO) {
            val installer = packages.packageInstaller
            // Demandes précédentes laissées sans réponse.
            installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apk.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }
            val id = installer.createSession(params)
            try {
                installer.openSession(id).use { session ->
                    session.openWrite("homing.apk", 0, apk.length()).use { output ->
                        apk.inputStream().use { it.copyTo(output) }
                        session.fsync(output)
                    }
                    // Android complète l'intention avec le résultat : elle doit rester modifiable.
                    val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                    val intent = Intent(ACTION).setPackage(context.packageName)
                    session.commit(PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable).intentSender)
                }
            } catch (e: Exception) {
                runCatching { installer.abandonSession(id) }
                throw e
            }
        }
    }

    private fun handle(result: Intent) {
        val status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> return
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(result, Intent.EXTRA_INTENT, Intent::class.java)
                // Sans NO_USER_ACTION, Homing se croirait quitté et ne reviendrait pas après la mise à jour (voir OnScreen).
                val opened = confirm != null && runCatching {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
                }.onFailure { ErrorReport.note("Mise à jour · confirmation", it) }.isSuccess
                if (!opened) onFailure("Cet appareil n'a pas l'écran pour confirmer l'installation. Installe la version depuis un ordinateur.")
            }
            else -> {
                val detail = result.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                ErrorReport.note("Mise à jour · installation", UpdateException("Statut $status : $detail"))
                onFailure(
                    when (status) {
                        PackageInstaller.STATUS_FAILURE_STORAGE -> "Il n'y a pas assez de place pour installer la mise à jour."
                        PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> SIGNATURE
                        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Cet appareil bloque l'installation."
                        else -> "Android a refusé la mise à jour. Le détail est dans le journal d'erreurs."
                    },
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun installed(): PackageInfo = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)

    @Suppress("DEPRECATION")
    private fun certificates(info: PackageInfo): List<ByteArray> = info.signatures.orEmpty().map { it.toByteArray() }

    private companion object {
        const val ACTION = "io.github.gmalfray.homing.UPDATE_RESULT"
        const val SIGNATURE = "Cette version ne peut pas remplacer celle installée : elle n'a pas la même signature. Installe-la depuis un ordinateur."
    }
}
