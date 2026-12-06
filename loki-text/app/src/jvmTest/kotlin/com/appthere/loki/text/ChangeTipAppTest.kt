package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import java.io.File
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test

/** The hover tip on a tracked change (#106), in the app: a page filled by one tracked insertion. */
@OptIn(ExperimentalTestApi::class)
class ChangeTipAppTest {
    private fun ComposeUiTest.openTracked() {
        val file = File.createTempFile("loki-hover-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { engine ->
            engine.execute("review.trackChanges", buildJsonObject { put("value", true) })
            engine.insertText("Words added while changes were tracked, ".repeat(400))
            engine.execute("file.saveAs", buildJsonObject { put("path", file.path) })
        }
        setContent { Box(Modifier.size(1200.dp, 900.dp)) { App(initialPath = file.path) } }
        waitUntil("the first page", 40_000) { onAllNodes(hasContentDescription("Page 1")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ComposeUiTest.tipShown() = onAllNodes(hasText("Inserted")).fetchSemanticsNodes().isNotEmpty()

    // A mouse resting on the changed text shows what the change is; leaving the page takes it away.
    @Test fun aRestingMouseShowsTheChange() = runComposeUiTest {
        openTracked()
        val page = onAllNodes(hasContentDescription("Page 1")).onFirst()
        page.performMouseInput { moveTo(center) }
        waitUntil("the tip", 10_000) { tipShown() }
        page.performMouseInput { moveTo(androidx.compose.ui.geometry.Offset(-20f, -20f)) }
        waitUntil("the tip to go when the mouse leaves the page", 5_000) { !tipShown() }
    }
}
