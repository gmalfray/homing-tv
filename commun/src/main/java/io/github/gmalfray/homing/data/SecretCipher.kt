package io.github.gmalfray.homing.data

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Chiffre les secrets (jetons Plex, mots de passe, clés d'API) avant leur écriture dans DataStore.
 *
 * Format stocké : `enc1:` suivi du base64 de (IV de 12 octets + texte chiffré AES-GCM). Une valeur sans
 * ce préfixe est un ancien secret en clair : [decrypt] la rend telle quelle, et [isEncrypted] permet de
 * repérer ce qu'il reste à migrer. Une valeur chiffrée illisible (clé perdue, donnée abîmée) donne une
 * chaîne vide : l'utilisateur ressaisit le réglage plutôt que l'app de planter.
 */
class SecretCipher(private val keyProvider: () -> SecretKey) {

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        val iv = cipher.iv
        val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return PREFIX + Base64.getEncoder().encodeToString(iv + sealed)
    }

    fun decrypt(stored: String): String {
        if (!isEncrypted(stored)) return stored
        return runCatching {
            val bytes = Base64.getDecoder().decode(stored.removePrefix(PREFIX))
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        }.getOrDefault("")
    }

    companion object {
        const val PREFIX = "enc1:"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128

        fun isEncrypted(stored: String) = stored.startsWith(PREFIX)
    }
}
