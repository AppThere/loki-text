package com.appthere.loki.kit

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** An `rgba` pixel's bytes, in order. */
private const val RGBA_BYTES = 4
private const val ALPHA_BYTE = 3

/** How long a print job's file is kept, in milliseconds: an hour. */
private const val PRINT_FILE_KEEP_MS = 60L * 60 * 1000

actual fun rgbaToImageBitmap(width: Int, height: Int, rgba: ByteArray): ImageBitmap {
    val px = IntArray(width * height) { i ->
        val o = i * RGBA_BYTES
        val r = rgba[o].toInt() and CHANNEL_MASK
        val g = rgba[o + 1].toInt() and CHANNEL_MASK
        val b = rgba[o + 2].toInt() and CHANNEL_MASK
        val a = rgba[o + ALPHA_BYTE].toInt() and CHANNEL_MASK
        (a shl ALPHA_SHIFT) or (r shl RED_SHIFT) or (g shl GREEN_SHIFT) or b
    }
    return Bitmap.createBitmap(px, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** A new file per job: the print service reads it after we return, so a later job must not overwrite it. */
actual fun printJobPath(): String {
    val dir = File((HostActivity.current?.cacheDir ?: File(System.getProperty("java.io.tmpdir") ?: ".")), "print").apply { mkdirs() }
    // Spooled jobs are done with their file long before an hour has passed.
    val stale = System.currentTimeMillis() - PRINT_FILE_KEEP_MS
    dir.listFiles()?.filter { it.lastModified() < stale }?.forEach { it.delete() }
    return File(dir, "job-${System.nanoTime()}.pdf").path
}

actual fun printPdf(path: String, jobName: String): String? {
    val host = HostActivity.current ?: return tr("No window to print from")
    val file = File(path)
    if (!file.isFile) return tr("The document was not exported for printing")
    val manager = host.getSystemService(PrintManager::class.java) ?: return tr("This device has no print service")
    host.runOnUiThread { manager.print(jobName, PdfPrintAdapter(file, jobName), null) }
    return null
}

/** Feeds an already-made PDF to Android's print dialog, which handles printer choice and options. */
private class PdfPrintAdapter(private val file: File, private val name: String) : PrintDocumentAdapter() {
    override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
        if (cancel?.isCanceled == true) return callback.onLayoutCancelled()
        val info = PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build()
        callback.onLayoutFinished(info, true)
    }

    override fun onWrite(pages: Array<PageRange>, destination: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
        try {
            file.inputStream().use { input -> FileOutputStream(destination.fileDescriptor).use { input.copyTo(it) } }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: IOException) {
            callback.onWriteFailed(e.message)
        }
    }
}

private fun clipboard(): ClipboardManager? = HostActivity.current?.getSystemService(ClipboardManager::class.java)

actual fun clipboardText(): String? {
    val clip = clipboard()?.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(HostActivity.current).toString().ifEmpty { null }
}

actual fun setClipboardText(text: String) {
    val host = HostActivity.current ?: return
    // The clip's label is the app's name, which the system may show beside it.
    val label = host.applicationInfo.loadLabel(host.packageManager)
    clipboard()?.setPrimaryClip(ClipData.newPlainText(label, text))
}

// Android keeps HTML beside the text; it has no RTF.
actual fun clipboardContent(): ClipContent? {
    val clip = clipboard()?.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    val item = clip.getItemAt(0)
    val text = item.coerceToText(HostActivity.current).toString()
    val html = item.htmlText?.ifEmpty { null }
    return if (text.isEmpty() && html == null) null else ClipContent(text, html)
}

actual fun setClipboardContent(content: ClipContent) {
    val host = HostActivity.current ?: return
    val html = content.html?.ifEmpty { null } ?: return setClipboardText(content.text)
    val label = host.applicationInfo.loadLabel(host.packageManager)
    // The system refuses a clip too big to hand between apps; the text alone may still fit.
    runCatching { clipboard()?.setPrimaryClip(ClipData.newHtmlText(label, content.text, html)) }
        .onFailure { runCatching { setClipboardText(content.text) } }
}
