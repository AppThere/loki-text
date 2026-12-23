package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test

/** File › Options › Advanced's "Use the Insert key to switch to overtype", as a person uses it. */
@OptIn(ExperimentalTestApi::class)
class InsertKeyTest {
    private val insertOption = "Use the Insert key to switch to overtype"

    private fun ComposeUiTest.openAdvancedOptions() {
        onNodeWithContentDescription("Menu").performClick()
        waitForIdle()
        onAllNodes(hasText("Options…") and hasClickAction()).onFirst().performScrollTo().performClick()
        waitUntil("Options", 40_000) { onAllNodesWithText("Advanced").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Advanced").performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.checkbox(label: String) = onNode(isToggleable() and hasText(label))

    private fun isChecked(on: Boolean) =
        SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, if (on) ToggleableState.On else ToggleableState.Off)

    private fun ComposeUiTest.pressInsertOnThePage() {
        onNode(hasContentDescriptionExactly("Page 1"), useUnmergedTree = true).performMouseInput { click(Offset(200f, 200f)) }
        waitForIdle()
        onAllNodes(isFocused()).onFirst().performKeyInput { pressKey(Key.Insert) }
        waitForIdle()
    }

    @Test fun withTheOptionOnInsertSwitchesOvertypeOnAndOff() = runComposeUiTest {
        val file = File.createTempFile("loki-insert-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { it.execute("file.saveAs", buildJsonObject { put("path", file.path) }) }
        setContent { Box(Modifier.size(1000.dp, 700.dp)) { App(initialPath = file.path) } }
        waitUntil("the document", 40_000) {
            onAllNodes(hasContentDescriptionExactly("Page 1"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

        openAdvancedOptions()
        checkbox(insertOption).performScrollTo().performClick()
        onNodeWithText("OK").performClick()
        waitForIdle()

        for (on in listOf(true, false)) {
            pressInsertOnThePage()
            openAdvancedOptions()
            checkbox("Overtype mode").performScrollTo().assert(isChecked(on))
            onNodeWithText("Close").performClick()
            waitForIdle()
        }
    }
}
