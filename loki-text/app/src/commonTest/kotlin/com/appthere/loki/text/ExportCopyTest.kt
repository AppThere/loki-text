package com.appthere.loki.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ExportCopyTest {
    /** The suggested name for a copy (#102) is the document's in the chosen format, and never the document's own file
     *  name, which the save flow refuses for a copy. */
    @Test
    fun aCopysSuggestedNameIsNeverTheDocumentsOwn() {
        assertEquals("Report.odt", copyName("/home/me/Report.docx", ".odt"))
        val word = copyName("/home/me/Report.docx", ".docx")
        assertNotEquals("Report.docx", word)
        assertTrue(word.startsWith("Report") && word.endsWith(".docx"), word)
        assertTrue(copyName(null, ".rtf").endsWith(".rtf"), "an untitled document still gets a name in the format")
    }
}
