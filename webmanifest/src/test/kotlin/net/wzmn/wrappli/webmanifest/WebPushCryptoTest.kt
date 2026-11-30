package net.wzmn.wrappli.webmanifest

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebPushCryptoTest {
    private fun b(s: String) = WebPushCrypto.fromBase64Url(s)

    /** RFC 8291, Appendix A. */
    private val rfcKeys = WebPushCrypto.Keys(
        privateKey = b("q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94"),
        publicKey = b("BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4"),
        auth = b("BTBZMqHH6r4Tts7J_aSIgg"),
    )
    private val rfcBody = b(
        "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN",
    )

    @Test fun decryptsTheRfcExample() {
        val plain = WebPushCrypto.decrypt(rfcBody, rfcKeys)
        assertEquals("When I grow up, I want to be a watermelon", plain?.decodeToString())
    }

    /** An "aesgcm" message made with the web-push library (local/push-test/sender/vector.js). */
    @Test fun decryptsTheOldFormat() {
        val keys = WebPushCrypto.Keys(
            privateKey = b("-hn_j3CKM2BCfrcG1qcAwULZ89hczlzmLIn3hCZh_aw"),
            publicKey = b("BMyeoQYx1Pet50hEYpuR36p7KBOsod2DhBDPxknLmzF1uaWHlpqBvT4VlpFpgHOc60GWaCa-8tZ4wRFLniuDOCA"),
            auth = b("QCW2-O2B02UaDyAaMdBKZg"),
        )
        val plain = WebPushCrypto.decryptAesgcm(
            b("D6wxfi305DRrrU9fCo75Wk1JNxjynTZniHKTkCqgZcSYCjHUxqV1lW-KRUcjdYk0yStiL6q8TJRTKFA"), keys,
            encryption = "salt=yfIU9gAikoj_h2Vj9SksTA",
            cryptoKey = "dh=BPP1DMhcF2hcVbQV41Ps9UZH8zxihy_oja65rbBDOSD1iFQYtH7t2WlvzeoWL0TVdWda1thBfUgJcd85yu4YwK0",
        )
        assertEquals("When I grow up, I want to be a watermelon", plain?.decodeToString())
        assertNull(WebPushCrypto.decryptAesgcm(b("D6wxfi305DRrrU9fCo75Wk1JNxjynTZniHKTkCqgZcSYCjHUxqV1lW-KRUcjdYk0yStiL6q8TJRTKFA"), rfcKeys, "salt=yfIU9gAikoj_h2Vj9SksTA", "dh=BPP1DMhcF2hcVbQV41Ps9UZH8zxihy_oja65rbBDOSD1iFQYtH7t2WlvzeoWL0TVdWda1thBfUgJcd85yu4YwK0"))
    }

    @Test fun otherKeysCannotRead() {
        assertNull(WebPushCrypto.decrypt(rfcBody, WebPushCrypto.newKeys()))
    }

    @Test fun damagedBodyIsRefused() {
        val damaged = rfcBody.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertNull(WebPushCrypto.decrypt(damaged, rfcKeys))
        assertNull(WebPushCrypto.decrypt(ByteArray(10), rfcKeys))
    }

    @Test fun newKeysHaveTheRightShape() {
        val k = WebPushCrypto.newKeys()
        assertEquals(32, k.privateKey.size)
        assertEquals(65, k.publicKey.size)
        assertEquals(4, k.publicKey[0].toInt())
        assertEquals(16, k.auth.size)
        assertArrayEquals(k.auth, WebPushCrypto.fromBase64Url(WebPushCrypto.base64Url(k.auth)))
    }
}
