@file:OptIn(ExperimentalForeignApi::class)

package com.appthere.loki.kit

import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSMutableData
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.appendBytes
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.writeToURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.posix.memcpy

// The person's files on iOS: the picker hands out URLs that may lie outside the app, so the engine works on the app's
// copies, by the rules of `docs/saving.md` (see [Staging]). A document is known by its URL, and its bookmark is what
// lets a later run reach it again.

actual fun usersFiles(config: FilesConfig): UsersFiles = IosFiles(config)

/** Application Support, created on first use: iOS doesn't make it until an app asks. Null when it can't be had. */
fun applicationSupportDir(): String? {
    val dir = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String ?: return null
    return dir.takeIf { ensureDir(it) }
}

/** Reads or writes [url] inside its security scope (a document outside the app's sandbox needs one). */
fun <T> scoped(url: NSURL, block: () -> T): T {
    val opened = url.startAccessingSecurityScopedResource()
    try {
        return block()
    } finally {
        if (opened) url.stopAccessingSecurityScopedResource()
    }
}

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

/** Shows [picker] and waits for the document the person chose; null when cancelled or with nothing to present from. */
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

private fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

private class BytesInput(private val all: ByteArray) : ByteInput() {
    private var at = 0

    override fun read(): Int = if (at >= all.size) -1 else all[at++].toInt() and BYTE_MASK

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (at >= all.size) return -1
        val n = minOf(len, all.size - at)
        all.copyInto(b, off, at, at + n)
        at += n
        return n
    }
}

/** Gathers what is written and puts it in the file on closing, which is where a failure shows. */
private class UrlOutput(private val url: NSURL) : ByteOutput() {
    private val data = NSMutableData()
    private var open = true

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len > 0) b.usePinned { data.appendBytes(it.addressOf(off), len.convert()) }
    }

    override fun close() {
        if (!open) return
        open = false
        // Not atomically: that needs a temporary file beside the document, which a provider may refuse.
        check(scoped(url) { data.writeToURL(url, atomically = false) }) { "couldn't write the file" }
    }
}

/** The person's document at [url], as [Staging] reads and writes it; one that can't be reached gives neither. */
private class UrlTarget(private val url: NSURL?) : CopyTarget {
    override fun read(): ByteInput? =
        url?.let { scoped(it) { NSData.dataWithContentsOfURL(it) } }?.let { BytesInput(it.toByteArray()) }

    override fun overwrite(): ByteOutput? = url?.let { UrlOutput(it) }
}

/**
 * iOS's files. Open gives the engine the app's copy of the chosen document, and Save As has the person choose a place
 * first (a placeholder is moved there), then gives a path that [publish] copies to that place once the engine has
 * written it. The copies are in Application Support, which iOS doesn't clear as it may the temporary directory.
 */
class IosFiles(private val config: FilesConfig) : UsersFiles {
    private val bookmarksKey = "${config.id}.bookmarks"

    /** The documents picked in this run, by source: these URLs hold the access the picker gave. */
    private val picked = mutableMapOf<String, NSURL>()

    /** Guards [picked] and the stored bookmarks: pickers and saves run on several threads. */
    private val sourcesLock = Lock()

    private val staging: Staging? by lazy {
        val dir = applicationSupportDir() ?: return@lazy null
        val temp = NSTemporaryDirectory()
        val copies = "$dir/documents"
        val backups = "$dir/save-backups"
        for (folder in listOf(copies, backups)) {
            if (ensureDir(folder)) NSURL.fileURLWithPath(folder).setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
        }
        // Earlier builds staged in the temporary directory: a path from there is a copy whose link is gone.
        Staging(LocalFile(copies), listOf(LocalFile("${temp}open"), LocalFile("${temp}save")), LocalFile(backups))
            .also { made -> dispatch_async(dispatch_get_global_queue(0.convert(), 0.convert())) { made.tidy(nowMillis()) } }
    }

    private fun bookmarks(): Map<Any?, *> = NSUserDefaults.standardUserDefaults.dictionaryForKey(bookmarksKey).orEmpty()

    /** Stores a bookmark of [url], where the document [source] is. */
    private fun keepBookmark(source: String, url: NSURL) {
        // A document outside the app gives a bookmark only while its scope is open.
        val mark = scoped(url) { url.bookmarkDataWithOptions(0u, includingResourceValuesForKeys = null, relativeToURL = null, error = null) }
            ?: return
        sourcesLock.held { NSUserDefaults.standardUserDefaults.setObject(bookmarks() + (source to mark), forKey = bookmarksKey) }
    }

    /** Remembers the picked document at [url] and answers what it is known by. */
    private fun remember(url: NSURL): String? {
        val source = url.absoluteString ?: return null
        sourcesLock.held { picked[source] = url }
        keepBookmark(source, url)
        return source
    }

