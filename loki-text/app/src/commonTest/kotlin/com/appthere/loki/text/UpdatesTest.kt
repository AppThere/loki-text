package com.appthere.loki.text

import com.appthere.loki.kit.AppPlatform
import kotlin.test.Test
import kotlin.test.assertTrue

class UpdatesTest {
    private fun said(platform: AppPlatform) = updateAdvice(platform).joinToString(" ")

    // Nothing is published to download: the desktop's way is to build the newer source.
    @Test fun theDesktopSendsNobodyToLookForADownload() {
        val text = said(AppPlatform.Desktop)
        assertTrue("doesn't check for updates" in text, text)
        assertTrue("no releases are published" in text && "build" in text && "github.com/AppThere/loki-text" in text, text)
    }

    // The mobile apps are distributed through their platform's store, which is all there is to say.
    @Test fun thePhonesAreSentToTheirOwnStoreAndNowhereElse() {
        val android = said(AppPlatform.Android)
        val ios = said(AppPlatform.Ios)
        assertTrue("Google Play" in android && "App Store" !in android, android)
        assertTrue("App Store" in ios && "Google Play" !in ios, ios)
        for (text in listOf(android, ios)) for (other in listOf("APK", "TestFlight", "Xcode", "github.com")) assertTrue(other !in text, text)
    }
}
