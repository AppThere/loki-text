package com.appthere.loki.text

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.appthere.loki.kit.CommandBar
import com.appthere.loki.kit.MenuSheet
import com.appthere.loki.kit.MenuSheetState
import com.appthere.loki.kit.RibbonGroup
import com.appthere.loki.kit.RibbonItem
import com.appthere.loki.kit.RibbonTab
import kotlin.test.Test

/**
 * The engine keeps the diagram tab's old key, `SmartArt Design`; a person reads Diagram Design (rule 22). These draw
 * a tab under that key through the kit's menus and check what is on the screen: the Ribbon and the all-commands list
 * go through the same `displayTab`, and `DisplayNamesTest` in the kit checks that.
 */
@OptIn(ExperimentalTestApi::class)
class DiagramTabNamesTest {
    // A group with no name, as a tab of loose commands has: what is drawn under it is the tab's own name.
    private val tabs = listOf(
        RibbonTab("Home", listOf(RibbonGroup("Font", listOf(RibbonItem("format.bold", "Bold", ""))))),
        RibbonTab("SmartArt Design", listOf(RibbonGroup("", listOf(RibbonItem("smartArt.reset", "Reset Graphic", ""))))),
    )

    @Test fun theCommandBarNamesTheTabAndItsUnnamedGroup() = runComposeUiTest {
        setContent { CommandBar(tabs, emptyMap(), emptySet(), expanded = true, onRun = {}) }
        onAllNodesWithText("Diagram Design", useUnmergedTree = true).onFirst().performClick()
        // The tab, and the label of the group that has no name of its own.
        onAllNodesWithText("Diagram Design", useUnmergedTree = true).onFirst().assertIsDisplayed()
        onAllNodesWithText("Reset Graphic", substring = true, useUnmergedTree = true).onFirst().assertIsDisplayed()
        onAllNodesWithText("SmartArt", substring = true, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun theMenuSheetListsAndTitlesTheDiagramMenu() = runComposeUiTest {
        val sheet = MenuSheetState().apply { show() }
        setContent { MenuSheet(sheet, tabs, emptyMap(), emptySet(), { false }, {}, {}, compact = false) }
        onAllNodesWithText("Diagram Design", useUnmergedTree = true).onFirst().assertIsDisplayed()
        onAllNodesWithText("SmartArt", substring = true, useUnmergedTree = true).assertCountEquals(0)
        // Open it: the sheet's title is the menu's name, drawn from the same key.
        onAllNodesWithText("Diagram Design", useUnmergedTree = true).onFirst().performClick()
        onAllNodesWithText("Diagram Design", useUnmergedTree = true).onFirst().assertIsDisplayed()
        onAllNodesWithText("SmartArt", substring = true, useUnmergedTree = true).assertCountEquals(0)
    }
}
