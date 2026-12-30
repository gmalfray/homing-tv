package io.github.gmalfray.homing.ui

import io.github.gmalfray.homing.data.CleartextRefusedException
import io.github.gmalfray.homing.data.HttpException
import io.github.gmalfray.homing.data.deluge.DelugeException
import io.github.gmalfray.homing.data.indexer.IndexerException
import io.github.gmalfray.homing.data.tmdb.TmdbException

/** Message d'erreur en français courant : ni code, ni adresse, ni texte technique (ils restent dans le journal d'erreurs). */
fun Throwable.readable(): String = when (this) {
    is java.net.UnknownHostException -> "Serveur introuvable : vérifie l'adresse et la connexion."
    is java.net.SocketTimeoutException -> "Le serveur ne répond pas."
    is java.net.ConnectException -> "Le serveur est injoignable pour le moment."
    is HttpException -> when (code) {
        401, 403 -> "Le serveur refuse l'accès : vérifie les identifiants dans Réglages."
        404 -> "Le serveur ne trouve pas ce qui est demandé."
        429 -> "Trop de demandes d'affilée : réessaie dans une minute."
        in 500..599 -> "Le serveur est en panne pour le moment."
        else -> "Le serveur a refusé la demande."
    }
    // Messages écrits par Homing, déjà en clair.
    is IndexerException, is DelugeException, is TmdbException, is CleartextRefusedException ->
        message?.takeIf { it.isNotBlank() } ?: "Erreur inattendue."
    is java.io.IOException -> "La connexion au serveur a été coupée."
    is kotlinx.serialization.SerializationException -> "Le serveur a envoyé une réponse illisible."
    is IllegalStateException -> message?.takeIf { it.isNotBlank() } ?: "Erreur inattendue."
    else -> "Erreur inattendue."
}
