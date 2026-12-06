package net.wzmn.wrappli.webmanifest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkDomainsTest {
    private fun file(vararg packages: String, sites: List<String> = emptyList()) = "[" + (
        packages.map { """{"relation":["delegate_permission/common.handle_all_urls"],"target":{"namespace":"android_app","package_name":"$it","sha256_cert_fingerprints":["AA"]}}""" } +
            sites.map { """{"relation":["delegate_permission/common.handle_all_urls"],"target":{"namespace":"web","site":"$it"}}""" }
        ).joinToString(",") + "]"

    private val telegram = file("org.telegram.messenger", "org.telegram.messenger.web")

    @Test fun sameAppsConfirm() {
        val files = mapOf(
            "https://telegram.org/.well-known/assetlinks.json" to telegram,
            "https://t.me/.well-known/assetlinks.json" to telegram,
            "https://telegram.me/.well-known/assetlinks.json" to telegram,
            "https://x.com/.well-known/assetlinks.json" to file("com.twitter.android"),
        )
        val c = LinkDomains.candidates("web.telegram.org", listOf("https://t.me/x", "https://telegram.me/", "https://x.com/telegram", "https://web.telegram.org/a/", "https://telegram.dog/"))
        assertEquals(listOf("t.me", "telegram.me", "x.com", "telegram.dog"), c)
        assertEquals(listOf("t.me", "telegram.me"), LinkDomains.confirmed("web.telegram.org", c) { files[it] })
    }

    @Test fun fileServerWithoutFrontPageIsNotAnAddress() {
        val linkedin = file("com.linkedin.android")
        val files = mapOf(
            "https://www.linkedin.com/.well-known/assetlinks.json" to linkedin,
            "https://dms.licdn.com/.well-known/assetlinks.json" to linkedin,
            "https://lnkd.in/.well-known/assetlinks.json" to linkedin,
        )
        val pages = setOf("lnkd.in")
        assertEquals(listOf("lnkd.in"), LinkDomains.confirmed("www.linkedin.com", listOf("dms.licdn.com", "lnkd.in"), { it in pages }) { files[it] })
    }

    @Test fun sharingOneAppIsNotEnough() {
        val site = LinkDomains.parse(file("a.app", "b.app"))
        assertFalse(LinkDomains.confirms("a.com", site, LinkDomains.parse(file("a.app"))))
        assertFalse(LinkDomains.confirms("a.com", LinkDomains.NONE, LinkDomains.NONE))
    }

    @Test fun webStatementNamingTheSiteConfirms() {
        val fbMe = LinkDomains.parse(file("com.other", sites = listOf("https://www.facebook.com.")))
        assertTrue(LinkDomains.confirms("m.facebook.com", LinkDomains.NONE, fbMe))
        assertTrue(LinkDomains.confirms("facebook.com", LinkDomains.NONE, fbMe))
        assertFalse(LinkDomains.confirms("notfacebook.com", LinkDomains.NONE, fbMe))
    }

    @Test fun siteFileHosts() {
        assertEquals(listOf("web.telegram.org", "telegram.org"), LinkDomains.siteFileHosts("web.telegram.org"))
        assertEquals(listOf("facebook.com", "www.facebook.com"), LinkDomains.siteFileHosts("facebook.com"))
    }

    @Test fun ownDomainAndJunkAreNotCandidates() {
        assertEquals(emptyList<String>(), LinkDomains.candidates("www.ynet.co.il", listOf("https://m.ynet.co.il/", "http://t.me/", "https://10.0.0.1/", "javascript:x", "https://localhost/")))
        assertEquals(listOf("t.me"), LinkDomains.candidates("a.com", listOf("https://t.me/", "https://b.com/"), skip = setOf("b.com")))
    }

    @Test fun declaredAppUrl() {
        assertEquals("tg://resolve?domain=telegram", LinkDomains.declaredAppUrl("""<meta property="al:android:url" content="tg://resolve?domain=telegram">"""))
        assertNull(LinkDomains.declaredAppUrl("<html></html>"))
    }

    @Test fun unreadableFileSaysNothing() {
        assertTrue(LinkDomains.parse("<html>").isEmpty)
    }
}
