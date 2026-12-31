package io.github.gmalfray.homing.data.update

import io.github.gmalfray.homing.data.update.AppVersion.Stage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Numéro de version « 1.0.0-beta2 » ou « 0.1.0-rc7 ». Pour un même numéro, les bêtas passent d'abord, puis les rc,
 * puis la version finale.
 */
data class AppVersion(val numbers: List<Int>, val stage: Stage, val step: Int = 0) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int {
        for (i in 0 until maxOf(numbers.size, other.numbers.size)) {
            val diff = numbers.getOrElse(i) { 0 }.compareTo(other.numbers.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return compareValuesBy(this, other, { it.stage }, { it.step })
    }

    /** Dans l'ordre de sortie. */
    enum class Stage { BETA, RC, FINAL }

    companion object {
        private val FORMAT = Regex("""v?(\d+(?:\.\d+)*)(?:-(beta|rc)\.?(\d+))?""")

        /** Null si le nom n'a pas cette forme : une telle version n'est jamais proposée. */
        fun parse(name: String): AppVersion? {
            val match = FORMAT.matchEntire(name.trim()) ?: return null
            val numbers = match.groupValues[1].split('.').map { it.toIntOrNull() ?: return null }
            val stage = when (match.groupValues[2]) {
                "beta" -> Stage.BETA
                "rc" -> Stage.RC
                else -> return AppVersion(numbers, Stage.FINAL)
            }
            return AppVersion(numbers, stage, match.groupValues[3].toIntOrNull() ?: return null)
        }
    }
}

/** Une version publiée, prête à être proposée. */
data class AppRelease(
    val name: String,
    val version: AppVersion,
    val url: String,
    val size: Long,
    /** Empreinte SHA-256 donnée par GitHub, en hexadécimal ; null si elle manque. */
    val sha256: String?,
    /** Ce qui change, une ligne par nouveauté. */
    val notes: List<String>,
)

@Serializable
internal data class GithubRelease(
    @SerialName("tag_name") val tag: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val body: String = "",
    val assets: List<GithubAsset> = emptyList(),
)

@Serializable
internal data class GithubAsset(
    val name: String = "",
    val size: Long = 0,
    val digest: String = "",
    @SerialName("browser_download_url") val url: String = "",
)

/**
 * La version la plus récente de [releases] si elle dépasse [current]. Une version de test n'est proposée qu'à
 * un appareil qui en utilise déjà une, et seulement si elle a un fichier [fileType].
 */
internal fun newerRelease(releases: List<GithubRelease>, current: AppVersion, fileType: String): AppRelease? = releases
    .filter { !it.draft }
    .mapNotNull { release ->
        val version = AppVersion.parse(release.tag) ?: return@mapNotNull null
        if (version <= current || (current.stage == Stage.FINAL && (version.stage != Stage.FINAL || release.prerelease))) return@mapNotNull null
        val file = release.assets.firstOrNull { it.name.endsWith(fileType) && it.url.startsWith("https://") } ?: return@mapNotNull null
        AppRelease(
            name = release.tag.removePrefix("v"),
            version = version,
            url = file.url,
            size = file.size,
            sha256 = file.digest.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
            notes = releaseNotes(release.body),
        )
    }
    .maxByOrNull { it.version }

/** Titres des nouveautés, sans l'auteur ni le lien que GitHub ajoute à chaque ligne. */
internal fun releaseNotes(body: String): List<String> = body.lines()
    .map { it.trim() }
    .filter { it.startsWith("* ") || it.startsWith("- ") }
    .map { it.drop(2).replace(CREDIT, "").trim() }
    .filter { it.isNotEmpty() }

private val CREDIT = Regex("""\s+by @\S+ in https://\S+$""")
