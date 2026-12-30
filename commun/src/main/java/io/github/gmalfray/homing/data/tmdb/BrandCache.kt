package io.github.gmalfray.homing.data.tmdb

import io.github.gmalfray.homing.data.AppJson
import io.github.gmalfray.homing.data.reported
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** Une marque résolue (nom + logo), ou aucune (name nul), avec sa date de résolution. */
@Serializable
private data class BrandEntry(
    val name: String? = null,
    val logo: String? = null,
    val at: Long = 0L,
    val link: BrandLink = BrandLink.ORIGINAL,
)

/**
 * Cache disque des marques éditoriales par média TMDb (clé « movie:123 »). La marque d'un film ou d'une
 * série ne bouge quasiment jamais : la résoudre une fois, puis la relire en mémoire, évite de redemander
 * et surtout de redécoder une fiche TMDb complète à chaque vignette, à chaque session. Persisté en JSON.
 * « Aucune marque » est revérifié plus tôt : TMDb n'indique parfois la chaîne d'une série qu'après sa sortie.
 */
class BrandCache(
    dir: File,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val file = File(dir, "tmdb_brand_origins.json")
    private val map = ConcurrentHashMap<String, BrandEntry>()
    /** Dernier échec par média, gardé en mémoire seulement : de quoi ne pas marteler TMDb pendant une panne. */
    private val failures = ConcurrentHashMap<String, Long>()
    private val flushScheduled = AtomicBoolean(false)
    @Volatile private var dirty = false

    init {
        // Ancien cache : un film simplement au catalogue de Netflix y est noté « film Netflix ».
        runCatching { File(dir, "tmdb_brands.json").delete() }
        runCatching {
            if (file.exists()) {
                AppJson.decodeFromString<Map<String, BrandEntry>>(file.readText()).forEach { (k, v) -> map[k] = v }
            }
        }
    }

    /**
     * Marque du média [key], demandée à [load] si elle est inconnue ou périmée ; [load] reçoit alors true quand
     * une ancienne réponse existe, pour relire la fiche en ligne plutôt qu'en mémoire. Une recherche interrompue
     * (vignette quittée) ou en échec n'est jamais retenue comme « aucune marque ».
     */
    suspend fun resolve(key: String, load: suspend (fresh: Boolean) -> TmdbNetwork?): TmdbNetwork? {
        val known = map[key]
        if (known != null && now() - known.at <= if (known.name == null) NONE_TTL_MS else TTL_MS) return known.brand()
        failures[key]?.let { if (now() - it < RETRY_MS) return known?.brand() }
        val result = runCatching { load(known != null) }
        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        if (result.reported("TMDb · marque").isFailure) {
            failures[key] = now()
            return known?.brand()
        }
        failures.remove(key)
        return result.getOrNull().also { put(key, it) }
    }

    private fun BrandEntry.brand(): TmdbNetwork? = name?.let { TmdbNetwork(name = it, logoPath = logo, link = link) }

    /** Mémorise le résultat d'une résolution réussie (marque trouvée ou confirmée absente). */
    private fun put(key: String, brand: TmdbNetwork?) {
        map[key] = BrandEntry(
            name = brand?.name,
            logo = brand?.logoPath,
            at = now(),
            link = brand?.link ?: BrandLink.ORIGINAL,
        )
        dirty = true
        if (flushScheduled.compareAndSet(false, true)) {
            scope.launch(Dispatchers.IO) {
                delay(FLUSH_DELAY_MS)
                flushScheduled.set(false)
                if (dirty) {
                    dirty = false
                    runCatching { file.writeText(AppJson.encodeToString(map.toMap())) }
                }
            }
        }
    }

    private companion object {
        const val TTL_MS = 7L * 24 * 60 * 60 * 1000
        const val NONE_TTL_MS = 24L * 60 * 60 * 1000
        const val RETRY_MS = 60_000L
        const val FLUSH_DELAY_MS = 3000L
    }
}
