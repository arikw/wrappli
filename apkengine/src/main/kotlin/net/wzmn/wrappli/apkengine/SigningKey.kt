package net.wzmn.wrappli.apkengine

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.concurrent.TimeUnit

/** The one key that signs every generated app. Losing it means the apps can no longer be updated. */
class SigningKey(val privateKey: PrivateKey, val certificate: X509Certificate) {

    /** SHA-256 of the DER certificate, as lowercase hex. This is what Android compares on update. */
    val certificateSha256: String
        get() = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString("") { "%02x".format(it) }

    fun toPkcs12(password: CharArray): ByteArray {
        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, null)
        ks.setKeyEntry(ALIAS, privateKey, password, arrayOf(certificate))
        return ByteArrayOutputStream().also { ks.store(it, password) }.toByteArray()
    }

    companion object {
        private const val ALIAS = "wrappli"

        fun generate(commonName: String = "Wrappli on-device key"): SigningKey {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
            val pair = kpg.generateKeyPair()
            val subject = X500Name("CN=$commonName")
            val now = System.currentTimeMillis()
            val notBefore = Date(now - TimeUnit.DAYS.toMillis(1))
            val notAfter = Date(now + TimeUnit.DAYS.toMillis(365L * 100))
            val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE)
            val holder = JcaX509v3CertificateBuilder(subject, serial, notBefore, notAfter, subject, pair.public)
                .build(JcaContentSignerBuilder("SHA256withECDSA").build(pair.private))
            val cert = JcaX509CertificateConverter().getCertificate(holder)
            return SigningKey(pair.private, cert)
        }

        fun fromPkcs12(bytes: ByteArray, password: CharArray): SigningKey {
            val ks = KeyStore.getInstance("PKCS12")
            ks.load(ByteArrayInputStream(bytes), password)
            val alias = ks.aliases().toList().first { ks.isKeyEntry(it) }
            val key = ks.getKey(alias, password) as PrivateKey
            val cert = ks.getCertificate(alias) as X509Certificate
            return SigningKey(key, cert)
        }
    }
}
