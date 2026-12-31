@file:OptIn(ExperimentalForeignApi::class)

package com.appthere.loki.kit

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.UIKit.UIPasteboard
import platform.UIKit.UIPrintInfo
import platform.UIKit.UIPrintInfoOutputType
import platform.UIKit.UIPrintInteractionController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

actual fun rgbaToImageBitmap(width: Int, height: Int, rgba: ByteArray): ImageBitmap =
    Image.makeRaster(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL), rgba, width * RGBA_BYTES).toComposeImageBitmap()

/** A new file per job: the print sheet reads it after printPdf returns, so a later job must not overwrite it. */
actual fun printJobPath(): String = (stagingDir("print") ?: NSTemporaryDirectory().trimEnd('/')) + "/job.pdf"

actual fun printPdf(path: String, jobName: String): String? {
    if (!NSFileManager.defaultManager.fileExistsAtPath(path)) return "The document was not exported for printing"
    val url = NSURL.fileURLWithPath(path)
    if (!UIPrintInteractionController.canPrintURL(url)) return "This device cannot print the document"
    dispatch_async(dispatch_get_main_queue()) {
        val controller = UIPrintInteractionController.sharedPrintController
        controller.printInfo = UIPrintInfo.printInfo().apply {
            this.jobName = jobName
            outputType = UIPrintInfoOutputType.UIPrintInfoOutputGeneral
        }
        controller.printingItem = url
        controller.presentAnimated(true, completionHandler = null)
    }
    return null
}

actual fun clipboardText(): String? = onMain { UIPasteboard.generalPasteboard.string }?.ifEmpty { null }

// Plain text only here for now (#138 in Loki Text).
actual fun clipboardContent(): ClipContent? = clipboardText()?.let { ClipContent(it) }

actual fun setClipboardContent(content: ClipContent) = setClipboardText(content.text)

actual fun setClipboardText(text: String) {
    onMain { UIPasteboard.generalPasteboard.string = text }
}
