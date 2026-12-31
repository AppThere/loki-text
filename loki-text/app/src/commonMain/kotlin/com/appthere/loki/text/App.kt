package com.appthere.loki.text

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.ZoomOut
import kotlin.math.roundToInt
import kotlin.time.TimeSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.Arrangement
import com.appthere.loki.kit.announces
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.focusable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.key.onKeyEvent
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.Key
import com.appthere.loki.text.engine.SelectionGeometry
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import com.appthere.loki.text.engine.Engine
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import com.appthere.loki.text.engine.PointerHit
import com.appthere.loki.text.engine.TableSpot
import com.appthere.loki.text.engine.setViewport
import com.appthere.loki.text.engine.tableSpot
import com.appthere.loki.kit.*
import com.appthere.loki.text.engine.EngineException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.composables.icons.lucide.Search
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.key

/** The commands the File menu writes a file with, and the extension each one's file gets. */
private val EXPORT_EXTENSIONS = mapOf("file.exportPdf" to ".pdf", "file.exportPng" to ".png", "file.saveTemplate" to ".dotx")
private val EXPORTS = EXPORT_EXTENSIONS.keys

/** Commands a pane runs only to read, which leave the document as it was. */
private val PANE_READS = setOf("nav.headings", "nav.search", "review.comments", "styles.list", "edit.clipboardItems", "review.changes", "file.accessibility", "styles.inspect", "arrange.selectionPane")

/** Narrower than this, a page (8.5 in) doesn't fit with its margins, and the text reflows instead. */

