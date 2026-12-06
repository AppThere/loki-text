package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import java.io.File
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The Numbering gallery knows which of its presets the caret's list is (#105), read from the engine's own lists. */
@OptIn(ExperimentalTestApi::class)
class NumberingPresetTest {
    @Test fun everyPresetIsReadBackFromItsList() = Engine().use { engine ->
        engine.insertText("An item")
        for ((label, kind) in NUMBERINGS) {
            engine.execute("para.numbering", buildJsonObject { put("kind", kind) })
            assertEquals(kind, numberingPreset(engine.execute("list.get")), label)
        }
    }

    @Test fun aListNoPresetMakesIsNoneOfThem() = Engine().use { engine ->
        engine.insertText("An item")
        engine.execute("para.bullets")
        assertNull(numberingPreset(engine.execute("list.get")), "bullets")
        assertNull(numberingPreset(null))
    }

    // In the app: with the caret in an a. b. c. list, the Numbering menu ticks that preset, and only it.
    @Test fun theGalleryTicksTheCaretsPreset() = runComposeUiTest {
        val file = File.createTempFile("loki-lettered-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { engine ->
            engine.insertText("An item")
            engine.execute("para.numbering", buildJsonObject { put("kind", "lowerLetterDot") })
            engine.execute("file.saveAs", buildJsonObject { put("path", file.path) })
        }
        setContent { Box(Modifier.size(1400.dp, 800.dp)) { App(initialPath = file.path) } }
        waitUntil("the Numbering menu button", 40_000) { onAllNodes(hasContentDescription("Numbering options") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasContentDescription("Numbering options") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        waitUntil("the a. b. c. preset ticked", 20_000) { onAllNodes(hasText("✓ a. b. c.")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, onAllNodes(hasText("✓", substring = true)).fetchSemanticsNodes().size, "one preset ticked")
    }
}
