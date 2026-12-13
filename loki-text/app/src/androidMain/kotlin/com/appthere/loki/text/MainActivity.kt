package com.appthere.loki.text

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.graphics.Bitmap
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread
import java.util.concurrent.ConcurrentHashMap
import android.os.Bundle
import android.view.KeyEvent
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.io.FileOutputStream
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.appthere.loki.kit.CopyTarget
import com.appthere.loki.kit.PublishResult
import com.appthere.loki.kit.Staging
import com.appthere.loki.kit.tr
import com.appthere.loki.kit.fileKeptAsItWas
import com.appthere.loki.kit.fileMayBeDamaged
import com.appthere.loki.kit.pickedFileNotReady
import com.appthere.loki.kit.RecentDocument

actual fun rgbaToImageBitmap(width: Int, height: Int, rgba: ByteArray): ImageBitmap {
    val px = IntArray(width * height) { i ->
        val o = i * 4
        val r = rgba[o].toInt() and 0xFF
        val g = rgba[o + 1].toInt() and 0xFF
        val b = rgba[o + 2].toInt() and 0xFF
        val a = rgba[o + 3].toInt() and 0xFF
        (a shl 24) or (r shl 16) or (g shl 8) or b
    }
    return Bitmap.createBitmap(px, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** The running activity, which hosts the file pickers; null before onCreate and after onDestroy. */
private var activity: MainActivity? = null

/** App-private storage that outlives the cache, for the settings file; null before the activity exists. */
internal fun activityFilesDir(): File? = activity?.filesDir

/** The application's context, which lasts as long as the process: saving a file doesn't wait on a window. */
private var app: android.content.Context? = null

/** The copies of the user's files, in files Android doesn't clear away as it may the cache. */
private val staging: Staging? by lazy {
    // The folders here are the ones the backup rules (res/xml) leave out.
    app?.let { Staging(File(it.filesDir, "documents"), listOf(File(it.cacheDir, "open"), File(it.cacheDir, "save")), File(it.filesDir, "save-backups")) }
        ?.also { copies -> thread(name = "loki-tidy", isDaemon = true) { copies.tidy(System.currentTimeMillis()) } }
}

/** The documents picked in this run: readable now, even from a provider that gives no access that lasts. */
private val picked: MutableSet<String> = ConcurrentHashMap.newKeySet()

/** The running activity as a context, for services that outlive it (speech); null before it exists. */
internal fun activityContext(): android.content.Context? = activity

private const val DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

/** The media type of a file to create, from its extension; a document when it has none this app writes. */
private fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "pdf" -> "application/pdf"
    "png" -> "image/png"
    "dotx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.template"
    "odt" -> "application/vnd.oasis.opendocument.text"
    "rtf" -> "application/rtf"
    "txt" -> "text/plain"
    "md" -> "text/markdown"
    "html", "htm" -> "text/html"
    else -> DOCX
}

private fun ContentResolver.displayName(uri: Uri): String? =
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }

/** File names from a picker are the user's; keep only what is safe as a single path segment. */
private fun safeName(name: String?, fallback: String) =
    name.orEmpty().substringAfterLast('/').replace(Regex("[^\\w. -]"), "_").trim().ifEmpty { fallback }

/**
 * The engine reads and writes paths, and the Storage Access Framework hands out content URIs. So
 * Open copies the chosen document into app storage and returns that path; Save As returns a path
 * in app storage and [publishFile] copies it to the chosen place once the engine has written it.
 * Blocks until the picker closes; call off the UI thread.
 */
