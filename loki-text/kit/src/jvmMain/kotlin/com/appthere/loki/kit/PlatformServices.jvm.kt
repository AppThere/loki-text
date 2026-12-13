package com.appthere.loki.kit

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

actual fun rgbaToImageBitmap(width: Int, height: Int, rgba: ByteArray): ImageBitmap =
    Image.makeRaster(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL), rgba, width * 4).toComposeImageBitmap()

actual fun printJobPath(): String = java.nio.file.Files.createTempFile("loki-print-", ".pdf").toFile().apply { deleteOnExit() }.path

actual fun printPdf(path: String, jobName: String): String? {
    val file = java.io.File(path)
    if (!file.isFile) return tr("The document was not exported for printing")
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
    } catch (e: Exception) {
        trf("Could not print: {why}", "why" to (e.message ?: e::class.simpleName.orEmpty()))
    }
}

actual fun clipboardText(): String? = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
}.getOrNull()

actual fun setClipboardText(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}
