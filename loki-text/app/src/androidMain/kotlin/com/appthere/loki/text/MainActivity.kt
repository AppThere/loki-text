package com.appthere.loki.text

import android.content.Intent
import java.io.File
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.appthere.loki.kit.HostActivity
import com.appthere.loki.kit.tr

/** The running activity; null before onCreate and after onDestroy. */
private var activity: MainActivity? = null

/** App-private storage that outlives the cache, for the settings file; null before the activity exists. */
internal fun activityFilesDir(): File? = activity?.filesDir

/** The running activity as a context, for services that outlive it (speech); null before it exists. */
internal fun activityContext(): android.content.Context? = activity

private const val EXTRA_PATH = "com.appthere.loki.text.PATH"

/** The saved-state key for a window's document. */
private const val STATE_DOCUMENT = "loki.document"

/** The other documents' tasks, as Recents lists them: the app can bring one to the front, but placing them is the system's. */
private class AndroidTasks(private val activity: MainActivity) : OtherWindows {
    private val tasks get() = activity.getSystemService(android.app.ActivityManager::class.java)?.appTasks.orEmpty()

    private fun idOf(t: android.app.ActivityManager.AppTask): Int =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) t.taskInfo.taskId else legacyIdOf(t.taskInfo)

    // Android 9 and earlier have no RecentTaskInfo.taskId; persistentId is the only id there.
    @Suppress("DEPRECATION")
    private fun legacyIdOf(info: android.app.ActivityManager.RecentTaskInfo): Int = info.persistentId

    override fun others(): List<OpenWindow> = runCatching {
        tasks.mapNotNull { t ->
            val id = idOf(t)
            if (id == activity.taskId) null else OpenWindow(id, t.taskInfo.taskDescription?.label?.toString() ?: "Untitled")
        }
    }.getOrDefault(emptyList())

    override fun focus(id: Int) { runCatching { tasks.firstOrNull { idOf(it) == id }?.moveToFront() } }

    override fun arrangeAll(): String = tr("Android arranges the windows: use its split screen or Recents")

    override fun sideBySide(other: Int, on: Boolean): String = tr("Android places the windows: put the two documents in its split screen")

    // Each window scrolls on its own here (see sideBySide), so there is nothing to keep in step.
    override fun setSyncScroll(on: Boolean) = Unit

    override fun scrolled(fraction: Float) = Unit

    override val followScroll: Float? get() = null
}

/**
 * Android's side of View › Window: each document is a task of its own, which Recents and the system place. Switching
 * brings another document's task to the front; full screen hides the system bars. Placing windows is the system's.
 */
private class AndroidWindowHost(private val activity: MainActivity) : WindowHost, OtherWindows by AndroidTasks(activity) {
    override fun setDocument(path: String?) { activity.document = path.orEmpty() }

    // Back comes to the app only while closing would ask; otherwise it is Android's, predictive animation and all.
    override fun setCloseAsks(asks: Boolean) { activity.back.isEnabled = asks }

    override fun whenLeaving(copy: (() -> Unit)?) { activity.leaving = copy }

    // Light icons over the dark theme, dark ones over the light, on the status bar and the navigation bar alike.
    override fun setDark(dark: Boolean) {
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    override fun setFullScreen(on: Boolean) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (on) {
            controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else controller.show(WindowInsetsCompat.Type.systemBars())
    }

    override fun setTitle(title: String) { runCatching { activity.setTaskDescription(taskDescription(title)) } }

    private fun taskDescription(title: String): android.app.ActivityManager.TaskDescription =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            android.app.ActivityManager.TaskDescription.Builder().setLabel(title).build()
        } else legacyTaskDescription(title)

    // Android 12L and earlier have no TaskDescription.Builder; this constructor is the only way to set the label there.
    @Suppress("DEPRECATION")
    private fun legacyTaskDescription(title: String) = android.app.ActivityManager.TaskDescription(title)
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
        // Android 16 offers Back to whoever began to listen last. This begins with the first unsaved change, when the
        // keyboard is already up and listening, so the Back meant to hide the keyboard comes here (#210).
        override fun handleOnBackPressed() {
            val keyboard = WindowInsetsCompat.Type.ime()
            if (ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(keyboard) == true) {
                WindowCompat.getInsetsController(window, window.decorView).hide(keyboard)
            } else closeRequests++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activity = this
        HostActivity.attach(this)
        // Edge to edge, the system bars' icons by the system's theme until the app says which theme it draws
        // (AndroidWindowHost.setDark), which can change without the activity being recreated.
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this, back)
        // A document opened from another window arrives as a path in app storage. A window Android brings back after
        // ending the app has since moved on, perhaps: it says which document it had last.
        val restored = savedInstanceState?.getString(STATE_DOCUMENT)
        document = restored
        val initial = restoredDocument(restored, intent?.getStringExtra(EXTRA_PATH))
        val page = ComposeView(this)
        setContentView(backFirst(page))
        page.setContent {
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

    /**
     * [page] in a layout that takes a Back key before Compose does: Compose uses one that nothing else handles to clear
     * the page's focus, so once the keyboard was down the first Back would only do that. While [back] is on (closing
     * would ask), Back goes straight to it. With no view focused the key doesn't come here, and the activity sends it to
     * the dispatcher itself. Dialogs, menus and the keyboard are windows of their own, and still take Back first. Android
     * 16 sends the Back of an app that targets it (API 36) to [back] with no key event, so this is for Android 15 and
     * earlier.
     */
    private fun backFirst(page: View): View = object : FrameLayout(this) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode != KeyEvent.KEYCODE_BACK || !back.isEnabled) return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
    }.apply { addView(page) }

    /** The window's document as saved state keeps it: its path, or empty for none; null before the app has said. */
    internal var document: String? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        document?.let { outState.putString(STATE_DOCUMENT, it) }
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
        HostActivity.attach(this)
    }

    override fun onDestroy() {
        if (activity === this) activity = null
        HostActivity.detach(this)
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
