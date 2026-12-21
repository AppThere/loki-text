package com.appthere.loki.kit

import java.awt.Color
import java.awt.Rectangle
import java.awt.image.BufferedImage
import java.awt.print.PageFormat
import java.awt.print.Pageable
import java.awt.print.Paper
import java.awt.print.Printable
import java.awt.print.PrinterAbortException
import java.awt.print.PrinterException
import java.awt.print.PrinterJob
import java.io.File
import javax.print.attribute.PrintRequestAttributeSet
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Desktop printing goes through the system's print dialog. The job here stands in for the dialog and the printer. */
class PrintTest {
    private class Job(val accept: Boolean, val failure: PrinterException? = null) : PrinterJob() {
        var asked = false
        var given: Pageable? = null
        var title = ""
        var printedPages: Int? = null
        var onPrint: (Pageable) -> Unit = {}
        // The paper chosen in the dialog; US Letter unless a test says otherwise.
        var paper = Paper().apply { setSize(612.0, 792.0) }
        override fun printDialog(attributes: PrintRequestAttributeSet): Boolean { asked = true; return accept }
        override fun getPageFormat(attributes: PrintRequestAttributeSet) = PageFormat().also { it.paper = this.paper }
        override fun print(attributes: PrintRequestAttributeSet) = print()
        override fun printDialog() = error("the settings chosen would be lost")
        override fun setPageable(document: Pageable) { given = document }
        override fun setJobName(jobName: String) { title = jobName }
        override fun getJobName() = title
        override fun print() {
            failure?.let { throw it }
            printedPages = given?.numberOfPages
            given?.let(onPrint)
        }
        override fun setPrintable(painter: Printable) = error("unused")
        override fun setPrintable(painter: Printable, format: PageFormat) = error("unused")
        override fun pageDialog(page: PageFormat) = error("unused")
        override fun defaultPage(page: PageFormat) = error("unused")
        override fun validatePage(page: PageFormat) = error("unused")
        override fun setCopies(copies: Int) = error("unused")
        override fun getCopies() = 1
        override fun getUserName() = ""
        override fun cancel() = Unit
        override fun isCancelled() = false
    }

    private fun pdf(pages: Int): File = File.createTempFile("loki-print-test-", ".pdf").apply {
        deleteOnExit()
        PDDocument().use { d -> repeat(pages) { d.addPage(PDPage()) }; d.save(this) }
    }

    /** A one-page PDF of [size] with a black block in its bottom right corner. */
    private fun marked(size: PDRectangle): File = File.createTempFile("loki-print-test-", ".pdf").apply {
        deleteOnExit()
        PDDocument().use { d ->
            val page = PDPage(size).also(d::addPage)
            PDPageContentStream(d, page).use { it.addRect(size.width - 40, 0f, 40f, 40f); it.fill() }
            d.save(this)
        }
    }

    /** What the first sheet of [file] looks like on the job's paper, at a pixel to a point: its dark pixels' bounds. */
    private fun inkOnPaper(file: File, job: Job = Job(accept = true)): Rectangle? {
        var ink: Rectangle? = null
        job.onPrint = { pages ->
            val format = pages.getPageFormat(0)
            val sheet = BufferedImage(format.width.toInt(), format.height.toInt(), BufferedImage.TYPE_INT_RGB)
            val g = sheet.createGraphics()
            g.color = Color.WHITE
            g.fillRect(0, 0, sheet.width, sheet.height)
            pages.getPrintable(0).print(g, format, 0)
            g.dispose()
            for (y in 0 until sheet.height) for (x in 0 until sheet.width) {
                if (Color(sheet.getRGB(x, y)).red < 128) ink = ink?.apply { add(Rectangle(x, y, 1, 1)) } ?: Rectangle(x, y, 1, 1)
            }
        }
        assertNull(printThroughDialog(file, "Report", job))
        return ink
    }

    // A4 is longer than US Letter: at its real size the bottom of the page would fall off the sheet.
    @Test fun aPageLargerThanThePaperIsShrunkOntoIt() {
        val ink = inkOnPaper(marked(PDRectangle.A4))
        assertNotNull(ink, "the block at the foot of the page is off the paper")
        assertTrue(ink.width < 40 && ink.height > 30, "the whole block, smaller: $ink")
    }

    @Test fun aPageThatFitsKeepsItsRealSize() {
        val ink = assertNotNull(inkOnPaper(marked(PDRectangle.A5)))
        assertTrue(ink.width in 39..41, "neither shrunk nor enlarged: $ink")
    }

    @Test fun aLandscapePageTurnsThePaper() {
        val ink = assertNotNull(inkOnPaper(marked(PDRectangle(792f, 612f))))
        assertTrue(ink.width in 39..41 && ink.maxX > 750, "on the sheet's long side, at its real size: $ink")
    }

    @Test fun theChosenPrinterGetsEveryPageUnderTheDocumentsName() {
        val job = Job(accept = true)
        assertNull(printThroughDialog(pdf(3), "Report", job))
        assertEquals(3, job.printedPages)
        assertEquals("Report", job.title)
    }

    @Test fun cancellingTheDialogPrintsNothingAndIsNoError() {
        val job = Job(accept = false)
        assertNull(printThroughDialog(pdf(1), "Report", job))
        assertNull(job.printedPages)
    }

    @Test fun aPrinterThatRefusesTheJobIsReported() {
        val message = printThroughDialog(pdf(1), "Report", Job(accept = true, failure = PrinterException("out of paper")))
        assertNotNull(message)
        assert("out of paper" in message) { message }
    }

    // Stopping the job while it is being sent, from the system's own progress or save box, is a cancel too.
    @Test fun aJobStoppedWhileBeingSentIsNoError() {
        assertNull(printThroughDialog(pdf(1), "Report", Job(accept = true, failure = PrinterAbortException())))
    }

    @Test fun aFileThatCannotBeReadIsReportedBeforeAnyDialog() {
        val bad = File.createTempFile("loki-print-test-", ".pdf").apply { deleteOnExit(); writeText("not a PDF") }
        val job = Job(accept = true)
        assertNotNull(printThroughDialog(bad, "Report", job))
        assertFalse(job.asked)
    }
}
