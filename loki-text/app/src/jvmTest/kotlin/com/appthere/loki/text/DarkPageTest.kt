package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue

/** The real app's page colours, as they come out on screen. */
@OptIn(ExperimentalTestApi::class)
class DarkPageTest {
    /** How light the paper is near the first page's corner, inside the margins. */
    private fun ComposeUiTest.paper(): Float =
        onNode(hasContentDescriptionExactly("Page 1"), useUnmergedTree = true).captureToImage().toPixelMap()[20, 20].luminance()

    private fun ComposeUiTest.pageDrawn() = onAllNodes(
        SemanticsMatcher("a drawn strip") { it.config.getOrElseNullable(SemanticsProperties.TestTag) { null }?.startsWith("page-strip:1:") == true },
        useUnmergedTree = true,
    ).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.press(label: String) {
        val byText = onAllNodesWithText(label)
        if (byText.fetchSemanticsNodes().isNotEmpty()) byText.onFirst().performClick()
        else onAllNodesWithContentDescription(label).onFirst().performClick()
    }

    @Test fun darkModeShowsDarkPaper() = runComposeUiTest {
        setContent { Box(Modifier.size(1400.dp, 800.dp)) { App() } }
        // The app may open on its start screen.
        waitUntil("the app", 25_000) { pageDrawn() || onAllNodesWithText("Blank document").fetchSemanticsNodes().isNotEmpty() }
        if (!pageDrawn()) press("Blank document")
        waitUntil("page 1", 25_000) { pageDrawn() }
        waitForIdle()
        assertTrue(paper() > 0.8f, "white paper to begin with: ${paper()}")
        press("View")
        waitForIdle()
        press("Switch Modes")
        waitUntil("dark paper: ${paper()}", 10_000) { paper() < 0.2f }
    }
}
