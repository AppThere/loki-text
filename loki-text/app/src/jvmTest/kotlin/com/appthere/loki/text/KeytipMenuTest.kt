package com.appthere.loki.text

import com.appthere.loki.kit.KeytipPhase
import com.appthere.loki.kit.KeytipState
import com.appthere.loki.kit.LocalKeytips
import com.appthere.loki.kit.KeytipFocus
import com.appthere.loki.kit.KeytipTarget
import com.appthere.loki.kit.KeytipDropdownMenu
import com.appthere.loki.kit.DropdownField
import com.appthere.loki.kit.MenuChoice
import com.appthere.loki.kit.SizeField
import com.appthere.loki.kit.SplitMenuButton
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.KeyEventType
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

/** Keys pressed with real focus: a menu is a popup, which the window's key handler never hears. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class KeytipMenuTest {
    /** [control] on a Home tab, under a window that hands its keys to keytips as the app's does. */
    private fun ComposeUiTest.window(keytips: KeytipState, control: @Composable () -> Unit) = setContent {
        CompositionLocalProvider(LocalKeytips provides keytips) {
            val focus = remember { FocusRequester() }
            val page = remember { FocusRequester() }
            KeytipFocus(keytips, focus) { page.requestFocus() }
            Column(Modifier.focusRequester(focus).onPreviewKeyEvent { keytips.onKey(it) }.focusable()) {
                control()
                Box(Modifier.testTag("page").size(1.dp).focusRequester(page).focusable())
            }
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
        val keytips = keytipState().apply { tabs = listOf("Home") }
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
        val keytips = keytipState().apply { tabs = listOf("Home") }
        val picked = ArrayList<String>()
        window(keytips) { SizeField(11f) { picked += "$it" } }
        onNodeWithTag("sizes", useUnmergedTree = true).performClick()
        waitForIdle()
        onNodeWithContentDescription("Keytip 8").assertDoesNotExist()
        press(Key.AltLeft)
        press(Key.Eight)
        assertEquals(listOf("8.0"), picked)
    }

    @Test fun everyApplyToRowOfTheTableBordersPanelIsReachedByKeytip() = runComposeUiTest {
        val keytips = keytipState().apply { tabs = listOf("Home") }
        val applied = ArrayList<String?>()
        val env = RibbonEnv(
            emptyMap(), CommandState.EMPTY, FormatState.EMPTY, emptyList(), emptyMap(), onRun = {},
            onRunWith = { _, params -> applied += params["kind"]?.jsonPrimitive?.content },
        )
        window(keytips) { TableExtras("Table Design", "Borders", env) }
        val kinds = listOf("all", "outside", "inside", "top", "bottom", "left", "right", "none")
        for (row in kinds.indices) {
            homeTab(keytips)
            press(Key.B)
            // The rows are the last things in the panel, one under another; each one's letters are whatever its badge says.
            val code = onAllNodes(hasContentDescription("Keytip", substring = true)).fetchSemanticsNodes()
                .sortedBy { it.positionInRoot.y }.takeLast(kinds.size)[row]
                .config[SemanticsProperties.ContentDescription].single().removePrefix("Keytip ")
            for (ch in code) press(keyFor(ch))
        }
        assertEquals<List<String?>>(kinds, applied)
    }

    @Test fun aNumberBoxReachedByKeytipKeepsTheKeyboardAndTakesTheValue() = runComposeUiTest {
        val keytips = keytipState().apply { tabs = listOf("Home") }
        val picked = ArrayList<Float>()
        window(keytips) { InchField("app.rowHeight", "Height", 36f, null) { picked += it } }
        homeTab(keytips)
        // The desktop says what a key typed between its going down and coming up: the keytip's own letter isn't for the box.
        onAllNodes(isRoot())[0].performKeyInput { keyDown(Key.H) }
        waitForIdle()
        box().assertIsFocused()
        box().performKeyPress(typedByTheDesktop('h'))
        // Held long enough to repeat, it is still the keytip's.
        box().performKeyPress(wentDownAgain(Key.H, 'h'))
        box().performKeyPress(typedByTheDesktop('h'))
        box().assertTextEquals("0.5\"")
        box().performKeyInput { keyUp(Key.H) }
        // What was there is selected, so the value typed takes its place.
        box().performTextInput("2")
        press(Key.Enter)
        assertEquals(listOf(144f), picked)
    }

    @Test fun aNumberBoxInAGroupPanelKeepsTheKeyboardToo() = runComposeUiTest {
        val keytips = keytipState().apply { tabs = listOf("Home") }
        val picked = ArrayList<Float>()
        window(keytips) {
            var open by remember { mutableStateOf(false) }
            KeytipTarget("Size", { open = true }, opensMenu = true) { Text("Size") }
            KeytipDropdownMenu(expanded = open, onDismissRequest = { open = false }) { InchField("app.rowHeight", "Height", 36f, null) { picked += it } }
        }
        homeTab(keytips)
        press(Key.S)
        press(Key.H)
        box().assertIsFocused()
        box().performTextInput("2")
        press(Key.Enter)
        assertEquals(listOf(144f), picked)
    }

    @OptIn(InternalComposeUiApi::class)
    private fun wentDownAgain(key: Key, ch: Char) = androidx.compose.ui.input.key.KeyEvent(key = key, type = KeyEventType.KeyDown, codePoint = ch.code)

    private fun ComposeUiTest.box() = onNode(hasSetTextAction())

    private fun keyFor(ch: Char): Key = (('A'..'Z').zip(listOf(
        Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
        Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
    )) + ('0'..'9').zip(listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine))).toMap().getValue(ch)

    @Test fun aSplitButtonsMenuIsReachedUsedAndLeftByKeys() = runComposeUiTest {
        val keytips = keytipState().apply { tabs = listOf("Home") }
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

    // A row with a menu of its own: its letter opens that menu, Esc comes back to the row, and a choice closes both.
    @Test fun aMenuInASplitButtonsMenuIsReachedUsedAndLeftByKeys() = runComposeUiTest {
        val keytips = keytipState().apply { tabs = listOf("Home") }
        val picked = ArrayList<String>()
        val more = MenuChoice("Levels", more = listOf(MenuChoice("Deep", "para.listLevel")))
        window(keytips) { SplitMenuButton("para.bullets", "Bullets", false, null, listOf(MenuChoice("Square", "para.bullets"), more), onClick = {}) { picked += it.label } }
        homeTab(keytips)
        press(Key.U)
        press(Key.L)
        onNodeWithText("Deep", substring = true).assertExists()
        press(Key.Escape)
        onNodeWithText("Deep", substring = true).assertDoesNotExist()
        onNodeWithText("Square", substring = true).assertExists()
        press(Key.L)
        press(Key.D)
        assertEquals(listOf("Deep"), picked)
        onNodeWithText("Square", substring = true).assertDoesNotExist()
    }
}

/** The event that carries the character a key typed, which the desktop sends after the key goes down. */
@OptIn(InternalComposeUiApi::class)
internal fun typedByTheDesktop(ch: Char) = androidx.compose.ui.input.key.KeyEvent(
    key = Key.Unknown, type = KeyEventType.Unknown, codePoint = ch.code,
    nativeEvent = java.awt.event.KeyEvent(
        object : java.awt.Component() {}, java.awt.event.KeyEvent.KEY_TYPED, 0, 0, java.awt.event.KeyEvent.VK_UNDEFINED, ch,
    ),
)
