package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMultiModalInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import com.appthere.loki.text.engine.ObjectFrame
import com.appthere.loki.text.engine.PageRect
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Gestures on a page that only a device try showed were wrong (#49). */
@OptIn(ExperimentalTestApi::class)
class PagePointerAppTest {
    // A floating object goes as far as it is dragged, not only as far as the drag's first move.
    @Test fun aFloatingObjectFollowsTheWholeDrag() = runComposeUiTest {
        val sent = mutableListOf<Pair<String, JsonObject>>()
        val frame = ObjectFrame(PageRect(0, 100f, 100f, 200f, 100f), 0f, true, "shape")
        setContent { Box(Modifier.size(900.dp).testTag("page")) { ObjectFrameOverlay(frame, 1f) { id, p -> sent += id to p } } }
        onNodeWithTag("page").performTouchInput {
            down(Offset(200f, 150f))
            repeat(10) { moveBy(Offset(30f, 10f)) }
            up()
        }
        waitForIdle()
        val (id, to) = sent.single()
        assertEquals("arrange.bounds", id)
        // The touch slop at the start of a drag is not travelled.
        assertTrue(to["x"]!!.jsonPrimitive.content.toFloat() > 300f, "dragged 300 to the right from 100: $to")
    }

    private fun ComposeUiTest.open(text: String) {
        val file = File.createTempFile("loki-pointer-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { engine ->
            engine.insertText(text)
            engine.execute("file.saveAs", buildJsonObject { put("path", file.path) })
        }
        setContent { Box(Modifier.size(1200.dp, 900.dp)) { App(initialPath = file.path) } }
        waitUntil("the first page", 40_000) { onAllNodes(hasContentDescription("Page 1")).fetchSemanticsNodes().isNotEmpty() }
    }

    // Ctrl+click selects the sentence under the pointer, as a Ctrl+drag begins by doing.
    @Test fun ctrlClickSelectsTheSentence() = runComposeUiTest {
        open("One two three four. ".repeat(300))
        onAllNodes(hasContentDescription("Page 1")).onFirst().performMultiModalInput {
            key { keyDown(Key.CtrlLeft) }
            mouse { click(center) }
            key { keyUp(Key.CtrlLeft) }
        }
        waitUntil("four words to be selected", 10_000) {
            onAllNodes(hasText("4 words selected", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
