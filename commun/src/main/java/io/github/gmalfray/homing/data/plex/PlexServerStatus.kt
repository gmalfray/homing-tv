package io.github.gmalfray.homing.data.plex

import io.github.gmalfray.homing.data.AppJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * État technique du serveur Plex, en lecture seule. Ces réponses sont peu documentées et leurs types varient d'une
 * version à l'autre (`true`, `1` ou `"1"`) : on les lit champ par champ, un champ inattendu ne perd que lui-même.
 */
data class PlexServerInfo(
    val name: String,
    val version: String,
    val system: String,
    /** Abonnement Plex Pass du serveur, null s'il ne le dit pas. */
    val plexPass: Boolean?,
)

/** Occupation en pourcentage : toute la machine, et la part de Plex. */
data class PlexUsage(val hostCpu: Double?, val plexCpu: Double?, val hostMemory: Double?, val plexMemory: Double?)

data class PlexSession(
    val title: String,
    val user: String,
    val player: String,
    val paused: Boolean,
    val bandwidthKbps: Long?,
    val local: Boolean?,
    val transcode: PlexTranscode?,
)

data class PlexTranscode(
    val video: Boolean,
    val audio: Boolean,
    val fromVideo: String,
    val toVideo: String,
    val height: Int?,
    val hardware: Boolean,
    val speed: Double?,
)

data class PlexSetting(val id: String, val group: String, val label: String, val value: String, val enabled: Boolean?)

private fun container(body: String): JsonObject =
    (AppJson.parseToJsonElement(body) as? JsonObject)?.get("MediaContainer") as? JsonObject ?: JsonObject(emptyMap())

