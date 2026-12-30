package io.github.gmalfray.homing.data.plex

import io.github.gmalfray.homing.data.playback.MediaTrack
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class PlexResponse(@SerialName("MediaContainer") val container: MediaContainer = MediaContainer())

@Serializable
data class MediaContainer(
    val size: Int = 0,
    val totalSize: Int? = null,
    @SerialName("Directory") val directories: List<PlexDirectory> = emptyList(),
    @SerialName("Metadata") val metadata: List<PlexItem> = emptyList(),
    @SerialName("Hub") val hubs: List<PlexHub> = emptyList(),
)

@Serializable
data class PlexDirectory(val key: String = "", val title: String = "", val type: String = "")

@Serializable
data class PlexHub(
    val type: String = "",
    val title: String = "",
    val hubIdentifier: String = "",
    @SerialName("Metadata") val metadata: List<PlexItem> = emptyList(),
)

@Serializable
data class PlexItem(
    val ratingKey: String = "",
    val key: String = "",
    val type: String = "",
    val title: String = "",
    val originalTitle: String? = null,
    /** Résultat de recherche : ce qui l'a fait trouver quand ce n'est pas son titre (nom d'un acteur, d'un genre…). */
    val reasonTitle: String? = null,
    val parentTitle: String? = null,
    val grandparentTitle: String? = null,
    val parentRatingKey: String? = null,
    val grandparentRatingKey: String? = null,
    val summary: String? = null,
    val tagline: String? = null,
    val year: Int? = null,
    val thumb: String? = null,
    val art: String? = null,
    val parentThumb: String? = null,
    val grandparentThumb: String? = null,
    val grandparentArt: String? = null,
    val duration: Long? = null,
    val viewOffset: Long? = null,
    val viewCount: Int? = null,
    val index: Int? = null,
    val parentIndex: Int? = null,
    val leafCount: Int? = null,
    val viewedLeafCount: Int? = null,
    val childCount: Int? = null,
    val contentRating: String? = null,
    val contentRatingAge: Int? = null,
    val rating: Double? = null,
    val audienceRating: Double? = null,
    val studio: String? = null,
    @SerialName("Media") val media: List<PlexMedia> = emptyList(),
    @SerialName("Genre") val genres: List<PlexTag> = emptyList(),
    @SerialName("Role") val roles: List<PlexTag> = emptyList(),
    @SerialName("Director") val directors: List<PlexTag> = emptyList(),
    /** Identifiant du titre chez Plex (`plex://movie/…`), commun à tous les serveurs. */
    val guid: String? = null,
    @SerialName("Guid") val guids: List<PlexGuid> = emptyList(),
    @SerialName("Rating") val ratings: List<PlexRating> = emptyList(),
    @SerialName("CommonSenseMedia") val commonSenseMedia: List<PlexCsm> = emptyList(),
    @SerialName("Image") val images: List<PlexImage> = emptyList(),
    @SerialName("Marker") val markers: List<PlexMarker> = emptyList(),
    @SerialName("Chapter") val chapters: List<PlexChapter> = emptyList(),
    /** Rang chez Plex du fichier à lire, toujours en tête de [media]. Voir [withVersion]. */
    @Transient val mediaIndex: Int = 0,
) {
    /** Les fichiers de ce titre, dans l'ordre de Plex. */
    val versions: List<PlexMedia>
        get() = if (mediaIndex == 0) media else media.drop(1).toMutableList().apply { add(mediaIndex, media.first()) }

    /** Le même titre, à lire dans le fichier [id]. Inchangé si ce fichier n'existe pas ou plus. */
    fun withVersion(id: Long?): PlexItem {
        val all = versions
        val index = all.indexOfFirst { it.id == id && it.id > 0 }
        return if (index < 0) this else copy(media = listOf(all[index]) + all.filterIndexed { i, _ -> i != index }, mediaIndex = index)
    }

    /** L'épisode suivant, dans la même qualité que [previous] quand son fichier a été choisi. */
    fun likeVersionOf(previous: PlexItem): PlexItem {
        val wanted = previous.media.firstOrNull()?.takeIf { previous.versions.size > 1 } ?: return this
        val same = versions.filter { it.videoResolution == wanted.videoResolution }
        return withVersion((same.firstOrNull { it.videoCodec == wanted.videoCodec } ?: same.firstOrNull())?.id)
    }

    /** Marqueur « générique de début » détecté par Plex, pour proposer de le passer. */
    val introMarker: PlexMarker? get() = markers.firstOrNull { it.type == "intro" && it.end > it.start }

    /** Images par seconde de la vidéo, si Plex les connaît. */
    val frameRate: Double?
        get() = media.firstOrNull()?.parts?.firstOrNull()?.streams?.firstOrNull { it.streamType == PlexStream.VIDEO }?.frameRate

    /** Plex a reconnu le format du fichier à lire. Il n'en donne aucun pour un fichier vide, abîmé ou tout juste ajouté. */
    val analyzed get() = media.firstOrNull()?.container != null

    val isPlayable get() = type == "movie" || type == "episode"
    val watched get() = (viewCount ?: 0) > 0

    /** Nombre d'épisodes non vus (séries et saisons), pour le badge « à voir » en coin, façon Plex. */
    val unwatchedLeafCount: Int?
        get() = if (type == "show" || type == "season") {
            leafCount?.let { total -> (total - (viewedLeafCount ?: 0)).takeIf { it > 0 } }
        } else {
            null
        }

    /** Badge d'épisode pour une vignette : « S3 · E4 » quand saison et numéro sont connus, « E4 » sinon. */
    val episodeBadge: String?
        get() = if (type == "episode" && index != null) {
            if (parentIndex != null) "S$parentIndex · E$index" else "E$index"
        } else {
            null
        }

    /** Avis Common Sense Media quand Plex l'a trouvé (âge conseillé, note sur 5, résumé d'une ligne). */
    val csm get() = commonSenseMedia.firstOrNull()?.takeIf { it.ageRatings.isNotEmpty() || !it.oneLiner.isNullOrBlank() }

    /** Âge conseillé à afficher : celui de Common Sense Media, sinon celui dérivé de la classification. */
    val ageLimit: Int? get() = csm?.ageRatings?.firstOrNull()?.age ?: contentRatingAge

    /** Identifiant TMDb associé par Plex, quand il a reconnu le média (ex. « tmdb://1399 »). */
    val tmdbId: Int? get() = guids.firstNotNullOfOrNull { guid ->
        guid.id.substringAfter("tmdb://", "").substringBefore('?').toIntOrNull()
    }

    /** Avancement entre 0 et 1, ou null si la lecture n'a pas commencé. */
    val progress: Float?
        get() {
            val offset = viewOffset ?: return null
            val total = duration ?: return null
            if (total <= 0 || offset <= 0) return null
            return (offset.toFloat() / total).coerceIn(0f, 1f)
        }

    /** Affiche du film ou de la série, y compris pour un épisode ou une saison. */
    val posterPath get() = when (type) {
        "episode" -> grandparentThumb ?: parentThumb ?: thumb
        "season" -> thumb ?: parentThumb
        else -> thumb
    }

    val backdropPath get() = art ?: grandparentArt

    /** Logo du titre (« title treatment » transparent) quand Plex l'a, pour l'afficher au lieu du texte. */
    val clearLogoPath: String? get() = images.firstOrNull { it.type == "clearLogo" }?.url?.takeIf { it.isNotBlank() }

    val displayTitle get() = when (type) {
        "episode" -> grandparentTitle ?: title
        "season" -> parentTitle ?: title
        else -> title
    }

    val subtitle: String
        get() = when (type) {
            "episode" -> buildString {
                if (parentIndex != null && index != null) append("S$parentIndex · E$index · ")
                append(title)
            }
            "season" -> listOfNotNull(index?.let { "Saison $it" }, leafCount?.let { "$it épisodes" }).joinToString(" · ").ifBlank { title }
            "show" -> {
                // Comme Plex : au niveau série on compte les saisons, pas les épisodes.
                val count = childCount?.let { "$it saison${if (it > 1) "s" else ""}" } ?: leafCount?.let { "$it épisodes" }
                listOfNotNull(year?.toString(), count).joinToString(" · ")
            }
            else -> year?.toString().orEmpty()
        }
}

