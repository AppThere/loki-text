package com.appthere.loki.kit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The start screen drawn over a window, as an app draws it, in a scene wider than the screen's own content. */
@OptIn(ExperimentalComposeUiApi::class)
class StartScreenPointerTest {
    private var start by mutableStateOf(true)
    private var clicksUnder = 0
    private var scrolledUnder = 0f
    private var time = 0L
    // More than fit in the scene, so that the start screen has something to scroll.
    private val recents = List(20) { RecentDocument("/docs/$it.docx", openedAt = 0) }
    private val opened = mutableListOf<RecentDocument>()

    private val scene = ImageComposeScene(1000, 400, Density(1f)) {
        Box(Modifier.fillMaxSize()) {
            val scroll = rememberScrollableState { scrolledUnder += it; it }
            Box(Modifier.fillMaxSize().scrollable(scroll, Orientation.Vertical).clickable { clicksUnder++ })
            if (start) StartScreen(
                "App", recents = recents, exists = { true }, now = 0, recoveryCopies = emptyList(), onRestore = {}, onDiscard = {},
                onNew = { start = false }, onOpen = {}, onOpenRecent = { opened += it }, onForget = {},
            )
        }
    }

    @AfterTest fun close() = scene.close()

    /** Lets what was sent take effect, a wheel's smooth scrolling included. */
    private fun settle() = repeat(30) { time += 16_000_000; scene.render(time) }

    private fun press(at: Offset, type: PointerType) {
        settle()
        scene.sendPointerEvent(PointerEventType.Press, at, type = type, buttons = PointerButtons(isPrimaryPressed = true))
        scene.sendPointerEvent(PointerEventType.Release, at, type = type)
        settle()
    }

    private fun wheel(at: Offset) {
        settle()
        scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = Offset(0f, 3f))
        settle()
    }

    private val beside = Offset(40f, 40f)
    /** Under the heading, near the left of the content, which is 640 wide and centred. */
    private val newButton = Offset(240f, 96f)
    /** Somewhere in the list of recent documents, whichever one is there. */
    private val inTheList = Offset(400f, 300f)

    @Test fun theEmptySpaceKeepsClicksTapsAndScrollingFromTheWindowUnderIt() {
        press(beside, PointerType.Mouse)
        press(beside, PointerType.Touch)
        wheel(beside)
        assertEquals(0, clicksUnder)
        assertEquals(0f, scrolledUnder)

        // Its own controls still work, and once it is gone the same places are the window's again.
        press(newButton, PointerType.Mouse)
        assertFalse(start, "New was clicked")
        press(beside, PointerType.Mouse)
        press(beside, PointerType.Touch)
        wheel(beside)
        assertEquals(2, clicksUnder)
        assertTrue(scrolledUnder != 0f, "the window scrolls")
    }

    @Test fun itsOwnListOpensDocumentsAndScrolls() {
        press(inTheList, PointerType.Mouse)
        wheel(inTheList)
        press(inTheList, PointerType.Touch)
        assertEquals(2, opened.size)
        assertTrue(recents.indexOf(opened[1]) > recents.indexOf(opened[0]), "scrolled to a later one: $opened")
        assertEquals(0, clicksUnder)
        assertEquals(0f, scrolledUnder)
    }
}