actual fun pickFile(save: Boolean, suggestedName: String, failed: (String) -> Unit): String? {
    val host = activity ?: return null
    val result = CompletableFuture<Uri?>()
    host.runOnUiThread {
        val registry = host.activityResultRegistry
        val key = "loki-pick-${System.nanoTime()}"
        if (save) {
            // The picker names and types the new file from what is being written (a document, a PDF, a picture).
            val name = safeName(suggestedName, "Untitled.docx")
            registry.register(key, ActivityResultContracts.CreateDocument(mimeFor(name))) { uri: Uri? -> result.complete(uri) }.launch(name)
        } else {
            registry.register(key, ActivityResultContracts.OpenDocument()) { uri: Uri? -> result.complete(uri) }.launch(arrayOf("*/*"))
        }
    }
    val uri = try { result.get() } catch (e: Exception) { null } ?: return null
    // Keep access to the document after this run, so it can be reopened from the recent list. Not every provider allows it.
    keepAccess(host, uri, write = true)
    picked += uri.toString()
    return stage(host.contentResolver, uri, save, suggestedName) ?: run {
        failed(pickedFileNotReady(save))
        null
    }
}

/** Asks Android to keep the grant on [uri] across restarts (read and write; read only when the provider won't give write). */
private fun keepAccess(host: MainActivity, uri: Uri, write: Boolean) {
    val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
    runCatching { host.contentResolver.takePersistableUriPermission(uri, if (write) read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION else read) }
        .onFailure { if (write) runCatching { host.contentResolver.takePersistableUriPermission(uri, read) } }
}

/**
 * Puts what [uri] names where the engine can reach it (see [Staging]): for Open the app's copy of the document, and for
 * Save a path to write to that [publishFile] later copies to [uri]. Returns the path, or null when it can't be had.
 */
private fun stage(resolver: ContentResolver, uri: Uri, save: Boolean, suggestedName: String): String? {
    val copies = staging ?: return null
    var name = safeName(runCatching { resolver.displayName(uri) }.getOrNull(), "document.docx")
    // A provider may drop the extension; the engine picks the format from it.
    if (save && '.' !in name) name += "." + suggestedName.substringAfterLast('.', "docx").ifEmpty { "docx" }
    val file = if (save) copies.forSave(uri.toString(), name) else copies.open(uri.toString(), name) { resolver.openInputStream(uri) }
    return file?.path
}

/** The document a staged [path] came from, as a string a later run can use to find it again. */
actual fun documentSource(path: String): String? = staging?.sourceOf(path)

/**
 * True for a file in the app's reach. For a document from a provider that is one with an unsent version here, or that
 * Android still lets this app read; the app's own copy of it says nothing about that.
 */
actual fun recentAvailable(r: RecentDocument): Boolean {
    val uri = r.uri ?: return File(r.path).isFile
    if (uri in picked || staging?.hasUnsent(uri) == true) return true
    return app?.contentResolver?.persistedUriPermissions.orEmpty().any { it.uri.toString() == uri && it.isReadPermission }
}

/** A path the engine can open for [r]: a new copy of its document (see [Staging.open]), or a file of the app's own. */
actual fun materializeRecent(r: RecentDocument): String? {
    // A document from a provider is fetched, or is its unsent version. An older copy never stands in for it.
    val uri = r.uri ?: return r.path.takeIf { File(it).isFile }
    val resolver = app?.contentResolver ?: return null
    return stage(resolver, Uri.parse(uri), save = false, suggestedName = "")
}

actual fun hasUnpublishedChanges(path: String): Boolean = staging?.isUnsent(path) == true

actual fun preparePublish(path: String): (() -> Unit)? = staging?.let { it.prepare(path) }

actual fun discardUnpublished(path: String) { staging?.discard(path) }

actual fun reopenedCopy(path: String): String? {
    val source = staging?.sourceOf(path) ?: return path
    val resolver = app?.contentResolver ?: return null
    return stage(resolver, Uri.parse(source), save = false, suggestedName = "")
}

/** The user's document behind [uri], as [safeCopy] reads and writes it. */
private class UriTarget(private val resolver: ContentResolver, private val uri: Uri) : CopyTarget {
    override fun read() = resolver.openInputStream(uri)

    // "wt": a plain "w" leaves a longer earlier version's tail behind with some providers.
    override fun overwrite() = resolver.openOutputStream(uri, "wt")
}

