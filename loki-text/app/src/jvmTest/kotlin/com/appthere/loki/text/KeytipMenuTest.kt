package com.appthere.loki.text

import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.runtime.Composable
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
    /** [control] on a Home tab, under a window that hands its keys to keytips as the app's does. */
    private fun ComposeUiTest.window(keytips: KeytipState, control: @Composable () -> Unit) = setContent {
        CompositionLocalProvider(LocalKeytips provides keytips) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(keytips.phase) { if (keytips.phase != KeytipPhase.Off) focus.requestFocus() }
            Column(Modifier.focusRequester(focus).onPreviewKeyEvent { keytips.onKey(it) }.focusable()) { control() }
        }
    }

    // The focused root: the menu's popup while one is open, else the window.
    private fun ComposeUiTest.press(key: Key) {
        val roots = onAllNodes(isRoot())
        roots[roots.fetchSemanticsNodes().lastIndex].performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.homeTab(keytips: KeytipState) {
        runOnIdle { keytips.showTabs() }
        waitForIdle()
        press(Key.H)
    }

    @Test fun pageDownReachesAFontFarDownTheList() = runComposeUiTest {
        val keytips = KeytipState().apply { tabs = listOf("Home") }
        val picked = ArrayList<String>()
        // Names with no letters of their own to prefer, so every row is told apart by its text.
        val fonts = List(100) { "$it" }
        window(keytips) { DropdownField("", 160.dp, fonts, "Font") { picked += it } }
        homeTab(keytips)
        press(Key.F)
        onNodeWithText("99").assertDoesNotExist()
        repeat(20) { press(Key.PageDown) }
        onNodeWithText("99").assertExists()
        // The last row's letter is whatever its badge says.
        val code = onAllNodes(hasContentDescription("Keytip", substring = true)).fetchSemanticsNodes()
            .maxBy { it.positionInRoot.y }.config[SemanticsProperties.ContentDescription].single().removePrefix("Keytip ")
        for (ch in code) press(keyFor(ch))
        assertEquals(listOf("99"), picked)
    }

    @Test fun altShowsTheLettersOfAMenuOpenedWithThePointer() = runComposeUiTest {
        val keytips = KeytipState().apply { tabs = listOf("Home") }
        val picked = ArrayList<String>()
        window(keytips) { SizeField(11f) { picked += "$it" } }
        onNodeWithTag("sizes", useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithContentDescription("Keytip 8").assertDoesNotExist()
        press(Key.AltLeft)
        press(Key.Eight)
        assertEquals(listOf("8.0"), picked)
    }

    private fun keyFor(ch: Char): Key = (('A'..'Z').zip(listOf(
        Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
        Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
    )) + ('0'..'9').zip(listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine))).toMap().getValue(ch)

    @Test fun aSplitButtonsMenuIsReachedUsedAndLeftByKeys() = runComposeUiTest {
        val keytips = KeytipState().apply { tabs = listOf("Home") }
        val picked = ArrayList<String>()
        window(keytips) { SplitMenuButton("para.bullets", "Bullets", false, null, listOf(MenuChoice("Square", "para.bullets")), onClick = {}) { picked += it.label } }
        homeTab(keytips)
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
