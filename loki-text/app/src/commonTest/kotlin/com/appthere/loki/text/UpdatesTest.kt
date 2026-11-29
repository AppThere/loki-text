package com.appthere.loki.text

import com.appthere.loki.kit.*

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UpdatesTest {
    private fun said(platform: AppPlatform) = updateAdvice(platform).joinToString(" ")

    @Test fun everyPlatformSaysTheAppDoesNotCheckAndHowItIsUpdated() {
        for (p in AppPlatform.entries) assertTrue("doesn't check for updates" in said(p), said(p))
        assertEquals(AppPlatform.entries.size, AppPlatform.entries.map(::said).toSet().size, "each platform has its own way")
    }

    @Test fun theDesktopSaysWhereNewerVersionsAre() {
        assertTrue("github.com/AppThere/loki-text" in said(AppPlatform.Desktop))
    }

    // Uninstalling takes the app's settings and unsaved documents with it: the way out of a refused APK says so first.
    @Test fun androidWarnsWhatUninstallingLoses() {
        val text = said(AppPlatform.Android)
        assertTrue("store" in text && "APK" in text)
        assertTrue("uninstall" in text && "unsaved" in text, text)
    }

    @Test fun theFileMenuAndTheMenuBarsHelpMenuOfferIt() {
        assertTrue(FILE_MENU.any { it?.id == "app.updates" })
        val help = appMenus(emptyMap(), mac = true).last().entries
        assertTrue(help.any { it is MenuCommand && it.id == "app.updates" })
    }
}
