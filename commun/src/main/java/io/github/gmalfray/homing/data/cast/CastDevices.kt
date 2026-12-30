package io.github.gmalfray.homing.data.cast

/** Une télé ou un appareil où diffuser une vidéo. [model] distingue deux appareils de même nom, sinon null. */
data class CastDevice(val id: String, val name: String, val model: String? = null)

/** Une entrée telle qu'Android l'annonce. [deviceId], [video] et [host] sont null quand Google Cast n'en dit rien. */
data class FoundRoute(val id: String, val name: String, val model: String?, val deviceId: String?, val video: Boolean?, val host: String? = null)

/**
 * Appareils à proposer : ceux qui ont un écran, une seule fois chacun. Android annonce parfois le même appareil par deux
 * voies, dont une sans détails, et une enceinte jouerait le film sans l'image. Une télé qui parle Google Cast et DLNA n'est
 * montrée qu'en Google Cast, qui donne plus de commandes.
 */
fun videoDevices(found: List<FoundRoute>, tvs: List<DlnaTv> = emptyList()): List<CastDevice> {
    val described = found.filter { it.deviceId != null }
    val anonymous = found.filter { route -> route.deviceId == null && described.none { it.name == route.name } }
    val kept = described.distinctBy { it.deviceId }.filter { it.video != false } + anonymous.distinctBy { it.name } +
        tvs.filter { tv -> found.none { it.host == tv.host } }.map { FoundRoute(it.id, it.name, it.model, it.id, true, it.host) }
    return kept.map { route ->
        CastDevice(route.id, route.name, route.model?.takeIf { it.isNotBlank() && kept.count { other -> other.name == route.name } > 1 })
    }.sortedWith(compareBy({ it.name.lowercase() }, { it.model.orEmpty() }))
}