/** Everything one render publishes together. */
private class Snapshot(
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
private fun <T> warnOnce(what: String, e: Throwable, fallback: T): T {
    val msg = "$what failed: ${e.message ?: e::class.simpleName}"
    if (msg != lastWarning) {
        lastWarning = msg
        println(msg)
    }
    return fallback
}

/** Low enough that One Page fits a whole sheet on a phone. */
internal const val MIN_ZOOM = 0.25f
private const val MAX_ZOOM = 2f

/** Zoom as a percentage: 1 is 100%. */
internal const val PERCENT = 100f

/** The screen densities the page area allows for, so a misreported one can't make the pages tiny or huge. */
private const val MIN_DENSITY = 0.5f
private const val MAX_DENSITY = 4f

/** A pinch zooms in steps of 5%: twenty to each 100%. */
private const val PINCH_STEPS = 20f

/** The zoom percentages the page area draws on a screen of [density]: what the Zoom dialog takes. */
private fun zoomRange(density: Float): IntRange = (MIN_ZOOM * PERCENT).roundToInt()..(maxZoomFor(density) * PERCENT).toInt()

/** Said in the status bar when the pages, or part of one, are blank because they couldn't be drawn. */
private const val PAGES_NOT_SHOWN = "The pages could not be shown"

/** The space between two pages in the page area. */
internal val PAGE_GAP = 16.dp

/** Pixels per point of the print preview's picture, which is small on screen. */
private const val PREVIEW_SCALE = 0.75f

/** Pixels per point the pages are rendered at; the displayed factor can be smaller. */
private const val PAGE_SCALE = 1.5f

/**
 * Does a page [pageWidthPt] wide show whole in a page area [areaDp] wide? Its width at the person's zoom, but never
 * more than at 100%: zooming in to look closely doesn't make a screen too narrow. A fit shrinks or grows the page to
 * the area, so it always shows.
 */
internal fun pageFits(pageWidthPt: Float, zoom: Float, fit: String, areaDp: Float): Boolean =
    fit.isNotEmpty() || pageWidthPt * PAGE_SCALE * zoom.coerceAtMost(1f) <= areaDp

/**
 * Pixels per point to render at. A point is [PAGE_SCALE] *density-independent* pixels at 100%
 * zoom, so text is the same physical size on a phone (density 2.6) as on a desktop (density 1).
 */
internal fun pagePxPerPt(zoom: Float, density: Float): Float = (PAGE_SCALE * zoom * density.coerceIn(MIN_DENSITY, MAX_DENSITY)).coerceAtMost(MAX_PAGE_PX_PER_PT)

/**
 * The highest zoom that still renders within the engine's pixel limit at this screen [density]
 * (a dense phone screen reaches it sooner than a desktop), between 1 and [MAX_ZOOM].
 */
internal fun maxZoomFor(density: Float): Float =
    (MAX_PAGE_PX_PER_PT / (PAGE_SCALE * density.coerceIn(MIN_DENSITY, MAX_DENSITY))).coerceIn(1f, MAX_ZOOM)

/**
 * The zoom after a pinch that scaled the view by [pinch]: in steps of 5%, within the limits. A pinch
 * that is not a usable number leaves [zoom] as it was.
 */
internal fun settleZoom(zoom: Float, pinch: Float, maxZoom: Float): Float {
    val z = zoom * pinch
    if (!z.isFinite() || z <= 0f) return zoom
    return ((z * PINCH_STEPS).roundToInt() / PINCH_STEPS).coerceIn(MIN_ZOOM, maxZoom.coerceAtLeast(MIN_ZOOM))
}

/** The most pixels per point the engine renders (`loki_render_page` clamps to the same). */
private const val MAX_PAGE_PX_PER_PT = 6f

/** The commands that change the ribbon, the toolbar or the keys: after one runs, the app reads them again. */
internal val CUSTOMIZE_COMMANDS = setOf("tools.customizeRibbon", "tools.customizeKeyboard")

/** Quick-access buttons above the ribbon until the engine's toolbar list has been read: command ids with no parameters. */
private val QUICK_ACCESS = listOf(Triple("Undo", "edit.undo", "Mod+Z"), Triple("Redo", "edit.redo", "Mod+Y"))

/** Commands whose ids start so can change the document's styles, so the style gallery looks again after them. */
private val STYLE_COMMAND_PREFIXES = listOf("styles.", "file.", "design.", "tools.")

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
    // The choice is kept for the next launch.
    val setTheme: (String) -> Unit = { c -> setThemeChoice(c); AppSettings.update { it.copy(theme = c) } }
    var start by remember { mutableStateOf(startScreen && initialPath == null) }
    val engine = remember { Engine() }
    // The engine is freed after any call already under way: off the UI thread, behind the lock every engine call takes, so
    // a render or recovery tick still running when the window closes never touches a freed session.
    val engineLock = remember { Mutex() }
    DisposableEffect(Unit) {
        onDispose {
            @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
            kotlinx.coroutines.GlobalScope.launch(Dispatchers.Default) { engineLock.withLock { engine.close() } }
        }
    }

    var revision by remember { mutableStateOf(0) }
    var pages by remember { mutableStateOf(DrawnPages.NONE) }
    // What each page area shows (true: the main one; false: the second pane of a split), so those strips are drawn.
    val paneWindows = remember { mutableStateMapOf<Boolean, PaneWindow>() }
    val layoutCount = remember { intArrayOf(0) }
    // The space between two pages, in the page areas' pixels.
    val pageGapPx = with(pageDensity) { PAGE_GAP.roundToPx() }
    var selection by remember { mutableStateOf(SelectionGeometry(null, emptyList())) }
    // Which commands can't run now and which toggles are on; refreshed with every render.
    var commandState by remember { mutableStateOf(CommandState.EMPTY) }
    var ribbon by remember { mutableStateOf<List<RibbonTab>>(emptyList()) }
    // The person's ribbon layout and key changes (see readCustomization).
    var ribbonLayout by remember { mutableStateOf<RibbonLayout?>(null) }
    var keyCustom by remember { mutableStateOf(KeyCustom(emptyList())) }
    // Read Aloud: the engine keeps the place and the state; the platform's voice speaks the sentence, and when it has
    // finished the next one is asked for (or reading stops after the last).
    val speech = remember { platformSpeech() }
    var readAloud by remember { mutableStateOf<ReadAloudState?>(null) }
    var readAloudRevision by remember { mutableStateOf(0) }
    // Bumped when a Zotero command starts; its calls are then answered until it ends, and its questions asked.
    var zoteroRevision by remember { mutableStateOf(0) }
    var zoteroQuestion by remember { mutableStateOf<ZoteroQuestion?>(null) }
    var zoteroBusy by remember { mutableStateOf(false) }
    var zoteroFailure by remember { mutableStateOf<String?>(null) }
    // Set while an answer is on its way, so a second press doesn't send another.
    var zoteroAnswering by remember { mutableStateOf(false) }
    // The selection's font, size and colours, for the Home tab's boxes; and the families to pick from.
    var formatState by remember { mutableStateOf(FormatState.EMPTY) }
    var fontFamilies by remember { mutableStateOf<List<String>>(emptyList()) }
    var styles by remember { mutableStateOf<List<StylePreview>>(emptyList()) }
    // Bumped when a command may have changed the styles (editing them, opening another file).
    var stylesRevision by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("") }
    // Draw Table or Eraser while one is on: presses on the page draw instead of moving the caret.
    var tableTool by remember { mutableStateOf<String?>(null) }
    val pagePointer = remember { PagePointer() }
    fun setTableTool(tool: String?) {
        tableTool = tool?.takeIf { it in TABLE_TOOLS }
        pagePointer.penStroke = null
        status = tableTool?.let(::tableToolHint).orEmpty()
    }
    // The Font dialog's starting values while it is open.
    var fontDialog by remember { mutableStateOf<FontForm?>(null) }
    var paraDialog by remember { mutableStateOf<ParaForm?>(null) }
    var pageDialog by remember { mutableStateOf<PageForm?>(null) }
    // Insert and Layout dialogs: Symbol (with the symbols used lately), Date and Time (with the last choice), Columns, Drop Cap.
    var symbolDialog by remember { mutableStateOf(false) }
    var recentSymbols by remember { mutableStateOf<List<String>>(emptyList()) }
    var dateDialog by remember { mutableStateOf(false) }
    var dateChoice by remember { mutableStateOf(DateChoice(dateLanguageFor(I18n.current))) }
    var columnsDialog by remember { mutableStateOf<ColumnsForm?>(null) }
    var dropCapDialog by remember { mutableStateOf<DropCapForm?>(null) }
    // Tabs, Borders and Shading, and Zoom: each form's starting values while it is open.
    var tabsDialog by remember { mutableStateOf<TabsForm?>(null) }
    var bordersDialog by remember { mutableStateOf<BordersForm?>(null) }
    var zoomDialog by remember { mutableStateOf<ZoomForm?>(null) }
    // Manage Styles: open or not, its sort order, the list it shows, and the Modify / New dialogs over it.
    var manageStyles by remember { mutableStateOf(false) }
    // List dialogs: the multilevel definition (levels as read), and the three small ones.
    var listLevels by remember { mutableStateOf<List<LevelForm>?>(null) }
    var listDialog by remember { mutableStateOf<String?>(null) }
    var pasteSpecial by remember { mutableStateOf<PasteSpecialRequest?>(null) }
    var stylesAlphabetical by remember { mutableStateOf(false) }
    var styleEntries by remember { mutableStateOf<List<StyleEntry>>(emptyList()) }
    var modifyStyle by remember { mutableStateOf<StyleEntry?>(null) }
    var newStyleBase by remember { mutableStateOf<StyleEntry?>(null) }
    var newStyleOpen by remember { mutableStateOf(false) }
    // The Find / Replace / Go To bar; null while it is closed.
    var findBar by remember { mutableStateOf<FindState?>(null) }
    // Unsaved changes, from the engine; and the action (Open, closing the window) waiting on the user's answer.
    var unsaved by remember { mutableStateOf(false) }
    // The file the document is saved to, or null for one that has none yet.
    var docPath by remember { mutableStateOf<String?>(null) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    // The save from that question kept only part of the document (plain text, say): asked again, about that.
    var pendingKeptLess by remember { mutableStateOf(false) }
    // A recovery copy is on its way into the window: nothing is typed meanwhile.
    var restoreLoading by remember { mutableStateOf(false) }
    // How the engine says the document is shown (view, zoom, dark pages, ruler, panes); refreshed with every render.
    var viewState by remember { mutableStateOf(ViewState.DEFAULT) }
    val flat = viewState.flat
    // The zoom the pages on screen were rendered at. The engine holds the zoom (View › Zoom, the status
    // bar and a pinch all set it there); each render reads it back.
    var zoom by remember { mutableStateOf(1f) }
    // A pinch has ended and its zoom is on the way: the pages stay scaled on screen until they are re-rendered.
    var pinchPending by remember { mutableStateOf(false) }
    // The first page's size in points and the page area's size in pixels, for Page Width and One Page.
    var pagePt by remember { mutableStateOf<Size?>(null) }
    var viewportPx by remember { mutableStateOf(IntSize.Zero) }
    var rulerInfo by remember { mutableStateOf<RulerInfo?>(null) }
    var sectionInfo by remember { mutableStateOf<RulerInfo?>(null) }
    // Picture Format › Crop: the selected picture shows crop handles instead of its frame's.
    var cropMode by remember { mutableStateOf(false) }
    // Every engine command, for the all-commands list and the command form; and what is open of each.
    var catalog by remember { mutableStateOf<List<CommandInfo>>(emptyList()) }
    // What menus, tooltips and lists show for a shortcut is the person's keys, not the built-in ones (`catalog` keeps those).
    val shownCatalog = remember(catalog, keyCustom) { applyKeyText(catalog, keyCustom) }
    val catalogById = remember(shownCatalog) { shownCatalog.associateBy { it.id } }
    var showCommands by remember { mutableStateOf<String?>(null) }
    var commandForm by remember { mutableStateOf<CommandInfo?>(null) }
    // The command a set of starting values was read for, and the values: a form waits for its own.
    var formInitial by remember { mutableStateOf<Pair<String, Map<String, String>>?>(null) }
    var commandResult by remember { mutableStateOf<Pair<CommandInfo, JsonElement?>?>(null) }
    // Panes the engine keeps no open flag for (Reviewing, Selection).
    var localPanes by remember { mutableStateOf<Set<PaneKind>>(emptySet()) }
    // The colour laid over the page (View › Screen Paper Color, and Read Mode's page colour), by the engine's name.
    var paperColor by remember { mutableStateOf(AppSettings.value.paperColor) }
    LaunchedEffect(paperColor) { AppSettings.update { it.copy(paperColor = paperColor) } }
    // The view mode, zoom, ruler, panes and the like: put back into this window's fresh engine at start-up, and kept as
    // the person changes them. Nothing is kept, and the window changes no view itself, until the engine has them back.
    var viewRestored by remember { mutableStateOf(false) }
    // Set while the window shows Web Layout of its own accord, the page being wider than it.
    var autoWeb by remember { mutableStateOf(false) }
    val viewKeeper = remember { ViewKeeper { change -> AppSettings.update { it.copy(view = change(it.view ?: KeptView())) } } }
    // The panes the app remembers itself change without the engine, so without a new picture of its view.
    LaunchedEffect(localPanes) { if (viewRestored) viewKeeper.panesChanged(KeptView.of(viewState, localPanes)) }
    // What commands ask of the window (open a picker, change the theme, close), handled in order.
    val uiRequests = remember { Channel<JsonObject>(Channel.UNLIMITED) }
    // While two fingers are down the pages are only scaled on screen; the zoom is applied (and the
    // pages re-rendered sharply) when they lift.
    var pinch by remember { mutableStateOf(1f) }
    // How far apart two taps on a page may be and still count together.
    val tapSlopPx = with(LocalDensity.current) { 40.dp.toPx() }
    // The floating toolbar hides while the mouse is moving the selection (or a handle is: see PagePointer).
    var mouseSelecting by remember { mutableStateOf(false) }
    // Where each page and the page area sit on screen, to place the floating toolbar over the selection.
    val pageOrigin = remember { mutableStateMapOf<Int, Offset>() }
    var viewportOrigin by remember { mutableStateOf(Offset.Zero) }
    val screenDensity = pageDensity.density
    // From the engine's word count; of the selection when there is one.
    var counts by remember { mutableStateOf<Counts?>(null) }

    // Engine calls block, so they run off the UI thread. The native session is not thread-safe,
    // so every call (edits, geometry, rendering) goes through this lock, in the order issued.
    suspend fun perform(requests: Boolean = true, onRefused: (EngineException) -> String = ::engineFailed, block: Engine.() -> Unit) {
        status = try {
            val asked = engineLock.withLock {
                withContext(Dispatchers.Default) {
                    engine.block()
                    // Always read, so a request this caller handles itself is not left for the next command.
                    runCatching { engine.uiRequests() }.getOrDefault(emptyList())
                }
            }
            if (requests) asked.forEach { uiRequests.trySend(it) }
            revision++
            ""
        } catch (e: EngineException) {
            onRefused(e)
        }
    }

    // The user name this window's engine has, once it has been given one.
    var givenUser by remember { mutableStateOf<UserName?>(null) }
    // Keeps the user name or initials a command has just set, for this and every other window.
    fun keepUser(command: String, params: JsonObject, result: JsonElement?) {
        val before = CurrentUser.value
        CurrentUser.set(before.after(command, params, result))
        // This window's engine has it already, unless it was still to be given what another window set.
        if (givenUser == before) givenUser = CurrentUser.value
    }

    // Sticky text-highlighter mode: active highlight colour name, or null when off.
    var highlighterColor by remember { mutableStateOf<String?>(null) }
    suspend fun applyStickyHighlight() {
        val hl = highlighterColor ?: return
        val outcome = engineLock.withLock {
            withContext(Dispatchers.Default) {
                val geo = runCatching { engine.selection() }.getOrNull() ?: return@withContext null
                if (geo.rects.isEmpty()) return@withContext null
                runCatching { engine.execute("format.highlight", buildJsonObject { put("color", hl) }) }.fold(
                    onSuccess = { "" },
                    onFailure = { if (it is EngineException) engineFailed(it) else (it.message ?: tr("Highlight failed")) },
                )
            }
        } ?: return
        if (outcome.isNotEmpty()) {
            highlighterColor = null
            status = outcome
        } else {
            revision++
        }
    }
    suspend fun openEmbeddedWith() {
        val err = engineLock.withLock {
            withContext(Dispatchers.Default) {
                runCatching { engine.call("loki.openEmbeddedWith") }.exceptionOrNull()?.let {
                    if (it is EngineException) engineFailed(it) else (it.message ?: tr("Couldn't open the embedded file"))
                }
            }
        }
        status = err ?: tr("Choose an app to open the file with.")
    }

    // What the mouse gestures of PageMouse.kt ask of the app: the engine, in order, and the state they show.
    val mouseHost = object : MouseHost {
        override suspend fun probe(p: MousePress): Probe = engineLock.withLock {
            val got = withContext(Dispatchers.Default) {
                runCatching { Probe(engine.tableSpot(p.page, p.x, p.y, p.reachPt), engine.hit(p.page, p.x, p.y)) }
                    .getOrDefault(Probe(TableSpot(null, false), PointerHit(null, null, null, null)))
            }
            pagePointer.pressOwned = ownsPress(got, p)
            got
        }
        override suspend fun hit(page: Int, x: Float, y: Float): PointerHit =
            engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.hit(page, x, y) }.getOrDefault(PointerHit(null, null, null, null)) } }
        override suspend fun exec(id: String, params: JsonObject): JsonElement? {
            var out: JsonElement? = null
            perform { out = execute(id, params) }
            return out
        }
        override suspend fun setCaret(page: Int, at: Offset, pxPerPt: Float, extend: Boolean) = perform { setCaret(page, at, pxPerPt, extend) }
        override fun guide(page: Int, from: Offset?, to: Offset?) { pagePointer.mouseGuide = if (from != null && to != null) MouseGuide(page, from, to) else null }
        override fun selecting(on: Boolean) { mouseSelecting = on }
        override suspend fun selectionStrokeFinished() = applyStickyHighlight()
        override suspend fun preview(id: String, params: JsonObject) {
            engineLock.withLock {
                withContext(Dispatchers.Default) { runCatching { engine.call("loki.preview", buildJsonObject { put("command", id); put("params", params) }) } }
            }
            revision++
        }
        override suspend fun endPreview() {
            engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.endPreview") } } }
            revision++
        }
    }

    // The person's ribbon layout and key changes (Customize Ribbon, Customize Keyboard, the Quick Access Toolbar), as the
    // engine holds them. They are read after start-up and after each change, kept in the settings file, and put back
    // into a fresh engine at start-up, since the engine itself forgets them. Another open window takes up a saved change
    // the same way, at once.
    val thisWindow = remember { Any() }
    // The layout a fresh engine starts with, so an unchanged one isn't saved (and doesn't pin today's tabs).
    var defaultLayout by remember { mutableStateOf<RibbonLayout?>(null) }
    suspend fun readCustomization(save: Boolean) {
        val (layout, readKeys) = engineLock.withLock {
            withContext(Dispatchers.Default) {
                val l = runCatching { parseRibbonLayout(engine.execute("tools.customizeRibbon")) }.getOrNull()
                val k = runCatching { parseKeyCustom(engine.execute("tools.customizeKeyboard")) }.getOrNull()
                // Both also ask a front end to open their dialog; reading them is not asking for that.
                runCatching { engine.uiRequests() }
                l to k
            }
        }
        // A failed read is not "nothing customized": keep what is shown, and save and announce nothing.
        val keys = readKeys ?: return
        if (layout == null) return
        ribbonLayout = layout
        keyCustom = keys
        if (save) {
            val before = AppSettings.value
            AppSettings.update { s ->
                s.copy(
                    ribbon = layout.takeIf { it != defaultLayout }?.toJson(),
                    keys = keys.takeIf { it.commands.isNotEmpty() }?.toJson(),
                )
            }
            if (AppSettings.value != before) CustomizationChanges.announce(thisWindow)
        }
    }
    suspend fun takeUpCustomization() {
        val saved = AppSettings.value
        engineLock.withLock {
            withContext(Dispatchers.Default) {
                engine.applyCustomization(saved.ribbon, saved.keys, builtInKeys(catalog))
                runCatching { engine.uiRequests() }
            }
        }
        // Not saved here: what was just put back is what the file says.
        readCustomization(save = false)
    }
    // Runs [change] and, when [command] customizes, saves what it did. It starts from the latest saved customization, so
    // saving doesn't drop another window's change.
    suspend fun customizing(command: String, change: suspend () -> Unit) {
        if (command !in CUSTOMIZE_COMMANDS) return change()
        CustomizationChanges.lock.withLock {
            val other = CustomizationChanges.last
            if (other != null && other.by !== thisWindow && defaultLayout != null) takeUpCustomization()
            change()
            readCustomization(save = true)
        }
    }

    // A command that opens one of this app's own dialogs, from what the engine says of the document now; false for others.
    suspend fun opensOwnDialog(command: String, params: JsonObject): Boolean {
        val bare = params.isEmpty()
        when {
            command == "format.fontDialog" -> {
                // The engine only asks a UI to open it; this UI shows its own dialog from the selection's formatting.
                val state = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("format.state") as? JsonObject }.getOrNull() } }
                fontDialog = fontFormFrom(state ?: JsonObject(emptyMap()))
            }
            command == "list.define" && params["levels"] == null -> {
                val got = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("list.get") }.getOrNull() } }
                listLevels = levelsFrom(got)
            }
            params.isEmpty() && command in setOf("para.defineBullet", "para.defineNumber", "para.setNumberingValue") -> listDialog = command
            command == "styles.manage" -> manageStyles = true
            command == "styles.create" && params["name"] == null -> { newStyleBase = null; newStyleOpen = true }
            command == "styles.modify" && params["style"] == null -> {
                // The style at the caret.
                val id = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { (engine.execute("format.state") as? JsonObject)?.get("style")?.jsonPrimitive?.contentOrNull }.getOrNull() } }
                val all = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { parseStyleEntries(engine.styleList("recommended")) }.getOrDefault(emptyList()) } }
                all.firstOrNull { it.id == id }?.let { modifyStyle = it } ?: run { manageStyles = true }
            }
            command == "layout.pageSetup" && params["section"] == null -> {
                val section = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("layout.section") as? JsonObject }.getOrNull() } }
                pageDialog = pageFormFrom(section ?: JsonObject(emptyMap()))
            }
            // Insert › Symbol, Date & Time and Drop Cap, and Layout › Columns, with nothing chosen yet: this app's dialogs.
            bare && command == "insert.symbol" -> symbolDialog = true
            bare && command == "insert.dateTime" -> dateDialog = true
            bare && command == "layout.columns" -> {
                val section = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("layout.section") as? JsonObject }.getOrNull() } }
                columnsDialog = columnsFormFrom(section ?: JsonObject(emptyMap()), selected = selection.rects.isNotEmpty())
            }
            bare && command == "insert.dropCap" -> {
                val state = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.dropCap") as? JsonObject }.getOrNull() } }
                dropCapDialog = dropCapFormFrom(state ?: JsonObject(emptyMap()))
            }
            bare && (command == "para.tabs" || command == "para.borders") -> {
                val state = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.paraLines") as? JsonObject }.getOrNull() } }
                // Without the paragraph's own values, OK would write the dialog's blanks over them.
                if (state == null) status = tr("The paragraph's settings could not be read")
                else if (command == "para.tabs") tabsDialog = tabsFormFrom(state) else bordersDialog = bordersFormFrom(state)
            }
            bare && command == "view.zoom" -> {
                val view = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("view.state") as? JsonObject }.getOrNull() } }
                zoomDialog = zoomFormFrom(view ?: JsonObject(emptyMap()))
            }
            command == "para.dialog" -> {
                val state = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("para.state") as? JsonObject }.getOrNull() } }
                paraDialog = paraFormFrom(state ?: JsonObject(emptyMap()))
            }
            else -> return false
        }
        return true
    }

    // A command this app answers itself, with a dialog or pane of its own or the find bar, or Zotero's; false for the
    // rest, which the engine runs.
    suspend fun handledHere(command: String, params: JsonObject): Boolean {
        // Find, Replace and Go To live in a bar above the page. Commands with text go straight to the engine.
        val bare = params.isEmpty()
        val open: FindMode? = when {
            command == "edit.find" && bare || command == "edit.advancedFind" && bare -> FindMode.Find
            command == "edit.findReplace" -> if (params["tab"]?.jsonPrimitive?.contentOrNull == "find") FindMode.Find
                else if (params["tab"]?.jsonPrimitive?.contentOrNull == "goto") FindMode.GoTo else FindMode.Replace
            command == "edit.goto" && bare -> FindMode.GoTo
            (command == "edit.findNext" || command == "edit.findPrevious") && bare && findBar?.query.isNullOrEmpty() -> FindMode.Find
            else -> null
        }
        // Panes the engine only lists the contents of: this app keeps them open or closed.
        val pane = if (bare) LOCAL_PANES[command] else null
        when {
            isZotero(command) -> {
                perform { execute(command, params) }
                if (status.isEmpty()) { zoteroBusy = true; zoteroRevision++ } else { zoteroFailure = status; status = "" }
            }
            command == "app.openEmbeddedWith" -> openEmbeddedWith()
            open != null -> findBar = (findBar ?: FindState()).copy(mode = open)
            pane != null -> localPanes = if (pane in localPanes) localPanes - pane else localPanes + pane
            command == "tools.search" && bare -> showCommands = ""
            else -> return opensOwnDialog(command, params)
        }
        return true
    }

    // Runs a command, bridging the system clipboard: Copy and Cut hand the engine's text to it,
    // and Paste passes its text in (the engine pastes its own richer copy when the text matches).
    var lastCopied by remember { mutableStateOf<String?>(null) }
    suspend fun runInEngine(command: String, params: JsonObject) {
        var p = params
        if (command.startsWith("edit.paste")) {
            val clip = withContext(Dispatchers.Default) { clipboardContent() }
            p = pasteParams(command, params, clip, lastCopied)
        }
        if (command == "edit.pasteSpecial" && params["as"] == null) {
            // The engine lists what the clipboard can be pasted as; this UI asks which.
            val listed = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute(command, p) }.getOrNull() } }
            val formats = parsePasteFormats(listed)
            if (formats.isEmpty()) status = tr("The clipboard is empty") else pasteSpecial = PasteSpecialRequest(formats, p)
            return
        }
        // Deleting many comments at once says how many went (#104); the answer is read once the command has run.
        var answer: JsonElement? = null
        perform {
            val r = execute(command, p)
            answer = r
            // The engine's renderer draws plain paper; the colour laid over it is this app's to remember.
            if (command == "view.paperColor") paperColor = (r as? JsonObject)?.get("paperColor")?.jsonPrimitive?.contentOrNull
            if (command == "edit.copy" || command == "edit.cut") {
                copied(r)?.let { clip ->
                    setClipboardContent(clip)
                    lastCopied = clip.text
                }
            }
        }
        keepUser(command, p, answer)
        if (status.isEmpty()) deletedManySummary(command, p, answer)?.let { status = it }
        if (command.startsWith("styles.") || command.startsWith("file.") || command.startsWith("design.")) stylesRevision++
    }

    // Runs a command: in this app ([handledHere]) or the engine ([runInEngine]).
    suspend fun runCommandNow(command: String, params: JsonObject) {
        if (isReadAloud(command)) readAloudRevision++
        // Find Next and Previous on their own find the find bar's text again.
        val findAgain = findBar?.takeIf { (command == "edit.findNext" || command == "edit.findPrevious") && params.isEmpty() && it.query.isNotEmpty() }
        when {
            findAgain != null -> runCommandNow(command, findParams(findAgain))
            command == "review.comments" -> runCommandNow("view.commentsPane", JsonObject(emptyMap()))
            !handledHere(command, params) -> runInEngine(command, params)
        }
    }

    suspend fun runCommand(command: String, params: JsonObject = JsonObject(emptyMap())) = customizing(command) { runCommandNow(command, params) }

    // Sets the zoom where it lives, in the engine; the next render reads it back and draws at it.
    suspend fun setZoom(z: Float) {
        runCommand("view.zoom", buildJsonObject { put("value", (z * 100).roundToInt().coerceIn(10, 500)) })
        if (status.isNotEmpty()) { pinch = 1f; pinchPending = false }
    }

    var saveFailure by remember { mutableStateOf<String?>(null) }
    var openFailure by remember { mutableStateOf<String?>(null) }
    // A document that has a password, waiting for it: the dialog asks, and opens it again with what is typed.
    var passwordAsk by remember { mutableStateOf<PasswordAsk?>(null) }
    val pickFailed = LocalPickFailed.current
    val usersFiles = LocalUsersFiles.current
    // A window brought back fetches its document before there is anything to type on.
    var opening by remember { mutableStateOf(restoredWindow && initialPath != null) }
    val stopWaiting = remember { CompletableDeferred<Unit>() }
    // The document the window was to have and couldn't open: still the one it has, until it moves to another.
    var unreached by remember { mutableStateOf<String?>(null) }
    // How many saves are on their way to the person's file. The window doesn't close or change documents meanwhile.
    var savesUnderWay by remember { mutableStateOf(0) }
    // Set when the last save worked but left the document unsaved (it changed on the way).
    var savedBehind by remember { mutableStateOf(false) }

    // Runs a command that writes a file, through to the person's own. Null when the engine refused it (the status says
    // why). A copy that failed is shown in a dialog. [requests] false: the caller answers the engine's questions itself.
    suspend fun writeFile(command: String, params: JsonObject, requests: Boolean = true): SaveOutcome? {
        // About this save only: one the engine refuses has nothing left behind.
        savedBehind = false
        savesUnderWay++
        val outcome = try {
            saveToUsersFile(
                engine, engineLock, command, params,
                SaveSteps(usersFiles::prepare, usersFiles::destination, onHeld = { unsaved = true; revision++ }, publish = usersFiles::publish),
            )
        } catch (e: EngineException) {
            status = engineFailed(e)
            return null
        } finally {
            savesUnderWay--
        }
        status = ""
        val savesIt = savesDocument(command, params)
        val keptLess = savesIt && outcome is SaveOutcome.Saved && !outcome.keepsAll
        savedBehind = savesIt && outcome is SaveOutcome.Saved && !outcome.upToDate && !keptLess
        // Known now; the next picture of the engine is a moment off, and a close in that moment shouldn't ask.
        if (savesIt && outcome is SaveOutcome.Saved) unsaved = !outcome.upToDate
        if (savedBehind) status = tr("Saved, but the document has changes that are not in the file yet.")
        if (keptLess) status = keptLessThanAll()
        if (requests) outcome.requests.forEach { uiRequests.trySend(it) }
        if (outcome is SaveOutcome.Refused) status = outcome.why
        if (outcome is SaveOutcome.CopyFailed) {
            saveFailure = if (savesIt) outcome.why + "\n\n" + tr("Your document is still open, and not saved.") else outcome.why
        }
        revision++
        return outcome
    }

    // Runs [c] with [params] for a form or a menu and returns why it failed (null when it ran). An answer
    // worth reading is shown; a file the command wrote is handed to the place the person picked.
    suspend fun executeFromUi(c: CommandInfo, params: JsonObject, showResult: Boolean = true): String? {
        var result: JsonElement? = null
        if (isReadAloud(c.id)) readAloudRevision++
        var copyFailed = false
        // After a save that worked, anything in the status is a note about it and not why it failed.
        var written = false
        if (writesFile(c.id)) {
            val outcome = writeFile(c.id, params)
            result = (outcome as? SaveOutcome.Saved)?.result ?: (outcome as? SaveOutcome.NotSaved)?.result
            copyFailed = outcome is SaveOutcome.CopyFailed
            written = outcome is SaveOutcome.Saved
        } else {
            customizing(c.id) {
                perform {
                    result = execute(c.id, params)
                    if (c.id == "view.paperColor") paperColor = (result as? JsonObject)?.get("paperColor")?.jsonPrimitive?.contentOrNull
                }
            }
        }
        keepUser(c.id, params, result)
        if (!written && status.isNotEmpty()) return status.also { status = "" }
        if (written && status.isEmpty()) {
            (result as? JsonObject)?.get("warning")?.jsonPrimitive?.contentOrNull?.let { status = engineMessage(it) }
        }
        // It ran: deleting many comments at once says how many went (#104), as from the ribbon.
        deletedManySummary(c.id, params, result)?.let { status = it }
        if (STYLE_COMMAND_PREFIXES.any { c.id.startsWith(it) }) stylesRevision++
        // The failure has its dialog; a result beside it would read as success.
        if (showResult && !copyFailed && showsResult(c, result)) commandResult = c to result
        return null
    }

    // Local recovery: the engine keeps a copy of unsaved work in the app's folder and is ticked now and then to do it.
    var recovery by remember { mutableStateOf(RecoveryState.NONE) }
    var recoverDialog by remember { mutableStateOf(false) }
    var languageDialog by remember { mutableStateOf(false) }
    var exportCopyDialog by remember { mutableStateOf(false) }
    var pendingRadioExport by remember { mutableStateOf<Triple<Long?, Int, CopyFormat>?>(null) }
    var embeddedFileDialog by remember { mutableStateOf<EmbeddedFileInfo?>(null) }
    // View › Split: the page area twice, one above the other (the engine asks for it with a `toggle` request).
    var split by remember { mutableStateOf(false) }
    // View Side by Side: the window this one is beside, and whether they scroll together; Switch Windows' list.
    var sideBySideWith by remember { mutableStateOf<Int?>(null) }
    var syncScroll by remember { mutableStateOf(false) }
    var switchWindows by remember { mutableStateOf<List<OpenWindow>?>(null) }
    var pickSideBySide by remember { mutableStateOf<List<OpenWindow>?>(null) }
    var keyboard by remember { mutableStateOf<KeyCustom?>(null) }
    var ribbonDialog by remember { mutableStateOf<RibbonLayout?>(null) }
    // Full Screen, Focus and Full Screen view fill the screen; the platform does that to the window.
    val fullScreenWanted = wantsFullScreen(viewState)
    LaunchedEffect(fullScreenWanted) { windowHost?.setFullScreen(fullScreenWanted) }
    // The app's theme, which the File menu can set apart from the system's.
    LaunchedEffect(darkTheme, windowHost) { windowHost?.setDark(darkTheme) }
    LaunchedEffect(selection.obj?.kind, selection.obj?.page) { if (selection.obj?.kind != "image") cropMode = false }
    // An untitled document's number (#46), the window's while its document has no file: kept as one untitled document
    // replaces another (the blank one under the start screen by a new one, say), given up once there is a file. None
    // for the start screen, or before the document a window was opened for has arrived.
    var untitledNumber by remember { mutableStateOf<Int?>(null) }
    val document = commandState.document
    LaunchedEffect(document) { highlighterColor = null; pendingRadioExport = null; embeddedFileDialog = null }
    // A window opened for a file first shows the blank document that file replaces: that one is never named. (One opened
    // for a template keeps the number its blank document took: the template's replaces it.)
    var placeholder by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(document, docPath, start, viewRestored, opening) {
        val openingFile = initialPath != null && templateOfRequest(initialPath) == null
        if (openingFile && placeholder == null && document != null) placeholder = document
        val settledBlank = document != null && document != placeholder && !start && viewRestored && !opening
        if (docPath != null) untitledNumber = null
        else if (untitledNumber == null && settledBlank) {
            untitledNumber = UntitledNumbers.next()
        }
    }
    val shownNumber = untitledNumber?.takeIf { docPath == null && !start }
    LaunchedEffect(docPath, unsaved, shownNumber, I18n.version) { windowHost?.setTitle(windowTitle(docPath, unsaved, shownNumber)) }
    var recipients by remember { mutableStateOf<RecipientTable?>(null) }
    var recipientsError by remember { mutableStateOf<String?>(null) }
    // The current values a command's form starts with: read with the command's reader (see FORM_DEFAULTS), never by running the command.
    LaunchedEffect(commandForm) {
        val c = commandForm ?: return@LaunchedEffect
        val source = FORM_DEFAULTS[c.id]
        formInitial = c.id to if (source == null) emptyMap() else engineLock.withLock {
            withContext(Dispatchers.Default) {
                val reported = runCatching { engine.execute(source.reader) }.getOrNull()
                runCatching { engine.uiRequests() }
                formDefaults(source, reported)
            }
        }
    }
    var printDialog by remember { mutableStateOf(false) }
    var infoDialog by remember { mutableStateOf(false) }
    // File › Options: the page asked for, once open, and the settings read when it opens.
    var optionsPane by remember { mutableStateOf<OptionsPane?>(null) }
    var optionsForm by remember { mutableStateOf<OptionsForm?>(null) }
    var optionsError by remember { mutableStateOf<String?>(null) }
    var docInfo by remember { mutableStateOf<DocInfo?>(null) }
    var infoError by remember { mutableStateOf<String?>(null) }
    // The copy being restored: it loads in the background and opens on a tick, after which it is no longer listed.
    var restoring by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val dir = profileDir()?.let { "$it/recovery" } ?: return@LaunchedEffect
        engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.enableRecovery", buildJsonObject { put("dir", dir) }) } } }
        var refreshed = false
        while (true) {
            val state = engineLock.withLock {
                withContext(Dispatchers.Default) {
                    runCatching { engine.call("loki.recoveryTick") }
                    if (!refreshed) refreshed = runCatching { engine.execute("file.recover", buildJsonObject { put("refresh", true) }) }.isSuccess
                    val r = runCatching { engine.execute("file.recover") }.getOrNull()
                    runCatching { engine.uiRequests() }
                    parseRecoveryState(r)
                }
            }
            recovery = state
            val id = restoring
            if (id != null && !state.busy && state.copies.none { it.id == id }) {
                restoring = null
                start = false
                revision++
                stylesRevision++
            }
            kotlinx.coroutines.delay(2000)
        }
    }

    LaunchedEffect(Unit) {
        // Before any document is opened, so that a document's own zoom wins over the kept one.
        val kept = AppSettings.value.view ?: KeptView()
        val user = CurrentUser.value
        // As the engine has it: a pane that couldn't be put back isn't one the person closed.
        val shown = engineLock.withLock {
            withContext(Dispatchers.Default) {
                engine.applyView(kept)
                if (engine.applyUser(user)) givenUser = user
                runCatching { parseViewState(engine.execute("view.state")) }.getOrElse { warnOnce("view.state", it, ViewState.DEFAULT) }
            }
        }
        localPanes = kept.panes.filter { it.flag == null }.toSet()
        viewKeeper.startsWith(KeptView.of(shown, localPanes).panes)
        if (installDocumentFonts(engine, engineLock)) revision++
        val fromTemplate = templateOfRequest(initialPath)
        if (fromTemplate != null) {
            val (id, params) = fromTemplate.command()
            perform { execute(id, params) }
            stylesRevision++
        } else if (initialPath != null) {
            val path = if (restoredWindow) {
                // In a scope of its own, so that it can be left behind: a provider may never answer.
                val fetch = CoroutineScope(Dispatchers.IO).async { usersFiles.currentCopy(initialPath) }
                select<String?> {
                    fetch.onAwait { it }
                    stopWaiting.onAwait { null }
                }
            } else initialPath
            if (path == null) {
                unreached = initialPath
                openFailure = tr("The document this window had couldn't be read. Open it again when it is available.")
            } else {
                perform(onRefused = { e -> passwordAskAfter(e, path)?.let { passwordAsk = it; "" } ?: engineFailed(e) }) { openFile(path, usersFiles) }
                if (status.isNotEmpty()) unreached = initialPath
                else if (passwordAsk == null && usersFiles.isUnsent(path)) saveFailure = neverReachedTheFile()
            }
            stylesRevision++
        }
        viewRestored = true
        opening = false
        // A picture of the view from here on, which what is kept is compared against.
        revision++
    }
    // A name set in any window is every window's. One this window's document refuses is tried again as things change
    // here: its protection may stop, or another document take its place.
    val user = CurrentUser.value
    LaunchedEffect(user, viewRestored, if (user == givenUser) 0 else revision) {
        if (!viewRestored || user == givenUser) return@LaunchedEffect
        if (engineLock.withLock { withContext(Dispatchers.Default) { engine.applyUser(user) } }) givenUser = user
    }
    // The font families to pick from: the bundled ones, the document's, and those installed on the system (which the font
    // database scans as it needs them); read again when asked to load the system's.
    var fontsRevision by remember { mutableStateOf(0) }
    LaunchedEffect(fontsRevision) {
        fontFamilies = engineLock.withLock {
            withContext(Dispatchers.Default) {
                runCatching { parseFontFamilies(engine.execute("font.list", buildJsonObject { put("all", true) })) }.getOrDefault(emptyList())
            }
        }
    }

    // Every engine command's keyboard shortcuts, by chord.
    var shortcuts by remember { mutableStateOf<Map<Chord, String>>(emptyMap()) }
    // Read again when the interface language changes, for the labels.
    LaunchedEffect(I18n.version) {
        val commands = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.commands() }.getOrNull() } }
        ribbon = commands?.let { runCatching { parseRibbon(it) }.getOrNull() }.orEmpty()
        catalog = runCatching { parseCommands(commands) }.getOrDefault(emptyList())
        shortcuts = commands?.let { runCatching { parseShortcuts(it, apart = appleKeys) }.getOrNull() }.orEmpty()
    }

    LaunchedEffect(catalog.isNotEmpty()) {
        if (catalog.isEmpty()) return@LaunchedEffect
        defaultLayout = engineLock.withLock {
            withContext(Dispatchers.Default) {
                runCatching { parseRibbonLayout(engine.execute("tools.customizeRibbon")) }.getOrNull().also { runCatching { engine.uiRequests() } }
            }
        }
        CustomizationChanges.lock.withLock { takeUpCustomization() }
    }
    // A change another window saved. Not before this window has its own start-up done, which reads the latest anyway.
    val change = CustomizationChanges.last
    LaunchedEffect(change) {
        if (change != null && change.by !== thisWindow && defaultLayout != null) CustomizationChanges.lock.withLock { takeUpCustomization() }
    }
    val shownRibbon = remember(ribbon, ribbonLayout, catalogById, keyCustom) {
        val keyed = applyRibbonKeyText(ribbon, keyCustom)
        ribbonLayout?.let { applyRibbonLayout(keyed, it, catalogById) } ?: keyed
    }
    // The engine's keys for the File menu's commands, as the person has them now.
    val fileKeys = remember(catalogById) { FILE_MENU.mapNotNull { item -> catalogById[item?.id]?.let { it.id to it.shortcut } }.toMap() }
    val keyMap = remember(shortcuts, keyCustom) { applyKeyOverrides(shortcuts, keyCustom) }

    // The Equation tab's structures and symbols don't change while the app runs.
    var equationGallery by remember { mutableStateOf(EquationGallery.EMPTY) }
    LaunchedEffect(Unit) {
        equationGallery = engineLock.withLock {
            withContext(Dispatchers.Default) { runCatching { parseEquationGallery(engine.execute("equation.gallery")) }.getOrDefault(EquationGallery.EMPTY) }
        }
    }
    LaunchedEffect(stylesRevision) {
        styles = engineLock.withLock {
            withContext(Dispatchers.Default) {
                runCatching { parseStyles(engine.styleList("recommended")) }.getOrDefault(emptyList())
            }
        }
    }

    LaunchedEffect(stylesRevision, manageStyles, stylesAlphabetical, listLevels != null) {
        if (!manageStyles && listLevels == null) return@LaunchedEffect
        styleEntries = engineLock.withLock {
            withContext(Dispatchers.Default) {
                runCatching { parseStyleEntries(engine.styleList(if (stylesAlphabetical) "alphabetical" else "recommended")) }.getOrDefault(emptyList())
            }
        }
    }

    // Page Width and One Page: the zoom that fits the first page to the page area, to two decimals so
    // a pixel of jitter in the window's size doesn't re-render.
    val fitTarget = pagePt?.takeIf { viewState.fit.isNotEmpty() }?.let { pg ->
        val gutter = 32f * screenDensity
        fitZoom(viewState.fit, Size(pg.width, pg.height), Size(viewportPx.width - gutter, viewportPx.height - gutter), PAGE_SCALE * screenDensity.coerceIn(0.5f, 4f))
            ?.let { ((it * 100f).roundToInt() / 100f).coerceIn(MIN_ZOOM, maxZoomFor(screenDensity)) }
    }
    // Read again when the interface language changes, for why commands are off.
    LaunchedEffect(revision, fitTarget, I18n.version) {
        // Geometry and pixels come from the same engine state and are published together, so the
        // caret is never drawn over a page image from before the edit.
        val shownZoom = zoom
        val panes = paneWindows.values.toList()
        val generation = ++layoutCount[0]
        var restored = false
        val snap = engineLock.withLock {
            // Asked while the engine is held: a picture taken earlier shows a view not yet put back.
            restored = viewRestored
            withContext(Dispatchers.Default) {
                val sel = runCatching { engine.selection() }.getOrDefault(SelectionGeometry(null, emptyList()))
                // Web Layout, Draft and Outline are one continuous column, not sheets of paper.
                val view = runCatching { parseViewState(engine.execute("view.state")) }.getOrElse { warnOnce("view.state", it, ViewState.DEFAULT) }
                // The engine holds the zoom; a fit (Page Width, One Page) is worked out from the window.
                val z = (if (view.fit.isNotEmpty()) fitTarget ?: shownZoom else view.zoom).coerceIn(MIN_ZOOM, maxZoomFor(screenDensity))
                val renderScale = pagePxPerPt(z, screenDensity)
                val counts = runCatching { parseCounts(engine.execute("review.wordCount") as JsonObject) }.getOrElse { warnOnce("review.wordCount", it, null) }
                val cmdState = runCatching { parseCommandState(engine.commandState()) }.getOrElse { warnOnce("loki.commandState", it, CommandState.EMPTY) }
                val characters = runCatching { parseFormatState(engine.execute("format.state")) }.getOrDefault(FormatState.EMPTY)
                // The caret's list, read only while numbering is on there: which preset the Numbering gallery ticks.
                val numbering = if ("para.numbering" in cmdState.on) runCatching { numberingPreset(engine.execute("list.get")) }.getOrNull() else null
                val fmt = FormatState(characters.font, characters.size, characters.color, characters.highlight, numbering)
                val info = runCatching { engine.execute("file.info") as? JsonObject }.getOrNull()
                val dirty = info?.get("dirty")?.jsonPrimitive?.booleanOrNull == true
                val path = info?.get("path")?.jsonPrimitive?.contentOrNull
                val section = if (!view.flat) runCatching { parseRulerInfo(engine.execute("layout.section")) }.getOrNull() else null
                val ruler = section.takeIf { view.ruler }
                // Every page's size, and pixels only for what the page areas show: a document of any length fits in memory.
                val attempt = runCatching { engine.drawPages(renderScale, panes, pageGapPx, generation) }
                val drawn = attempt.getOrElse { warnOnce("loki.pages", it, DrawnPages.NONE) }
                Snapshot(
                    sel, drawn, view, z, counts, cmdState, dirty, fmt, path,
                    pagePt = drawn.firstPt?.let { Size(it.width, it.height) }, ruler = ruler, section = section,
                    layoutFailed = attempt.isFailure,
                )
            }
        }
        selection = snap.selection
        viewState = snap.view
        zoom = snap.zoom
        if (pinchPending) { pinch = 1f; pinchPending = false }
        snap.pagePt?.let { pagePt = it }
        rulerInfo = snap.ruler
        sectionInfo = snap.section
        counts = snap.counts
        commandState = snap.commands
        formatState = snap.format
        unsaved = snap.dirty
        docPath = snap.path
        if (restored) {
            viewKeeper.saw(KeptView.of(snap.view, localPanes), snap.path)
            // Which document the window has, for a system that may end the app and bring the window back. From a picture
            // taken after the first one opened: before it, "none" would replace the one to come.
            if (snap.path != null || snap.dirty) unreached = null
            windowHost?.setDocument(snap.path ?: unreached)
        }
        snap.path?.let { p -> if (AppSettings.value.recents.firstOrNull()?.path != p) AppSettings.update { it.withRecent(p, nowMillis(), PlatformFiles.source(p)) } }
        pages = snap.pages
        if (snap.layoutFailed) status = tr(PAGES_NOT_SHOWN)
        else if (status == tr(PAGES_NOT_SHOWN)) status = ""
    }
    // Scrolling brings other strips into view: they are drawn as it does, and those left far behind are let go.
    // The gap in pixels changes when the window moves to a screen of another density.
    val currentGapPx by rememberUpdatedState(pageGapPx)
    LaunchedEffect(Unit) {
        val shown = ShownPages(pages = { pages }, publish = { pages = it }, panes = { paneWindows.values.toList() }, gap = { currentGapPx })
        val news = StripNews(
            outdated = { revision++ },
            drawFailed = { e ->
                if (e != null) warnOnce("loki_render_slice", e, Unit)
                status = tr(PAGES_NOT_SHOWN)
            },
        )
        drawStripsInView(engine, engineLock, shown, news)
    }

    var showAbout by remember { mutableStateOf(false) }
    var showUpdates by remember { mutableStateOf(false) }
    // Bumped when the recent list changes so the start screen redraws.
    var recentsRevision by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    // The tip on a tracked change under a resting mouse or pen (#106).
    val changeTips = remember(engine) {
        ChangeTips(scope) { point -> engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.changeAt", point) }.getOrNull() } } }
    }
    // Any change to the document or the view (an edit, an accept, undo, zoom) takes a shown tip away: what it named may be
    // gone. A tip still waiting is left to come: it asks the engine after the change, so it reads what is there then.
    LaunchedEffect(revision) { changeTips.clearShown() }
    // With a voice of its own the app reads the sentences, and the engine's player only keeps the place.
    LaunchedEffect(Unit) {
        if (speech != null) engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.speechVoice", buildJsonObject { put("own", true) }) } } }
    }
    LaunchedEffect(readAloudRevision) {
        if (readAloudRevision == 0) return@LaunchedEffect
        readAloud = engineLock.withLock {
            withContext(Dispatchers.Default) { runCatching { parseReadAloud(engine.execute("readAloud.status")) }.getOrNull() }
        }
    }
    LaunchedEffect(zoteroRevision) {
        if (zoteroRevision == 0) return@LaunchedEffect
        do {
            var busy = false
            // The reply is taken up before the lock is let go, so an answer sent next isn't undone by an older reply.
            engineLock.withLock {
                withContext(Dispatchers.Default) { runCatching { parseZoteroPoll(engine.call("loki.zoteroPoll")) } }
                    .onSuccess { poll ->
                        if (poll.changed) { revision++; stylesRevision++ }
                        if (poll.activate) windowHost?.toFront()
                        zoteroQuestion = poll.question
                        poll.ended?.let { if (it.failed) zoteroFailure = it.message else status = it.message }
                        busy = poll.busy
                    }
                    // `loki-ffi` gives up the command when answering it fails.
                    .onFailure { zoteroQuestion = null; zoteroFailure = it.message ?: tr("Zotero: error") }
            }
            zoteroBusy = busy
            if (busy) delay(ZOTERO_POLL_MS)
        } while (busy)
    }
    val reading = readAloud
    LaunchedEffect(reading?.playing, reading?.index, reading?.text, reading?.rate) {
        val r = reading
        // Without a voice of its own the engine reads (on the desktop); the bar still shows where it is.
        if (speech == null) return@LaunchedEffect
        if (r == null || !r.playing || r.text == null) { speech.stop(); return@LaunchedEffect }
        // The sentence being read is selected, so it shows and the page follows it.
        if (r.start != null && r.end != null) perform(requests = false) { execute("select.range", buildJsonObject { put("anchor", r.start); put("focus", r.end) }) }
        speech.speak(r.text, r.rate) { scope.launch { runCommand(if (r.last) "readAloud.stop" else "readAloud.next") } }
    }
    DisposableEffect(Unit) { onDispose { speech?.stop() } }

    // Save, or Save As for a document that has no file yet; [asWord] asks for a place for a Word document whatever file
    // it has. What came of the last write, null when there was none. Only once the person's file holds all of the
    // document (saved, and up to date) may what comes next (closing, opening another) go ahead.
    suspend fun saveDocument(asWord: Boolean = false): SaveOutcome? {
        if (!asWord) {
            // Save asks for a place itself, so the engine's request for one is not also acted on.
            val first = writeFile("file.save", JsonObject(emptyMap()), requests = false)
            if (first !is SaveOutcome.NotSaved) return first
        }
        // The document's own name, or its untitled one: the picker suggests it.
        val stem = docPath?.substringAfterLast('/')?.substringAfterLast('\\')?.substringBeforeLast('.') ?: shownNumber?.let(::untitledName)
        val name = if (asWord) (stem ?: tr("Document")) + ".docx" else stem?.let { "$it.docx" } ?: ""
        val target = withContext(Dispatchers.IO) { usersFiles.pick(save = true, suggestedName = name, failed = pickFailed) } ?: return null
        return writeFile("file.saveAs", buildJsonObject { put("path", target) })
    }

    // Runs [action] now, or after the user has chosen what to do with unsaved changes.
    // Not while a save is on its way: it could yet fail, with the window or the document gone.
    fun guarded(action: () -> Unit) {
        pendingKeptLess = false
        if (savesUnderWay > 0) status = tr("Wait for the save to finish, then try again.")
        else if (unsaved) pendingAction = action else action()
    }

    LaunchedEffect(closeRequest) { if (closeRequest > 0) guarded(onClose) }
    // Whether closing would ask: where the system's Back closes windows, it comes to the app only then.
    val closeAsks = unsaved || savesUnderWay > 0
    LaunchedEffect(closeAsks, windowHost) { windowHost?.setCloseAsks(closeAsks) }
    // Out of sight, the app may be ended with no warning: unsaved work is copied now, not when its turn comes. The window
    // starts it as it goes, and it runs at once: an effect would wait for a frame, which Android may not draw while the
    // window is out of sight (#92).
    DisposableEffect(windowHost) {
        windowHost?.whenLeaving {
            scope.launch(Dispatchers.Default) { engineLock.withLock { runCatching { engine.call("loki.recoveryCopyNow") } } }
        }
        onDispose { windowHost?.whenLeaving(null) }
    }
    // A document is blank when nothing was typed and it has no file; opening another then reuses this window.
    fun isBlank() = docPath == null && !unsaved && (counts?.characters ?: 0) == 0

    // The gallery over the document (File › New from Template), and the personal templates it and the start screen list.
    var templateDialog by remember { mutableStateOf(false) }
    var personalTemplates by remember { mutableStateOf<List<TemplateChoice.File>>(emptyList()) }
    LaunchedEffect(start, templateDialog) {
        if (!start && !templateDialog) return@LaunchedEffect
        personalTemplates = engineLock.withLock {
            withContext(Dispatchers.Default) {
                val listed = runCatching { engine.execute("file.listTemplates") }.getOrNull()
                runCatching { engine.uiRequests() }
                parsePersonalTemplates(listed)
            }
        }
    }

    // A new document from [t]: here when this window is blank, else in a window of its own where there are windows.
    fun newFromTemplate(t: TemplateChoice) {
        templateDialog = false
        start = false
        if (onNewWindow != null && !isBlank()) { onNewWindow(t.asRequest()); return }
        guarded {
            unreached = null
            scope.launch {
                val (id, params) = t.command()
                perform { execute(id, params) }
                stylesRevision++
            }
        }
    }

    // Asks for a template file, then makes a document from it.
    fun browseTemplate() {
        scope.launch {
            val path = withContext(Dispatchers.IO) { PlatformFiles.pick(save = false, failed = pickFailed) } ?: return@launch
            newFromTemplate(TemplateChoice.File(path, path.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')))
        }
    }

    // A document with a password is not a failure: the dialog asks for it, and opens it again with what is typed.
    suspend fun openHere(path: String, password: String? = null) {
        passwordAsk = null
        start = false
        perform(onRefused = { e -> passwordAskAfter(e, path)?.let { passwordAsk = it; "" } ?: engineFailed(e) }) { openFile(path, usersFiles, password) }
        if (status.isEmpty() && passwordAsk == null && usersFiles.isUnsent(path)) saveFailure = neverReachedTheFile()
        stylesRevision++
    }

    // The copy opens in place of what the window shows, which stays in the engine out of sight: so this is guarded as
    // opening is. The engine is held until the copy has arrived, so nothing is typed or saved in between.
    fun restoreCopy(c: RecoveryCopy) = guarded {
        scope.launch {
            restoreLoading = true
            status = try {
                engineLock.withLock { withContext(Dispatchers.Default) { engine.restoreAndWait(c.id) } }
                restoring = c.id
                revision++
                ""
            } catch (e: EngineException) {
                engineFailed(e)
            } finally {
                restoreLoading = false
            }
        }
    }
    fun discardCopy(c: RecoveryCopy) {
        scope.launch {
            perform(requests = false) { execute("file.recover", buildJsonObject { put("discard", c.id) }) }
            recovery = recovery.copy(copies = recovery.copies.filter { it.id != c.id })
        }
    }
    fun reclaimBackups() {
        scope.launch {
            perform(requests = false) { execute("file.recover", buildJsonObject { put("reclaimBackups", true) }) }
            val fresh = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("file.recover") }.getOrNull() } }
            if (fresh != null) recovery = parseRecoveryState(fresh)
        }
    }

    // The engine lays the pages out and writes the PDF with the options chosen; the platform prints it.
    suspend fun printWith(options: PrintOptions) {
        val path = withContext(Dispatchers.Default) { printJobPath() }
        perform(requests = false) { execute("file.printPdf", options.toParams(path)) }
        if (status.isEmpty()) status = withContext(Dispatchers.Default) { printPdf(path, "$APP_NAME document") } ?: ""
    }

    // File › Info (and Properties): the document's facts and properties, read when the dialog opens.
    LaunchedEffect(infoDialog, revision) {
        if (!infoDialog) return@LaunchedEffect
        infoError = null
        docInfo = engineLock.withLock { withContext(Dispatchers.Default) { parseDocInfo(runCatching { engine.execute("file.info") }.getOrNull()) } }
    }
    LaunchedEffect(optionsPane) {
        if (optionsPane == null) return@LaunchedEffect
        optionsError = null
        optionsForm = engineLock.withLock {
            withContext(Dispatchers.Default) {
                val r = runCatching { engine.execute("file.options") }.getOrNull()
                runCatching { engine.uiRequests() }
                parseOptions(r)
            }
        }
        if (optionsForm == null) optionsError = tr("The settings could not be read")
    }
    fun applyOptions(changes: JsonObject) {
        scope.launch {
            var answer: JsonElement? = null
            perform(requests = false) { answer = execute("file.options", changes) }
            keepUser("file.options", changes, answer)
            if (status.isNotEmpty()) { optionsError = status; status = ""; return@launch }
            optionsPane = null; optionsForm = null
        }
    }
    fun saveProperties(changes: JsonObject) {
        scope.launch {
            perform(requests = false) { execute("file.properties", changes) }
            if (status.isNotEmpty()) { infoError = status; status = ""; return@launch }
            infoDialog = false
        }
    }

    // Mailings › Edit Recipient List: read the list (the command reports it when given nothing), edit it as a table, write it back.
    suspend fun openRecipients() {
        val table = engineLock.withLock {
            withContext(Dispatchers.Default) {
                val r = runCatching { engine.execute("mailings.editRecipients") }
                runCatching { engine.uiRequests() }
                r.map { parseRecipients(it) }
            }
        }
        table.onFailure { status = it.message ?: tr("The recipient list could not be read"); return }
        recipients = table.getOrNull() ?: RecipientTable(emptyList(), emptyList())
        recipientsError = null
    }
    fun saveRecipients(t: RecipientTable) {
        scope.launch {
            perform(requests = false) { execute("mailings.editRecipients", t.toParams()) }
            if (status.isNotEmpty()) { recipientsError = status; status = ""; return@launch }
            recipients = null
        }
    }

    // Customize Keyboard: what the person changed, read (the command reports it, and its request to open a dialog is
    // dropped, since this is that dialog), then changed a step at a time.
    suspend fun keyboardCall(params: JsonObject): Result<KeyCustom> {
        var r: JsonElement? = null
        customizing("tools.customizeKeyboard") { perform(requests = false) { r = execute("tools.customizeKeyboard", params) } }
        if (status.isNotEmpty()) return Result.failure(IllegalStateException(status.also { status = "" }))
        return Result.success(parseKeyCustom(r))
    }
    suspend fun openKeyboard() {
        keyboardCall(JsonObject(emptyMap())).onSuccess { keyboard = it }.onFailure { status = it.message.orEmpty() }
    }

    // Customize Ribbon: each change is sent on its own, and the answer holds the layout as it is now.
    suspend fun ribbonCall(params: JsonObject): Result<JsonElement> {
        var r: JsonElement? = null
        customizing("tools.customizeRibbon") { perform(requests = false) { r = execute("tools.customizeRibbon", params) } }
        if (status.isNotEmpty()) return Result.failure(IllegalStateException(status.also { status = "" }))
        return r?.let { Result.success(it) } ?: Result.failure(IllegalStateException(tr("The ribbon layout could not be read")))
    }
    suspend fun openRibbonDialog() {
        ribbonCall(JsonObject(emptyMap()))
            .onSuccess { r -> ribbonDialog = parseRibbonLayout(r) }
            .onFailure { status = it.message.orEmpty() }
    }

    // View › Window: the engine has one document per session and leaves windows to the front end.
    fun startSideBySide(other: Int) {
        val why = windowHost?.sideBySide(other, true)
        if (why != null) status = why else { sideBySideWith = other; status = "" }
    }
    fun runWindowCommand(id: String) {
        val host = windowHost
        val others = host?.others().orEmpty()
        when (id) {
            "view.switchWindows" -> if (others.isEmpty()) status = tr("This is the only open window") else switchWindows = others
            "view.arrangeAll" -> status = when {
                host == null -> tr("This device shows one window at a time")
                others.isEmpty() -> tr("This is the only open window")
                else -> host.arrangeAll() ?: ""
            }
            "view.sideBySide" -> when {
                sideBySideWith != null -> { sideBySideWith?.let { host?.sideBySide(it, false) }; sideBySideWith = null; syncScroll = false; host?.setSyncScroll(false) }
                host == null -> status = tr("This device shows one window at a time")
                others.isEmpty() -> status = tr("Open another document to compare it with this one")
                others.size == 1 -> startSideBySide(others.single().id)
                else -> pickSideBySide = others
            }
            "view.syncScroll" -> if (sideBySideWith == null) status = tr("Turn on View Side by Side first") else { syncScroll = !syncScroll; host?.setSyncScroll(syncScroll) }
        }
    }

    // Runs a command picked from the ribbon, a menu or the all-commands list. One the app has its own
    // dialog or pane for goes there; one that needs values opens its form; one that only reports
    // shows what it answered.
    suspend fun runFromUi(id: String) {
        val c = catalogById[id]
        when {
            // Create Link: the text box to continue in is the next one tapped.
            id == CROP_MODE -> cropMode = !cropMode && selection.obj?.kind == "image"
            id == "file.recover" -> recoverDialog = true
            id in WINDOW_COMMANDS -> runWindowCommand(id)
            id == "mailings.editRecipients" -> openRecipients()
            id == "tools.customizeKeyboard" -> openKeyboard()
            id == "tools.customizeRibbon" -> openRibbonDialog()
            id == "file.info" || id == "file.properties" -> infoDialog = true
            id == "file.options" -> optionsPane = OptionsPane.General
            id == "shape.link" -> { pagePointer.linkMode = true; status = tr("Tap the empty text box the text should continue in") }
            c == null || id in APP_DIALOGS || id in LOCAL_PANES || id in CLIPBOARD_COMMANDS || id == "tools.search" -> runCommand(id)
            c.needsInput || (FORM_DEFAULTS[id]?.opensForm == true && c.hasParams) -> commandForm = c
            !c.mutates -> executeFromUi(c, JsonObject(emptyMap()))?.let { status = it }
            else -> runCommand(id)
        }
    }

    // Asks where to write, suggesting [name], then has the engine write there with [params] (Export PDF, Export PNG,
    // Save as Template, and Export a Copy, which is Save As with `copy`).
    suspend fun exportTo(
        id: String,
        name: String = (docPath?.substringAfterLast('/')?.substringAfterLast('\\')?.substringBeforeLast('.') ?: "Document") + EXPORT_EXTENSIONS[id].orEmpty(),
        params: JsonObject = JsonObject(emptyMap()),
    ) {
        val c = catalogById[id] ?: return
        val path = withContext(Dispatchers.IO) { PlatformFiles.pick(save = true, suggestedName = name, failed = pickFailed) } ?: return
        executeFromUi(c, JsonObject(params + ("path" to JsonPrimitive(path))), showResult = false)?.let { status = it }
    }

    suspend fun runFileMenu(id: String) {
        when (id) {
            // New and Open go to a new window unless this one is blank (Open) or the platform has only one. On the start
            // screen New is its own button: the blank document is there already.
            "file.new" -> if (start) start = false else if (onNewWindow != null) onNewWindow(null) else guarded {
                unreached = null
                scope.launch { perform { execute("file.new") }; stylesRevision++ }
            }
            // With one window, unsaved work is asked about before the file is fetched: a save from that question to
            // the file being opened must be in what opens.
            "file.open" -> if (onNewWindow == null) guarded {
                scope.launch {
                    val path = withContext(Dispatchers.IO) { usersFiles.pick(save = false, failed = pickFailed) } ?: return@launch
                    openHere(path)
                }
            } else {
                val path = withContext(Dispatchers.IO) { usersFiles.pick(save = false, failed = pickFailed) } ?: return
                if (!isBlank()) onNewWindow(path) else guarded { scope.launch { openHere(path) } }
            }
            "file.save" -> saveDocument()
            "file.saveAs" -> {
                val path = withContext(Dispatchers.IO) { usersFiles.pick(save = true, failed = pickFailed) } ?: return
                writeFile("file.saveAs", buildJsonObject { put("path", path) })
            }
            // The Print dialog collects the pages and options; printing itself is [printWith].
            "file.print" -> printDialog = true
            "app.about" -> showAbout = true
            "app.updates" -> showUpdates = true
            "app.templates" -> templateDialog = true
            "app.commands" -> showCommands = ""
            "app.theme.system", "app.theme.light", "app.theme.dark" -> setTheme(id.substringAfterLast('.'))
            "app.uiSize.small", "app.uiSize.normal", "app.uiSize.large", "app.uiSize.larger" -> UiSize.set(id.substringAfterLast('.'))
            "app.language" -> languageDialog = true
            "app.exportCopy" -> exportCopyDialog = true
            in EXPORTS -> exportTo(id)
            else -> runFromUi(id)
        }
    }

    // What a command asked the window to open, for [handleUiRequest].
    suspend fun openFromRequest(open: String, text: (String) -> String?) {
        when (open) {
            "saveAs" -> runFileMenu("file.saveAs")
            "print" -> runFileMenu("file.print")
            "openFile" -> runFileMenu("file.open")
            // Installed fonts are part of the font list already; reading it again picks up any added since.
            "loadSystemFonts" -> { fontsRevision++; status = tr("The fonts installed on this device are in the font list") }
            "customizeKeyboard" -> openKeyboard()
            "customizeRibbon" -> openRibbonDialog()
            "exportPdf" -> exportTo("file.exportPdf")
            "exportPng" -> exportTo("file.exportPng")
            "saveEmbedded" -> exportTo("object.saveEmbedded", text("name")?.takeIf { it.isNotEmpty() } ?: "embedded")
            "newWindow" -> if (onNewWindow != null) onNewWindow(null) else status = tr("This device shows one document at a time")
            "commands" -> showCommands = ""
            "options" -> optionsPane = OptionsPane.forId(text("pane"))
            "find" -> findBar = (findBar ?: FindState()).copy(mode = FindMode.Find)
            "replace" -> findBar = (findBar ?: FindState()).copy(mode = FindMode.Replace)
            "goto" -> findBar = (findBar ?: FindState()).copy(mode = FindMode.GoTo)
            else -> (REQUEST_DIALOGS[open])?.let { id -> if (id in APP_DIALOGS) runCommand(id) else catalogById[id]?.let { commandForm = it } }
        }
    }
    // What a command asked of the window: a picker, a dialog of this app's, the form of the command
    // that takes the values, the theme, or closing.
    suspend fun handleUiRequest(r: JsonObject) {
        fun text(k: String) = (r[k] as? JsonPrimitive)?.contentOrNull
        val theme = text("interfaceTheme")
        val open = text("open")
        when {
            (r["close"] as? JsonPrimitive)?.booleanOrNull == true -> guarded(onClose)
            theme != null -> setTheme(theme)
            text("toggle") == "split" -> split = !split
            text("toggle") == "interfaceTheme" -> setTheme(if (darkTheme) "light" else "dark")
            open != null -> openFromRequest(open, ::text)
        }
    }

    // A command from the ribbon, a menu, a pane or the all-commands list.
    suspend fun runAny(id: String) { if (id in FILE_MENU_COMMANDS) runFileMenu(id) else runFromUi(id) }
    LaunchedEffect(Unit) { for (r in uiRequests) runCatching { handleUiRequest(r) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it } }

    // What the person chooses with the mouse ends keytips where it is chosen, as a press on the page does (PageAreaView);
    // keys do in KeytipState. A new picture of the document alone doesn't: opening a tab whose row is of another height
    // lays the page out again (#126).
    val keytips = remember { keytipState() }

    // A key's command: file commands that need a picker or a window go through the File menu's path.
    fun runKey(k: KeyCommand) {
        // The same press may also reach the menu bar's key equivalent: whichever comes second is dropped.
        if (menuBridge?.allow(k.command, fromMenu = false) == false) return
        scope.launch {
            pagePointer.awaitPresses()
            if (k.command in FILE_MENU_COMMANDS) runFileMenu(k.command) else runCommand(k.command, k.params)
        }
    }
    if (menuBridge != null) {
        SideEffect {
            menuBridge.catalog = catalogById
            menuBridge.disabled = commandState.disabled
            menuBridge.on = commandState.on + "app.theme.$themeChoice"
            menuBridge.runner = { id -> keytips.off(); scope.launch { runFileMenu(id) } }
        }
    }
    val fileMenu: @Composable () -> Unit = if (menuBridge != null) ({}) else ({ FileMenuButton("app.theme.$themeChoice", fileKeys) { id -> keytips.off(); scope.launch { runFileMenu(id) } } })
    val quickCommands: @Composable () -> Unit = {
        // The Quick Access Toolbar's commands as the person arranged them (the engine's list); Undo and Redo until it is read.
        val qat = ribbonLayout?.qat?.mapNotNull { id -> catalogById[id]?.let { Triple(it.label, id, it.shortcut) } } ?: QUICK_ACCESS.map { (label, id, keys) -> Triple(tr(label), id, keys) }
        qat.forEachIndexed { i, (label, command, shortcut) ->
            // Numbered from 1, as the toolbar's keytips are, beside the tab letters.
            CommandIconButton(command, label, shortcut, commandState.disabled[command], command in commandState.on, command in commandState.toggles, keytip = if (i < 9) "${i + 1}" else null) {
                keytips.off()
                scope.launch { if (command in FILE_MENU_COMMANDS) runFileMenu(command) else runFromUi(command) }
            }
        }
        // Every command by name, at every window size: the way to what the ribbon has no room for.
        Box {
            IconButton(onClick = { showCommands = "" }, modifier = Modifier.size(32.dp)) { Icon(Lucide.Search, contentDescription = tr("Search all commands"), modifier = Modifier.size(18.dp)) }
            SearchKeytipBadge()
        }
    }
    val quickAccess: @Composable () -> Unit = { fileMenu(); quickCommands() }
    // What the page areas (PageAreaView.kt) and their pages (PageView.kt) ask of the app. One value, so that their lambdas
    // capture it and not the state behind it: Android's verifier refuses a method that has captured too much (#118, #119).
    val screenPageDensity = pageDensity
    val shortcutTyping = remember { ShortcutTyping() }
    val pageHost = object : PageAreaHost {
        override val appScope = scope
        override val pointer = pagePointer
        override val mouse = mouseHost
        override val tips = changeTips
        override val tapSlop = tapSlopPx
        override val covered get() = start
        override val shownSelection get() = selection
        override val commands get() = commandState
        override val section get() = sectionInfo
        override val cropping get() = cropMode
        override val tool get() = tableTool
        override val highlighting get() = highlighterColor != null
        override fun say(text: String) { status = text }
        override fun hintAfterStroke(tool: String) { if (tableTool == tool && status.isEmpty()) status = tableToolHint(tool) }
        override suspend fun command(command: String, params: JsonObject) = runCommand(command, params)
        override suspend fun edit(block: Engine.() -> Unit) = perform(block = block)
        override suspend fun awaitEngine() = engineLock.withLock { }
        // Picks the picture, shape or text box under a press, if any (a press elsewhere is a caret placement).
        override suspend fun selectObjectAt(page: Int, at: Offset, pxPerPt: Float): Boolean {
            val picked = engineLock.withLock {
                withContext(Dispatchers.Default) {
                    runCatching {
                        val r = engine.execute("select.objectAt", buildJsonObject { put("page", page); put("x", at.x / pxPerPt); put("y", at.y / pxPerPt) }) as? JsonObject
                        r?.get("selected")?.jsonPrimitive?.booleanOrNull == true
                    }.getOrDefault(false)
                }
            }
            if (picked) revision++
            return picked
        }
        override suspend fun activateEmbeddedAt(page: Int, at: Offset, pxPerPt: Float): Boolean {
            val fresh = engineLock.withLock {
                withContext(Dispatchers.Default) {
                    runCatching {
                        val r = engine.execute("select.objectAt", buildJsonObject { put("page", page); put("x", at.x / pxPerPt); put("y", at.y / pxPerPt) }) as? JsonObject
                        if (r?.get("selected")?.jsonPrimitive?.booleanOrNull != true) return@runCatching null
                        parseCommandState(engine.call("loki.commandState"))
                    }.getOrNull()
                }
            } ?: return false
            commandState = fresh
            val file = fresh.picture?.embeddedFile ?: return false
            embeddedFileDialog = file
            revision++
            return true
        }
        override suspend fun applyHighlighterIfSelected() = applyStickyHighlight()
        // Enters the header or footer under a double tap (Print Layout only), and leaves it again from the body.
        override suspend fun enterHeaderFooterAt(page: Int, at: Offset, pxPerPt: Float): Boolean {
            val entered = engineLock.withLock {
                withContext(Dispatchers.Default) {
                    runCatching {
                        val r = engine.execute("hf.enterAt", buildJsonObject { put("page", page); put("x", at.x / pxPerPt); put("y", at.y / pxPerPt) }) as? JsonObject
                        r?.get("entered")?.jsonPrimitive?.contentOrNull != null
                    }.getOrDefault(false)
                }
            }
            if (entered) revision++
            return entered
        }
        // What the engine says about the word at the caret, for the context menu.
        override suspend fun hasIssueAtCaret(): Boolean =
            engineLock.withLock { withContext(Dispatchers.Default) { runCatching { parseIssue(engine.execute("review.suggestions")) != null }.getOrDefault(false) } }
        override suspend fun openContextMenu(page: Int, at: Offset) {
            val (issue, synonyms, freshState) = engineLock.withLock {
                withContext(Dispatchers.Default) {
                    Triple(
                        parseIssue(runCatching { engine.execute("review.suggestions") }.getOrNull()),
                        parseSynonyms(runCatching { engine.execute("review.thesaurus") }.getOrNull()),
                        runCatching { parseCommandState(engine.call("loki.commandState")) }.getOrNull(),
                    )
                }
            }
            if (freshState != null) commandState = freshState
            pagePointer.ctxMenu = ContextMenuData(page, at.x, at.y, issue, synonyms)
        }
        override val pageDensity = screenPageDensity
        override val drawn get() = pages
        override val view get() = viewState
        override val dark get() = darkTheme
        override val tintName get() = paperColor
        override var pinchScale get() = pinch; set(value) { pinch = value }
        override val shownZoom get() = zoom
        override val ruler get() = rulerInfo
        override val path get() = docPath
        override val viewReady get() = viewRestored
        override val panes get() = paneWindows
        override val gapPx get() = pageGapPx
        override val syncing get() = syncScroll
        override val window get() = windowHost
        override val origins get() = pageOrigin
        override var areaOrigin get() = viewportOrigin; set(value) { viewportOrigin = value }
        override val format get() = formatState
        override val fonts get() = fontFamilies
        override val selectionToolbarAllowed get() = readAloud?.playing != true && selection.rects.isNotEmpty() && selection.obj == null &&
            pagePointer.ctxMenu == null && !pagePointer.handleDragging && !mouseSelecting && highlighterColor == null && commandState.disabled["format.bold"] == null &&
            fontDialog == null && paraDialog == null && pageDialog == null && !symbolDialog && !dateDialog && columnsDialog == null &&
            dropCapDialog == null && tabsDialog == null && bordersDialog == null && zoomDialog == null && !manageStyles && listLevels == null &&
            listDialog == null && commandForm == null && commandResult == null && showCommands == null && embeddedFileDialog == null && pendingRadioExport == null
        override fun viewportSized(size: IntSize) { viewportPx = size }
        override fun zoomPinched(target: Float) { pinchPending = true; scope.launch { setZoom(target) } }
        override suspend fun reflowTo(widthPt: Float, heightPt: Float) {
            engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.setViewport(widthPt, heightPt) } } }
            revision++
        }
        override suspend fun fitViewTo(areaDp: Float) {
            // Asked of the engine: the picture of the view may not show the kept one yet.
            val (shown, paper) = engineLock.withLock {
                withContext(Dispatchers.Default) {
                    runCatching { parseViewState(engine.execute("view.state")) to parseRulerInfo(engine.execute("layout.section"))?.pageW }.getOrNull()
                }
            } ?: return
            if (paper == null) return
            val fits = pageFits(paper, shown.zoom, shown.fit, areaDp)
            fun inMode(mode: String) = shown.mode == mode && !shown.readMode
            val switch = when {
                !fits && inMode("print") -> "web" to "view.webLayout"
                fits && autoWeb && inMode("web") -> "print" to "view.printLayout"
                else -> null
            }
            if (!fits && switch != null) autoWeb = true else if (fits) autoWeb = false
            if (switch != null) {
                viewKeeper.windowSets(switch.first)
                // In a scope of its own: another change of width mustn't cut the switch off half done.
                scope.launch { runCommand(switch.second) }
            }
        }
        // The page takes its keys before the rest of the window does.
        override fun pageKey(e: KeyEvent): Boolean {
            if (highlighterColor != null && e.key == Key.Escape && e.type == KeyEventType.KeyDown) {
                highlighterColor = null
                status = ""
                return true
            }
            if (tableTool != null && e.key == Key.Escape && e.type == KeyEventType.KeyDown) {
                setTableTool(null)
                return true
            }
            if (viewState.ink != null && e.key == Key.Escape && e.type == KeyEventType.KeyDown) {
                // Puts the pen down, as the Draw tab's Select does.
                scope.launch { runCommand("draw.select") }
                return true
            }
            // In Focus and Full Screen view Esc is left for the window, which leaves the view with it.
            if (viewState.screen.immersive && e.key == Key.Escape) return false
            // An AltGr press is taken and does nothing: passed on, the hidden text field would run its own Ctrl+V or
            // Ctrl+Z on it, whatever Alt says. Its character still arrives, as an event of its own.
            if (typesWithAltGr(e)) return true
            // The engine's shortcuts first (Ctrl+O, F7, …), then typing and moving the caret.
            val shortcut = shortcutCommand(e, keyMap)
            if (shortcut != null) shortcutTyping.took()
            val k = shortcut ?: keyCommand(e, insertKeyOvertype = commandState.insertKeyOvertype) ?: return false
            runKey(k)
            return true
        }
    }
    // The window's lambdas below reach commands through these values, so that each captures one thing and not the state
    // behind it: Android's verifier refuses a method that has captured too much (#118, #119).
    val send: (String, JsonObject) -> Unit = { id, params -> keytips.off(); scope.launch { runCommand(id, params) } }
    val sendAny: (String) -> Unit = { id -> keytips.off(); scope.launch { runAny(id) } }
    val sendKey: (KeyCommand) -> Unit = ::runKey
    val sendZoom: (Float) -> Unit = { z -> keytips.off(); scope.launch { setZoom(z.coerceIn(MIN_ZOOM, maxZoomFor(screenDensity))) } }
    val pickTableTool: (String?) -> Unit = ::setTableTool
    // About, printing, the document, other windows, languages, recovery copies and templates.
    val fileDialogs: @Composable () -> Unit = {
        if (showAbout) AboutDialog(lokiTextAbout()) { showAbout = false }
        if (showUpdates) UpdatesDialog(APP_NAME, APP_VERSION, updateAdvice(appPlatform)) { showUpdates = false }
        if (printDialog) PrintDialog(
            preview = { page ->
                engineLock.withLock {
                    withContext(Dispatchers.Default) { runCatching { engine.renderPage(page, PREVIEW_SCALE)?.let { rgbaToImageBitmap(it.width, it.height, it.rgba) } }.getOrNull() }
                }
            },
            totalPages = counts?.pages ?: pages.sizes.size, currentPage = (selection.caret?.page ?: 0) + 1, hasSelection = selection.rects.isNotEmpty(),
            onPrint = { o -> printDialog = false; scope.launch { printWith(o) } },
            onDismiss = { printDialog = false },
        )
        if (infoDialog) InfoDialog(docInfo, infoError, ::saveProperties) { infoDialog = false; docInfo = null }
        recipients?.let { RecipientsDialog(it, recipientsError, ::saveRecipients) { recipients = null } }
        keyboard?.let { k -> KeyboardDialog(k, catalogById, ::keyboardCall, launch = { b -> scope.launch { b() } }) { keyboard = null } }
        ribbonDialog?.let { l -> RibbonDialog(l, catalogById, ::ribbonCall, launch = { b -> scope.launch { b() } }) { ribbonDialog = null } }
        switchWindows?.let { list ->
            WindowListDialog(tr("Switch windows"), windowChoices(windowTitle(docPath, unsaved, shownNumber), list), onPick = { id -> switchWindows = null; if (id != null) windowHost?.focus(id) }) { switchWindows = null }
        }
        pickSideBySide?.let { list ->
            WindowListDialog(tr("Compare side by side with"), list.map { it.id to it.title }, onPick = { id -> pickSideBySide = null; if (id != null) startSideBySide(id) }) { pickSideBySide = null }
        }
        if (exportCopyDialog) ExportCopyDialog(onPick = { format ->
            exportCopyDialog = false
            if (commandState.hasRadioControls && isWordPackageExtension(format.extension)) {
                pendingRadioExport = Triple(commandState.document, revision, format)
            } else {
                scope.launch { exportTo("file.saveAs", copyName(docPath, format.extension), buildJsonObject { put("copy", true) }) }
            }
        }, onDismiss = { exportCopyDialog = false })
        pendingRadioExport?.let { (doc, rev, format) ->
            RadioExportConfirmDialog(
                onConfirm = {
                    pendingRadioExport = null
                    if (commandState.document != doc || revision != rev) {
                        status = tr("The document changed. Choose Export again to confirm the current document.")
                    } else {
                        scope.launch {
                            exportTo(
                                "file.saveAs",
                                copyName(docPath, format.extension),
                                buildJsonObject { put("copy", true); put("flattenRadioControls", true) },
                            )
                        }
                    }
                },
                onDismiss = { pendingRadioExport = null },
            )
        }
        embeddedFileDialog?.let { file ->
            EmbeddedFileDialog(
                file = file,
                onOpenWith = { embeddedFileDialog = null; scope.launch { openEmbeddedWith() } },
                onSaveAs = { embeddedFileDialog = null; scope.launch { exportTo("object.saveEmbedded", file.name) } },
                onDismiss = { embeddedFileDialog = null },
            )
        }
        if (languageDialog) LanguageDialog(AppSettings.value.language, onPick = { code ->
            languageDialog = false
            AppSettings.update { it.copy(language = code) }
            scope.launch { I18n.load(code) }
        }) { languageDialog = false }
        var recoveryOffered by remember { mutableStateOf(false) }
        // After what the window has to say about its document: the offer would cover it.
        val telling = saveFailure != null || openFailure != null || passwordAsk != null
        LaunchedEffect(recovery.copies.isNotEmpty(), opening, telling) {
            val toOffer = restoredWindow && !recoveryOffered && recovery.copies.isNotEmpty()
            if (toOffer && !opening && !telling) {
                recoveryOffered = true
                // The start screen lists them itself.
                if (!start) recoverDialog = true
            }
        }
        if (recoverDialog) RecoveryDialog(
            recovery, ::restoreCopy, ::discardCopy,
            restoreWaits = if (savesUnderWay > 0) tr("Wait for the save to finish, then try again.") else null,
            onReclaimBackups = ::reclaimBackups,
        ) { recoverDialog = false }
        if (templateDialog) TemplateGalleryDialog(personalTemplates, ::newFromTemplate, ::browseTemplate) { templateDialog = false }
    }
    // The all-commands list, a command's form and its answer.
    val commandDialogs: @Composable () -> Unit = {
        showCommands?.let { section ->
            AllCommandsDialog(
                shownCatalog, LOKI_PROFILE, section.ifEmpty { null }, commandState.disabled, commandState.on,
                icon = { id -> if (hasRibbonIcon(id)) RibbonIcon(id) },
                // Home's groups in the ribbon's order; the other tabs keep the engine's.
                groupRank = { tab, group -> if (tab == "Home") HOME_GROUP_ORDER.indexOf(group).let { if (it < 0) HOME_GROUP_ORDER.size else it } else 0 },
                onRun = { id -> sendAny(id) },
                onOptions = { id -> commandForm = catalogById[id] },
                onDismiss = { showCommands = null },
            )
        }
        // The form opens once the current values it starts with have been read (a moment, or none for most commands).
        val formStart = formInitial
        commandForm?.let { c ->
            if (formStart != null && formStart.first == c.id) CommandFormDialog(c, pickFile = { save -> PlatformFiles.pick(save, failed = pickFailed) }, writesFile = ::writesFile, run = { params -> executeFromUi(c, params) }, onDismiss = { commandForm = null }, initial = formStart.second)
        }
        commandResult?.let { (c, result) ->
            ResultDialog(c, result, onChange = if (c.hasParams) ({ commandResult = null; commandForm = c }) else null, onDismiss = { commandResult = null })
        }
    }
    // The list definition, Zotero's questions and what couldn't be done.
    val listAndNoticeDialogs: @Composable () -> Unit = {
        listLevels?.let { start ->
            DefineListDialog(
                start,
                styleEntries.filter { (it.type == "paragraph" || it.type == "linked") && !it.hidden }.map { it.id to it.name }.sortedBy { it.second },
                onApply = { p -> listLevels = null; send("list.define", p) },
                onDismiss = { listLevels = null },
            )
        }
        zoteroQuestion?.let { q ->
            ZoteroQuestionDialog(q) { button ->
                if (zoteroAnswering) return@ZoteroQuestionDialog
                zoteroAnswering = true
                scope.launch {
                    perform(requests = false) { execute("ui.zotero.answer", buildJsonObject { put("button", button) }) }
                    zoteroQuestion = null
                    zoteroAnswering = false
                }
            }
        }
        zoteroFailure?.let { ZoteroFailureDialog(it) { zoteroFailure = null } }
        saveFailure?.let { SaveFailureDialog(it) { saveFailure = null } }
        openFailure?.let { SaveFailureDialog(it, tr("Couldn't open")) { openFailure = null } }
        passwordAsk?.let { ask -> PasswordDialog(ask, onOpen = { secret -> scope.launch { openHere(ask.path, secret) } }, onCancel = { passwordAsk = null }) }
        pickFailure.value?.let { SaveFailureDialog(it, tr("Couldn't use that file")) { pickFailure.value = null } }
    }
    // Paste Special, lists, styles, and the Insert, Layout and Format dialogs.
    val formatDialogs: @Composable () -> Unit = {
        pasteSpecial?.let { req ->
            PasteSpecialDialog(req, onPaste = { p -> pasteSpecial = null; send("edit.pasteSpecial", p) }, onDismiss = { pasteSpecial = null })
        }
        when (listDialog) {
            "para.defineBullet" -> DefineBulletDialog({ p -> listDialog = null; send("para.defineBullet", p) }, { listDialog = null })
            "para.defineNumber" -> DefineNumberDialog({ p -> listDialog = null; send("para.defineNumber", p) }, { listDialog = null })
            "para.setNumberingValue" -> NumberingValueDialog({ p -> listDialog = null; send("para.setNumberingValue", p) }, { listDialog = null })
        }
        if (manageStyles) {
            ManageStylesDialog(
                styleEntries, stylesAlphabetical, { stylesAlphabetical = it },
                run = { cmd, p -> send(cmd, p) },
                onModify = { modifyStyle = it },
                onNew = { newStyleBase = it; newStyleOpen = true },
                onClose = { manageStyles = false },
            )
        }
        modifyStyle?.let { st ->
            ModifyStyleDialog(st, onApply = { p ->
                modifyStyle = null
                if (p.isNotEmpty()) send("styles.modify", p)
            }, onDismiss = { modifyStyle = null })
        }
        if (newStyleOpen) {
            NewStyleDialog(newStyleBase?.name, onCreate = { p ->
                newStyleOpen = false
                send("styles.create", p)
            }, onDismiss = { newStyleOpen = false })
        }
        pageDialog?.let { start ->
            PageSetupDialog(start, onApply = { changes ->
                pageDialog = null
                if (changes.isNotEmpty()) send("layout.pageLayout", changes)
            }, onDismiss = { pageDialog = null })
        }
        if (symbolDialog) SymbolDialog(recentSymbols, fontFamilies, onInsert = { p, symbol ->
            recentSymbols = withRecentSymbol(recentSymbols, symbol)
            send("insert.symbol", p)
        }, onDismiss = { symbolDialog = false })
        if (dateDialog) DateTimeDialog(dateChoice, formatsFor = { language ->
            engineLock.withLock { withContext(Dispatchers.Default) { parseDateFormats(runCatching { engine.call("loki.dateFormats", buildJsonObject { put("language", language) }) }.getOrNull()) } }
        }, onInsert = { choice, p ->
            dateDialog = false; dateChoice = choice
            send("insert.dateTime", p)
        }, onDismiss = { dateDialog = false })
        columnsDialog?.let { start ->
            ColumnsDialog(start, selected = start.apply == "selection", onApply = { p ->
                columnsDialog = null
                send("layout.columns", p)
            }, onDismiss = { columnsDialog = null })
        }
        tabsDialog?.let { start ->
            TabsDialog(start, onApply = { p ->
                tabsDialog = null
                if (p != null) send("para.tabs", p)
            }, onDismiss = { tabsDialog = null })
        }
        bordersDialog?.let { start ->
            BordersDialog(start, onApply = { steps ->
                bordersDialog = null
                // Borders and shading changed together are one Undo.
                if (steps.size > 1) scope.launch { perform { call("loki.runSteps", stepsParams(steps)) } }
                else steps.singleOrNull()?.let { send(it.command, it.params) }
            }, onDismiss = { bordersDialog = null })
        }
        zoomDialog?.let { start ->
            ZoomDialog(start, zoomRange(screenDensity), onApply = { p ->
                zoomDialog = null
                send("view.zoom", p)
            }, onDismiss = { zoomDialog = null })
        }
        dropCapDialog?.let { start ->
            DropCapDialog(start, fontFamilies, onApply = { p ->
                dropCapDialog = null
                send("insert.dropCap", p)
            }, onDismiss = { dropCapDialog = null })
        }
        paraDialog?.let { start ->
            ParagraphDialog(start, onApply = { changes ->
                paraDialog = null
                if (changes.isNotEmpty()) send("para.set", changes)
            }, onDismiss = { paraDialog = null })
        }
        fontDialog?.let { start ->
            FontDialog(start, fontFamilies, onApply = { changes ->
                fontDialog = null
                if (changes.isNotEmpty()) send("format.set", buildJsonObject { put("props", changes) })
            }, onDismiss = { fontDialog = null })
        }
    }
    // A recovery copy on its way in, and the question about unsaved changes.
    val unsavedDialogs: @Composable () -> Unit = {
        if (restoreLoading) Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
            Surface(shape = MaterialTheme.shapes.large, tonalElevation = 6.dp) {
                Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Text(tr("Opening the recovery copy…"), Modifier.announces())
                }
            }
        }
        pendingAction?.let { action ->
            val keptLess = pendingKeptLess
            AlertDialog(
                onDismissRequest = { pendingAction = null },
                title = { Text(if (keptLess) tr("Not all of it was saved") else tr("Save changes?")) },
                text = {
                    Text(
                        if (keptLess) tr("The format you saved in doesn't keep everything in this document, so it still has changes that are not saved. Save it as a Word document to keep all of it.")
                        else tr("This document has changes that are not saved. If you don't save them, they will be lost."),
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingAction = null
                        scope.launch {
                            val outcome = saveDocument(asWord = keptLess)
                            pendingKeptLess = outcome is SaveOutcome.Saved && !outcome.keepsAll
                            when {
                                outcome is SaveOutcome.Saved && outcome.upToDate -> action()
                                // Saved, but changed meanwhile, or as a copy that keeps less: asked again, about what is
                                // unsaved now.
                                pendingKeptLess || savedBehind -> pendingAction = action
                            }
                        }
                    }) { Text(if (keptLess) tr("Save as Word Document") else tr("Save")) }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            pendingAction = null
                            // The changes are given up, so their recovery copy goes too.
                            scope.launch {
                                engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.recoveryDiscard") } } }
                                docPath?.let { withContext(Dispatchers.Default) { usersFiles.discard(it) } }
                                action()
                            }
                        }) { Text(tr("Don't save")) }
                        TextButton(onClick = { pendingAction = null }) { Text(tr("Cancel")) }
                    }
                },
            )
        }
    }
    val startFocus = remember { FocusRequester() }
    // Runs the shortcut [e] presses. On the start screen only New and Open, which it has buttons for: the rest act on a
    // document, and the one there is out of sight.
    val takeShortcut: (KeyEvent) -> Boolean = { e ->
        val key = shortcutCommand(e, keyMap)?.takeIf { !start || it.command == "file.new" || it.command == "file.open" }
        if (key != null) { shortcutTyping.took(); sendKey(key) }
        key != null
    }
    val startScreenView: @Composable () -> Unit = {
        if (start) StartScreen(
            appName = APP_NAME,
            recents = remember(recentsRevision, start) { AppSettings.value.recents }, exists = PlatformFiles::available, now = nowMillis(),
            recoveryCopies = recovery.copies, onRestore = ::restoreCopy, onDiscard = ::discardCopy,
            onNew = { start = false },
            onOpen = {
                scope.launch {
                    // Cancelling the picker leaves the start screen where it is.
                    val path = withContext(Dispatchers.IO) { PlatformFiles.pick(save = false, failed = pickFailed) } ?: return@launch
                    openHere(path)
                }
            },
            onOpenRecent = { r ->
                scope.launch {
                    val path = withContext(Dispatchers.IO) { PlatformFiles.reopen(r) }
                    if (path == null) {
                        // Out of reach for now is not gone: it stays listed.
                        if (PlatformFiles.available(r)) openFailure = tr("That file couldn't be read. It may be out of reach just now. If it has been moved or deleted, use Remove.")
                        else { AppSettings.update { it.withoutRecent(r) }; recentsRevision++ }
                        return@launch
                    }
                    openHere(path)
                }
            },
            onForget = { r -> AppSettings.update { it.withoutRecent(r) }; recentsRevision++ },
            templates = { TemplateGallery(personalTemplates, ::newFromTemplate, ::browseTemplate, limit = 4, onMore = { templateDialog = true }) },
            modifier = Modifier.padding(top = titleBar?.height ?: 0.dp).onKeyEvent(takeShortcut).focusRequester(startFocus).focusable(),
        )
    }
    // Android 15 draws edge to edge; keep content clear of the system bars, display cutout and keyboard.
    if (opening) OpeningDocument { stopWaiting.complete(Unit) }
    else BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
    fileDialogs()
    commandDialogs()
    listAndNoticeDialogs()
    formatDialogs()
    unsavedDialogs()
    val sizeClass = when {
        maxWidth < 600.dp -> SizeClass.Compact
        maxWidth < 900.dp -> SizeClass.Medium
        else -> SizeClass.Expanded
    }
    optionsPane?.let { OptionsDialog(optionsForm, optionsError, it, sizeClass, ::applyOptions) { optionsPane = null; optionsForm = null } }
    // Shortcuts work wherever focus is (the ribbon, the title bar): keys a focused text box doesn't
    // use come up to here. The page handles its own keys first (see its onPreviewKeyEvent).
    val screen = viewState.screen
    // Focus offers the ribbon for a moment from its bar; it goes again with the next command.
    var peekRibbon by remember { mutableStateOf(false) }
    LaunchedEffect(screen) { peekRibbon = false }
    val chrome = !screen.immersive
    val pageFocusRef = remember { arrayOfNulls<FocusRequester>(1) }
    SideEffect {
        keytips.onCommand = { id -> sendAny(id) }
        keytips.onSearch = { sendAny("tools.search") }
        // A Mac has its own menu bar: the old Alt menu sequences are for the other systems.
        keytips.legacy = if (menuBridge != null) emptyMap() else LEGACY_KEYTIPS
    }
    val keytipFocus = remember { FocusRequester() }
    KeytipFocus(keytips, keytipFocus) { if (!start) pageFocusRef[0]?.requestFocus() }
    CompositionLocalProvider(LocalKeytips provides keytips) {
    Column(Modifier.fillMaxSize().focusRequester(keytipFocus).focusable().onPreviewKeyEvent { e -> shortcutTyping.swallows(e) || !start && keytips.onKey(e) }.onKeyEvent { e ->
        // Esc leaves Focus and Full Screen view, as their bar's button does.
        if (screen.immersive && e.key == Key.Escape && e.type == KeyEventType.KeyDown) { screen.exitCommand?.let { send(it, JsonObject(emptyMap())) }; return@onKeyEvent true }
        // The desktop's keys for Collapse the Ribbon: Ctrl+F1, and on a Mac, which keeps that, Command+Option+R.
        val macCollapse = menuBridge != null && e.key == Key.R && e.isMetaPressed && e.isAltPressed
        val collapseKey = e.key == Key.F1 && e.isCtrlPressed || macCollapse
        if (e.type == KeyEventType.KeyDown && collapseKey) {
            RibbonCollapse.set(!RibbonCollapse.collapsed)
            return@onKeyEvent true
        }
        takeShortcut(e)
    }) {
        if (screen.immersive) ImmersiveBar(
            screen, peekRibbon,
            onExit = { screen.exitCommand?.let { send(it, JsonObject(emptyMap())) } },
            onPeek = { peekRibbon = !peekRibbon },
            onSearch = { findBar = (findBar ?: FindState()).copy(mode = FindMode.Find) },
        )
        if (chrome && titleBar != null) {
            // The title bar is the top row at every width: Undo/Redo, the document's name, the menu, window buttons.
            val hits = remember { TitleBarHits() }
            Row(
                Modifier.fillMaxWidth().height(titleBar.height).titleBarArea(titleBar, hits).then(titleBar.drag)
                    .padding(start = titleBar.leftInset + 8.dp, end = titleBar.rightInset + 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.titleBarControl(hits)) { quickCommands() }
                Text(
                    windowTitle(docPath, unsaved, shownNumber),
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                )
                Row(Modifier.titleBarControl(hits)) { fileMenu() }
                titleBar.windowButtons?.let { buttons -> Row(Modifier.titleBarControl(hits)) { buttons() } }
            }
        // Collapsed, the ribbon's tab bar holds these, and the row of their own goes too.
        } else if (chrome && sizeClass == SizeClass.Expanded && !RibbonCollapse.collapsed) Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { quickAccess() }
        if (chrome || peekRibbon) LokiRibbon(
            tabs = shownRibbon,
            styles = styles,
            state = commandState,
            sizeClass = sizeClass,
            leading = if (titleBar != null) ({}) else quickAccess,
            // The ribbon Focus offers for a moment is there to be used, whole.
            collapsed = chrome && RibbonCollapse.collapsed,
            onCollapse = if (chrome) RibbonCollapse::set else null,
            onApplyStyle = { id -> send("styles.apply", buildJsonObject { put("style", id) }) },
            onRun = { id -> sendAny(id) },
            format = formatState,
            fonts = fontFamilies,
            onRunWith = { id, params -> send(id, params) },
            tableTool = tableTool,
            onTableTool = pickTableTool,
            equation = equationGallery,
            highlighterColor = highlighterColor,
            onHighlightFace = { c ->
                if (highlighterColor != null) {
                    highlighterColor = null
                    status = ""
                } else {
                    val disabled = commandState.disabled["format.highlight"]
                    if (disabled != null) status = disabled
                    else if (selection.rects.isNotEmpty()) send("format.highlight", buildJsonObject { put("color", c ?: "None") })
                    else {
                        highlighterColor = c ?: "None"
                        status = tr("Drag across text to highlight. Press Esc to stop.")
                    }
                }
            },
            onHighlightPick = { c ->
                val chosen = c ?: "None"
                val disabled = commandState.disabled["format.highlight"]
                if (selection.rects.isNotEmpty()) send("format.highlight", buildJsonObject { put("color", chosen) })
                else if (disabled != null) status = disabled
                else {
                    highlighterColor = chosen
                    status = tr("Drag across text to highlight. Press Esc to stop.")
                }
            },
        )
        findBar?.let { b ->
            FindBar(
                b, { findBar = it },
                run = { cmd, p ->
                    runCatching { engineLock.withLock { withContext(Dispatchers.Default) { engine.execute(cmd, p) } } }
                        .onSuccess { keytips.off(); revision++ }
                        .recoverCatching { e -> throw (e as? EngineException ?: e) }
                },
                onClose = {
                    keytips.off()
                    findBar = null
                    scope.launch { runCatching { engineLock.withLock { withContext(Dispatchers.Default) { engine.execute("edit.advancedFind", buildJsonObject { put("highlight", false) }) } } }; revision++ }
                },
            )
        }
        val pageFocus = remember { FocusRequester() }
        pageFocusRef[0] = pageFocus
        // With a keyboard (desktop), the page takes focus at once so typing and shortcuts work
        // before the first click. On a touch screen that would pop up the on-screen keyboard.
        // The start screen has it first, and the page once that goes: a click there takes the
        // focus, and leaves a desktop's input mode at Touch (#207).
        val inputMode = LocalInputModeManager.current
        LaunchedEffect(pageFocus, start) {
            if (!isTouchPlatform || inputMode.inputMode == InputMode.Keyboard) runCatching { (if (start) startFocus else pageFocus).requestFocus() }
        }
        // The Navigation pane follows the engine's View › Navigation Pane toggle: beside the page, or above it in a narrow window.
        val navOpen = "view.navigationPane" in commandState.on
        val navRun: suspend (String, JsonObject) -> Result<kotlinx.serialization.json.JsonElement?> = { cmd, p ->
            runCatching { engineLock.withLock { withContext(Dispatchers.Default) { engine.execute(cmd, p) } } }.onSuccess { if (cmd != "nav.headings" && cmd != "nav.search" && cmd != "review.comments") { keytips.off(); revision++ } }
        }
        if (chrome && navOpen && sizeClass == SizeClass.Compact) {
            NavPane(revision, counts?.pages ?: 0, selection.caret?.page?.plus(1), navRun, { send("view.navigationPane", JsonObject(emptyMap())) }, Modifier.fillMaxWidth().height(240.dp))
        }
        // The other task panes share one place: beside the page, or above it in a narrow window.
        val openPanes = viewState.panes + PaneKind.entries.filter { it in localPanes }
        val closePane: (PaneKind) -> Unit = { k -> keytips.off(); if (k.flag == null) localPanes = localPanes - k else scope.launch { runCommand(k.toggle) } }
        val paneRun: suspend (String, JsonObject) -> Result<JsonElement?> = { cmd, p ->
            runCatching { engineLock.withLock { withContext(Dispatchers.Default) { engine.execute(cmd, p) } } }.onSuccess { if (cmd !in PANE_READS) { keytips.off(); revision++ } }
        }
        val paneUi: (String) -> Unit = { id -> sendAny(id) }
        if (chrome && openPanes.isNotEmpty() && sizeClass == SizeClass.Compact) {
            PaneHost(openPanes, revision, commandState, paneRun, paneUi, closePane, Modifier.fillMaxWidth().height(260.dp), obj = selection.obj)
        }
        readAloud?.takeIf { it.open }?.let { r -> ReadAloudBar(r) { id -> send(id, JsonObject(emptyMap())) } }
        Row(Modifier.weight(1f).fillMaxWidth()) {
        if (chrome && navOpen && sizeClass != SizeClass.Compact) {
            NavPane(revision, counts?.pages ?: 0, selection.caret?.page?.plus(1), navRun, { send("view.navigationPane", JsonObject(emptyMap())) }, Modifier.width(300.dp).fillMaxHeight())
        }
        val maxZoom = maxZoomFor(LocalDensity.current.density)
        val previewFonts = rememberPreviewFonts()
        // The page area; Split (View › Window) shows it twice, one above the other, each scrolled on its own. The lower
        // one is the main one: it follows the caret and is where the page positions for the floating toolbar come from.
        val pageArea: @Composable (Modifier, Boolean) -> Unit = { areaModifier, primary ->
            PageAreaView(areaModifier, primary, pageFocus, maxZoom, previewFonts, pageHost)
        }
        if (split) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                pageArea(Modifier.weight(1f).fillMaxWidth(), false)
                SplitBar(onClose = { split = false })
                pageArea(Modifier.weight(1f).fillMaxWidth(), true)
            }
        } else pageArea(Modifier.weight(1f).fillMaxHeight(), true)
        if (chrome && openPanes.isNotEmpty() && sizeClass != SizeClass.Compact) {
            PaneHost(openPanes, revision, commandState, paneRun, paneUi, closePane, Modifier.width(320.dp).fillMaxHeight(), obj = selection.obj)
        }
        }
        if (chrome) StatusBar(
            // A Zotero command in flight is said whenever there is nothing newer to say.
            status = status.ifEmpty { if (savesUnderWay > 0) tr("Saving…") else if (zoteroBusy) tr("Waiting for Zotero…") else "" },
            page = selection.caret?.page?.plus(1),
            counts = counts,
            selected = selection.rects.isNotEmpty(),
            flat = flat,
            sizeClass = sizeClass,
            zoom = zoom,
            onZoom = { z -> sendZoom(z) },
            onView = { cmd -> send(cmd, JsonObject(emptyMap())) },
        )
    }
    }
    startScreenView()
    }
}

