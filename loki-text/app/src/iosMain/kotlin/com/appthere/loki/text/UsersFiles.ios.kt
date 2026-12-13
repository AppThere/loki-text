@file:OptIn(ExperimentalForeignApi::class)

package com.appthere.loki.text

import com.appthere.loki.kit.ByteInput
import com.appthere.loki.kit.ByteOutput
import com.appthere.loki.kit.CopyTarget
import com.appthere.loki.kit.LocalFile
import com.appthere.loki.kit.Lock
import com.appthere.loki.kit.PublishResult
import com.appthere.loki.kit.Staging
import com.appthere.loki.kit.held
import com.appthere.loki.kit.nowMillis
import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.NSData
import platform.Foundation.NSMutableData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDefaults
import platform.Foundation.appendBytes
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.writeToURL
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.posix.memcpy
import com.appthere.loki.kit.ensureDir
import com.appthere.loki.kit.fileKeptAsItWas
import com.appthere.loki.kit.fileMayBeDamaged

// The user's files on iOS: the picker hands out URLs that may lie outside the app, so the engine works on the app's
// copies, by the rules of `docs/saving.md` (see [Staging]). A document is known by its URL, and its bookmark is what
// lets a later run reach it again.

private const val BOOKMARKS = "com.appthere.loki.text.bookmarks"

/** The documents picked in this run, by source: these URLs hold the access the picker gave. */
private val picked = mutableMapOf<String, NSURL>()

/** Guards [picked] and the stored bookmarks: pickers and saves run on several threads. */
private val sourcesLock = Lock()

/** The copies of the user's files, in Application Support, which iOS doesn't clear as it may the temporary directory. */
private val staging: Staging? by lazy {
    val dir = profileDir() ?: return@lazy null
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

private fun bookmarks(): Map<Any?, *> = NSUserDefaults.standardUserDefaults.dictionaryForKey(BOOKMARKS).orEmpty()

/** Stores a bookmark of [url], where the document [source] is. */
private fun keepBookmark(source: String, url: NSURL) {
    // A document outside the app gives a bookmark only while its scope is open.
    val mark = scoped(url) { url.bookmarkDataWithOptions(0u, includingResourceValuesForKeys = null, relativeToURL = null, error = null) }
        ?: return
    sourcesLock.held { NSUserDefaults.standardUserDefaults.setObject(bookmarks() + (source to mark), forKey = BOOKMARKS) }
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

private fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

private class BytesInput(private val all: ByteArray) : ByteInput() {
    private var at = 0

    override fun read(): Int = if (at >= all.size) -1 else all[at++].toInt() and 0xff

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

/** The user's document at [url], as [safeCopy] reads and writes it; one that can't be reached gives neither. */
private class UrlTarget(private val url: NSURL?) : CopyTarget {
    override fun read(): ByteInput? =
        url?.let { scoped(it) { NSData.dataWithContentsOfURL(it) } }?.let { BytesInput(it.toByteArray()) }

    override fun overwrite(): ByteOutput? = url?.let { UrlOutput(it) }
}

/** A path the engine can open for the document [source]: its unsent version, or the file as it is now. */
internal fun openCopy(source: String): String? {
    val url = urlFor(source)
    val name = safeName((url ?: NSURL.URLWithString(source))?.lastPathComponent, "document.docx")
    return staging?.open(source, name) { UrlTarget(url).read() }?.getPath()
}

/** [openCopy] for a document just picked. */
internal fun stage(url: NSURL): String? = remember(url)?.let(::openCopy)

/** A path for the engine to write what [publishFile] will send to the place just picked. */
internal fun stageForSave(url: NSURL, name: String): String? = remember(url)?.let { staging?.forSave(it, name)?.getPath() }

/** Can [source] be opened: it has an unsent version here, or its file can still be found. */
internal fun sourceAvailable(source: String): Boolean = staging?.hasUnsent(source) == true || urlFor(source) != null

actual fun documentSource(path: String): String? = staging?.sourceOf(path)

actual fun hasUnpublishedChanges(path: String): Boolean = staging?.isUnsent(path) == true

actual fun preparePublish(path: String): (() -> Unit)? = staging?.let { it.prepare(path) }

actual fun discardUnpublished(path: String) { staging?.discard(path) }

actual fun reopenedCopy(path: String): String? {
    val source = staging?.sourceOf(path) ?: return path
    return openCopy(source)
}

/** Copies a document the engine wrote to a staged path over to the file the user picked, and checks that it got there. */
actual fun publishFile(path: String, document: Boolean): String? {
    val copies = staging ?: return fileKeptAsItWas()
    val source = copies.sourceOf(path)
    val url = source?.let(::urlFor)
    return when (copies.publish(path, document) { UrlTarget(url) }) {
        PublishResult.Done -> null
        PublishResult.LinkLost -> fileLinkLost()
        // Trying again can't help a file the app can no longer find: the person has to choose it again.
        PublishResult.EarlierVersionKept -> if (url == null) fileAccessLost() else fileKeptAsItWas()
        PublishResult.FileMayBeDamaged -> fileMayBeDamaged()
    }
}
