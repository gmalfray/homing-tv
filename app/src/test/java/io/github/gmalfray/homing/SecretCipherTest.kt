package io.github.gmalfray.homing

import io.github.gmalfray.homing.data.SecretCipher
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretCipherTest {
    private fun newKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val key = newKey()
    private val cipher = SecretCipher { key }

    @Test fun allerRetour() {
        val stored = cipher.encrypt("jeton-plex-123")
        assertTrue(SecretCipher.isEncrypted(stored))
        assertFalse(stored.contains("jeton-plex-123"))
        assertEquals("jeton-plex-123", cipher.decrypt(stored))
    }

    @Test fun caracteresNonAscii() {
        val secret = "https://moi:mot dé passe@seedbox.exemple.fr/deluge"
        assertEquals(secret, cipher.decrypt(cipher.encrypt(secret)))
    }

    @Test fun ivAleatoire() {
        assertNotEquals(cipher.encrypt("même valeur"), cipher.encrypt("même valeur"))
    }

    @Test fun videResteVide() {
        assertEquals("", cipher.encrypt(""))
        assertEquals("", cipher.decrypt(""))
    }

    @Test fun ancienneValeurEnClairRendueTelleQuelle() {
        assertFalse(SecretCipher.isEncrypted("motdepasse"))
        assertEquals("motdepasse", cipher.decrypt("motdepasse"))
    }

    @Test fun cleDifferenteDonneVide() {
        val stored = cipher.encrypt("secret")
        val other = SecretCipher { newKey() }
        assertEquals("", other.decrypt(stored))
    }

    @Test fun donneeAbimeeDonneVide() {
        assertEquals("", cipher.decrypt(SecretCipher.PREFIX + "pas du base64 !"))
    }
}
