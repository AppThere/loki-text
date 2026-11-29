package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class RibbonCollapseTest {
    @AfterTest fun expandAgain() = RibbonCollapse.set(false)

    private fun ComposeUiTest.has(description: String) = onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()

    // The Home tab's first group, named under it on the full ribbon and on its button in the one-row ribbon.
    private fun ComposeUiTest.showsControls() = onAllNodesWithText("Clipboard", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    // A tablet held sideways (the full ribbon) and a narrower window (one row, which also holds File and Undo).
    private fun collapsingHidesTheControlsAndKeepsFileAndUndo(width: Dp) = runComposeUiTest {
        setContent { Box(Modifier.size(width, 600.dp)) { App() } }
        waitUntil("the Home tab's controls", 40_000) { showsControls() }
        onNodeWithContentDescription("Collapse the ribbon").performClick()
        waitForIdle()
        assertTrue(!showsControls(), "the controls are gone")
        assertTrue(has("Menu") && has("Search all commands"), "File and the toolbar are still there")
        assertTrue(AppSettings.value.ribbonCollapsed, "and it stays so next time")
        onNodeWithContentDescription("Expand the ribbon").performClick()
        waitForIdle()
        assertTrue(showsControls())
        assertEquals(false, AppSettings.value.ribbonCollapsed)
    }

    @Test fun onATabletHeldSideways() = collapsingHidesTheControlsAndKeepsFileAndUndo(960.dp)

    @Test fun inANarrowWindow() = collapsingHidesTheControlsAndKeepsFileAndUndo(700.dp)

    @Test fun startsCollapsedAsItWasLeftAndATabOpensIt() = runComposeUiTest {
        RibbonCollapse.set(true)
        setContent { Box(Modifier.size(960.dp, 600.dp)) { App() } }
        waitUntil("the tab bar", 40_000) { has("Expand the ribbon") }
        waitForIdle()
        assertTrue(!showsControls())
        onAllNodes(hasText("Home") and hasClickAction()).onFirst().performClick()
        waitUntil("the controls", 10_000) { showsControls() }
    }

    @Test fun theSettingsFileKeepsIt() {
        assertTrue(Settings.parse(Settings(ribbonCollapsed = true).toJson()).ribbonCollapsed)
        assertTrue(!Settings.parse(Settings().toJson()).ribbonCollapsed)
        assertTrue(!Settings.parse("""{"ribbonCollapsed":"true"}""").ribbonCollapsed)
    }
}
