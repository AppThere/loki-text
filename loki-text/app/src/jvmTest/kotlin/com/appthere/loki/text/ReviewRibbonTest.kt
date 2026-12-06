package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import java.io.File
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** Review › Changes (#103): Accept and Reject are buttons with a menu, as in Word. */
@OptIn(ExperimentalTestApi::class)
class ReviewRibbonTest {
    @AfterTest fun forgetTheView() = AppSettings.update { it.copy(view = null) }

    // A document with two tracked insertions apart, so a change is left after one is decided.
    private fun tracked(engine: Engine) {
        fun track(on: Boolean) = engine.execute("review.trackChanges", buildJsonObject { put("value", on) })
        track(true); engine.insertText("alpha")
        track(false); engine.insertText(" plain ")
        track(true); engine.insertText("bravo")
    }

    // Two comments, the second resolved.
    private fun commented(engine: Engine) {
        engine.insertText("Words to talk about.")
        engine.execute("select.all")
        engine.execute("review.newComment", buildJsonObject { put("text", "Open question") })
        engine.execute("select.all")
        val second = engine.execute("review.newComment", buildJsonObject { put("text", "Settled already") }).jsonObject.getValue("id").jsonPrimitive.int
        engine.execute("review.resolveComment", buildJsonObject { put("id", second); put("value", true) })
    }

    private fun ComposeUiTest.openReview(width: Int = 1400, pane: PaneKind? = null, document: (Engine) -> Unit = ::tracked) {
        pane?.let { p -> AppSettings.update { it.copy(view = KeptView(panes = setOf(p))) } }
        val file = File.createTempFile("loki-review-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { engine ->
            document(engine)
            engine.execute("file.saveAs", buildJsonObject { put("path", file.path) })
        }
        setContent { Box(Modifier.size(width.dp, 800.dp)) { App(initialPath = file.path) } }
        waitUntil("the ribbon", 40_000) { onAllNodes(hasText("Review") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        // Through its action, as a screen reader does: on a phone the tab is scrolled out of sight, where a tap can't land.
        onAllNodes(hasText("Review") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil("the Review tab", 20_000) { onAllNodes(hasContentDescription("Delete options")).fetchSemanticsNodes().isNotEmpty() || onAllNodes(hasContentDescription("Accept and Move to Next")).fetchSemanticsNodes().isNotEmpty() }
    }

    // The button does the most common thing, and moves on; its menu has the change alone and all of them.
    @Test fun acceptAndRejectAreButtonsWithAMenu() = runComposeUiTest {
        openReview()
        for (verb in listOf("Accept", "Reject")) {
            onAllNodes(hasContentDescription("$verb and Move to Next") and hasClickAction()).onFirst().assertExists()
            onAllNodes(hasContentDescription("$verb and Move to Next options") and hasClickAction()).onFirst().performClick()
            waitUntil("the $verb menu", 10_000) { onAllNodes(hasText("$verb This Change", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(hasText("$verb All Changes", substring = true)).onFirst().assertExists()
            onAllNodes(hasText("$verb This Change", substring = true)).onFirst().performClick()
        }
    }

    // On a tablet's or phone's one-row ribbon the check and the cross are the same buttons: they move on too, and
    // Accept and Reject on their own wait in the group's panel, as they wait in the menus above.
    @Test fun theTabletRibbonsButtonsMoveOnToo() = narrowButtonsMoveOn(800)

    @Test fun thePhoneRibbonsButtonsMoveOnToo() = narrowButtonsMoveOn(390)

    private fun narrowButtonsMoveOn(width: Int) = runComposeUiTest {
        openReview(width)
        for (verb in listOf("Accept", "Reject")) {
            onAllNodes(hasContentDescription("$verb and Move to Next") and hasClickAction()).onFirst().assertExists()
            assertTrue(onAllNodes(hasContentDescription(verb) and hasClickAction()).fetchSemanticsNodes().isEmpty(), "no button that only does $verb")
        }
    }

    // The button decides the change at the caret and moves on: the first insertion goes from the Reviewing pane, and
    // the second is still there to decide.
    @Test fun theButtonAcceptsTheChangeAndMovesOn() = runComposeUiTest {
        openReview(pane = PaneKind.Reviewing)
        fun row(text: String) = onAllNodes(hasText(": $text", substring = true)).fetchSemanticsNodes().isNotEmpty()
        waitUntil("the Reviewing pane's rows", 20_000) { row("alpha") && row("bravo") }
        onAllNodes(hasContentDescription("Accept and Move to Next") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil("the first change to be accepted", 20_000) { !row("alpha") }
        assertTrue(row("bravo"), "the next change is still there")
    }

    private fun ComposeUiTest.saysDeleted() =
        waitUntil("how many were deleted", 20_000) { onAllNodes(hasText("1 comment deleted", substring = true)).fetchSemanticsNodes().isNotEmpty() }

    // Review › Comments (#104): Delete is a button with a menu, and Delete All Resolved Comments says how many went.
    @Test fun deleteHasAMenuThatDeletesTheResolvedOnes() = runComposeUiTest {
        openReview(document = ::commented)
        onAllNodes(hasContentDescription("Delete") and hasClickAction()).onFirst().assertExists()
        onAllNodes(hasContentDescription("Delete options") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil("the Delete menu", 10_000) { onAllNodes(hasText("Delete All Comments in Document", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Delete All Resolved Comments", substring = true)).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        saysDeleted()
    }

    // The Comments pane, with resolved comments shown, has Delete resolved at the top.
    @Test fun theCommentsPaneDeletesTheResolvedOnes() = runComposeUiTest {
        openReview(pane = PaneKind.Comments, document = ::commented)
        waitUntil("Delete resolved", 20_000) { onAllNodes(hasText("Delete resolved") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasText("Delete resolved") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        saysDeleted()
        waitUntil("the button to go with the resolved comments", 10_000) { onAllNodes(hasText("Delete resolved")).fetchSemanticsNodes().isEmpty() }
    }
}
