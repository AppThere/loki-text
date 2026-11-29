package com.appthere.loki.text

import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class KeptViewEngineTest {
    private fun Engine.shown(local: Set<PaneKind>) = KeptView.of(parseViewState(execute("view.state")), local)

    private val everyPane = PaneKind.entries.toSet()
    private val local = everyPane.filter { it.flag == null }.toSet()

    // Every kept value goes into a fresh engine and reads back as it was: a command or a name that didn't take would show.
    @Test fun aKeptViewIsPutBackIntoAFreshEngine() {
        for (view in listOf(
            KeptView("web", false, 1.5f, "", ruler = false, gridlines = true, darkPages = true, navPane = true, panes = everyPane),
            KeptView(mode = "outline", fit = "pageWidth"),
            KeptView(readMode = true, zoom = 0.75f),
            KeptView(mode = "draft", fit = "multiplePages"),
        )) {
            Engine().use { engine ->
                engine.applyView(view)
                assertEquals(view, engine.shown(view.panes.filter { it.flag == null }.toSet()))
                assertEquals(emptyList(), engine.uiRequests(), "putting a view back asks the window for nothing")
            }
        }
    }

    @Test fun aDocumentsOwnZoomStillWinsOverTheKeptOne() {
        val file = File.createTempFile("loki-zoomed-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { engine ->
            engine.execute("view.zoom", buildJsonObject { put("value", 200) })
            engine.insertText("Saved at 200%.")
            engine.execute("file.saveAs", buildJsonObject { put("path", file.path) })
        }
        Engine().use { engine ->
            engine.applyView(KeptView(zoom = 1.25f, gridlines = true))
            engine.execute("file.open", buildJsonObject { put("path", file.path) })
            assertEquals(KeptView(zoom = 2f, gridlines = true), engine.shown(emptySet()))
        }
    }
}
