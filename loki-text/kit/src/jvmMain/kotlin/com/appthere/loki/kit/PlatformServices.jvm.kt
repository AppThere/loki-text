package com.appthere.loki.kit

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.EventQueue
import java.awt.HeadlessException
import java.awt.Toolkit
import java.awt.print.PageFormat
import java.awt.print.Pageable
import java.awt.print.Paper
import java.awt.print.Printable
import java.awt.print.PrinterAbortException
import java.awt.print.PrinterException
import java.awt.print.PrinterJob
import javax.print.attribute.HashPrintRequestAttributeSet
import javax.print.attribute.PrintRequestAttributeSet
import javax.print.attribute.standard.DialogTypeSelection
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.printing.PDFPageable
import org.apache.pdfbox.printing.PDFPrintable
import org.apache.pdfbox.printing.Scaling
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/** Degrees a page turns to swap its width and height. */
private const val HALF_TURN = 180

actual fun rgbaToImageBitmap(width: Int, height: Int, rgba: ByteArray): ImageBitmap =
    Image.makeRaster(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL), rgba, width * RGBA_BYTES).toComposeImageBitmap()

actual fun printJobPath(): String = java.nio.file.Files.createTempFile("loki-print-", ".pdf").toFile().apply { deleteOnExit() }.path

actual fun printPdf(path: String, jobName: String): String? {
    val file = File(path)
    if (!file.isFile) return tr("The document was not exported for printing")
    // The system's print dialog chooses the printer and its settings.
    if (PrinterJob.lookupPrintServices().isNotEmpty()) return printThroughDialog(file, jobName, PrinterJob.getPrinterJob())
    return openToPrint(file)
}

/** Prints [file], a PDF, on the printer chosen in [job]'s dialog. The message says what went wrong; cancelling is not wrong. */
internal fun printThroughDialog(file: File, jobName: String, job: PrinterJob): String? = try {
    Loader.loadPDF(file).use { document ->
        job.jobName = jobName
        // For the dialog's page count and range; what is printed is laid out for the paper chosen there.
        job.setPageable(PDFPageable(document))
        val chosen = dialogSettings()
        if (onUiThread { job.printDialog(chosen) }) {
            job.setPageable(FittedPages(document, job.getPageFormat(chosen).paper))
            job.print(chosen)
        }
    }
    null
} catch (_: PrinterAbortException) {
    // Cancelled while printing, which is not a failure.
    null
} catch (e: PrinterException) {
    couldNotPrint(e)
} catch (e: IOException) {
    // The PDF could not be read.
    couldNotPrint(e)
} catch (e: HeadlessException) {
    couldNotPrint(e)
}

/** Where the print dialog leaves what was chosen. Windows and macOS are asked for their own dialog, not Java's. */
private fun dialogSettings(): PrintRequestAttributeSet = HashPrintRequestAttributeSet().apply {
    val os = System.getProperty("os.name").orEmpty()
    if (os.startsWith("Windows") || os.startsWith("Mac")) add(DialogTypeSelection.NATIVE)
}

/** [document]'s pages on [paper]: each at its real size, shrunk if it is larger, the paper turned for a wide page. */
private class FittedPages(private val document: PDDocument, private val paper: Paper) : Pageable {
    override fun getNumberOfPages() = document.numberOfPages

    override fun getPageFormat(pageIndex: Int): PageFormat {
        val page = document.getPage(pageIndex)
        val box = page.cropBox
        val turned = page.rotation % HALF_TURN != 0
        val wide = if (turned) box.height > box.width else box.width > box.height
        return PageFormat().also { format ->
            val whole = paper.clone() as Paper
            // The document has its own margins, so the page is fitted to the whole sheet.
            whole.setImageableArea(0.0, 0.0, whole.width, whole.height)
            format.paper = whole
            format.orientation = if (wide) PageFormat.LANDSCAPE else PageFormat.PORTRAIT
        }
    }

