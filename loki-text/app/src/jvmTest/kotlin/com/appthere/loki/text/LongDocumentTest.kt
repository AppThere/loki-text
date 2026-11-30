package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import com.appthere.loki.text.engine.ObjectFrame
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The real app, with the real engine, on documents longer than the bitmaps it may hold. */
@OptIn(ExperimentalTestApi::class)
class LongDocumentTest {
    /** A saved document that [write] filled. */
    private fun document(write: Engine.() -> Unit): File {
        val file = File.createTempFile("loki-long", ".docx").apply { delete(); deleteOnExit() }
        val engine = Engine()
        try {
            engine.write()
            engine.execute("file.saveAs", buildJsonObject { put("path", file.path) })
        } finally {
            engine.close()
        }
        return file
    }

    /** Drawn strips of page [page] (from 1): they are tagged `page-strip:<page>:<strip>`. */
    private fun stripsOf(page: Int) = SemanticsMatcher("a drawn strip of page $page") {
        it.config.getOrElseNullable(SemanticsProperties.TestTag) { null }?.startsWith("page-strip:$page:") == true
    }

    private fun ComposeUiTest.drawn(page: Int) = onAllNodes(stripsOf(page), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.waitFor(what: String, condition: () -> Boolean) = waitUntil(what, 25_000) { condition() }

    /**
     * Waits until the window shows the [pages]-page document and its first page is drawn. The window draws the blank
     * document it starts with before the file has opened, so page 1 alone doesn't say the file is there.
     */
    private fun ComposeUiTest.waitForDocument(pages: Int) {
        waitFor("the document") { onAllNodes(hasContentDescriptionExactly("Page $pages"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        waitFor("page 1") { drawn(1) > 0 }
    }

    @Test fun theLastOfSixtyPagesIsDrawnWhenScrolledTo() = runComposeUiTest {
        val file = document {
            for (n in 1..60) {
                insertText("Sheet $n")
                if (n < 60) execute("text.pageBreak")
            }
        }
        setContent { Box(Modifier.size(1000.dp, 700.dp)) { App(initialPath = file.path) } }
        waitForDocument(60)
        // Every page has its place, drawn or not.
        onNode(hasContentDescriptionExactly("Page 60"), useUnmergedTree = true).assertExists()
        assertTrue(drawn(60) == 0, "far pages are not held")

        onNode(hasContentDescriptionExactly("Page 60"), useUnmergedTree = true).performScrollTo()
        waitFor("page 60") { drawn(60) > 0 }
        waitFor("page 1 to be let go") { drawn(1) == 0 }
    }

    @Test fun theViewFollowsTheCaretToAPageFarAway() = runComposeUiTest {
        val file = document {
            for (n in 1..60) {
                insertText("Sheet $n")
                if (n < 60) execute("text.pageBreak")
            }
            execute("caret.docStart")
        }
        setContent { Box(Modifier.size(1000.dp, 700.dp)) { App(initialPath = file.path) } }
        waitForDocument(60)
        // A click puts the keyboard in the page area; then to the end of the document, and back.
        onNode(hasContentDescriptionExactly("Page 1"), useUnmergedTree = true).performMouseInput { click(Offset(200f, 200f)) }
        waitForIdle()
        onAllNodes(isFocused()).onFirst().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.MoveEnd) } }
        waitFor("page 60 to be shown") { drawn(60) > 0 && drawn(1) == 0 }
        onAllNodes(isFocused()).onFirst().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.MoveHome) } }
        waitFor("page 1 to be shown again") { drawn(1) > 0 && drawn(60) == 0 }
    }

    /** A reflowing view's page can be taller than Compose's `Constraints` can say: what lies over it must not ask for that. */
    @Test fun anObjectCanBeSelectedOnAPageTallerThanConstraintsReach() = runComposeUiTest {
        val picture = ObjectFrame(0, 10f, 10f, 100f, 50f, 0f, true, "shape")
        val connector = ObjectFrame(0, 10f, 10f, 100f, 50f, 0f, true, "shape", ends = listOf(10f to 10f, 100f to 50f))
        var shown by mutableStateOf(picture)
        var crop by mutableStateOf<List<Float>?>(null)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.size(600.dp, 400.dp).verticalScroll(rememberScrollState())) {
                    Box {
                        PagePlace(PagePx(500, 300_000), emptyList(), 1, null, Modifier)
                        ObjectFrameOverlay(shown, 1f, crop = crop, onCommit = { _, _ -> })
                    }
                }
            }
        }
        waitForIdle()
        shown = connector
        waitForIdle()
        shown = picture
        crop = listOf(0f, 0f, 0f, 0f)
        waitForIdle()
    }

    @Test fun theEndOfAVeryLongWebPageIsDrawn() = runComposeUiTest {
        // A phone: narrow, so Web Layout, and dense, so the one page is hundreds of thousands of pixels tall.
        val file = document {
            for (n in 1..1300) {
                insertText("Paragraph $n has enough words in it to wrap over several lines on a narrow screen.")
                execute("text.newParagraph")
            }
        }
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(3f)) { Box(Modifier.size(320.dp, 240.dp)) { App(initialPath = file.path) } }
        }
        waitFor("the web page") { drawn(1) > 0 }
        // The text wraps to the window a moment after it opens: only then is the page its full height, past what one
        // element's `Constraints` can say.
        val page = onNode(hasContentDescriptionExactly("Page 1"), useUnmergedTree = true)
        fun pageHeight() = page.fetchSemanticsNode().size.height
        waitFor("the narrow layout") { pageHeight() > 262_143 }
        // Scroll to the end, as far as the area goes.
        val area = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasContentDescriptionExactly("Page 1"))
        onNode(area, useUnmergedTree = true).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 5_000_000f) }
        waitForIdle()
        val height = pageHeight()
        waitFor("the end of the page") {
            val last = onAllNodes(stripsOf(1), useUnmergedTree = true).fetchSemanticsNodes().maxOfOrNull { it.config[SemanticsProperties.TestTag].substringAfterLast(':').toInt() } ?: 0
            (last + 1) * STRIP_ROWS >= height
        }
    }
}
