package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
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

    @Test fun anEnginePaneComesBackAndStaysClosed() = startsAsKeptAndKeepsWhatIsClosed(PaneKind.Styles, "Close Styles pane")

    @Test fun anAppPaneComesBackAndStaysClosed() = startsAsKeptAndKeepsWhatIsClosed(PaneKind.Reviewing, "Close Reviewing pane")
}