private fun JsonObject.text(name: String): String = (get(name) as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonObject.number(name: String): Double? = text(name).toDoubleOrNull()
private fun JsonObject.child(name: String): JsonObject? = get(name) as? JsonObject
private fun JsonObject.list(name: String): List<JsonObject> = (get(name) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
private fun JsonObject.flag(name: String): Boolean? = when (text(name).lowercase()) {
    "true", "1" -> true
    "false", "0" -> false
    else -> null
}

/** Identifiant du serveur, le même pour tous ses comptes. */
internal fun parseServerId(body: String): String = container(body).text("machineIdentifier")

internal fun parseServerInfo(body: String): PlexServerInfo = container(body).let { c ->
    PlexServerInfo(
        name = c.text("friendlyName"),
        version = c.text("version").substringBefore('-'),
        system = listOf(c.text("platform"), c.text("platformVersion")).filter { it.isNotBlank() }.joinToString(" "),
        plexPass = c.flag("myPlexSubscription"),
    )
}

/** La mesure la plus récente, ou null si le serveur n'en donne pas. */
internal fun parseUsage(body: String): PlexUsage? =
    container(body).list("StatisticsResources").maxByOrNull { it.number("at") ?: 0.0 }?.let {
        PlexUsage(
            it.number("hostCpuUtilization"), it.number("processCpuUtilization"),
            it.number("hostMemoryUtilization"), it.number("processMemoryUtilization"),
        )
    }?.takeIf { it != PlexUsage(null, null, null, null) }

internal fun parseSessions(body: String): List<PlexSession> = container(body).list("Metadata").map { m ->
    val show = m.text("grandparentTitle")
    val season = m.text("parentIndex")
    val episode = m.text("index")
    val player = m.child("Player")
    val session = m.child("Session")
    PlexSession(
        title = when {
            show.isBlank() -> m.text("title")
            m.text("type") == "episode" && season.isNotBlank() && episode.isNotBlank() -> "$show · S$season · E$episode"
            else -> "$show · ${m.text("title")}"
        },
        user = m.child("User")?.text("title").orEmpty(),
        player = player?.let { p -> p.text("title").ifBlank { p.text("product") } }.orEmpty(),
        paused = player?.text("state") == "paused",
        bandwidthKbps = session?.number("bandwidth")?.toLong()?.takeIf { it > 0 },
        local = when (session?.text("location")) { "lan" -> true; "wan" -> false; else -> null },
        transcode = m.child("TranscodeSession")?.let { t ->
            PlexTranscode(
                video = t.text("videoDecision") == "transcode",
                audio = t.text("audioDecision") == "transcode",
                fromVideo = t.text("sourceVideoCodec").uppercase(),
                toVideo = t.text("videoCodec").uppercase(),
                height = t.number("height")?.toInt()?.takeIf { it > 0 },
                hardware = t.flag("transcodeHwFullPipeline") == true || t.text("transcodeHwEncoding").isNotBlank(),
                speed = t.number("speed")?.takeIf { it > 0 },
            )
        },
    )
}

/** Réglages visibles du serveur, dans son ordre. Les réglages cachés et ce qui ressemble à un secret sont écartés. */
internal fun parseServerSettings(body: String): List<PlexSetting> = container(body).list("Setting").mapNotNull { s ->
    val id = s.text("id")
    val label = settingLabels[id] ?: s.text("label")
    if (label.isBlank() || s.flag("hidden") == true || s.flag("secure") == true) return@mapNotNull null
    if (secretWords.any { id.contains(it, ignoreCase = true) }) return@mapNotNull null
    val raw = s.text("value")
    val enabled = if (s.text("type") == "bool") s.flag("value") else null
    PlexSetting(
        id = id,
        group = s.text("group"),
        label = label,
        value = when {
            enabled != null -> if (enabled) "Activé" else "Désactivé"
            raw.isBlank() -> "Non défini"
            else -> choice(s.text("enumValues"), raw).let { choiceLabels[it] ?: it.replaceFirstChar(Char::uppercase) }
        },
        enabled = enabled,
    )
}

/** Libellé d'une valeur dans une liste « 0:Automatic|1:Prefer higher speed ». */
private fun choice(choices: String, raw: String): String =
    choices.split('|').firstOrNull { it.contains(':') && sameValue(it.substringBefore(':'), raw) }?.substringAfter(':') ?: raw

private fun sameValue(a: String, b: String): Boolean =
    a == b || (a.toDoubleOrNull() != null && a.toDoubleOrNull() == b.toDoubleOrNull())

private val secretWords = listOf("token", "password", "secret", "certificateKey", "email")

/** Réglages les plus parlants, en français quelle que soit la langue du serveur. Les autres gardent son libellé. */
private val settingLabels = mapOf(
    "TranscoderQuality" to "Qualité du transcodage",
    "TranscoderTempDirectory" to "Dossier temporaire du transcodage",
    "TranscoderThrottleBuffer" to "Avance gardée par le transcodage (secondes)",
    "TranscoderH264BackgroundPreset" to "Vitesse du transcodage en arrière-plan",
    "TranscoderToneMapping" to "Conversion des couleurs HDR",
    "TranscoderCanOnlyRemuxVideo" to "Interdire le transcodage de la vidéo",
    "HardwareAcceleratedCodecs" to "Accélération matérielle",
    "HardwareAcceleratedEncoders" to "Encodage vidéo matériel",
    "HardwareDevicePath" to "Carte graphique utilisée",
    "TranscodeCountLimit" to "Transcodages vidéo simultanés",
    "EnableIPv6" to "IPv6",
    "secureConnections" to "Connexions sécurisées",
    "RelayEnabled" to "Relais Plex",
    "GdmEnabled" to "Découverte sur le réseau local",
    "WanPerUserStreamCount" to "Lectures à distance par utilisateur",
    "TreatWanIpAsLocal" to "Traiter l'adresse publique comme locale",
    "WebHooksEnabled" to "Webhooks",
)

private val choiceLabels = mapOf(
    "Automatic" to "Automatique",
    "Prefer higher speed encoding" to "Priorité à la vitesse",
    "Prefer higher quality encoding" to "Priorité à la qualité",
    "Make my CPU hurt" to "Qualité maximale",
    "Unlimited" to "Illimité",
    "Preferred" to "Préférées",
    "Required" to "Obligatoires",
    "Disabled" to "Désactivé",
    "at selected threshold percentage" to "Au seuil choisi",
    "at final credits marker position" to "Au dernier générique de fin",
    "at first credits marker position" to "Au premier générique de fin",
    "earliest between threshold percent and first credits marker" to "Au seuil choisi ou au premier générique de fin",
)

/** Réglages que Plex n'applique qu'avec un abonnement, même s'ils sont activés. */
val plexPassSettings = setOf("HardwareAcceleratedCodecs", "HardwareAcceleratedEncoders")
