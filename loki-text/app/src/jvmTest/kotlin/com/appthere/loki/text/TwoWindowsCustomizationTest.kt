package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.Test

/** Two of the app's windows, each with its own engine, as the desktop runs them. */
@OptIn(ExperimentalTestApi::class)
class TwoWindowsCustomizationTest {
    @AfterTest fun forgetTheKeys() = AppSettings.update { it.copy(keys = null, ribbon = null) }

    private fun ComposeUiTest.openKeyboardDialog(window: Int) {
        awaitAppIdle()
        onAllNodesWithContentDescription("Search all commands")[window].performClick()
        waitUntil("the command search", 10_000) { onAllNodes(hasSetTextAction() and hasText("Search commands")).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasSetTextAction() and hasText("Search commands")).performTextInput("Customize Keyboard")
        waitForIdle()
        onAllNodes(hasText("Customize Keyboard", substring = true) and hasClickAction() and !hasSetTextAction()).onFirst().performClick()
        waitUntil("the keyboard dialog", 10_000) { onAllNodesWithText("Commands whose keys you changed").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aKeyGivenInOneWindowIsTheOtherWindowsAtOnce() = runComposeUiTest {
        setContent {
            Column {
                Box(Modifier.size(1400.dp, 380.dp)) { App() }
                Box(Modifier.size(1400.dp, 380.dp)) { App() }
            }
        }
        waitUntil("both windows", 40_000) { onAllNodesWithContentDescription("Search all commands").fetchSemanticsNodes().size == 2 }
        waitForIdle()
        openKeyboardDialog(0)
        onNodeWithText("None yet.").assertExists()
        onNode(hasSetTextAction() and hasText("Find a command")).performTextInput("Small Caps")
        waitForIdle()
        onAllNodes(hasText("Small Caps  ·", substring = true) and hasClickAction()).onFirst().performClick()
        onNode(hasSetTextAction() and hasText("Or type it")).performTextInput("Alt+F1")
        onNodeWithText("Assign").performClick()
        waitUntil("the key in the first window", 10_000) { onAllNodesWithText("None yet.").fetchSemanticsNodes().isEmpty() }
        onNodeWithText("Close").performClick()
        waitForIdle()

        openKeyboardDialog(1)
        waitForIdle()
        onNodeWithText("None yet.").assertDoesNotExist()
        onNodeWithText("Small Caps").assertExists()
    }
}
