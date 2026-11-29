package com.appthere.loki.text

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Keys pressed with real focus: a menu is a popup, which the window's key handler never hears. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class KeytipMenuTest {
    @Test fun aSplitButtonsMenuIsReachedUsedAndLeftByKeys() = runComposeUiTest {
        val keytips = KeytipState().apply { tabs = listOf("Home") }
        val picked = ArrayList<String>()
        setContent {
            CompositionLocalProvider(LocalKeytips provides keytips) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(keytips.phase) { if (keytips.phase != KeytipPhase.Off) focus.requestFocus() }
                Column(Modifier.testTag("window").focusRequester(focus).onPreviewKeyEvent { keytips.onKey(it) }.focusable()) {
                    SplitMenuButton("para.bullets", "Bullets", false, null, listOf(MenuChoice("Square", "para.bullets")), onClick = {}) { picked += it.label }
                }
            }
        }
        // The focused root: the menu's popup while one is open, else the window.
        fun press(key: Key) {
            val roots = onAllNodes(isRoot())
            roots[roots.fetchSemanticsNodes().lastIndex].performKeyInput { pressKey(key) }
            waitForIdle()
        }
        runOnIdle { keytips.showTabs() }
        waitForIdle()
        press(Key.H)
        // B is the button itself; its menu's arrow takes the next letter of "Bullets options".
        onNodeWithContentDescription("Keytip U").assertExists()
        press(Key.U)
        onNodeWithText("Square", substring = true).assertExists()
        onNodeWithContentDescription("Keytip S").assertExists()
        press(Key.X)
        onNodeWithContentDescription("Keytip S").assertExists()
        press(Key.Escape)
        onNodeWithText("Square", substring = true).assertDoesNotExist()
        assertEquals(KeytipPhase.Controls, keytips.phase)
        press(Key.U)
        press(Key.S)
        assertEquals(listOf("Square"), picked)
        onNodeWithText("Square", substring = true).assertDoesNotExist()
        assertEquals(KeytipPhase.Off, keytips.phase)
    }
}
