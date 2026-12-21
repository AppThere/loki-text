package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.displayShortcut
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertTrue

/** The File menu names each command's key as the engine has it. */
@OptIn(ExperimentalTestApi::class)
class FileMenuKeysTest {
    private val keys: Map<String, String> = Engine().use { engine ->
        (engine.commands() as JsonArray).associate {
            it.jsonObject["id"]!!.jsonPrimitive.content to it.jsonObject["shortcut"]?.jsonPrimitive?.content.orEmpty()
        }
    }

    @Test fun theFileMenusKeysAreTheEngines() = runComposeUiTest {
        setContent { Box(Modifier.size(1000.dp, 900.dp)) { App() } }
        waitUntil("the menu button", 40_000) { onAllNodes(hasContentDescriptionExactly("Menu")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("Menu").performClick()
        // Save As is the one that had none, though the engine gives it a key.
        for ((id, label) in listOf("file.new" to "New", "file.saveAs" to "Save As…", "file.print" to "Print…")) {
            val key = displayShortcut(keys.getValue(id))
            assertTrue(key.isNotEmpty(), id)
            waitUntil("$label to show $key", 40_000) {
                onAllNodes(hasClickAction() and hasText(label) and hasText(key)).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }
}