    override fun getPrintable(pageIndex: Int): Printable = PDFPrintable(document, Scaling.SHRINK_TO_FIT)
}

/** The dialog is a window, so it is opened where windows are: on the UI thread, waiting for the answer. */
private fun <T> onUiThread(block: () -> T): T {
    if (EventQueue.isDispatchThread()) return block()
    var result: Result<T>? = null
    EventQueue.invokeAndWait { result = runCatching(block) }
    // invokeAndWait returns once the block has run, so result is set.
    return checkNotNull(result) { "The UI thread didn't run the block" }.getOrThrow()
}

private fun couldNotPrint(e: Exception) = trf("Could not print: {why}", "why" to (e.message ?: e::class.simpleName.orEmpty()))

/** With no printer set up there is no dialog to show: the PDF is handed to the system instead. */
private fun openToPrint(file: File): String? {
    if (!java.awt.Desktop.isDesktopSupported()) return tr("This system has no print handler")
    val desktop = java.awt.Desktop.getDesktop()
    return try {
        when {
            desktop.isSupported(java.awt.Desktop.Action.PRINT) -> desktop.print(file)
            // Many systems only open a PDF; its viewer has the print dialog.
            desktop.isSupported(java.awt.Desktop.Action.OPEN) -> desktop.open(file)
            else -> return tr("This system has no print handler")
        }
        null
    } catch (e: IOException) {
        // No application is set up to print or open a PDF.
        couldNotPrint(e)
    } catch (e: SecurityException) {
        couldNotPrint(e)
    }
}

actual fun clipboardText(): String? = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
}.getOrNull()

actual fun setClipboardText(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}

actual fun clipboardContent(): ClipContent? = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.getContents(null)?.let(::contentOf)
}.getOrNull()

actual fun setClipboardContent(content: ClipContent) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(transferableOf(content), null) }
}

private val HTML = DataFlavor("text/html;class=java.lang.String")
// RTF is bytes to other programs, not a Java string.
private val RTF = DataFlavor("text/rtf;class=java.io.InputStream")

/** [content] as AWT offers it to other programs: text, and HTML and RTF when it has them. */
internal fun transferableOf(content: ClipContent): Transferable {
    val offered = buildMap<DataFlavor, () -> Any> {
        put(DataFlavor.stringFlavor) { content.text }
        content.html?.takeIf { it.isNotEmpty() }?.let { put(HTML) { it } }
        content.rtf?.takeIf { it.isNotEmpty() }?.let { put(RTF) { ByteArrayInputStream(it.encodeToByteArray()) } }
    }
    return object : Transferable {
        override fun getTransferDataFlavors() = offered.keys.toTypedArray()
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor in offered
        override fun getTransferData(flavor: DataFlavor): Any = offered[flavor]?.invoke() ?: throw UnsupportedFlavorException(flavor)
    }
}

/** What [offered] holds of text, HTML and RTF; null for none of them. A form that can't be read counts as absent. */
internal fun contentOf(offered: Transferable): ClipContent? {
    // Found by type and Java class, not by the whole flavor: another program's text/html comes with parameters of its
    // own (which part of the page it is), so it never equals ours. The whole document is preferred to a part.
    fun read(like: DataFlavor): Any? {
        val found = offered.transferDataFlavors.filter { it.isMimeTypeEqual(like) && it.representationClass == like.representationClass }
        val flavor = found.firstOrNull { it.getParameter("document") == "all" } ?: found.firstOrNull() ?: return null
        return runCatching { offered.getTransferData(flavor) }.getOrNull()
    }
    val text = read(DataFlavor.stringFlavor) as? String ?: ""
    val html = (read(HTML) as? String)?.removePrefix("\uFEFF")?.ifEmpty { null }
    val rtf = (read(RTF) as? InputStream)?.use { it.readBytes().decodeToString() }?.ifEmpty { null }
    return if (text.isEmpty() && html == null && rtf == null) null else ClipContent(text, html, rtf)
}
