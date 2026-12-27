package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onAllNodesWithText
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The app as it starts with a view kept from the last run. */
@OptIn(ExperimentalTestApi::class)
class KeptViewAppTest {
    @AfterTest fun forgetTheView() = AppSettings.update { it.copy(view = null) }

    private fun ComposeUiTest.waitForNode(description: String) =
        waitUntil(description, 40_000) { onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty() }

    // One pane the engine flags and one the app remembers itself, as each is kept by a different road.
    private fun startsAsKeptAndKeepsWhatIsClosed(pane: PaneKind, close: String) = runComposeUiTest {
        val kept = KeptView(zoom = 1.5f, ruler = false, gridlines = true, panes = setOf(pane))
        AppSettings.update { it.copy(view = kept) }
        setContent { Box(Modifier.size(1400.dp, 800.dp)) { App() } }
        waitForNode(close)
        waitForIdle()
        assertEquals(kept, AppSettings.value.view, "starting up changes nothing that is kept")
        onNodeWithContentDescription(close).performClick()
        waitUntil("the closed pane to be forgotten", 10_000) { AppSettings.value.view == kept.copy(panes = emptySet()) }
    }

    // The panes are back before the document is open, so a person can close one while a slow one is still on its way.
    @Test fun aPaneClosedWhileTheDocumentIsStillOpeningStaysClosed() = runComposeUiTest {
        val file = File.createTempFile("loki-slow-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { it.execute("file.saveAs", buildJsonObject { put("path", file.path) }) }
        val opening = CountDownLatch(1)
        val files = object : UsersFiles {
            override fun isUnsent(path: String): Boolean { opening.await(60, TimeUnit.SECONDS); return false }
        }
        val kept = KeptView(panes = setOf(PaneKind.Reviewing))
        AppSettings.update { it.copy(view = kept) }
        try {
            setContent {
                CompositionLocalProvider(LocalUsersFiles provides files) { Box(Modifier.size(1400.dp, 800.dp)) { App(initialPath = file.path) } }
            }
            waitForNode("Close Reviewing pane")
            onNodeWithContentDescription("Close Reviewing pane").performClick()
            waitUntil("the pane to close", 10_000) {
                onAllNodesWithContentDescription("Close Reviewing pane").fetchSemanticsNodes().isEmpty()
            }
            assertEquals(kept, AppSettings.value.view, "start-up isn't done, so nothing is kept yet")
        } finally {
            opening.countDown()
        }
        waitUntil("the closed pane to be forgotten", 40_000) { AppSettings.value.view == kept.copy(panes = emptySet()) }
    }

    @Test fun anEnginePaneComesBackAndStaysClosed() = startsAsKeptAndKeepsWhatIsClosed(PaneKind.Styles, "Close Styles pane")

    @Test fun anAppPaneComesBackAndStaysClosed() = startsAsKeptAndKeepsWhatIsClosed(PaneKind.Reviewing, "Close Reviewing pane")

    // A window narrower than a page reads as Web Layout by itself, and gets its pages back when widened: neither is a
    // choice, so neither may replace the kept view.
    private fun aNarrowWindowLeavesTheKeptViewAlone(kept: KeptView) = runComposeUiTest {
        AppSettings.update { it.copy(view = kept) }
        var width by mutableStateOf(400.dp)
        setContent { Box(Modifier.size(width, 800.dp)) { App() } }
        fun settle() {
            repeat(3) { waitForIdle(); Thread.sleep(700) }
            waitForIdle()
        }
        waitForNode("Search all commands")
        settle()
        assertEquals(kept, AppSettings.value.view, "narrow")
        width = 1400.dp
        settle()
        assertEquals(kept, AppSettings.value.view, "widened")
    }

    @Test fun aNarrowWindowsWebLayoutIsNotKeptOverPrintLayout() = aNarrowWindowLeavesTheKeptViewAlone(KeptView(zoom = 1.5f))

    @Test fun aNarrowWindowDoesNotReplaceAKeptDraftView() = aNarrowWindowLeavesTheKeptViewAlone(KeptView(mode = "draft"))

    @Test fun aDocumentOpenedAtStartupKeepsItsZoomToItself() = runComposeUiTest {
        val file = File.createTempFile("loki-zoomed-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { engine ->
            engine.execute("view.zoom", buildJsonObject { put("value", 200) })
            engine.execute("file.saveAs", buildJsonObject { put("path", file.path) })
        }
        val kept = KeptView(zoom = 1.5f, panes = setOf(PaneKind.Styles))
        AppSettings.update { it.copy(view = kept) }
        setContent { Box(Modifier.size(1400.dp, 800.dp)) { App(initialPath = file.path) } }
        waitForNode("Close Styles pane")
        waitUntil("the document's zoom to show", 40_000) { onAllNodesWithText("200%").fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        assertEquals(kept, AppSettings.value.view)
        onNodeWithContentDescription("Close Styles pane").performClick()
        waitUntil("the closed pane to be forgotten", 10_000) { AppSettings.value.view == kept.copy(panes = emptySet()) }
    }

    // The ruler is drawn over pages only, so it tells which layout the window shows.
    private fun ComposeUiTest.showsPages() = onAllNodesWithContentDescription("Ruler:", substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun aWindowTooNarrowForTheWholePageShowsItAsWebLayoutUntilItIsWideEnough() = runComposeUiTest {
        var width by mutableStateOf(1400.dp)
        setContent { Box(Modifier.size(width, 800.dp)) { App() } }
        waitUntil("pages in a wide window", 40_000) { showsPages() }
        // A tablet held upright: wider than a phone, still narrower than the page.
        width = 800.dp
        waitUntil("Web Layout", 10_000) { !showsPages() }
        width = 1400.dp
        waitUntil("the pages back", 10_000) { showsPages() }
        assertEquals(null, AppSettings.value.view, "none of it was chosen")
    }
}
