package com.headqlink.unit.bridge

import java.io.IOException
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted car ↔ phone bridge (#134), a small TLS-like tunnel:
 * - The car has a fixed EC P-256 key. The phone pins its fingerprint (from the pairing QR, or the first time).
 * - The phone sends an ephemeral key and a nonce in the clear `hello`; the car answers with its fixed key and a nonce.
 * - Both derive one AES-256-GCM key per direction (ECDH + HKDF-SHA256). From then on every line is encrypted, with a
 *   counter as nonce (no replay, no reordering), and the usual token / pairing-code `hello` travels inside.
 */
object BridgeCrypto {
    /** Version of the encrypted tunnel announced in `hello` / `welcome` (`sec`). */
    const val SECURE_VERSION = 1

    private const val CURVE = "secp256r1"
    private const val INFO = "qonecta-bridge-v1"
    private val random = SecureRandom()
    private val b64 = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    fun newNonce(): String = b64.encodeToString(ByteArray(16).also { random.nextBytes(it) })

    fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(CURVE), random) }.generateKeyPair()

    fun publicB64(kp: KeyPair): String = b64.encodeToString(kp.public.encoded)

    fun privateB64(kp: KeyPair): String = b64.encodeToString(kp.private.encoded)

    fun loadKeyPair(privateB64: String, publicB64: String): KeyPair {
        val kf = KeyFactory.getInstance("EC")
        return KeyPair(
            kf.generatePublic(X509EncodedKeySpec(b64d.decode(publicB64))),
            kf.generatePrivate(PKCS8EncodedKeySpec(b64d.decode(privateB64))),
        )
    }

    /** Short fingerprint of a public key (for the QR and for pinning): SHA-256, Base64url, 22 characters (128 bits). */
    fun fingerprint(publicB64: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(b64d.decode(publicB64))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(d.copyOf(16))
    }

    /** True if the string is a well-formed 16-byte nonce. */
    fun validNonce(n: String): Boolean = runCatching { b64d.decode(n).size == 16 }.getOrDefault(false)

    /**
     * Keys of the tunnel: (phone→car, car→phone). [myPrivate] is the phone's ephemeral key on the phone and the car's
     * fixed key on the car; [peerPublicB64] the other one. Everything public goes into the derivation too.
     */
    fun sessionKeys(
        myPrivate: PrivateKey,
        peerPublicB64: String,
        phonePublicB64: String,
        carPublicB64: String,
        phoneNonce: String,
        carNonce: String,
    ): Pair<ByteArray, ByteArray> {
        val peer: PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(b64d.decode(peerPublicB64)))
        val z = KeyAgreement.getInstance("ECDH").run {
            init(myPrivate)
            doPhase(peer, true)
            generateSecret()
        }
        val salt = b64d.decode(phoneNonce) + b64d.decode(carNonce)
        val prk = hmac(salt, z)
        z.fill(0)
        val ctx = (INFO + "|" + phonePublicB64 + "|" + carPublicB64).toByteArray(Charsets.UTF_8)
        val c2s = hmac(prk, ctx + "|c2s".toByteArray() + byteArrayOf(1))
        val s2c = hmac(prk, ctx + "|s2c".toByteArray() + byteArrayOf(1))
        prk.fill(0)
        return c2s to s2c
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }
}

/**
 * Encrypts and decrypts the lines of one session. Each direction has its own key and counter; a line that fails,
 * repeats or arrives out of order breaks the session.
 */
class LineCrypto(sendKey: ByteArray, recvKey: ByteArray) {
    private val sendKey = SecretKeySpec(sendKey.copyOf(), "AES")
    private val recvKey = SecretKeySpec(recvKey.copyOf(), "AES")
    private var sendCounter = 0L
    private var recvCounter = 0L

    /** Called with the channel's write lock held. */
    fun seal(line: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, sendKey, GCMParameterSpec(128, nonce(sendCounter++)))
        return PREFIX + Base64.getEncoder().encodeToString(c.doFinal(line.toByteArray(Charsets.UTF_8)))
    }

    /** Called only from the reading thread. */
    @Throws(IOException::class)
    fun open(raw: String): String {
        if (!raw.startsWith(PREFIX)) throw IOException("Línea sin cifrar en un puente cifrado")
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, recvKey, GCMParameterSpec(128, nonce(recvCounter)))
            val plain = c.doFinal(Base64.getDecoder().decode(raw.substring(PREFIX.length)))
            recvCounter++
            String(plain, Charsets.UTF_8)
        } catch (e: Exception) {
            throw IOException("Línea cifrada no válida en el puente", e)
        }
    }

    private fun nonce(counter: Long): ByteArray = ByteBuffer.allocate(12).putInt(0x51_4E_43_42).putLong(counter).array()

    companion object {
        const val PREFIX = "~"
    }
}
