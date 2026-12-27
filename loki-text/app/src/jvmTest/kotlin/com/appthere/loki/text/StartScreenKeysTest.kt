package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.RecentDocument
import com.appthere.loki.kit.isTouchPlatform
import com.appthere.loki.text.engine.Engine
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The keyboard on the start screen, and in the document it gives way to (#207). */
@OptIn(ExperimentalTestApi::class)
class StartScreenKeysTest {
    private val pageArea = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasContentDescriptionExactly("Page 1"))

    private fun ComposeUiTest.showStartScreen(onNewWindow: ((String?) -> Unit)? = null) {
        setContent {
            // As a desktop window starts, until the first click.
            val input = LocalInputModeManager.current
            remember { input.requestInputMode(InputMode.Keyboard) }
            Box(Modifier.size(1000.dp, 700.dp)) { App(startScreen = true, onNewWindow = onNewWindow) }
        }
        waitUntil("the start screen", 40_000) { onAllNodesWithText("New document").fetchSemanticsNodes().isNotEmpty() }
        waitUntil("the document under it", 40_000) { onAllNodes(hasContentDescriptionExactly("Page 1"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
    }

    private fun ComposeUiTest.clickNewDocument() {
        onNodeWithText("New document").performMouseInput { click() }
        waitForIdle()
    }

    /** Types [text] at the window, as a keyboard does: whatever has the focus gets it. */
    private fun ComposeUiTest.type(text: String) {
        for (c in text) onAllNodes(isRoot())[0].performKeyPress(typedByTheDesktop(c))
        waitForIdle()
    }

    private fun ComposeUiTest.pressCtrl(key: Key) = onAllNodes(isRoot())[0].performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(key) } }

    private fun ComposeUiTest.waitForStatus(count: String) =
        waitUntil(count, 10_000) { onAllNodesWithText(count, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun typingReachesTheDocumentAfterAClickOnTheStartScreen() = runComposeUiTest {
        showStartScreen()
        clickNewDocument()
        type("one")
        waitForStatus("1 word")
    }

    @Test fun thePageTakesNoKeysWhileTheStartScreenCoversIt() = runComposeUiTest {
        showStartScreen()
        val page = onNode(hasSetTextAction() and hasParent(pageArea), useUnmergedTree = true)
        page.assertIsNotFocused()
        // As when the window comes back to the front, and gives the focus to what will take it.
        page.requestFocus()
        waitForIdle()
        page.assertIsNotFocused()
        clickNewDocument()
        page.assertIsFocused()
    }

    @Test fun typingReachesARecentFileOpenedFromTheStartScreen() = runComposeUiTest {
        val file = File.createTempFile("loki-recent-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { it.insertText("one two"); it.execute("file.saveAs", buildJsonObject { put("path", file.path) }) }
        val before = AppSettings.value.recents
        AppSettings.update { it.copy(recents = listOf(RecentDocument(file.path, 0))) }
        try {
            showStartScreen()
            onNodeWithText(file.name).performMouseInput { click() }
            waitForStatus("2 words")
            type("three ")
            waitForStatus("3 words")
        } finally {
            AppSettings.update { it.copy(recents = before) }
        }
    }

    @Test fun ctrlNOnTheStartScreenIsItsNewButton() = runComposeUiTest {
        var windows = 0
        showStartScreen(onNewWindow = { windows++ })
        pressCtrl(Key.N)
        waitUntil("the start screen to go", 10_000) { onAllNodesWithText("New document").fetchSemanticsNodes().isEmpty() }
        assertEquals(0, windows)
        // And shortcuts reach the document from here.
        type("one")
        waitForStatus("1 word")
        pressCtrl(Key.Z)
        waitForStatus("0 words")
    }

    /** There the page's focus brings up the on-screen keyboard, over half the document. */
    @Test fun onATouchScreenThePageWaitsForATap() = runComposeUiTest {
        val was = isTouchPlatform
        isTouchPlatform = true
        try {
            showStartScreen()
            clickNewDocument()
            onAllNodes(isFocused(), useUnmergedTree = true).assertCountEquals(0)
        } finally {
            isTouchPlatform = was
        }
    }
}
