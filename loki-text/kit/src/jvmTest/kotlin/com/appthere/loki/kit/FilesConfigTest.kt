package com.appthere.loki.kit

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilesConfigTest {
    private val config = FilesConfig(
        id = "com.example.app",
        defaultName = "Book.xlsx",
        mimeTypes = mapOf("xlsx" to "sheet", "pdf" to "application/pdf"),
        linkLost = { "lost" },
        accessLost = { "denied" },
    )

    @Test
    fun a_new_file_is_typed_by_its_extension_or_as_the_apps_own() {
        assertEquals("application/pdf", config.mimeFor("Report.PDF"))
        assertEquals("sheet", config.mimeFor("Book.xlsx"))
        assertEquals("sheet", config.mimeFor("notes"), "no extension: the app's own format")
        assertEquals("sheet", config.mimeFor("song.mp3"), "a kind the app doesn't write: its own format")
        assertEquals("xlsx", config.ownExtension)
        assertEquals("Book.xlsx", config.unnamed)
    }

    @Test
    fun a_pickers_name_is_one_safe_path_segment() {
        assertEquals("Q3 report.docx", safeName("Q3 report.docx", "x"))
        assertEquals("passwd", safeName("../../etc/passwd", "x"))
        assertEquals("a_b_.txt", safeName("a:b?.txt", "x"))
        assertEquals("x", safeName(null, "x"))
        assertEquals("x", safeName("   ", "x"))
    }

    @Test
    fun the_desktop_reopens_only_a_file_that_is_there() {
        val file = File.createTempFile("loki", ".xlsx").apply { deleteOnExit() }
        val there = RecentDocument(path = file.path, openedAt = 0)
        assertTrue(DesktopFiles.available(there))
        assertEquals(file.path, DesktopFiles.reopen(there))
        val gone = RecentDocument(path = File(file.parentFile, "no-such-${System.nanoTime()}.xlsx").path, openedAt = 0)
        assertFalse(DesktopFiles.available(gone))
        assertNull(DesktopFiles.reopen(gone))
        assertEquals(file.path, DesktopFiles.destination(file.path), "a real path is its own destination")
    }
}
