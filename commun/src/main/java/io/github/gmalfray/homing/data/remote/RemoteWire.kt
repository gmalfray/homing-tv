package io.github.gmalfray.homing.data.remote

import io.github.gmalfray.homing.data.AppJson
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString

/** Port de la télé, ouvert seulement pendant une lecture ou la liaison d'un téléphone. */
const val REMOTE_PORT = 47_820

/** Liaison entre un téléphone et une télé. [id] et [key] sont tirés au hasard par le téléphone, en hexadécimal. */
@Serializable
data class RemoteLink(val id: String, val key: String, val name: String)

enum class RemoteCommand { PLAY, PAUSE, SEEK_TO, SEEK_BY, NEXT, STOP }

/**
 * Question du téléphone, avec ou sans ordre. [seq] augmente toujours et [epoch] désigne la lecture visée : un ordre
 * capté sur le Wi-Fi puis renvoyé tel quel est ainsi ignoré.
 */
@Serializable
data class RemoteAsk(val seq: Long, val epoch: Long = 0, val command: RemoteCommand? = null, val value: Long = 0)

/** Ce que joue la télé. */
@Serializable
data class RemoteStatus(
    val seq: Long = 0,
    val epoch: Long = 0,
    /** Serveur Plex de la vidéo, pour ne chercher l'image et la fiche que si le téléphone a le même. */
    val server: String = "",
    val ratingKey: String = "",
    val title: String = "",
    val subtitle: String = "",
    val art: String? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val hasNext: Boolean = false,
)

@Serializable
data class PairAsk(val id: String, val key: String, val phone: String)

@Serializable
data class PairAnswer(val tv: String)

enum class RemoteKind { ASK, STATUS, PAIR_ASK, PAIR_ANSWER }

/** Message reçu, encore chiffré. [id] : la liaison, ou le sel d'une demande de liaison. */
class RemotePacket(val kind: RemoteKind, val id: String, private val header: ByteArray, private val nonce: ByteArray, private val sealed: ByteArray) {
    /** Contenu, ou null si la clé n'est pas la bonne ou si le message a été modifié. */
    fun open(key: ByteArray): ByteArray? = try {
        Cipher.getInstance(CIPHER).run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(header)
            doFinal(sealed)
        }
    } catch (_: GeneralSecurityException) {
        null
    }

    inline fun <reified T> read(key: ByteArray): T? = open(key)?.let {
        try {
            AppJson.decodeFromString<T>(String(it, Charsets.UTF_8))
        } catch (_: SerializationException) {
            null
        }
    }

    companion object {
        fun parse(bytes: ByteArray, length: Int): RemotePacket? {
            if (length <= HEADER + NONCE_BYTES || !MAGIC.indices.all { bytes[it] == MAGIC[it] }) return null
            val kind = RemoteKind.entries.getOrNull(bytes[MAGIC.size].toInt()) ?: return null
            return RemotePacket(
                kind,
                bytes.copyOfRange(MAGIC.size + 1, HEADER).toHex(),
                bytes.copyOfRange(0, HEADER),
                bytes.copyOfRange(HEADER, HEADER + NONCE_BYTES),
                bytes.copyOfRange(HEADER + NONCE_BYTES, length),
            )
        }
    }
}

private val MAGIC = "HMR1".toByteArray(Charsets.US_ASCII)
private const val ID_BYTES = 8
private val HEADER = MAGIC.size + 1 + ID_BYTES
private const val NONCE_BYTES = 12
private const val TAG_BITS = 128
private const val CIPHER = "AES/GCM/NoPadding"
private val random = SecureRandom()

/** Message chiffré et signé (AES-GCM), prêt à partir. */
fun sealPacket(kind: RemoteKind, id: String, key: ByteArray, content: ByteArray): ByteArray {
    val header = ByteBuffer.allocate(HEADER).put(MAGIC).put(kind.ordinal.toByte()).put(id.fromHex()).array()
    val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
    val sealed = Cipher.getInstance(CIPHER).run {
        init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        updateAAD(header)
        doFinal(content)
    }
    return header + nonce + sealed
}

inline fun <reified T> sealPacket(kind: RemoteKind, id: String, key: ByteArray, value: T): ByteArray =
    sealPacket(kind, id, key, AppJson.encodeToString(value).toByteArray(Charsets.UTF_8))

fun newLink(name: String) = RemoteLink(randomHex(ID_BYTES), randomHex(32), name)

fun newSalt() = randomHex(ID_BYTES)

// Ni 0, O, 1, I ni L : ils se confondent à la lecture.
private const val CODE_LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
private const val CODE_LENGTH = 8

/** Code montré par la télé, à recopier sur le téléphone. */
fun newPairingCode() = String(CharArray(CODE_LENGTH) { CODE_LETTERS[random.nextInt(CODE_LETTERS.length)] })

/** Code tel que saisi, sans espace ni tiret, ou null s'il ne peut pas être bon. */
fun cleanPairingCode(typed: String): String? =
    typed.uppercase().filter { it.isLetterOrDigit() }.takeIf { it.length == CODE_LENGTH && it.all(CODE_LETTERS::contains) }

/** Clé tirée du code. Volontairement lente, contre qui essaierait tous les codes sur un message capté. */
fun pairingKey(code: String, salt: String): ByteArray =
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(code.toCharArray(), salt.fromHex(), 60_000, 256)).encoded

private fun randomHex(bytes: Int) = ByteArray(bytes).also(random::nextBytes).toHex()

private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

fun String.fromHex() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