/** Can the app still write the file at [uri]: picked in this run, or with a permission that lasts? */
private fun canWrite(uri: String): Boolean =
    uri in picked || app?.contentResolver?.persistedUriPermissions.orEmpty().any { it.uri.toString() == uri && it.isWritePermission }

/** Copies a file the engine wrote in app storage over to the file the user picked, and checks that it got there. */
actual fun publishFile(path: String, document: Boolean): String? {
    val resolver = app?.contentResolver ?: return fileKeptAsItWas()
    val copies = staging ?: return fileKeptAsItWas()
    return when (copies.publish(path, document) { UriTarget(resolver, Uri.parse(it)) }) {
        PublishResult.Done -> null
        PublishResult.LinkLost -> fileLinkLost()
        // Trying again can't help a file the app may no longer use: the person has to choose it again.
        PublishResult.EarlierVersionKept -> if (copies.sourceOf(path)?.let(::canWrite) == false) fileAccessLost() else fileKeptAsItWas()
        PublishResult.FileMayBeDamaged -> fileMayBeDamaged()
    }
}

/** A new file per job: the print service reads it after we return, so a later job must not overwrite it. */
actual fun printJobPath(): String {
    val dir = File((activity?.cacheDir ?: File(System.getProperty("java.io.tmpdir") ?: ".")), "print").apply { mkdirs() }
    // Spooled jobs are done with their file long before an hour has passed.
    val stale = System.currentTimeMillis() - 60 * 60 * 1000
    dir.listFiles()?.filter { it.lastModified() < stale }?.forEach { it.delete() }
    return File(dir, "job-${System.nanoTime()}.pdf").path
}

actual fun printPdf(path: String, jobName: String): String? {
    val host = activity ?: return tr("No window to print from")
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
        } catch (e: Exception) {
            callback.onWriteFailed(e.message)
        }
    }
}

private fun clipboard(): ClipboardManager? = activity?.getSystemService(ClipboardManager::class.java)

actual fun clipboardText(): String? {
    val clip = clipboard()?.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(activity).toString().ifEmpty { null }
}

actual fun setClipboardText(text: String) {
    clipboard()?.setPrimaryClip(ClipData.newPlainText("Loki Text", text))
}

private const val EXTRA_PATH = "com.appthere.loki.text.PATH"

/** The saved-state key for a window's document. */
private const val STATE_DOCUMENT = "loki.document"

/**
 * Android's side of View › Window: each document is a task of its own, which Recents and the system place. Switching
 * brings another document's task to the front; full screen hides the system bars. Placing windows is the system's.
 */
private class AndroidWindowHost(private val activity: MainActivity) : WindowHost {
    override fun setDocument(path: String?) { activity.document = path.orEmpty() }

    // Back comes to the app only while closing would ask; otherwise it is Android's, predictive animation and all.
    override fun setCloseAsks(asks: Boolean) { activity.back.isEnabled = asks }

    override fun whenLeaving(copy: (() -> Unit)?) { activity.leaving = copy }

