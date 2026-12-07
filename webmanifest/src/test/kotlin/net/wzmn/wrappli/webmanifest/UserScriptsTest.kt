package net.wzmn.wrappli.webmanifest

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class UserScriptsTest {
    private val code = """
        // ==UserScript==
        // @name         Hide the sidebar
        // @name:he      הסתרת הסרגל
        // @namespace    https://example.org/me
        // @version      1.10
        // @description  Removes it.
        // @match        https://*.example.com/news/*
        // @include      /^https://other\.org/a/
        // @exclude      https://www.example.com/news/private*
        // @run-at       document-start
        // @require      https://cdn.example.net/lib.js
        // @grant        GM_addStyle
        // @noframes
        // ==/UserScript==
        GM_addStyle('aside{display:none}');
    """.trimIndent()

    @Test fun readsTheHeader() {
        val m = UserScripts.parseMeta(code)!!
        assertEquals("Hide the sidebar", m.name)
        assertEquals("1.10", m.version)
        assertEquals(UserScriptMeta.RUN_START, m.runAt)
        assertTrue(m.noFrames)
        assertEquals(listOf("https://cdn.example.net/lib.js"), m.requires)
        assertEquals(listOf("GM_addStyle"), m.grants)
    }

    @Test fun noHeaderIsNotAScript() {
        assertNull(UserScripts.parseMeta("console.log(1)"))
        assertFalse(UserScripts.isUserScript("// ==UserScript==\n// @version 1\n// ==/UserScript=="))
    }

    @Test fun matchesPages() {
        val m = UserScripts.parseMeta(code)!!
        assertTrue(UserScripts.runsOn(m, "https://www.example.com/news/today"))
        assertTrue(UserScripts.runsOn(m, "https://example.com/news/"))
        assertTrue(UserScripts.runsOn(m, "https://other.org/abc"))
        assertFalse(UserScripts.runsOn(m, "https://www.example.com/sports/"))
        assertFalse(UserScripts.runsOn(m, "https://evil.com/?https://www.example.com/news/x"))
        assertFalse(UserScripts.runsOn(m, "https://www.example.com/news/private-1"))
        assertFalse(UserScripts.runsOn(m, "https://notexample.com/news/x"))
    }

    @Test fun matchPatternForms() {
        val all = UserScriptMeta(name = "x", matches = listOf("*://*/*"))
        assertTrue(UserScripts.runsOn(all, "http://a.b/c"))
        val none = UserScriptMeta(name = "x")
        assertTrue(UserScripts.runsOn(none, "https://anything/"))
        val glob = UserScriptMeta(name = "x", includes = listOf("https://example.tld/*"))
        assertTrue(UserScripts.runsOn(glob, "https://example.co.il/a"))
        assertEquals(listOf("*.example.com", "*"), UserScripts.sitesOf(UserScriptMeta(name = "x", matches = listOf("https://*.example.com/*", "<all_urls>"))))
    }

    @Test fun comparesVersions() {
        assertTrue(UserScripts.newer("1.10", "1.9"))
        assertFalse(UserScripts.newer("1.9", "1.10"))
        assertFalse(UserScripts.newer("2.0", "2"))
        assertTrue(UserScripts.newer("2.0.1", "2"))
    }

    @Test fun keepsTheList() {
        val list = listOf(UserScript("a", code, listOf("https://cdn.example.net/lib.js" to "var x;"), enabled = false, source = "https://s/x.user.js", added = 5, updated = 6))
        assertEquals(list, UserScripts.read(UserScripts.write(list)))
    }
}
