@file:OptIn(ExperimentalForeignApi::class)

package com.appthere.loki.text

import androidx.compose.ui.window.ComposeUIViewController
import com.appthere.loki.kit.awaitOnMain
import com.appthere.loki.kit.ensureDir
import com.appthere.loki.kit.pickedFileNotReady
import com.appthere.loki.kit.stagingDir
import com.appthere.loki.kit.topController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject

/** Called from the Xcode host app (`iosApp/`): the whole app, opening on the start screen. */
fun MainViewController(): UIViewController = ComposeUIViewController { App(startScreen = true) }

/** UIKit holds a picker's delegate weakly, so the one in use is kept here until the picker closes. */
private var livePicker: PickerDelegate? = null

private class PickerDelegate(private val done: (NSURL?) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        finish(didPickDocumentsAtURLs.firstOrNull() as? NSURL)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = finish(null)

    fun cancelled() = finish(null)

    private fun finish(url: NSURL?) {
        livePicker = null
        done(url)
    }
}

/** Shows [picker] and waits for the document the user chose; null when cancelled or with nothing to present from. */
private fun present(picker: () -> UIDocumentPickerViewController): NSURL? = awaitOnMain<NSURL?> { done ->
    val from = topController() ?: return@awaitOnMain done(null)
    val p = picker()
    val delegate = PickerDelegate(done)
    livePicker = delegate
    p.delegate = delegate
    // UIKit refuses a presentation without calling the delegate (the controller is mid-dismissal, say); waiting would never end.
    // UIKit sets this at once for a presentation it accepts.
    from.presentViewController(p, animated = true, completion = null)
    if (p.presentingViewController == null) delegate.cancelled()
}

/** Reads or writes [url] inside its security scope (a document outside the app's sandbox needs one). */
internal fun <T> scoped(url: NSURL, block: () -> T): T {
    val opened = url.startAccessingSecurityScopedResource()
    try {
        return block()
    } finally {
        if (opened) url.stopAccessingSecurityScopedResource()
    }
}

/**
 * Open gives the engine the app's copy of the chosen document, and Save As has the user choose a place first (a
 * placeholder is moved there), then gives a path that [publishFile] copies to that place once the engine has written it
 * (see `UsersFiles.ios.kt`). Blocks until the picker closes; call off the main thread.
 */
actual fun pickFile(save: Boolean, suggestedName: String, failed: (String) -> Unit): String? =
    if (save) pickSave(suggestedName) { failed(pickedFileNotReady(true)) } else pickOpen { failed(pickedFileNotReady(false)) }

private fun pickOpen(failed: () -> Unit): String? {
    val url = present { UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeItem), asCopy = false) } ?: return null
    return stage(url) ?: run {
        failed()
        null
    }
}

/** [failed] is told when there is nowhere to put what is to be saved: not when the person closes the picker. */
private fun pickSave(suggestedName: String, failed: () -> Unit): String? {
    fun cannot(): String? {
        failed()
        return null
    }
    val name = safeName(suggestedName, "Untitled.docx")
    val dir = stagingDir("save") ?: return cannot()
    // The export picker moves an existing file, so it is given an empty one of the right name to place.
    val placeholder = "$dir/placeholder/$name"
    val fm = NSFileManager.defaultManager
    if (!ensureDir("$dir/placeholder")) return cannot()
    if (!fm.createFileAtPath(placeholder, contents = null, attributes = null)) return cannot()
    val dest = present { UIDocumentPickerViewController(forExportingURLs = listOf(NSURL.fileURLWithPath(placeholder)), asCopy = false) }
        ?: return null
    return stageForSave(dest, safeName(dest.lastPathComponent, name)) ?: cannot()
}

actual fun previewFontFamily(identity: String, bytes: ByteArray): androidx.compose.ui.text.font.FontFamily? =
    runCatching { androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.platform.Font(identity, bytes)) }.getOrNull()
