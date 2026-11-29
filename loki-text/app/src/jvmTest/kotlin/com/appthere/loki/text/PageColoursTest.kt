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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import com.appthere.loki.kit.formColor
import com.appthere.loki.text.engine.Engine
import kotlin.math.abs
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** The real app's page colours, as they come out on screen. */
@OptIn(ExperimentalTestApi::class)
class PageColoursTest {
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

    private fun ComposeUiTest.openBlankDocument() {
        setContent { Box(Modifier.size(1400.dp, 800.dp)) { App() } }
        // The app may open on its start screen.
        waitUntil("the app", 25_000) { pageDrawn() || onAllNodesWithText("Blank document").fetchSemanticsNodes().isNotEmpty() }
        if (!pageDrawn()) press("Blank document")
        waitUntil("page 1", 25_000) { pageDrawn() }
        waitForIdle()
    }

    private fun ComposeUiTest.paperColour(): Color =
        onNode(hasContentDescriptionExactly("Page 1"), useUnmergedTree = true).captureToImage().toPixelMap()[20, 20]

    /** Runs the command called [label] from Search all commands, picking [choice] in its form. */
    private fun ComposeUiTest.choose(label: String, choice: String) {
        press("Search all commands")
        waitForIdle()
        onNode(hasSetTextAction() and hasText("Search commands")).performTextInput(label)
        waitForIdle()
        onAllNodes(hasText(label, substring = true) and hasClickAction() and !hasSetTextAction()).onFirst().performClick()
        waitUntil("its form", 10_000) { onAllNodesWithText("OK").fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText(choice, ignoreCase = true) and hasClickAction()).onFirst().performClick()
        press("OK")
        waitForIdle()
    }

    /** The settings are the whole test run's: a screen paper colour chosen here is not left for the next test. */
    @AfterTest fun forgetThePaperColour() = AppSettings.update { it.copy(paperColor = null) }

    /** The engine draws Read Mode's sepia: on screen it is that colour, not that colour tinted again. */
    @Test fun readModesSepiaIsLaidOnOnce() = runComposeUiTest {
        val engine = Engine()
        val sepia = try {
            engine.execute("view.readPageColor", buildJsonObject { put("value", "sepia") })
            engine.execute("view.readMode")
            formColor(engine.pageSizes().first().paper!!)!!
        } finally {
            engine.close()
        }
        openBlankDocument()
        // A screen paper colour is chosen too: Read Mode's own colour takes its place.
        choose("Screen Paper Color", "green")
        waitUntil("green paper", 10_000) { paperColour().let { it.green > it.red + 0.05f } }
        choose("Reading Page Color", "sepia")
        press("View")
        waitForIdle()
        press("Read Mode")
        fun off(c: Color) = maxOf(abs(c.red - sepia.red), abs(c.green - sepia.green), abs(c.blue - sepia.blue))
        waitUntil("sepia paper", 10_000) { paperColour().let { it.blue < 0.95f } }
        waitForIdle()
        assertTrue(off(paperColour()) < 0.01f, "${paperColour()} on screen, $sepia from the engine")
    }

    @Test fun darkModeShowsDarkPaper() = runComposeUiTest {
        openBlankDocument()
        assertTrue(paper() > 0.8f, "white paper to begin with: ${paper()}")
        press("View")
        waitForIdle()
        press("Switch Modes")
        waitUntil("dark paper: ${paper()}", 10_000) { paper() < 0.2f }
    }
}
