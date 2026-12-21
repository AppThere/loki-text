package com.appthere.loki.kit

import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a desktop copy offers other programs, and what is read back from what they offer. */
class ClipboardFlavorsTest {
    private val content = ClipContent("Bold words", "<p><b>Bold</b> words</p>", "{\\rtf1 {\\b Bold} words}")

    @Test fun aCopyOffersTheSameContentAsTextHtmlAndRtf() {
        val offered = transferableOf(content)
        assertEquals("Bold words", offered.getTransferData(DataFlavor.stringFlavor))
        val types = offered.transferDataFlavors.map { it.primaryType + "/" + it.subType }.toSet()
        assertTrue("text/html" in types && "text/rtf" in types, "$types")
        val back = contentOf(offered)!!
        assertEquals(Triple(content.text, content.html, content.rtf), Triple(back.text, back.html, back.rtf))
    }

    @Test fun plainTextFromAnotherProgramHasNoFormatting() {
        val back = contentOf(StringSelection("just words"))!!
        assertEquals("just words", back.text)
        assertNull(back.html)
        assertNull(back.rtf)
    }

    @Test fun aCopyWithoutFormattingOffersOnlyText() {
        assertEquals(listOf(DataFlavor.stringFlavor), transferableOf(ClipContent("words")).transferDataFlavors.toList())
    }

    // What Java offers for a browser's HTML on Linux: text/html that also says which part of the page it is.
    @Test fun htmlFromAnotherProgramIsReadWhateverElseItsFlavorSays() {
        val theirs = DataFlavor("text/html;document=all;class=java.lang.String")
        val offered = object : Transferable {
            override fun getTransferDataFlavors() = arrayOf(theirs)
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor.mimeType == theirs.mimeType
            override fun getTransferData(flavor: DataFlavor): Any =
                if (isDataFlavorSupported(flavor)) "<b>words</b>" else throw UnsupportedFlavorException(flavor)
        }
        assertEquals("<b>words</b>", contentOf(offered)?.html)
    }
}