@Serializable
data class PlexMedia(
    val videoResolution: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val container: String? = null,
    @SerialName("Part") val parts: List<PlexPart> = emptyList(),
    val id: Long = 0,
    val audioChannels: Int? = null,
    /** Débit moyen, en kb/s. */
    val bitrate: Int? = null,
)

@Serializable
data class PlexPart(
    val id: Long = 0,
    val key: String = "",
    val size: Long? = null,
    /** Jeux de vignettes de la vidéo tenus prêts par le serveur (« sd »), null s'il n'en fait pas. */
    val indexes: String? = null,
    @SerialName("Stream") val streams: List<PlexStream> = emptyList(),
)

/** Une piste du fichier vue par Plex ([streamType] : 1 vidéo, 2 audio, 3 sous-titres). */
@Serializable
data class PlexStream(
    val id: Long = 0,
    val streamType: Int = 0,
    val languageTag: String? = null,
    val languageCode: String? = null,
    val title: String? = null,
    val forced: Boolean = false,
    val selected: Boolean = false,
    /** Piste que le fichier désigne comme celle à lire. */
    val default: Boolean = false,
    val codec: String? = null,
    /** Adresse de la piste sur le serveur, pour des sous-titres rangés dans un fichier à part. */
    val key: String? = null,
    /** Images par seconde, pour une piste vidéo. */
    val frameRate: Double? = null,
    /** Courbe de luminosité d'une piste vidéo : dit si elle est en HDR. */
    val colorTrc: String? = null,
    @SerialName("DOVIPresent") val dolbyVision: Boolean = false,
) {
    fun toTrack() = MediaTrack(languageTag ?: languageCode, title, forced, selected)

    companion object {
        const val VIDEO = 1
        const val AUDIO = 2
        const val TEXT = 3
    }
}

