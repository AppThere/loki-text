package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.isSelected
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
        for (p in NUMBERINGS) {
            engine.execute("para.numbering", buildJsonObject { put("kind", p.kind) })
            assertEquals(p.kind, numberingPreset(engine.execute("list.get")), p.label)
        }
    }

    @Test fun aListNoPresetMakesIsNoneOfThem() = Engine().use { engine ->
        engine.insertText("An item")
        engine.execute("para.bullets")
        assertNull(numberingPreset(engine.execute("list.get")), "bullets")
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
        // Ticked where it can be seen, and selected where a screen reader reads it.
        waitUntil("the a. b. c. preset ticked", 20_000) { onAllNodes(hasText("✓ a. b. c.") and isSelected()).fetchSemanticsNodes().isNotEmpty() }
        val presets = NUMBERINGS.map { it.label }
        val selected = onAllNodes(isSelected()).fetchSemanticsNodes().flatMap { it.config.getOrElse(SemanticsProperties.Text) { emptyList() } }.map { it.text }
        assertEquals(listOf("✓ a. b. c."), selected.filter { t -> presets.any { t.endsWith(it) } }, "one preset ticked")
    }
}
