package net.wzmn.wrappli.webmanifest

import org.junit.Assert.assertEquals
import org.junit.Test

class UserAgentsTest {
    @Test fun dropsWebViewMarkers() {
        val wv = "Mozilla/5.0 (Linux; Android 15; Pixel 7 Build/AP4A.250205.002; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/143.0.7499.146 Mobile Safari/537.36"
        assertEquals(
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36",
            UserAgents.chromeLike(wv),
        )
    }
}

class PageNameTest {
    @Test fun siteNameBeforeTitle() {
        val page = HtmlPageReader.read(
            """<html><head><title>Newest Questions - Stack Overflow</title><meta property="og:site_name" content="Stack Overflow"></head></html>""",
            "https://stackoverflow.com/questions",
        )
        assertEquals("Stack Overflow", page.siteName)
        assertEquals("Stack Overflow", SiteMetadataResolver.resolve(page, null).label)
    }

    @Test fun cloudflareCheckIsBlocked() {
        val page = HtmlPageReader.read(
            """<html><head><title>Just a moment...</title></head><body><script src="/cdn-cgi/challenge-platform/h/b/orchestrate/chl_page/v1"></script></body></html>""",
            "https://stackoverflow.com/",
        )
        org.junit.Assert.assertTrue(page.blocked)
    }

    @Test fun radwareCheckIsBlockedByItsTitle() {
        val page = HtmlPageReader.read(
            """<html><head><title>Radware Bot Manager Captcha</title><script>window.SSJSInternal = 1;</script></head><body></body></html>""",
            "https://validate.perfdrive.com/x/",
        )
        org.junit.Assert.assertTrue(page.blocked)
        org.junit.Assert.assertFalse(HtmlPageReader.read("<html><head><title>Just a site</title></head></html>", "https://example.com/").blocked)
    }
}
