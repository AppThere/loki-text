package com.appthere.loki.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A window the system brings back after ending the app opens the document it had last. */
@OptIn(ExperimentalTestApi::class)
class RestoredDocumentTest {
    @Test fun theLastDocumentWinsOverTheOneTheWindowWasOpenedWith() {
        assertEquals("/saved-as.docx", restoredDocument("/saved-as.docx", "/first.docx"))
        assertEquals("/first.docx", restoredDocument(null, "/first.docx"), "a new window")
        assertNull(restoredDocument("", "/first.docx"), "it had moved on to a document with no file")
        assertNull(restoredDocument(null, null))
    }

    internal class Window : WindowHost {
        val told = mutableListOf<String?>()
        override fun setDocument(path: String?) { told += path }
        override fun setFullScreen(on: Boolean) {}
        override fun others(): List<OpenWindow> = emptyList()
        override fun focus(id: Int) {}
        override fun setTitle(title: String) {}
        override fun arrangeAll(): String? = null
        override fun sideBySide(other: Int, on: Boolean): String? = null
        override fun setSyncScroll(on: Boolean) {}
        override fun scrolled(fraction: Float) {}
        override val followScroll: Float? get() = null
    }

    // "No document" said before the file has opened would be what a window ended right then came back with.
    @Test fun theWindowIsToldItsDocumentAndNeverNoneOnTheWayThere() = runComposeUiTest {
        val file = File.createTempFile("loki-restored-", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { it.execute("file.saveAs", buildJsonObject { put("path", file.path) }) }
        val window = Window()
        setContent { Box(Modifier.size(1000.dp, 700.dp)) { App(initialPath = file.path, windowHost = window) } }
        waitUntil("the document", 40_000) { window.told.lastOrNull() == file.path }
        waitForIdle()
        assertEquals(listOf<String?>(file.path), window.told.distinct())
    }
}
