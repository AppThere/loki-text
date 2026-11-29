package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The system draws its own bars (the clock, the battery) over the app's edge, so the window has to be told whether what
 * is under them is dark: the app's theme, which need not be the system's.
 */
@OptIn(ExperimentalTestApi::class)
class SystemBarsThemeTest {
    private val before = AppSettings.value.theme

    @AfterTest fun putTheThemeBack() = AppSettings.update { it.copy(theme = before) }

    private class Window : WindowHost {
        var dark: Boolean? = null
        override fun setDark(dark: Boolean) { this.dark = dark }
        override fun setFullScreen(on: Boolean) {}
        override fun others(): List<OpenWindow> = emptyList()
        override fun focus(id: Int) {}
        override fun setTitle(title: String) {}
        override fun arrangeAll(): String? = null
        override fun sideBySide(other: Int, on: Boolean): String? = null
        override fun setSyncScroll(on: Boolean) {}
        override fun scrolled(fraction: Float) {}
        override val followScroll: Float? get() = null
    }

    private fun theWindowIsToldAbout(theme: String, dark: Boolean, startScreen: Boolean = false) = runComposeUiTest {
        AppSettings.update { it.copy(theme = theme) }
        val window = Window()
        setContent { Box(Modifier.size(400.dp, 800.dp)) { App(windowHost = window, startScreen = startScreen) } }
        waitUntil("the window to hear of the theme", 40_000) { window.dark != null }
        waitForIdle()
        assertEquals(dark, window.dark)
    }

    @Test fun aDarkThemeSaysSo() = theWindowIsToldAbout("dark", true)

    @Test fun aLightThemeSaysSo() = theWindowIsToldAbout("light", false)

    @Test fun theStartScreenSaysSoToo() = theWindowIsToldAbout("dark", true, startScreen = true)
}
