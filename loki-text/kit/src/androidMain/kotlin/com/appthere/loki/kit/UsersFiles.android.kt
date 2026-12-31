package com.appthere.loki.kit

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

actual fun usersFiles(config: FilesConfig): UsersFiles = AndroidFiles(config)

private fun ContentResolver.displayName(uri: Uri): String? =
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

/** The person's document behind [uri], as [Staging] reads and writes it. */
private class UriTarget(private val resolver: ContentResolver, private val uri: Uri) : CopyTarget {
    override fun read() = resolver.openInputStream(uri)

    // "wt": a plain "w" leaves a longer earlier version's tail behind with some providers.
    override fun overwrite() = resolver.openOutputStream(uri, "wt")
}

/**
 * Android's files. The engine reads and writes paths, and the Storage Access Framework hands out content URIs. So Open
 * copies the chosen document into app storage and gives that path; Save As gives a path in app storage, and [publish]
 * copies what the engine wrote there to the chosen place, by the rules of `docs/saving.md` ([Staging]). The pickers
 * open on [HostActivity]'s activity, which must be a [ComponentActivity]; the copies live as long as the process.
 */
class AndroidFiles(private val config: FilesConfig) : UsersFiles {
    @Volatile private var made: Staging? = null

    /** The copies of the person's files, in files Android doesn't clear away as it may the cache; null before an activity is attached. */
    private val staging: Staging?
        get() = made ?: synchronized(this) {
            made ?: HostActivity.context?.let(::stagingIn)?.also { made = it }
        }

    private fun stagingIn(app: Context): Staging =
        // The folders here are the ones the app's backup rules (res/xml) should leave out.
        Staging(File(app.filesDir, "documents"), listOf(File(app.cacheDir, "open"), File(app.cacheDir, "save")), File(app.filesDir, "save-backups"))
            .also { copies -> thread(name = "loki-tidy", isDaemon = true) { copies.tidy(System.currentTimeMillis()) } }

    private val appResolver: ContentResolver? get() = HostActivity.context?.contentResolver

    /** The documents picked in this run: readable and writable now, even from a provider that gives no access that lasts. */
    private val picked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Blocks until the picker closes; call off the UI thread. */
    override fun pick(save: Boolean, suggestedName: String, failed: (String) -> Unit): String? {
        val host = HostActivity.current as? ComponentActivity ?: return null
        val result = CompletableFuture<Uri?>()
        host.runOnUiThread {
            val registry = host.activityResultRegistry
            val key = "loki-pick-${System.nanoTime()}"
            if (save) {
                // The picker names and types the new file from what is being written (a document, a PDF, a picture).
                val name = safeName(suggestedName, config.defaultName)
                registry.register(key, ActivityResultContracts.CreateDocument(config.mimeFor(name))) { uri: Uri? -> result.complete(uri) }.launch(name)
            } else {
                registry.register(key, ActivityResultContracts.OpenDocument()) { uri: Uri? -> result.complete(uri) }.launch(arrayOf("*/*"))
            }
        }
        val uri = runCatching { result.get() }.getOrNull() ?: return null
        // Keep access to the document after this run, so it can be reopened from the recent list. Not every provider allows it.
        keepAccess(host.contentResolver, uri)
        picked += uri.toString()
        return stage(host.contentResolver, uri, save, suggestedName) ?: run {
            failed(pickedFileNotReady(save))
            null
        }
    }

    /** Asks Android to keep the grant on [uri] across restarts (read and write; read only when the provider won't give write). */
    private fun keepAccess(resolver: ContentResolver, uri: Uri) {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        runCatching { resolver.takePersistableUriPermission(uri, read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            .onFailure { runCatching { resolver.takePersistableUriPermission(uri, read) } }
    }

    /**
     * Puts what [uri] names where the engine can reach it: for Open the app's copy of the document, and for Save a path
     * to write to that [publish] later copies to [uri]. Returns the path, or null when it can't be had.
     */
    private fun stage(resolver: ContentResolver, uri: Uri, save: Boolean, suggestedName: String): String? {
        val copies = staging ?: return null
        var name = safeName(runCatching { resolver.displayName(uri) }.getOrNull(), config.unnamed)
        // A provider may drop the extension; the engine picks the format from it.
        val own = config.ownExtension
        if (save && '.' !in name) name += "." + suggestedName.substringAfterLast('.', own).ifEmpty { own }
        val file = if (save) copies.forSave(uri.toString(), name) else copies.open(uri.toString(), name) { resolver.openInputStream(uri) }
        return file?.path
    }

    override fun source(path: String): String? = staging?.sourceOf(path)

    override fun isUnsent(path: String): Boolean = staging?.isUnsent(path) == true

    override fun prepare(path: String): (() -> Unit)? = staging?.let { it.prepare(path) }

    override fun discard(path: String) { staging?.discard(path) }

    override fun currentCopy(path: String): String? {
        val source = staging?.sourceOf(path) ?: return path
        val resolver = appResolver ?: return null
        return stage(resolver, source.toUri(), save = false, suggestedName = "")
    }

    /**
     * True for a file in the app's reach. For a document from a provider that is one with an unsent version here, or that
     * Android still lets this app read; the app's own copy of it says nothing about that.
     */
    override fun available(r: RecentDocument): Boolean {
        val uri = r.uri ?: return File(r.path).isFile
        if (uri in picked || staging?.hasUnsent(uri) == true) return true
        return appResolver?.persistedUriPermissions.orEmpty().any { it.uri.toString() == uri && it.isReadPermission }
    }

    /** A new copy of [r]'s document (an older copy never stands in for it), or a file of the app's own. */
    override fun reopen(r: RecentDocument): String? {
        val uri = r.uri ?: return r.path.takeIf { File(it).isFile }
        val resolver = appResolver ?: return null
        return stage(resolver, uri.toUri(), save = false, suggestedName = "")
    }

    /** Can the app still write the file at [uri]: picked in this run, or with a permission that lasts? */
    private fun canWrite(uri: String): Boolean =
        uri in picked || appResolver?.persistedUriPermissions.orEmpty().any { it.uri.toString() == uri && it.isWritePermission }

    /** Copies a file the engine wrote in app storage over to the file the person picked, and checks that it got there. */
    override fun publish(path: String, document: Boolean): String? {
        val resolver = appResolver ?: return fileKeptAsItWas()
        val copies = staging ?: return fileKeptAsItWas()
        return when (copies.publish(path, document) { UriTarget(resolver, it.toUri()) }) {
            PublishResult.Done -> null
            PublishResult.LinkLost -> config.linkLost()
            // Trying again can't help a file the app may no longer use: the person has to choose it again.
            PublishResult.EarlierVersionKept -> if (copies.sourceOf(path)?.let(::canWrite) == false) config.accessLost() else fileKeptAsItWas()
            PublishResult.FileMayBeDamaged -> fileMayBeDamaged()
        }
    }
}
