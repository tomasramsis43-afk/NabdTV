package com.nabd.tv

import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * End-to-end encryption for the sources synced to the Google account. Pure JVM so it can be unit-tested.
 *
 * The key is derived on the device from a passphrase only the viewer knows (PBKDF2-HMAC-SHA256, salted with the account id),
 * so Firestore (and whoever runs the Firebase project) only ever stores ciphertext: addresses, user names, passwords and the
 * names the viewer gave the providers are all inside the encrypted blob. Document ids are an HMAC of the local source id, so
 * not even "the same provider on two accounts" can be linked.
 */
object SyncCrypto {
    const val ITERATIONS = 150_000
    const val MIN_PASSPHRASE = 8
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    /** Thrown when the stored data cannot be opened with this key (wrong passphrase, or tampered data). */
    class WrongKey : Exception("The sync passphrase does not match the data in the account")

    class Keys internal constructor(internal val enc: ByteArray, internal val mac: ByteArray)

    /** Derives the encryption key and the id key. Slow on purpose (brute-force resistance); call it off the main thread. */
    fun derive(passphrase: String, accountId: String, iterations: Int = ITERATIONS): Keys {
        val chars = passphrase.toCharArray()
        val spec = PBEKeySpec(chars, "jolo-sync-v1:$accountId".toByteArray(Charsets.UTF_8), iterations, 512)
        chars.fill('\u0000')
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return Keys(bytes.copyOfRange(0, 32), bytes.copyOfRange(32, 64)).also { bytes.fill(0) }
        } finally {
            spec.clearPassword()
        }
    }

    /** Encrypts [plain] as hex(iv || ciphertext || tag). [aad] binds the blob to its document so blobs cannot be swapped. */
    fun seal(keys: Keys, plain: String, aad: String): String {
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keys.enc, "AES"), GCMParameterSpec(TAG_BITS, iv))
        c.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return hex(iv + c.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    /** Opens a blob made by [seal]; throws [WrongKey] when the key or the document does not match. */
    fun open(keys: Keys, sealed: String, aad: String): String {
        val raw = unhex(sealed) ?: throw WrongKey()
        if (raw.size <= IV_BYTES + TAG_BITS / 8) throw WrongKey()
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(keys.enc, "AES"), GCMParameterSpec(TAG_BITS, raw, 0, IV_BYTES))
            c.updateAAD(aad.toByteArray(Charsets.UTF_8))
            String(c.doFinal(raw, IV_BYTES, raw.size - IV_BYTES), Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            throw WrongKey()
        }
    }

    /** Firestore document id for a local source id: stable for one passphrase, meaningless without it. */
    fun docId(keys: Keys, sourceId: String): String {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(keys.mac, "HmacSHA256"))
        return hex(m.doFinal(sourceId.toByteArray(Charsets.UTF_8)))
    }

    internal fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    internal fun unhex(s: String): ByteArray? {
        if (s.length % 2 != 0) return null
        return runCatching { ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }.getOrNull()
    }
}
