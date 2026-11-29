package com.appthere.loki.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UpdatesTest {
    private fun said(platform: AppPlatform) = updateAdvice(platform).joinToString(" ")

    @Test fun everyPlatformSaysTheAppDoesNotCheckAndHowItIsUpdated() {
        for (p in AppPlatform.entries) assertTrue("doesn't check for updates" in said(p), said(p))
        assertEquals(AppPlatform.entries.size, AppPlatform.entries.map(::said).toSet().size, "each platform has its own way")
    }

    // Nothing is published to download: the desktop's way is to build the newer source.
    @Test fun theDesktopSendsNobodyToLookForADownload() {
        val text = said(AppPlatform.Desktop)
        assertTrue("no releases are published" in text && "build" in text && "github.com/AppThere/loki-text" in text, text)
    }

    // Uninstalling takes the app's settings and unsaved documents with it: the way out of a refused APK says so first.
    @Test fun androidWarnsWhatUninstallingLoses() {
        val text = said(AppPlatform.Android)
        assertTrue("store" in text && "APK" in text)
        assertTrue("uninstall" in text && "unsaved" in text, text)
    }
}