    /** Where the document [source] is now; null when this run didn't pick it and its bookmark no longer leads to it. */
    private fun urlFor(source: String): NSURL? {
        sourcesLock.held { picked[source] }?.let { return it }
        val mark = sourcesLock.held { bookmarks()[source] as? NSData } ?: return null
        // Resolved without the lock: a slow provider must not hold up whoever else asks.
        return memScoped {
            val stale = alloc<BooleanVar>()
            val url = NSURL.URLByResolvingBookmarkData(mark, options = 0u, relativeToURL = null, bookmarkDataIsStale = stale.ptr, error = null)
            // A moved or renamed document needs a new bookmark. It stays known by the same source, as its copies are.
            if (url != null && stale.value) keepBookmark(source, url)
            url
        }
    }

    /** A path the engine can open for the document [source]: its unsent version, or the file as it is now. */
    private fun openCopy(source: String): String? {
        val url = urlFor(source)
        val name = safeName((url ?: NSURL.URLWithString(source))?.lastPathComponent, config.unnamed)
        return staging?.open(source, name) { UrlTarget(url).read() }?.getPath()
    }

    /** Can [source] be opened: it has an unsent version here, or its file can still be found. */
    private fun sourceAvailable(source: String): Boolean = staging?.hasUnsent(source) == true || urlFor(source) != null

    /** Blocks until the picker closes; call off the main thread. */
    override fun pick(save: Boolean, suggestedName: String, failed: (String) -> Unit): String? =
        if (save) pickSave(suggestedName) { failed(pickedFileNotReady(true)) } else pickOpen { failed(pickedFileNotReady(false)) }

    private fun pickOpen(failed: () -> Unit): String? {
        val url = present { UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeItem), asCopy = false) } ?: return null
        return remember(url)?.let(::openCopy) ?: run {
            failed()
            null
        }
    }

    /** [failed] is told when there is nowhere to put what is to be saved: not when the person closes the picker. */
    private fun pickSave(suggestedName: String, failed: () -> Unit): String? {
        val name = safeName(suggestedName, config.defaultName)
        val placeholder = placeholderFor(name)
        if (placeholder == null) {
            failed()
            return null
        }
        val dest = present { UIDocumentPickerViewController(forExportingURLs = listOf(NSURL.fileURLWithPath(placeholder)), asCopy = false) }
            ?: return null
        val path = remember(dest)?.let { source -> staging?.forSave(source, safeName(dest.lastPathComponent, name))?.getPath() }
        if (path == null) failed()
        return path
    }

    /** The export picker moves an existing file, so it is given an empty one named [name] to place; null when there is nowhere to make one. */
    private fun placeholderFor(name: String): String? {
        val dir = stagingDir("save") ?: return null
        val placeholder = "$dir/placeholder/$name"
        val made = ensureDir("$dir/placeholder") && NSFileManager.defaultManager.createFileAtPath(placeholder, contents = null, attributes = null)
        return placeholder.takeIf { made }
    }

    override fun source(path: String): String? = staging?.sourceOf(path)

    override fun isUnsent(path: String): Boolean = staging?.isUnsent(path) == true

    override fun prepare(path: String): (() -> Unit)? = staging?.let { it.prepare(path) }

    override fun discard(path: String) { staging?.discard(path) }

    override fun currentCopy(path: String): String? {
        val source = staging?.sourceOf(path) ?: return path
        return openCopy(source)
    }

    override fun available(r: RecentDocument): Boolean =
        r.uri?.let(::sourceAvailable) ?: NSFileManager.defaultManager.fileExistsAtPath(r.path)

    /** A document picked from outside the app that can't be read gets no older copy in its place. */
    override fun reopen(r: RecentDocument): String? {
        val source = r.uri ?: return r.path.takeIf { NSFileManager.defaultManager.fileExistsAtPath(it) }
        return openCopy(source)
    }

    /** Copies a document the engine wrote to a staged path over to the file the person picked, and checks that it got there. */
    override fun publish(path: String, document: Boolean): String? {
        val copies = staging ?: return fileKeptAsItWas()
        val source = copies.sourceOf(path)
        val url = source?.let(::urlFor)
        return when (copies.publish(path, document) { UrlTarget(url) }) {
            PublishResult.Done -> null
            PublishResult.LinkLost -> config.linkLost()
            // Trying again can't help a file the app can no longer find: the person has to choose it again.
            PublishResult.EarlierVersionKept -> if (url == null) config.accessLost() else fileKeptAsItWas()
            PublishResult.FileMayBeDamaged -> fileMayBeDamaged()
        }
    }
}
