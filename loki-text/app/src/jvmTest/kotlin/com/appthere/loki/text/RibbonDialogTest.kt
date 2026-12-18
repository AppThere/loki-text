package com.appthere.loki.text

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import com.appthere.loki.kit.parseCommands
import com.appthere.loki.kit.RibbonDialog
import com.appthere.loki.kit.RibbonLayout
import com.appthere.loki.kit.RibbonNode
import com.appthere.loki.kit.dragSteps
import com.appthere.loki.kit.parseRibbonLayout
import com.appthere.loki.kit.ribbonAdd
import com.appthere.loki.kit.ribbonMove
import com.appthere.loki.kit.ribbonNewGroup
import com.appthere.loki.kit.ribbonNewTab
import com.appthere.loki.kit.ribbonRemove
import com.appthere.loki.kit.ribbonRename
import com.appthere.loki.text.engine.Engine
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class RibbonDialogTest {
    private fun Engine.layout() = parseRibbonLayout(execute("tools.customizeRibbon"))!!
    private fun Engine.send(params: JsonObject): RibbonLayout = parseRibbonLayout(execute("tools.customizeRibbon", params))!!

    /** Each of the dialog's changes, as it words them, taken by a real engine. */
    @Test fun theEngineTakesEveryChangeTheDialogSends() {
        Engine().use { engine ->
            var l = engine.send(ribbonNewTab("Home"))
            val tab = RibbonNode.Tab(l.tabs.single { it.custom }.name)
            assertEquals("Home", l.tabs[l.tabs.indexOfFirst { it.custom } - 1].name)
            l = engine.send(ribbonRename(tab, "Mine"))
            val mine = RibbonNode.Tab("Mine")
            val group = RibbonNode.Group("Mine", l.tabs.single { it.custom }.groups.single().first)
            engine.send(ribbonAdd(group, "format.bold")!!)
            engine.send(ribbonAdd(group, "format.italic")!!)
            val bold = RibbonNode.Command("Mine", group.group, "format.bold")
            l = engine.send(ribbonAdd(bold, "format.underline")!!)
            fun commands(r: RibbonLayout) = r.tabs.single { it.custom }.groups.first().second
            assertEquals(listOf("format.bold", "format.underline", "format.italic"), commands(l))
            assertEquals(listOf("format.underline", "format.italic", "format.bold"), commands(engine.send(ribbonMove(bold, 2))))
            assertEquals(listOf("format.underline", "format.italic"), commands(engine.send(ribbonRemove(l, bold)!!)))
            l = engine.send(ribbonNewGroup("Mine"))
            val second = RibbonNode.Group("Mine", l.tabs.single { it.custom }.groups[1].first)
            assertEquals(second.group, engine.send(ribbonMove(second, -1)).tabs.single { it.custom }.groups.first().first)
            l = engine.send(ribbonMove(mine, -1))
            assertEquals("Mine", l.tabs.first().name)
            assertNull(ribbonRemove(l, RibbonNode.Tab("Home")), "a built-in tab can't be removed")
            assertFalse(engine.send(ribbonRemove(l, mine)!!).tabs.any { it.custom })

            l = engine.send(ribbonAdd(RibbonNode.Toolbar, "format.bold")!!)
            assertEquals("format.bold", l.qat.last())
            val onBar = RibbonNode.ToolbarCommand("format.bold")
            assertEquals("format.bold", engine.send(ribbonMove(onBar, -(l.qat.size - 1))).qat.first())
            assertFalse("format.bold" in engine.send(ribbonRemove(l, onBar)!!).qat)
        }
    }

    @Test fun commandsGoOnlyInGroupsAndOnTheToolbar() {
        assertNull(ribbonAdd(null, "format.bold"))
        assertNull(ribbonAdd(RibbonNode.Tab("Home"), "format.bold"))
    }

    @Test fun aDraggedRowLandsAfterEveryRowItPassed() {
        // Uneven rows, as tabs are when some have groups under them.
        val centers = listOf(10f, 30f, 110f, 130f)
        assertEquals(0, dragSteps(centers, 1, 45f))
        assertEquals(1, dragSteps(centers, 1, 120f))
        assertEquals(2, dragSteps(centers, 1, 500f))
        assertEquals(-1, dragSteps(centers, 1, -500f))
        assertEquals(-3, dragSteps(centers, 3, 0f))
    }

    private fun ComposeUiTest.open(engine: Engine, now: (RibbonLayout) -> Unit) {
        val catalog = parseCommands(engine.commands()).associateBy { it.id }
        val start = engine.layout()
        setContent {
            RibbonDialog(
                start, catalog,
                run = { p -> runCatching<JsonElement> { engine.execute("tools.customizeRibbon", p)!! }.onSuccess { now(parseRibbonLayout(it)!!) } },
                launch = { runBlocking { it() } },
                onDismiss = {},
            )
        }
    }

    @Test fun aNewTabIsMadeAndReorderedWithTheButtons() = runComposeUiTest {
        Engine().use { engine ->
            var l = engine.layout()
            open(engine) { l = it }
            onNodeWithText("Move up").assertIsNotEnabled()
            onNodeWithText("New group").assertIsNotEnabled()
            onNodeWithText("New tab").performClick()
            waitForIdle()
            // The new tab is selected, at the end, so it can only go up.
            val name = l.tabs.last().name
            onNodeWithText("Move down").assertIsNotEnabled()
            onNodeWithText("Move up").assertIsEnabled().performClick()
            waitForIdle()
            assertEquals(name, l.tabs[l.tabs.size - 2].name)
        }
    }

    @Test fun draggingATabsHandleReordersIt() = runComposeUiTest {
        Engine().use { engine ->
            var l = engine.layout()
            open(engine) { l = it }
            val (first, second) = l.tabs.map { it.name }
            onNode(hasText(first)).performScrollTo()
            onNodeWithTag("drag:$first", useUnmergedTree = true).performTouchInput {
                down(center)
                // In steps, as a finger moves: about a row and a half down, past the touch slop (the handle is 32 dp, a tab row 48).
                repeat(8) { moveBy(Offset(0f, height * 2.3f / 8)) }
                up()
            }
            waitForIdle()
            assertEquals(listOf(second, first), l.tabs.take(2).map { it.name })
            assertTrue(l.tabs.none { it.custom })
        }
    }
}
