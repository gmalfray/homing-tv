package io.github.gmalfray.homing.data

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Le HTTP non chiffré n'est accepté que vers le réseau local : adresses privées, `localhost`, noms sans
 * domaine public (`.local`, `.lan`, `.home`, `.internal`, nom court) et la Freebox. Vers Internet, une
 * requête `http://` est refusée avant tout envoi, pour qu'aucun jeton ni mot de passe ne voyage en clair.
 *
 * Le manifeste garde `usesCleartextTraffic` : la configuration réseau d'Android ne sait pas exprimer
 * « toutes les adresses privées », c'est donc ce filtre qui fait la règle pour les clients OkHttp.
 */
class CleartextGuard : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (!url.isHttps && !isLocalHost(url.host)) {
            throw CleartextRefusedException(url.host)
        }
        return chain.proceed(chain.request())
    }

    companion object {
        private val LOCAL_NAMES = setOf("localhost", "mafreebox.freebox.fr")
        private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home", ".internal", ".home.arpa")

        /** Hôte joignable sans passer par Internet, sans résolution DNS : on juge sur le nom ou l'adresse. */
        fun isLocalHost(rawHost: String): Boolean {
            val host = rawHost.lowercase().trim('[', ']').trimEnd('.')
            if (host in LOCAL_NAMES) return true
            if (LOCAL_SUFFIXES.any { host.endsWith(it) }) return true
            if (':' in host) return isLocalIpv6(host)
            val parts = host.split('.')
            val octets = parts.map { it.toIntOrNull() }
            if (parts.size == 4 && octets.all { it != null && it in 0..255 }) {
                val (a, b) = octets.map { it!! }
                return a == 10 || a == 127 ||
                    (a == 172 && b in 16..31) ||
                    (a == 192 && b == 168) ||
                    (a == 169 && b == 254) ||
                    (a == 100 && b in 64..127) // CGNAT, réseaux privés type Tailscale
            }
            // Nom court sans point (« seedbox », « nas ») : forcément résolu sur le réseau local.
            return '.' !in host
        }

        private fun isLocalIpv6(host: String): Boolean =
            host == "::1" || host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80")
    }
}

class CleartextRefusedException(host: String) :
    IOException("Connexion non chiffrée refusée vers $host : utilise une adresse en https://")