    // Light icons over the dark theme, dark ones over the light, on the status bar and the navigation bar alike.
    override fun setDark(dark: Boolean) {
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    private val tasks get() = activity.getSystemService(android.app.ActivityManager::class.java)?.appTasks.orEmpty()

    @Suppress("DEPRECATION")
    private fun idOf(t: android.app.ActivityManager.AppTask): Int =
        if (android.os.Build.VERSION.SDK_INT >= 29) t.taskInfo.taskId else t.taskInfo.persistentId

    override fun setFullScreen(on: Boolean) {
        val controller = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (on) {
            controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
    }

    override fun others(): List<OpenWindow> = runCatching {
        tasks.mapNotNull { t ->
            val id = idOf(t)
            if (id == activity.taskId) null else OpenWindow(id, t.taskInfo.taskDescription?.label?.toString() ?: "Untitled")
        }
    }.getOrDefault(emptyList())

    override fun focus(id: Int) { runCatching { tasks.firstOrNull { idOf(it) == id }?.moveToFront() } }

    @Suppress("DEPRECATION")
    override fun setTitle(title: String) { runCatching { activity.setTaskDescription(android.app.ActivityManager.TaskDescription(title)) } }

    override fun arrangeAll(): String = tr("Android arranges the windows: use its split screen or Recents")

    override fun sideBySide(other: Int, on: Boolean): String = tr("Android places the windows: put the two documents in its split screen")

    override fun setSyncScroll(on: Boolean) {}

    override fun scrolled(fraction: Float) {}

    override val followScroll: Float? get() = null
}

class MainActivity : ComponentActivity() {
    private val windowHost by lazy { AndroidWindowHost(this) }

    /** Back over unsaved work, as a close request: the app asks, then closes the window or keeps it. */
    private var closeRequests by mutableIntStateOf(0)

    /**
     * Called as the window loses the foreground (Home, Recents, another app, a picker), after which Android may end the
     * app unwarned: on pause, and when it stops being the top window, as Recents makes it without pausing it.
     */
    internal var leaving: (() -> Unit)? = null

    internal val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { closeRequests++ }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = applicationContext
        activity = this
        // Edge to edge, the system bars' icons by the system's theme until the app says which theme it draws
        // (AndroidWindowHost.setDark), which can change without the activity being recreated.
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this, back)
        // A document opened from another window arrives as a path in app storage. A window Android brings back after
        // ending the app has since moved on, perhaps: it says which document it had last.
        val restored = savedInstanceState?.getString(STATE_DOCUMENT)
        document = restored
        val initial = restoredDocument(restored, intent?.getStringExtra(EXTRA_PATH))
        setContent {
            // A window opened by New (a new document task) or for a file goes straight to the page; a launch shows the start screen.
            // A window that had no file starts on the start screen, where unsaved work is offered back.
            val fresh = initial == null && (restored != null || (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_NEW_DOCUMENT == 0)
            App(
                // Closed once its document is saved or given up: it leaves Recents, as a closed document does.
                closeRequest = closeRequests, onClose = { finishAndRemoveTask() },
                initialPath = initial, startScreen = fresh, windowHost = windowHost, restoredWindow = restored != null,
                onNewWindow = { path ->
                    // Each document gets its own task, so it has its own entry in Recents.
                    val next = Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                    if (path != null) next.putExtra(EXTRA_PATH, path)
                    startActivity(next)
                },
            )
        }
    }

    /** The window's document as saved state keeps it: its path, or empty for none; null before the app has said. */
    internal var document: String? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        document?.let { outState.putString(STATE_DOCUMENT, it) }
    }

    // Compose takes a Back key nothing else handles to clear the page's focus, so once the keyboard was down the first
    // Back would only do that. While closing would ask, Back goes straight to the question. Dialogs, menus and the
    // keyboard are windows of their own, and still take Back first.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK || !back.isEnabled) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
        return true
    }

    // Recents doesn't pause the window (seen on API 36): another window becomes the top one, and a swipe there ends
    // the app with no further call. Android 10 and later say so here.
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (!isTopResumedActivity) leaving?.invoke()
    }

    override fun onPause() {
        super.onPause()
        leaving?.invoke()
    }

    // Pickers register on the visible window, not the one created last.
    override fun onResume() {
        super.onResume()
        activity = this
    }

    override fun onDestroy() {
        if (activity === this) activity = null
        super.onDestroy()
    }
}

/** The font is written under the app's cache (Android makes typefaces from files), once per name. */
actual fun previewFontFamily(identity: String, bytes: ByteArray): androidx.compose.ui.text.font.FontFamily? = runCatching {
    val dir = File(activity?.cacheDir ?: return null, "preview-fonts").apply { mkdirs() }
    val file = File(dir, identity)
    if (!file.exists() || file.length() != bytes.size.toLong()) file.writeBytes(bytes)
    androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Font(file))
}.getOrNull()