/**
 * The bar along the bottom: where the caret is, how long the document is, zoom, and the view.
 * Narrow windows drop the parts they have no room for: the character count first, then zoom.
 */
/** The phone status bar's zoom menu: each choice and the command it runs. */
private val ZOOM_CHOICES = listOf(
    "Zoom in" to "view.zoomIn", "Zoom out" to "view.zoomOut", "100%" to "view.zoom100",
    "Page width" to "view.pageWidth", "One page" to "view.onePage",
)

@Composable
private fun StatusBar(
    status: String,
    page: Int?,
    counts: Counts?,
    selected: Boolean,
    flat: Boolean,
    sizeClass: SizeClass,
    zoom: Float,
    onZoom: (Float) -> Unit,
    onView: (String) -> Unit,
) {
    MaterialTheme(colorScheme = OnBarColors) { CompositionLocalProvider(LocalContentColor provides Color.White) {
    Row(Modifier.fillMaxWidth().background(BarBlue).padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        val small = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)
        if (status.isNotEmpty()) {
            Text(status, style = small, color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).announces())
        } else {
            val compact = sizeClass == SizeClass.Compact
            val text = buildList {
                // Web Layout has no pages to count.
                if (!flat && page != null && counts != null) add(if (compact) "$page/${counts.pages}" else trf("Page {page} of {pages}", "page" to page, "pages" to counts.pages))
                if (counts != null) {
                    val w = trn(counts.words, "{n} word", "{n} words")
                    add(if (selected) trf("{words} selected", "words" to w) else w)
                    if (sizeClass == SizeClass.Expanded) add(trn(counts.characters, "{n} character", "{n} characters"))
                }
            }.joinToString("   ·   ")
            Text(text, style = small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        if (sizeClass == SizeClass.Compact) {
            // No room for the three zoom controls: the percentage opens them as a menu.
            var zoomMenu by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { zoomMenu = true }, contentPadding = PaddingValues(horizontal = 6.dp), modifier = Modifier.height(28.dp)) {
                    Text("${(zoom * 100).roundToInt()}%", style = small)
                }
                MaterialTheme(colorScheme = LocalBaseColors.current) {
                    KeytipDropdownMenu(expanded = zoomMenu, onDismissRequest = { zoomMenu = false }) {
                        for ((label, command) in ZOOM_CHOICES) {
                            val choose = { zoomMenu = false; onView(command) }
                            KeytipTarget(tr(label), choose, badge = Alignment.CenterEnd) { DropdownMenuItem(text = { Text(tr(label)) }, onClick = choose) }
                        }
                    }
                }
            }
        }
        if (sizeClass != SizeClass.Compact) {
            val step = 0.1f
            IconButton(onClick = { onZoom(((zoom - step) * 10).roundToInt() / 10f) }, enabled = zoom > MIN_ZOOM, modifier = Modifier.size(28.dp)) {
                Icon(Lucide.ZoomOut, contentDescription = tr("Zoom out"), modifier = Modifier.size(16.dp))
            }
            // Clicking the percentage returns to 100%.
            TextButton(onClick = { onZoom(1f) }, contentPadding = PaddingValues(horizontal = 6.dp), modifier = Modifier.height(28.dp)) {
                Text("${(zoom * 100).roundToInt()}%", style = small)
            }
            IconButton(onClick = { onZoom(((zoom + step) * 10).roundToInt() / 10f) }, enabled = zoom < MAX_ZOOM, modifier = Modifier.size(28.dp)) {
                Icon(Lucide.ZoomIn, contentDescription = tr("Zoom in"), modifier = Modifier.size(16.dp))
            }
        }
        for ((label, cmd, active) in listOf(Triple("Print", "view.printLayout", !flat), Triple("Web", "view.webLayout", flat))) {
            TextButton(
                onClick = { onView(cmd) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(28.dp),
            ) {
                // With a context: these name views (Print Layout), and the plain "Print" is the verb.
                Text(tr(label, "view"), style = small, fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Normal)
            }
        }
    }
    } }
}
