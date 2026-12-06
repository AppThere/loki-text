package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test

/** What a screen reader gets from the buttons that show only an icon: the tooltip that names them isn't part of them. */
@OptIn(ExperimentalTestApi::class)
class RibbonButtonNamesTest {
    private fun ComposeUiTest.openRibbon() {
        setContent { Box(Modifier.size(1200.dp, 800.dp)) { App() } }
        waitUntil("the Home tab's controls", 40_000) { onAllNodesWithText("Clipboard", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun button(name: String) = hasContentDescription(name) and hasClickAction()
    private fun state(s: ToggleableState) = SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, s)
    private val noState = SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState)

    @Test fun iconButtonsHaveNames() = runComposeUiTest {
        openRibbon()
        for (name in listOf("Undo", "Redo", "Bold")) onAllNodes(button(name)).onFirst().assertExists()
    }

    // A toggle says it is off as well as on; a button that isn't one says neither.
    @Test fun aToggleSaysWhetherItIsOn() = runComposeUiTest {
        openRibbon()
        onAllNodes(button("Undo") and noState).onFirst().assertExists()
        // Bold says it is a toggle once the app has read the command state, a moment after the ribbon first shows (#115).
        val toggle = SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)
        waitUntil("Bold to say it is a toggle", 20_000) { onAllNodes(button("Bold") and toggle).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(button("Bold") and state(ToggleableState.Off)).onFirst().assertExists().performClick()
        waitUntil("Bold to be on", 20_000) { onAllNodes(button("Bold") and state(ToggleableState.On)).fetchSemanticsNodes().isNotEmpty() }
    }
}
