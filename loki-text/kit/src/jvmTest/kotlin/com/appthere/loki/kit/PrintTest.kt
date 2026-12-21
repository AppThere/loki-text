package com.appthere.loki.kit

import java.awt.print.PageFormat
import java.awt.print.Pageable
import java.awt.print.Printable
import java.awt.print.PrinterException
import java.awt.print.PrinterJob
import java.io.File
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Desktop printing goes through the system's print dialog. The job here stands in for the dialog and the printer. */
class PrintTest {
    private class Job(val accept: Boolean, val failure: String? = null) : PrinterJob() {
        var given: Pageable? = null
        var title = ""
        var printedPages: Int? = null
        override fun printDialog() = accept
        override fun setPageable(document: Pageable) { given = document }
        override fun setJobName(jobName: String) { title = jobName }
        override fun getJobName() = title
        override fun print() {
            failure?.let { throw PrinterException(it) }
            printedPages = given?.numberOfPages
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
        val message = printThroughDialog(pdf(1), "Report", Job(accept = true, failure = "out of paper"))
        assertNotNull(message)
        assert("out of paper" in message) { message }
    }

    @Test fun aFileThatCannotBeReadIsReportedBeforeAnyDialog() {
        val bad = File.createTempFile("loki-print-test-", ".pdf").apply { deleteOnExit(); writeText("not a PDF") }
        assertNotNull(printThroughDialog(bad, "Report", Job(accept = true)))
    }
}
