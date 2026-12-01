package net.wzmn.wrappli.webmanifest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LinkPatternTest {
    @Test fun learnsAndApplies() {
        val p = LinkPattern.learn("https://t.me/durov", "tg://resolve?domain=durov")!!
        assertEquals(LinkPattern("tg://resolve?domain={}", "https://t.me/{}"), p)
        assertEquals("tg", p.scheme)
        assertEquals("t.me", p.host)
        assertEquals("https://t.me/telegram", p.webFor("tg://resolve?domain=telegram"))
        assertNull(p.webFor("tg://join?invite=abc"))
    }

    @Test fun aLinkCannotSteerTheAddress() {
        val p = LinkPattern("tg://resolve?domain={}", "https://t.me/{}")
        assertNull(p.webFor("tg://resolve?domain=a/../../evil"))
        assertNull(p.webFor("tg://resolve?domain=@evil.com"))
        assertNull(p.webFor("tg://resolve?domain=x#y"))
        assertNull(p.webFor("tg://resolve?domain="))
    }

    @Test fun nothingInCommonLearnsNothing() {
        assertNull(LinkPattern.learn("https://www.facebook.com/someone", "fb://profile/123456789"))
    }

    @Test fun unsafePatternsAreRefused() {
        assertNull(LinkPattern.learn("https://evil.example/abc", "https://other.example/abc"))
        assertNull(LinkPattern.learn("https://evil.example/abc", "intent://abc#Intent;end"))
        assertNull(LinkPattern.learn("https://evil.example/abc", "mailto:abc@x"))
        assertNull(LinkPattern.learn("http://t.me/durov", "tg://resolve?domain=durov"))
        assertFalse(LinkPattern.valid("tg://x?d={}", "https://{}.evil.com/"))
        assertFalse(LinkPattern.valid("tg://x?d={}", "https://t.me:8443/{}"))
        assertEquals(emptyList<LinkPattern>(), LinkPattern.fromJson(listOf(mapOf("app" to "javascript:{}", "web" to "https://a.com/{}"))))
    }

    @Test fun shortLinksGetSlashes() {
        assertEquals("tg://resolve?domain=amitsegal", LinkHandler.withSlashes("tg:resolve?domain=amitsegal"))
        assertEquals("tg://resolve?domain=a", LinkHandler.withSlashes("tg://resolve?domain=a"))
        assertEquals("spotify:track:123", LinkHandler.withSlashes("spotify:track:123"))
        assertEquals("magnet:?xt=urn:btih:abc", LinkHandler.withSlashes("magnet:?xt=urn:btih:abc"))
        val p = LinkPattern("tg://resolve?domain={}", "https://t.me/{}")
        assertEquals("https://t.me/amitsegal", p.webFor(LinkHandler.withSlashes("tg:resolve?domain=amitsegal")))
        val noSlashes = LinkPattern("tg:resolve?domain={}", "https://t.me/{}")
        assertEquals("https://t.me/amitsegal", noSlashes.webFor("tg://resolve?domain=amitsegal"))
        assertEquals("https://t.me/amitsegal", p.webFor("tg:resolve?domain=amitsegal"))
    }

    @Test fun queryValuesToo() {
        val p = LinkPattern.learn("https://t.me/joinchat?invite=AbC123", "tg://join?invite=AbC123")!!
        assertEquals("https://t.me/joinchat?invite=Zz9", p.webFor("tg://join?invite=Zz9"))
    }
}
