package net.wzmn.wrappli.webmanifest

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The receiving side of Web Push message encryption (RFC 8291, "aes128gcm" from RFC 8188), as a
 * browser does it: the site encrypts every message to the subscription's public key ([Keys.publicKey],
 * `p256dh`) and secret ([Keys.auth]); only this app can read it, not the push service between.
 */
object WebPushCrypto {
    /** A subscription's keys: P-256 private value (32 bytes), public point (65 bytes, uncompressed), auth secret (16 bytes). */
    class Keys(val privateKey: ByteArray, val publicKey: ByteArray, val auth: ByteArray)

    private val params: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
    }

    fun newKeys(): Keys {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val d = fixed((pair.private as ECPrivateKey).s)
        val w = (pair.public as ECPublicKey).w
        val auth = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return Keys(d, byteArrayOf(4) + fixed(w.affineX) + fixed(w.affineY), auth)
    }

    /** The plaintext of a message body, or null if it is not for these keys or damaged. */
    fun decrypt(body: ByteArray, keys: Keys): ByteArray? = runCatching {
        // Header: salt (16) | record size (4) | key id length (1) | key id = the sender's public key.
        val salt = body.copyOfRange(0, 16)
        val rs = ((body[16].toInt() and 0xff) shl 24) or ((body[17].toInt() and 0xff) shl 16) or
            ((body[18].toInt() and 0xff) shl 8) or (body[19].toInt() and 0xff)
        val idLen = body[20].toInt() and 0xff
        val senderKey = body.copyOfRange(21, 21 + idLen)
        val content = body.copyOfRange(21 + idLen, body.size)
        require(idLen == 65 && rs >= 18 && content.isNotEmpty())

        val shared = KeyAgreement.getInstance("ECDH").run {
            init(privateKey(keys.privateKey))
            doPhase(publicKey(senderKey), true)
            generateSecret()
        }
        val ikm = expand(extract(keys.auth, shared), "WebPush: info\u0000".toByteArray() + keys.publicKey + senderKey, 32)
        val prk = extract(salt, ikm)
        val cek = expand(prk, "Content-Encoding: aes128gcm\u0000".toByteArray(), 16)
        val nonce = expand(prk, "Content-Encoding: nonce\u0000".toByteArray(), 12)

        val out = java.io.ByteArrayOutputStream()
        var seq = 0
        var at = 0
        while (at < content.size) {
            val record = content.copyOfRange(at, minOf(at + rs, content.size))
            at += record.size
            val iv = nonce.copyOf()
            for (i in 0 until 4) iv[11 - i] = (iv[11 - i].toInt() xor ((seq shr (8 * i)) and 0xff)).toByte()
            val plain = Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, iv))
                doFinal(record)
            }
            // Padding: the content, a delimiter (2 in the last record, 1 before), then zeros.
            var end = plain.size - 1
            while (end >= 0 && plain[end].toInt() == 0) end--
            require(end >= 0 && (plain[end].toInt() == 2) == (at >= content.size) && plain[end].toInt() in 1..2)
            out.write(plain, 0, end)
            seq++
        }
        out.toByteArray()
    }.getOrNull()

    /**
     * The older "aesgcm" format (draft-ietf-webpush-encryption-04), still sent by some sites: the
     * salt and the sender's key come in the request's `Encryption` and `Crypto-Key` headers, not in
     * the body, so only a push service that passes them on makes it readable.
     */
    fun decryptAesgcm(body: ByteArray, keys: Keys, encryption: String, cryptoKey: String): ByteArray? = runCatching {
        fun param(header: String, name: String) = header.split(',', ';').map { it.trim() }
            .firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.trim('"')
        val salt = fromBase64Url(param(encryption, "salt")!!)
        val rs = param(encryption, "rs")?.toInt() ?: 4096
        val senderKey = fromBase64Url(param(cryptoKey, "dh")!!)
        require(salt.size == 16 && senderKey.size == 65 && body.isNotEmpty())

        val shared = KeyAgreement.getInstance("ECDH").run {
            init(privateKey(keys.privateKey))
            doPhase(publicKey(senderKey), true)
            generateSecret()
        }
        val ikm = expand(extract(keys.auth, shared), "Content-Encoding: auth\u0000".toByteArray(), 32)
        fun withLength(b: ByteArray) = byteArrayOf((b.size shr 8).toByte(), b.size.toByte()) + b
        val context = "P-256\u0000".toByteArray() + withLength(keys.publicKey) + withLength(senderKey)
        val prk = extract(salt, ikm)
        val cek = expand(prk, "Content-Encoding: aesgcm\u0000".toByteArray() + context, 16)
        val nonce = expand(prk, "Content-Encoding: nonce\u0000".toByteArray() + context, 12)

        val out = java.io.ByteArrayOutputStream()
        var seq = 0
        var at = 0
        while (at < body.size) {
            val record = body.copyOfRange(at, minOf(at + rs + 16, body.size))
            at += record.size
            val iv = nonce.copyOf()
            for (i in 0 until 4) iv[11 - i] = (iv[11 - i].toInt() xor ((seq shr (8 * i)) and 0xff)).toByte()
            val plain = Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, iv))
                doFinal(record)
            }
            // Each record: padding length (2 bytes), that many zeros, then the content.
            val pad = ((plain[0].toInt() and 0xff) shl 8) or (plain[1].toInt() and 0xff)
            require(2 + pad <= plain.size)
            out.write(plain, 2 + pad, plain.size - 2 - pad)
            seq++
        }
        out.toByteArray()
    }.getOrNull()

    fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    fun fromBase64Url(s: String): ByteArray = Base64.getUrlDecoder().decode(s.trim().trimEnd('='))

    private fun privateKey(d: ByteArray) = KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(BigInteger(1, d), params))

    private fun publicKey(point: ByteArray): java.security.PublicKey {
        require(point.size == 65 && point[0].toInt() == 4)
        val w = ECPoint(BigInteger(1, point.copyOfRange(1, 33)), BigInteger(1, point.copyOfRange(33, 65)))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(w, params))
    }

    /** A number as exactly 32 bytes, big-endian. */
    private fun fixed(n: BigInteger): ByteArray {
        val b = n.toByteArray()
        return when {
            b.size == 32 -> b
            b.size > 32 -> b.copyOfRange(b.size - 32, b.size)
            else -> ByteArray(32 - b.size) + b
        }
    }

    private fun hmac(key: ByteArray, data: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }
    private fun extract(salt: ByteArray, ikm: ByteArray) = hmac(salt, ikm)
    private fun expand(prk: ByteArray, info: ByteArray, length: Int) = hmac(prk, info + byteArrayOf(1)).copyOf(length)
}