@Serializable
data class PlexTag(val tag: String = "", val role: String? = null, val thumb: String? = null)

/** Une note d'une source (IMDb, Rotten Tomatoes critique/public, TMDb). `image` désigne le logo. */
@Serializable
data class PlexRating(val image: String = "", val value: Double? = null, val type: String = "")

/** Une image associée au média (`type` = coverPoster, background, clearLogo, snapshot…). */
@Serializable
data class PlexImage(val type: String = "", val url: String = "")

@Serializable
data class PlexMarker(
    val type: String = "",
    @SerialName("startTimeOffset") val start: Long = 0,
    @SerialName("endTimeOffset") val end: Long = 0,
)

/** Chapitre du fichier, avec le nom que lui a donné sa source. */
@Serializable
data class PlexChapter(
    val tag: String = "",
    @SerialName("startTimeOffset") val start: Long = 0,
    @SerialName("endTimeOffset") val end: Long = 0,
)

@Serializable
data class PlexCsm(
    val oneLiner: String? = null,
    @SerialName("AgeRating") val ageRatings: List<PlexCsmAge> = emptyList(),
)

/** Classification Common Sense Media : `rating` sur 5, `age` conseillé. */
@Serializable
data class PlexCsmAge(val type: String = "", val rating: Int? = null, val age: Int? = null)

@Serializable
data class PlexGuid(val id: String = "")

@Serializable
data class PlexPin(val id: Long = 0, val code: String = "", val authToken: String? = null)

@Serializable
data class PlexUser(
    val id: Long = 0,
    val uuid: String = "",
    val username: String = "",
    val title: String = "",
    val thumb: String = "",
) {
    /** Nom affichable : le titre du compte, à défaut le pseudo. */
    val displayName get() = title.ifBlank { username }
}

@Serializable
data class PlexResource(
    val name: String = "",
    val provides: String = "",
    val accessToken: String? = null,
    val connections: List<PlexConnection> = emptyList(),
)

@Serializable
data class PlexConnection(
    val uri: String = "",
    val local: Boolean = false,
    val relay: Boolean = false,
)

@Serializable
data class PlexTokenResponse(@SerialName("MediaContainer") val container: PlexToken = PlexToken())

@Serializable
data class PlexToken(val token: String = "")

@Serializable
data class PlexDecisionResponse(@SerialName("MediaContainer") val container: PlexDecision = PlexDecision())

/** Réponse de Plex à une demande de conversion : les codes à partir de 2000 sont des refus. */
@Serializable
data class PlexDecision(
    val generalDecisionCode: Int? = null,
    val generalDecisionText: String? = null,
    val transcodeDecisionCode: Int? = null,
    val transcodeDecisionText: String? = null,
    @SerialName("Metadata") val metadata: List<PlexDecidedItem> = emptyList(),
) {
    val refused: Boolean get() = (transcodeDecisionCode ?: generalDecisionCode ?: 0) >= 2000

    /** Résumé pour le journal : codes, puis sort et format de chaque piste. */
    fun describe(): String = "général $generalDecisionCode, conversion $transcodeDecisionCode ${transcodeDecisionText.orEmpty()} " +
        metadata.firstOrNull()?.media?.firstOrNull()?.parts?.firstOrNull()?.streams.orEmpty().joinToString { "${it.streamType}:${it.decision}:${it.codec}" }

    /** Vrai si Plex compte convertir l'image, faux s'il la recopie, null s'il ne le dit pas. */
    val convertsVideo: Boolean?
        get() = metadata.firstOrNull()?.media?.firstOrNull()?.parts?.firstOrNull()?.streams
            ?.firstOrNull { it.streamType == PlexStream.VIDEO }?.decision?.let { it == "transcode" }
}

@Serializable
data class PlexDecidedItem(@SerialName("Media") val media: List<PlexDecidedMedia> = emptyList())

@Serializable
data class PlexDecidedMedia(@SerialName("Part") val parts: List<PlexDecidedPart> = emptyList())

@Serializable
data class PlexDecidedPart(@SerialName("Stream") val streams: List<PlexDecidedStream> = emptyList())

@Serializable
data class PlexDecidedStream(val streamType: Int = 0, val decision: String? = null, val codec: String? = null)
