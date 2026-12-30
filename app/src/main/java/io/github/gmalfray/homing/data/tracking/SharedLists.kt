package io.github.gmalfray.homing.data.tracking

import io.github.gmalfray.homing.data.AppSettings
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.SettingsStore
import io.github.gmalfray.homing.data.reported
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/** Un titre de la liste d'un compte, tel qu'il est partagé avec ceux du même serveur Plex. */
@Serializable
data class SharedTitle(val key: String, val title: String, val poster: String? = null, val addedAt: Long = 0)

/** La liste partagée d'un autre compte. [active] faux : il ne télécharge pas pour nous (appareil éteint, autre Deluge). */
@Serializable
data class SharedList(val name: String, val avatar: String? = null, val active: Boolean = false, val titles: List<SharedTitle> = emptyList())

/**
 * Ce que le service laisse voir à ce compte. [handled] : ses titres dont un autre s'occupe déjà, avec son nom, ou
 * null si sa liste est privée.
 */
@Serializable
data class SharedView(val hidden: Boolean = false, val others: List<SharedList> = emptyList(), val handled: Map<String, String?> = emptyMap())

/** Ce titre est-il déjà pris par un autre compte du serveur ? [by] : son nom, null si sa liste est privée. */
@Serializable
data class Taken(val taken: Boolean = false, val by: String? = null) {
    /** « Déjà pris par Marie », ou « Déjà pris » si sa liste est privée. Null si le titre est libre. */
    val label: String? get() = if (taken) takenLabel(by) else null
}

/** Début commun de ces messages, qui reconnaît aussi un titre laissé à un autre lors du contrôle précédent. */
internal const val TAKEN_PREFIX = "Déjà pris"

internal fun takenLabel(by: String?) = if (by == null) TAKEN_PREFIX else "$TAKEN_PREFIX par $by"

/**
 * Listes de téléchargements auto partagées entre les comptes d'un même serveur Plex. Elles passent toujours par le
 * service par défaut, même pour qui héberge le sien : c'est le seul endroit commun à tous. Le service vérifie auprès
 * de Plex que le compte a accès au serveur.
 */
class SharedLists(
    private val settings: SettingsStore,
    private val api: TrackingApi,
    /** Identifiant du serveur Plex choisi sur cet appareil. */
    private val readServerId: suspend () -> String,
) {
    private data class Known(val source: String, val view: SharedView? = null, val answers: Map<String, Taken> = emptyMap())

    private val known = MutableStateFlow(Known(""))
    @Volatile private var server: Pair<String, String>? = null

    private fun source(s: AppSettings) = "${s.plexServerUrl}|${s.trackingAccount}"

    /** Dernière vue obtenue pour ce compte et ce serveur. Null tant que le partage n'a pas répondu. */
    val view: Flow<SharedView?> = combine(known, settings.flow) { k, s -> k.view?.takeIf { k.source == source(s) } }.distinctUntilChanged()

    /** Réponse connue pour ce titre, sans attendre le service. */
    fun taken(key: String): Flow<Taken> = combine(known, settings.flow) { k, s ->
        if (k.source != source(s)) Taken() else k.answers[key] ?: k.view?.holder(key) ?: Taken()
    }.distinctUntilChanged()

    private fun SharedView.holder(key: String): Taken? =
        others.filter { it.active }.mapNotNull { list -> list.titles.firstOrNull { it.key == key }?.let { list.name to it.addedAt } }
            .minByOrNull { it.second }?.let { Taken(true, it.first) }

    /** Demande au service si un autre compte a déjà ce titre. Null s'il ne répond pas. */
    suspend fun check(key: String): Taken? = withTimeoutOrNull(CHECK_MS) {
        call("titre") { s, server -> api.titleTaken(s, server, key) }
    }?.also { answer -> known.update { it.copy(answers = it.answers + (key to answer)) } }

    /** Heure de la dernière vue reçue : l'écran des Téléchargements auto ne la redemande pas à chaque passage. */
    @Volatile private var refreshedAt = 0L

    suspend fun refresh(fresh: Boolean = true): SharedView? {
        if (!fresh && System.currentTimeMillis() - refreshedAt < VIEW_FRESH_MS && known.value.source == source(settings.current())) known.value.view?.let { return it }
        return store { s, server -> api.sharedView(s, server) }?.also { refreshedAt = System.currentTimeMillis() }
    }

    /** Publie la liste du compte. Seul l'appareil qui télécharge l'installe, voir [TrackingApi.publishList]. */
    suspend fun publish(titles: List<SharedTitle>): SharedView? = store { s, server ->
        val pilot = s.downloaderDevice && s.delugeReady && s.indexerReady
        api.publishList(s, server, titles, if (pilot) downloadTarget(server, s.delugeUrl) else null)
    }

    /** Rend la liste privée, ou la partage. Vrai une fois le choix enregistré par le service. */
    suspend fun setHidden(hidden: Boolean): Boolean {
        call("liste privée") { s, _ -> api.setListHidden(s, hidden) } ?: return false
        known.update { it.copy(view = it.view?.copy(hidden = hidden)) }
        return true
    }

    private suspend fun store(block: suspend (AppSettings, String) -> SharedView): SharedView? =
        // Une vue fraîche remplace les réponses titre par titre, sauf celles d'une liste privée, qu'elle ne montre pas.
        call("listes", block)?.also { view -> known.update { k -> k.copy(view = view, answers = k.answers.filterValues { it.taken && it.by == null }) } }

    private suspend fun <T : Any> call(what: String, block: suspend (AppSettings, String) -> T): T? {
        val s = settings.current()
        if (!api.sharingReady(s) || !s.plexReady) return null
        val source = source(s)
        known.update { if (it.source == source) it else Known(source) }
        val result = runCatching {
            val id = server?.takeIf { it.first == s.plexServerUrl }?.second
                ?: readServerId().also { require(it.isNotBlank()) { "Serveur Plex sans identifiant" }; server = s.plexServerUrl to it }
            try {
                block(s, id)
            } catch (e: HttpException) {
                // L'accès au serveur se prouve une fois par jour.
                if (e.code != 403) throw e
                api.joinServer(s, id)
                block(s, id)
            }
        }
        (result.exceptionOrNull() as? CancellationException)?.let { throw it }
        // Service pas encore mis à jour : pas de partage, et rien à signaler.
        if ((result.exceptionOrNull() as? HttpException)?.code == 404) return null
        val value = result.reported("Téléchargement auto · partage ($what)").getOrNull() ?: return null
        // Compte ou serveur changé pendant l'appel : la réponse ne concerne plus l'écran.
        return value.takeIf { source(settings.current()) == source }
    }

    private companion object {
        const val CHECK_MS = 5_000L
        /** Les listes des autres comptes changent rarement : relues au plus toutes les 5 minutes en passant. */
        const val VIEW_FRESH_MS = 5 * 60_000L
    }
}

/**
 * Empreinte du Deluge utilisé, pour savoir si deux comptes téléchargent au même endroit sans donner l'adresse au
 * service.
 */
internal fun downloadTarget(server: String, delugeUrl: String): String {
    val address = delugeUrl.trim().lowercase().substringAfter("://").trimEnd('/')
    return MessageDigest.getInstance("SHA-256").digest("$server|$address".toByteArray()).take(16).joinToString("") { "%02x".format(it) }
}
