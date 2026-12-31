package com.appthere.loki.kit

import androidx.compose.ui.graphics.ImageBitmap

/** Bytes a pixel takes in an RGBA picture. */
internal const val RGBA_BYTES = 4

/** Turns straight-alpha RGBA into a Compose image; per platform (Skia). */
expect fun rgbaToImageBitmap(width: Int, height: Int, rgba: ByteArray): ImageBitmap

/** A fresh temporary path for the PDF that a print job sends, writable by the engine. Call off the UI thread. */
expect fun printJobPath(): String

/**
 * Hands the PDF at [path] to the platform's print service (Android's print dialog, the desktop's
 * print handler). Returns why it couldn't, or null once the job has been handed over. Call off the UI thread.
 */
expect fun printPdf(path: String, jobName: String): String?

/** The system clipboard's text, or null when it has none (or the platform has no binding yet). */
expect fun clipboardText(): String?

/** Puts [text] on the system clipboard. */
expect fun setClipboardText(text: String)

/**
 * What is on, or goes on, the system clipboard: the plain [text], and the same content as [html] and [rtf] where the
 * platform keeps them and the program that copied it offered them.
 */
class ClipContent(val text: String, val html: String? = null, val rtf: String? = null)

/** The clipboard with its formatting, or null when it holds neither text nor HTML nor RTF. */
expect fun clipboardContent(): ClipContent?

/** Puts [content] on the clipboard in every form the platform takes, plain text always among them. */
expect fun setClipboardContent(content: ClipContent)
