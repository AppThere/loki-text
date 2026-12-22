package com.appthere.loki.text

import com.appthere.loki.text.engine.PointerHit
import com.appthere.loki.text.engine.TableSpot
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tests for the upstream features added after the 22 December 2026 sync:
 * embedded file context menu/save wiring, radio-control copy confirmation helpers, and sticky highlighter drag hook.
 */
class UpstreamCommandsTest {
    @Test fun commandStateParsesRadioControlsAndEmbeddedFile() {
        val raw = Json.parseToJsonElement(
            """{
                "disabled": {},
                "on": [],
                "toggles": [],
                "contextual": ["Picture Format"],
                "hasRadioControls": true,
                "picture": {
                    "width": 120.0,
                    "height": 80.0,
                    "crop": [0.0, 0.0, 0.0, 0.0],
                    "alt": "",
                    "title": "",
                    "decorative": false,
                    "embeddedFile": {
                        "name": "budget.xlsx",
                        "part": "word/embeddings/budget.xlsx",
                        "openable": true,
                        "canOpenWith": true
                    }
                }
            }""",
        )
        val state = parseCommandState(raw)
        assertTrue(state.hasRadioControls)
        val file = state.picture?.embeddedFile
        assertNotNull(file)
        assertEquals("budget.xlsx", file.name)
        assertEquals("word/embeddings/budget.xlsx", file.part)
        assertTrue(file.openable)
        assertTrue(file.canOpenWith)
    }

    @Test fun contextMenuOffersEmbeddedFileActionsAccordingToOpenWithAvailability() {
        val data = ContextMenuData(0, 10f, 10f, null, emptyList())
        val openable = CommandState(
            emptyMap(), emptySet(),
            picture = PictureState(100f, 100f, listOf(0f, 0f, 0f, 0f), "", "", false, EmbeddedFileInfo("sheet.xlsx", "word/embeddings/sheet.xlsx", openable = true, canOpenWith = true)),
        )
        val saveOnly = CommandState(
            emptyMap(), emptySet(),
            picture = PictureState(100f, 100f, listOf(0f, 0f, 0f, 0f), "", "", false, EmbeddedFileInfo("macro.xlsm", "word/embeddings/macro.xlsm", openable = false, canOpenWith = false)),
        )
        val plain = CommandState(
            emptyMap(), emptySet(),
            picture = PictureState(100f, 100f, listOf(0f, 0f, 0f, 0f), "", "", false, null),
        )
        fun ids(state: CommandState) = contextMenuEntries(data, state).filterIsInstance<MenuEntry.Item>().flatMap { it.steps.map { c -> c.first } }
        assertTrue("app.openEmbeddedWith" in ids(openable))
        assertTrue("object.saveEmbedded" in ids(openable))
        assertFalse("app.openEmbeddedWith" in ids(saveOnly))
        assertTrue("object.saveEmbedded" in ids(saveOnly))
        assertFalse("object.saveEmbedded" in ids(plain))
    }

    @Test fun saveEmbeddedIsTreatedAsFileWritingCommand() {
        assertTrue(writesFile("object.saveEmbedded"))
    }

    @Test fun wordPackageExtensionsAreDetectedForRadioFlattening() {
        assertTrue(isWordPackageExtension(".docx"))
        assertTrue(isWordPackageExtension("DOCX"))
        assertTrue(isWordPackageExtension(".dotx"))
        assertFalse(isWordPackageExtension(".odt"))
        assertFalse(isWordPackageExtension(".rtf"))
    }

    @Test fun stickyHighlighterHookRunsAfterTextDragAndNotOnPlainClick() = runBlocking {
        var strokes = 0
        val host = object : MouseHost {
            override suspend fun probe(p: MousePress) = Probe(TableSpot(null, false), PointerHit(buildJsonObject { put("p", 0) }, null, null, null))
            override suspend fun hit(page: Int, x: Float, y: Float) = PointerHit(buildJsonObject { put("p", 0) }, null, null, null)
            override suspend fun exec(id: String, params: JsonObject): JsonElement? = null
            override suspend fun setCaret(page: Int, at: Offset, pxPerPt: Float, extend: Boolean) {}
            override fun guide(page: Int, from: Offset?, to: Offset?) {}
            override fun selecting(on: Boolean) {}
            override suspend fun selectionStrokeFinished() { strokes++ }
            override suspend fun preview(id: String, params: JsonObject) {}
            override suspend fun endPreview() {}
        }
        val press = MousePress(0, 1f, Offset(10f, 10f), clicks = 1, shift = false, ctrl = false, alt = false, reachPt = 5f)
        // Plain click without drag moves does not fire a highlight stroke.
        val emptyMoves = Channel<Offset>(Channel.CONFLATED).also { it.close() }
        with(host) { mouseGesture(press, emptyMoves) }
        assertEquals(0, strokes)
        // A drag across text fires selectionStrokeFinished once on release.
        val dragMoves = Channel<Offset>(Channel.UNLIMITED).also {
            it.trySend(Offset(40f, 10f))
            it.close()
        }
        with(host) { mouseGesture(press, dragMoves) }
        assertEquals(1, strokes)
        assertNull(parseEmbeddedFileInfo(null))
    }
}
