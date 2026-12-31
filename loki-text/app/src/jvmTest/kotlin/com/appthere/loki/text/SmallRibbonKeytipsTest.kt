package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import java.io.File
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Keytips in the whole app in a small window, whose ribbon rows aren't all one height: the page is laid out again as tabs change. */
@OptIn(ExperimentalTestApi::class)
class SmallRibbonKeytipsTest {
    private val page = hasContentDescriptionExactly("Page 1")

    private fun ComposeUiTest.openApp(width: Dp = 700.dp, path: String? = null) {
        setContent { Box(Modifier.size(width, 800.dp)) { App(initialPath = path) } }
        waitUntil("the page", 40_000) { onAllNodes(page, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        // Once the page holds still: a press while it is laid out again at another scale is dropped (#225).
        settle()
        clickThePage()
        settle()
    }

    // Near the page's top. A window narrower than a page turns to Web Layout by itself just after the page shows, and
    // there an empty document's page is one line tall: a click lower down, once the switch was made, missed the page and
    // gave nothing the keyboard (#225).
    private fun ComposeUiTest.clickThePage() = onNode(page, useUnmergedTree = true).performMouseInput { click(Offset(200f, 20f)) }

    /** Long enough for the engine, on its own thread, to answer whatever the last step asked of it. */
    private fun ComposeUiTest.settle() = repeat(10) { waitForIdle(); Thread.sleep(100) }

    private fun ComposeUiTest.press(key: Key) {
        keysToFocused { pressKey(key) }
        settle()
    }

    private fun ComposeUiTest.lettersShow() =
        onAllNodes(hasContentDescription("Keytip", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun tabsShowTheirLetters(width: Dp) = runComposeUiTest {
        openApp(width)
        // Home's row is taller than Insert's, so leaving it and coming back both resize the page area.
        for ((name, key) in listOf("Insert" to Key.N, "Layout" to Key.P, "Home" to Key.H)) {
            press(Key.F10)
            press(key)
            assertTrue(lettersShow(), "$name shows no letters")
            press(Key.Escape)
            press(Key.Escape)
            assertFalse(lettersShow(), "Esc twice leaves keytips")
        }
    }

    @Test fun openingATabByKeytipShowsItsControlsLetters() = tabsShowTheirLetters(700.dp)

    @Test fun openingATabByKeytipShowsItsControlsLettersOnAPhone() = tabsShowTheirLetters(420.dp)

    @Test fun aTablesOwnTabShowsItsControlsLetters() {
        val file = File.createTempFile("loki-keytips-", ".docx")
        try {
            Engine().use { engine ->
                engine.execute("insert.table", buildJsonObject { put("rows", 2); put("cols", 2) })
                engine.execute("file.saveAs", buildJsonObject { put("path", file.path) })
            }
            runComposeUiTest {
                openApp(path = file.path)
                // By key, not a click: this narrow, the window turns to Web Layout by itself, which moves the table.
                keysToFocused { withKeyDown(Key.CtrlLeft) { pressKey(Key.MoveHome) } }
                waitUntil("the table's tabs", 20_000) { onAllNodes(hasText("Table Layout"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                settle()
                press(Key.F10)
                press(Key.J)
                press(Key.L)
                assertTrue(lettersShow(), "Table Layout shows no letters")
            }
        } finally {
            file.delete()
        }
    }

    @Test fun aClickOnThePageOrACommandEndsKeytips() = runComposeUiTest {
        openApp()
        press(Key.F10)
        assertTrue(lettersShow())
        // Where the caret already is, so nothing else about the page changes.
        clickThePage()
        settle()
        assertFalse(lettersShow(), "a click on the page leaves the letters")
        press(Key.F10)
        assertTrue(lettersShow())
        val bold = hasContentDescriptionExactly("Bold") and hasClickAction()
        onAllNodes(bold).onFirst().performScrollTo().performClick()
        waitUntil("Bold to be on", 20_000) { onAllNodes(bold and isOn()).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(lettersShow(), "a command leaves the letters")
        press(Key.F10)
        assertTrue(lettersShow())
        onAllNodes(hasContentDescriptionExactly("Zoom in") and hasClickAction()).onFirst().performClick()
        settle()
        assertFalse(lettersShow(), "the zoom button leaves the letters")
        press(Key.F10)
        assertTrue(lettersShow())
        val undo = hasContentDescriptionExactly("Undo") and hasClickAction()
        onAllNodes(undo and isEnabled()).onFirst().performClick()
        settle()
        assertFalse(lettersShow(), "the Quick Access Toolbar leaves the letters")
    }
}
