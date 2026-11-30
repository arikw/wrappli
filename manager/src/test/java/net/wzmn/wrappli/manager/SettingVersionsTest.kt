package net.wzmn.wrappli.manager

import org.junit.Assert.assertTrue
import org.junit.Test

class SettingVersionsTest {
    private val latest = TemplateNotes.latest

    @Test
    fun everyNumberIsANoteThatExists() {
        assertTrue("LIVE past the last note", SettingVersions.LIVE <= latest)
        for ((k, n) in SettingVersions.SINCE + SettingVersions.VALUE_SINCE) {
            assertTrue("$k: note $n does not exist (last is $latest): add the note to TemplateNotes", n <= latest)
            assertTrue("$k: note $n is before the apps took settings at all", n >= SettingVersions.LIVE)
        }
    }

    @Test
    fun newSettingsHaveANumber() {
        // Settings the apps took from the start of live settings; anything else must say since when.
        val first = setOf(
            "startUrl", "scope", "themeColor", "backgroundColor", "needsMetadata", "menuStyle", "desktop",
            "userAgentMode", "userAgentCustom", "blockedPermissions", "theme", "darkenSites",
            "backgroundPlay", "pictureInPicture",
        )
        for (k in SettingVersions.LIVE_KEYS - first) {
            assertTrue("$k is new: give it a number in SettingVersions.SINCE", k in SettingVersions.SINCE)
        }
    }
}
