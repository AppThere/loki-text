package com.appthere.loki.text

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.key
import com.appthere.loki.text.engine.SelectionGeometry
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import com.appthere.loki.kit.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import androidx.compose.runtime.key

/** The commands the File menu writes a file with, and the extension each one's file gets. */
internal val EXPORT_EXTENSIONS = mapOf("file.exportPdf" to ".pdf", "file.exportPng" to ".png", "file.saveTemplate" to ".dotx")
internal val EXPORTS = EXPORT_EXTENSIONS.keys

/** Commands a pane runs only to read, which leave the document as it was. */
internal val PANE_READS = setOf("nav.headings", "nav.search", "review.comments", "styles.list", "edit.clipboardItems", "review.changes", "file.accessibility", "styles.inspect", "arrange.selectionPane")

/** Narrower than this, a page (8.5 in) doesn't fit with its margins, and the text reflows instead. */

/** Everything one render publishes together. */
internal class Snapshot(
    val selection: SelectionGeometry, val pages: DrawnPages, val view: ViewState, val zoom: Float, val counts: Counts?, val commands: CommandState,
    val dirty: Boolean = false, val format: FormatState = FormatState.EMPTY, val path: String? = null,
    /** The first page's size in points, for the zoom that fits it to the window. */
    val pagePt: Size? = null,
    /** The engine couldn't lay the pages out, so there are none to show. */
    val layoutFailed: Boolean = false,
    val ruler: RulerInfo? = null,
    /** The section's page, for the guides an object snaps to while it moves. */
    val section: RulerInfo? = null,
)

/** What `review.wordCount` reports: for the selection when text is selected, else the document. [characters] includes spaces. */
internal class Counts(val words: Int, val pages: Int, val characters: Int)

private fun JsonObject.int(key: String) = this[key]?.jsonPrimitive?.intOrNull ?: 0

internal fun parseCounts(o: JsonObject) = Counts(o.int("words"), o.int("pages"), o.int("charactersWithSpaces"))

/** The last failure reported by [warnOnce]; a snapshot runs on every keystroke, so a repeat would flood the log. */
private var lastWarning: String? = null

/** Logs [what] failed with [e] (once per distinct message) and returns [fallback], so a broken engine call is visible, not silent. */
internal fun <T> warnOnce(what: String, e: Throwable, fallback: T): T {
    val msg = "$what failed: ${e.message ?: e::class.simpleName}"
    if (msg != lastWarning) {
        lastWarning = msg
        println(msg)
    }
    return fallback
}

/** The commands that change the ribbon, the toolbar or the keys: after one runs, the app reads them again. */
internal val CUSTOMIZE_COMMANDS = setOf("tools.customizeRibbon", "tools.customizeKeyboard")

/** Quick-access buttons above the ribbon until the engine's toolbar list has been read: command ids with no parameters. */
internal val QUICK_ACCESS = listOf(Triple("Undo", "edit.undo", "Mod+Z"), Triple("Redo", "edit.redo", "Mod+Y"))

/** Commands whose ids start so can change the document's styles, so the style gallery looks again after them. */
internal val STYLE_COMMAND_PREFIXES = listOf("styles.", "file.", "design.", "tools.")

/**
 * Walking skeleton: a text box feeds `text.insert`, Bold runs `format.bold`, and the page the Rust
 * engine laid out and rasterised is shown below. The real UI (ribbon, pane, caret, selection)
 * builds on the same three calls: execute, inspect, renderPage.
 */

@Composable
fun App(
    closeRequest: Int = 0,
    onClose: () -> Unit = {},
    initialPath: String? = null,
    onNewWindow: ((String?) -> Unit)? = null,
    titleBar: TitleBarConfig? = null,
    menuBridge: MenuBridge? = null,
    startScreen: Boolean = false,
    windowHost: WindowHost? = null,
    /** The system ended the app and has brought this window back on [initialPath]. */
    restoredWindow: Boolean = false,
) {
    // Interface size (File menu): the controls, bars and dialogs drawn larger or smaller; the pages keep the screen's own
    // density, since they have a zoom of their own.
    val device = LocalDensity.current
    val scale = UiSize.scale
    // WordCraft's `Ctrl+` shortcuts mean a Mac's Control key, so here it is not the same key as Command (#136). Set
    // before any key is read; the kit leaves them as one for the other apps' engines.
    remember { controlApart = appleKeys }
    // The interface language: the saved choice, or the system's; the kit's words follow it too.
    LaunchedEffect(Unit) {
        I18n.source = LokiTextTranslations
        if (I18n.version == 0) I18n.load(AppSettings.value.language)
    }
    // A picked file that couldn't be got ready; may be told from another thread. Shown inside the app's theme.
    val pickFailure = remember { mutableStateOf<String?>(null) }
    val pickFailed: (String) -> Unit = remember { { pickFailure.value = it } }
    CompositionLocalProvider(LocalDensity provides Density(device.density * scale, device.fontScale), LocalPickFailed provides pickFailed, LocalCommandIcon provides drawRibbonIcon) {
        AppContent(closeRequest, onClose, initialPath, onNewWindow, titleBar, menuBridge, startScreen, windowHost, device, restoredWindow, pickFailure)
    }
}

@Composable
private fun AppContent(
    closeRequest: Int = 0,
    onClose: () -> Unit = {},
    /** A document to open at start (a new window opened for a file). */
    initialPath: String? = null,
    /** Opens a document (a path, or null for a new one) in a new window; null where the platform has only one. */
    onNewWindow: ((String?) -> Unit)? = null,
    /** Set when the app draws the window's title bar (desktop on a JetBrains Runtime); null for a native one. */
    titleBar: TitleBarConfig? = null,
    /** Set where the platform has a menu bar (macOS): it shows this window's commands, so the in-window menu button goes. */
    menuBridge: MenuBridge? = null,
    /** Show the start screen (recent documents, New, Open) first; false for a window opened for a document or a new one. */
    startScreen: Boolean = false,
    /** What the platform does with windows (full screen, switching, arranging); null where it does none of it. */
    windowHost: WindowHost? = null,
    /** The screen's own density, which the pages are drawn at whatever the interface size. */
    pageDensity: Density,
    restoredWindow: Boolean,
    pickFailure: MutableState<String?>,
) = AppTheme(AppSettings.value.theme) { themeChoice, setThemeChoice, darkTheme ->
    val scope = rememberCoroutineScope()
    val w = remember { DocumentWindow(initialPath, restoredWindow, startScreen, scope) }
    w.onClose = onClose
    w.onNewWindow = onNewWindow
    w.menuBridge = menuBridge
    w.windowHost = windowHost
    w.pickFailure = pickFailure
    w.pickFailed = LocalPickFailed.current
    w.usersFiles = LocalUsersFiles.current
    w.openUrl = LocalUriHandler.current::openUri
    w.themeChoice = themeChoice
    w.darkTheme = darkTheme
    // The choice is kept for the next launch.
    w.setTheme = { c -> setThemeChoice(c); AppSettings.update { it.copy(theme = c) } }
    w.pageDensity = pageDensity
    // How far apart two taps on a page may be and still count together.
    w.tapSlopPx = with(LocalDensity.current) { 40.dp.toPx() }
    w.EngineEffects()
    w.StartupEffects()
    w.CatalogEffects()
    w.RenderEffects()
    w.ReadingEffects()
    w.WindowEffects(closeRequest)
    w.WindowView(titleBar, w.pageHost(w.mouseHost()))
}
