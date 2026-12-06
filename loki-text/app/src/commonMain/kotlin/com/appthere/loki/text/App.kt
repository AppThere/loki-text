package com.appthere.loki.text

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.onPlaced
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import com.appthere.loki.text.engine.SelectionGeometry
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import com.appthere.loki.text.engine.Engine
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import com.appthere.loki.text.engine.PointerHit
import com.appthere.loki.text.engine.TableSpot
import com.appthere.loki.kit.*
import com.appthere.loki.text.engine.EngineException
import com.appthere.loki.text.engine.PageSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.channels.Channel
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import kotlin.math.ceil
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.key

/** Turns straight-alpha RGBA into a Compose image; per platform (Skia). */
expect fun rgbaToImageBitmap(width: Int, height: Int, rgba: ByteArray): ImageBitmap

/** The desk the pages sit on. */
private val DESK_COLOR = Color(0xFFD1D4E3)
private val DESK_COLOR_DARK = Color(0xFF12141B)

/** Focus puts the document on black, so nothing but the page draws the eye. */
private val FOCUS_DESK = Color(0xFF000000)

/**
 * The colour a page's paper comes out on screen: the engine's [paper] (which follows the page colour, Read Mode and
 * Dark Mode) under the app's [tint], laid on as it is over the strips. For what stands in for pages not drawn.
 */
private fun pagePaper(paper: String?, tint: Color?): Color {
    val drawn = paper?.let { formColor(it) } ?: Color.White
    return if (tint == null) drawn else Color(drawn.red * tint.red, drawn.green * tint.green, drawn.blue * tint.blue)
}

/** The app's own tint over [page] for the screen paper colour [name]; null for none. The engine says where it goes. */
private fun pageTint(page: PageSize?, name: String?): Color? =
    if (page?.takesScreenTint == false) null else paperTint(name)?.let { formColor(it) }

/** Paper darker than this (relative luminance) takes a light caret and grid. */
private const val DARK_PAPER_LUMINANCE = 0.18f

/** The commands the File menu writes a file with, and the extension each one's file gets. */
private val EXPORT_EXTENSIONS = mapOf("file.exportPdf" to ".pdf", "file.exportPng" to ".png", "file.saveTemplate" to ".dotx")
private val EXPORTS = EXPORT_EXTENSIONS.keys

/** Commands a pane runs only to read, which leave the document as it was. */
private val PANE_READS = setOf("nav.headings", "nav.search", "review.comments", "styles.list", "edit.clipboardItems", "review.changes", "file.accessibility", "styles.inspect", "arrange.selectionPane")

/** Narrower than this, a page (8.5 in) doesn't fit with its margins, and the text reflows instead. */

/** Widest line of reflowed text, in points: about 90 characters at body size. */
private const val MAX_WEB_WIDTH_PT = 640f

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
private const val MIN_ZOOM = 0.25f
private const val MAX_ZOOM = 2f

/** The zoom percentages the page area draws on a screen of [density]: what the Zoom dialog takes. */
private fun zoomRange(density: Float): IntRange = (MIN_ZOOM * 100).roundToInt()..(maxZoomFor(density) * 100).toInt()

/** Said in the status bar when the pages, or part of one, are blank because they couldn't be drawn. */
private const val PAGES_NOT_SHOWN = "The pages could not be shown"

/** The space between two pages in the page area. */
private val PAGE_GAP = 16.dp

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
internal fun pagePxPerPt(zoom: Float, density: Float): Float = (PAGE_SCALE * zoom * density.coerceIn(0.5f, 4f)).coerceAtMost(MAX_PAGE_PX_PER_PT)

/**
 * The highest zoom that still renders within the engine's pixel limit at this screen [density]
 * (a dense phone screen reaches it sooner than a desktop), between 1 and [MAX_ZOOM].
 */
internal fun maxZoomFor(density: Float): Float =
    (MAX_PAGE_PX_PER_PT / (PAGE_SCALE * density.coerceIn(0.5f, 4f))).coerceIn(1f, MAX_ZOOM)

/**
 * The zoom after a pinch that scaled the view by [pinch]: in steps of 5%, within the limits. A pinch
 * that is not a usable number leaves [zoom] as it was.
 */
internal fun settleZoom(zoom: Float, pinch: Float, maxZoom: Float): Float {
    val z = zoom * pinch
    if (!z.isFinite() || z <= 0f) return zoom
    return ((z * 20f).roundToInt() / 20f).coerceIn(MIN_ZOOM, maxZoom.coerceAtLeast(MIN_ZOOM))
}

/** The most pixels per point the engine renders (`loki_render_page` clamps to the same). */
private const val MAX_PAGE_PX_PER_PT = 6f

/** What a screen reader is told about page [i] (from 0), drawn or not. */
private fun Modifier.pageImage(i: Int): Modifier = semantics { contentDescription = trf("Page {page}", "page" to i + 1); role = Role.Image }

/** Moves the caret to a pixel position on a rendered page; the engine takes points. */
private fun Engine.setCaret(page: Int, o: Offset, pxPerPt: Float, extend: Boolean) {
    execute("caret.set", buildJsonObject {
        put("page", page)
        put("x", o.x / pxPerPt)
        put("y", o.y / pxPerPt)
        if (extend) put("extend", true)
    })
}

/** The stroke a page tool is drawing: a dashed rectangle (a new table) or a line (a cell border). */
private fun DrawScope.drawPenStroke(st: PenStroke, pxPerPt: Float, ink: Color) {
    val a = Offset(st.x0 * pxPerPt, st.y0 * pxPerPt)
    val b = Offset(st.x1 * pxPerPt, st.y1 * pxPerPt)
    val dash = Stroke(width = 1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * density, 4f * density)))
    if (penPreviewIsLine(st)) drawLine(ink, a, b, strokeWidth = dash.width, pathEffect = dash.pathEffect)
    else drawRect(ink, topLeft = Offset(minOf(a.x, b.x), minOf(a.y, b.y)), size = Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y)), style = dash)
}

/** The line from a press to the pointer while a table border or move handle is dragged. */
private fun DrawScope.drawMouseGuide(g: MouseGuide, ink: Color) {
    drawLine(ink, g.from, g.to, strokeWidth = 1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * density, 4f * density)))
}

/** The ink being drawn: the pen's own colour and width for a pen, a dashed loop for the lasso. */
private fun DrawScope.drawInkPreview(tool: InkTool, points: List<Offset>, pxPerPt: Float, accent: Color) {
    if (points.size < 2 || !tool.draws && tool.name != "lasso") return
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (pt in points.drop(1)) lineTo(pt.x, pt.y)
    }
    if (tool.name == "lasso") {
        drawPath(path, accent, style = Stroke(width = 1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * density, 4f * density))))
    } else {
        val ink = Color(tool.red, tool.green, tool.blue, if (tool.name == "highlighter") 110 else 255)
        drawPath(path, ink, style = Stroke(width = (tool.width * pxPerPt).coerceAtLeast(1f), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Drawing gridlines over a page (View › Gridlines): a line every eighth of an inch, as the default drawing grid. */
private fun DrawScope.drawGridlines(pxPerPt: Float, ink: Color) {
    val step = 9f * pxPerPt
    if (step < 3f) return
    var x = step
    while (x < size.width) { drawLine(ink, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f); x += step }
    var y = step
    while (y < size.height) { drawLine(ink, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f); y += step }
}

private fun DrawScope.drawSelection(sel: SelectionGeometry, page: Int, scale: Float, caretColor: Color = Color.Black) {
    for (r in sel.rects) if (r.page == page) {
        drawRect(Color(0x557282FF), Offset(r.x * scale, r.y * scale), Size(r.w * scale, r.h * scale))
    }
    sel.caret?.takeIf { it.page == page }?.let { c ->
        drawRect(caretColor, Offset(c.x * scale, c.y * scale), Size(maxOf(c.w * scale, 1.5f), c.h * scale))
    }
}

/**
 * Asks the user for a file path: an existing file to open, or (when [save]) a destination.
 * Null when cancelled or when the platform has no picker yet. Blocks; call off the UI thread.
 */
expect fun pickFile(save: Boolean, suggestedName: String = "", failed: (String) -> Unit): String?

/** Clipboards round-trip text with different line endings and trailing newlines; ignore those. */
private fun sameClipboardText(a: String, b: String) =
    a.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n') == b.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n')

/**
 * Called after the engine has written [path]. Android and iOS copy it to the file the person picked; the desktop picked
 * a real path, so there is nothing to do. Null when the file is where they put it, else why it isn't, to be shown.
 * Blocks; call off the UI thread.
 */
expect fun publishFile(path: String, document: Boolean): String?

/**
 * Called before the engine writes the document to [path]: marks it as not yet in the person's file, so a later run knows
 * if this one ends first. Answers how to take that back, or null when it can't be marked, and then nothing is written.
 */
expect fun preparePublish(path: String): (() -> Unit)?

/** The person gave up the changes in the document at [path]: opening it again fetches their file. */
expect fun discardUnpublished(path: String)

/**
 * Does the file at [path] hold what never got to the person's file: a staged copy left by a save that failed, or was cut
 * off, which a later run has opened again?
 */
expect fun hasUnpublishedChanges(path: String): Boolean

/**
 * The copy to open for a window brought back on [path] after the app was ended: fetched afresh, or the version that never
 * reached the person's file. [path] itself where it is the file; null when it can't be had.
 */
expect fun reopenedCopy(path: String): String?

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

/** The commands that change the ribbon, the toolbar or the keys: after one runs, the app reads them again. */
internal val CUSTOMIZE_COMMANDS = setOf("tools.customizeRibbon", "tools.customizeKeyboard")

/** Quick-access buttons above the ribbon until the engine's toolbar list has been read: command ids with no parameters. */
private val QUICK_ACCESS = listOf(Triple("Undo", "edit.undo", "Ctrl+Z"), Triple("Redo", "edit.redo", "Ctrl+Y"))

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
    // The interface language: the saved choice, or the system's; the kit's words follow it too.
    LaunchedEffect(Unit) {
        KitText.translate = ::tr
        if (I18n.version == 0) I18n.load(AppSettings.value.language)
    }
    // A picked file that couldn't be got ready; may be told from another thread. Shown inside the app's theme.
    val pickFailure = remember { mutableStateOf<String?>(null) }
    val pickFailed: (String) -> Unit = remember { { pickFailure.value = it } }
    CompositionLocalProvider(LocalDensity provides Density(device.density * scale, device.fontScale), LocalPickFailed provides pickFailed) {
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
    var penStroke by remember { mutableStateOf<PenStroke?>(null) }
    fun setTableTool(tool: String?) {
        tableTool = tool?.takeIf { it in TABLE_TOOLS }
        penStroke = null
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
    // The stroke a Draw tab tool is making on a page, in pixels of that page.
    var inkPage by remember { mutableStateOf(-1) }
    val inkPoints = remember { mutableStateListOf<Offset>() }
    // What commands ask of the window (open a picker, change the theme, close), handled in order.
    val uiRequests = remember { Channel<JsonObject>(Channel.UNLIMITED) }
    // While two fingers are down the pages are only scaled on screen; the zoom is applied (and the
    // pages re-rendered sharply) when they lift.
    var pinch by remember { mutableStateOf(1f) }
    // The last tap on a page, to tell a double tap from two single ones.
    val tapSlopPx = with(LocalDensity.current) { 40.dp.toPx() }
    val tapCounter = remember { ClickCounter() }
    val mouseCounter = remember { ClickCounter() }
    // Set while the engine is asked about a mouse press: the press is a gesture of its own (a table's border, the selection
    // bar), and the tap that follows must leave the caret alone. Plain, not state: read once the engine has answered.
    val mousePressOwned = remember { booleanArrayOf(false) }
    var mouseGuide by remember { mutableStateOf<MouseGuide?>(null) }
    // The tip on a tracked change under a resting mouse or pen (#106), and the wait before it shows.
    var changeTip by remember { mutableStateOf<ChangeTip?>(null) }
    var changeTipWait by remember { mutableStateOf<Job?>(null) }
    // Any change to the document or the view (an edit, an accept, undo, zoom) takes a shown tip away: what it named may
    // be gone. A tip still waiting is left to come: it asks the engine after the change, so it reads what is there then.
    LaunchedEffect(revision) { changeTip = null }
    // Create Link was asked for: the next tap on a text box is the one the selected box's text continues in.
    var linkMode by remember { mutableStateOf(false) }
    // The context menu (right-click, or long-press on a selection or a misspelled word), over a page.
    var ctxMenu by remember { mutableStateOf<ContextMenuData?>(null) }
    // The page a mouse or pen is held down on: it stays whole, so the drag goes on if it is scrolled far away.
    var pressedPage by remember { mutableStateOf(-1) }
    // The floating toolbar hides while a handle or the mouse is moving the selection.
    var handleDragging by remember { mutableStateOf(false) }
    var mouseSelecting by remember { mutableStateOf(false) }
    // Where each page and the page area sit on screen, to place the floating toolbar over the selection.
    val pageOrigin = remember { mutableStateMapOf<Int, Offset>() }
    var viewportOrigin by remember { mutableStateOf(Offset.Zero) }
    val screenDensity = pageDensity.density
    val scale = pagePxPerPt(zoom, screenDensity)
    // From the engine's word count; of the selection when there is one.
    var counts by remember { mutableStateOf<Counts?>(null) }

    // Engine calls block, so they run off the UI thread. The native session is not thread-safe,
    // so every call (edits, geometry, rendering) goes through this lock, in the order issued.
    suspend fun perform(requests: Boolean = true, block: Engine.() -> Unit) {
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
            engineFailed(e)
        }
    }

    // Picks the picture, shape or text box under a press, if any (a press elsewhere is a caret placement).
    suspend fun selectObjectAt(page: Int, at: Offset, pxPerPt: Float): Boolean {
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

    // What the mouse gestures of PageMouse.kt ask of the app: the engine, in order, and the state they show.
    val mouseHost = object : MouseHost {
        override suspend fun probe(p: MousePress): Probe = engineLock.withLock {
            val got = withContext(Dispatchers.Default) {
                runCatching { Probe(engine.tableSpot(p.page, p.x, p.y, p.reachPt), engine.hit(p.page, p.x, p.y)) }
                    .getOrDefault(Probe(TableSpot(null, false), PointerHit(null, null, null, null)))
            }
            mousePressOwned[0] = ownsPress(got, p)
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
        override fun guide(page: Int, from: Offset?, to: Offset?) { mouseGuide = if (from != null && to != null) MouseGuide(page, from, to) else null }
        override fun selecting(on: Boolean) { mouseSelecting = on }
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

    // Enters the header or footer under a double tap (Print Layout only), and leaves it again from the body.
    suspend fun enterHeaderFooterAt(page: Int, at: Offset, pxPerPt: Float): Boolean {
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
    suspend fun hasIssueAtCaret(): Boolean =
        engineLock.withLock { withContext(Dispatchers.Default) { runCatching { parseIssue(engine.execute("review.suggestions")) != null }.getOrDefault(false) } }

    suspend fun openContextMenu(page: Int, at: Offset) {
        val (issue, synonyms) = engineLock.withLock {
            withContext(Dispatchers.Default) {
                parseIssue(runCatching { engine.execute("review.suggestions") }.getOrNull()) to parseSynonyms(runCatching { engine.execute("review.thesaurus") }.getOrNull())
            }
        }
        ctxMenu = ContextMenuData(page, at.x, at.y, issue, synonyms)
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
                engine.applyCustomization(saved, builtInKeys(catalog))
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

    // Runs a command, bridging the system clipboard: Copy and Cut hand the engine's text to it,
    // and Paste passes its text in (the engine pastes its own richer copy when the text matches).
    var lastCopied by remember { mutableStateOf<String?>(null) }
    suspend fun runCommandNow(command: String, params: JsonObject) {
        if (isReadAloud(command)) readAloudRevision++
        if (isZotero(command)) {
            perform { execute(command, params) }
            if (status.isEmpty()) { zoteroBusy = true; zoteroRevision++ } else { zoteroFailure = status; status = "" }
            return
        }
        if (command == "format.fontDialog") {
            // The engine only asks a UI to open it; this UI shows its own dialog from the selection's formatting.
            val state = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("format.state") as? JsonObject }.getOrNull() } }
            fontDialog = fontFormFrom(state ?: JsonObject(emptyMap()))
            return
        }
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
        if (open != null) {
            findBar = (findBar ?: FindState()).copy(mode = open)
            return
        }
        if ((command == "edit.findNext" || command == "edit.findPrevious") && bare) {
            findBar?.let { b -> runCommandNow(command, findParams(b)) }
            return
        }
        if (command == "list.define" && params["levels"] == null) {
            val got = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("list.get") }.getOrNull() } }
            listLevels = levelsFrom(got)
            return
        }
        if (params.isEmpty() && command in setOf("para.defineBullet", "para.defineNumber", "para.setNumberingValue")) { listDialog = command; return }
        if (command == "review.comments") { runCommandNow("view.commentsPane", JsonObject(emptyMap())); return }
        // Panes the engine only lists the contents of: this app keeps them open or closed.
        if (bare) LOCAL_PANES[command]?.let { pane -> localPanes = if (pane in localPanes) localPanes - pane else localPanes + pane; return }
        if (command == "tools.search" && bare) { showCommands = ""; return }
        if (command == "styles.manage") { manageStyles = true; return }
        if (command == "styles.create" && params["name"] == null) { newStyleBase = null; newStyleOpen = true; return }
        if (command == "styles.modify" && params["style"] == null) {
            // The style at the caret.
            val id = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { (engine.execute("format.state") as? JsonObject)?.get("style")?.jsonPrimitive?.contentOrNull }.getOrNull() } }
            val all = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { parseStyleEntries(engine.styleList("recommended")) }.getOrDefault(emptyList()) } }
            all.firstOrNull { it.id == id }?.let { modifyStyle = it } ?: run { manageStyles = true }
            return
        }
        if (command == "layout.pageSetup" && params["section"] == null) {
            val section = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("layout.section") as? JsonObject }.getOrNull() } }
            pageDialog = pageFormFrom(section ?: JsonObject(emptyMap()))
            return
        }
        // Insert › Symbol, Date & Time and Drop Cap, and Layout › Columns, with nothing chosen yet: this app's dialogs.
        if (bare && command == "insert.symbol") { symbolDialog = true; return }
        if (bare && command == "insert.dateTime") { dateDialog = true; return }
        if (bare && command == "layout.columns") {
            val section = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("layout.section") as? JsonObject }.getOrNull() } }
            columnsDialog = columnsFormFrom(section ?: JsonObject(emptyMap()), selected = selection.rects.isNotEmpty())
            return
        }
        if (bare && command == "insert.dropCap") {
            val state = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.dropCap") as? JsonObject }.getOrNull() } }
            dropCapDialog = dropCapFormFrom(state ?: JsonObject(emptyMap()))
            return
        }
        if (bare && (command == "para.tabs" || command == "para.borders")) {
            val state = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.paraLines") as? JsonObject }.getOrNull() } }
            // Without the paragraph's own values, OK would write the dialog's blanks over them.
            if (state == null) status = tr("The paragraph's settings could not be read")
            else if (command == "para.tabs") tabsDialog = tabsFormFrom(state) else bordersDialog = bordersFormFrom(state)
            return
        }
        if (bare && command == "view.zoom") {
            val view = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("view.state") as? JsonObject }.getOrNull() } }
            zoomDialog = zoomFormFrom(view ?: JsonObject(emptyMap()))
            return
        }
        if (command == "para.dialog") {
            val state = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("para.state") as? JsonObject }.getOrNull() } }
            paraDialog = paraFormFrom(state ?: JsonObject(emptyMap()))
            return
        }
        var p = params
        if (command == "edit.paste" || command == "edit.pasteSpecial" && params["as"] == null) {
            val text = withContext(Dispatchers.Default) { clipboardText() }
            val ours = lastCopied
            if (text != null && ours != null && sameClipboardText(text, ours)) {
                // Still our own copy: no `text`, so the engine pastes its formatted fragment.
                p = JsonObject(emptyMap())
            } else if (!text.isNullOrEmpty()) {
                if (ours != null) println("paste: clipboard text differs from last copy: [$text] vs [$ours]")
                p = buildJsonObject { put("text", text) }
            }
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
                val text = (r as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                if (!text.isNullOrEmpty()) {
                    setClipboardText(text)
                    lastCopied = text
                }
            }
        }
        if (status.isEmpty()) deletedManySummary(command, p, answer)?.let { status = it }
        if (command.startsWith("styles.") || command.startsWith("file.") || command.startsWith("design.")) stylesRevision++
    }

    suspend fun runCommand(command: String, params: JsonObject = JsonObject(emptyMap())) = customizing(command) { runCommandNow(command, params) }

    // Sets the zoom where it lives, in the engine; the next render reads it back and draws at it.
    suspend fun setZoom(z: Float) {
        runCommand("view.zoom", buildJsonObject { put("value", (z * 100).roundToInt().coerceIn(10, 500)) })
        if (status.isNotEmpty()) { pinch = 1f; pinchPending = false }
    }

    var saveFailure by remember { mutableStateOf<String?>(null) }
    var openFailure by remember { mutableStateOf<String?>(null) }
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
                engine, engineLock, command, params, usersFiles::prepare, usersFiles::destination,
                onHeld = { unsaved = true; revision++ }, publish = usersFiles::publish,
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
        if (!written && status.isNotEmpty()) return status.also { status = "" }
        // It ran: deleting many comments at once says how many went (#104), as from the ribbon.
        deletedManySummary(c.id, params, result)?.let { status = it }
        if (c.id.startsWith("styles.") || c.id.startsWith("file.") || c.id.startsWith("design.") || c.id.startsWith("tools.")) stylesRevision++
        // The failure has its dialog; a result beside it would read as success.
        if (showResult && !copyFailed && showsResult(c, result)) commandResult = c to result
        return null
    }

    // Local recovery: the engine keeps a copy of unsaved work in the app's folder and is ticked now and then to do it.
    var recovery by remember { mutableStateOf(RecoveryState.NONE) }
    var recoverDialog by remember { mutableStateOf(false) }
    var languageDialog by remember { mutableStateOf(false) }
    var exportCopyDialog by remember { mutableStateOf(false) }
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
    // A window opened for a file first shows the blank document that file replaces: that one is never named. (One opened
    // for a template keeps the number its blank document took: the template's replaces it.)
    var placeholder by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(document, docPath, start, viewRestored, opening) {
        if (initialPath != null && templateOfRequest(initialPath) == null && placeholder == null && document != null) placeholder = document
        if (docPath != null) untitledNumber = null
        else if (untitledNumber == null && document != null && document != placeholder && !start && viewRestored && !opening) {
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
        engineLock.withLock { withContext(Dispatchers.Default) { engine.applyView(kept) } }
        localPanes = kept.panes.filter { it.flag == null }.toSet()
        if (installDocumentFonts(engine, engineLock)) revision++
        val fromTemplate = templateOfRequest(initialPath)
        if (fromTemplate != null) {
            val (id, params) = fromTemplate.command()
            perform { execute(id, params) }
            stylesRevision++
        } else if (initialPath != null) {
            val path = if (restoredWindow) {
                // On its own, so that it can be left behind: a provider may never answer.
                val fetch = kotlinx.coroutines.GlobalScope.async(Dispatchers.IO) { usersFiles.currentCopy(initialPath) }
                select<String?> {
                    fetch.onAwait { it }
                    stopWaiting.onAwait { null }
                }
            } else initialPath
            if (path == null) {
                unreached = initialPath
                openFailure = tr("The document this window had couldn't be read. Open it again when it is available.")
            } else {
                perform { openFile(path, usersFiles) }
                if (status.isNotEmpty()) unreached = initialPath
                else if (usersFiles.isUnsent(path)) saveFailure = neverReachedTheFile()
            }
            stylesRevision++
        }
        viewRestored = true
        opening = false
        // A picture of the view from here on, which what is kept is compared against.
        revision++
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
        shortcuts = commands?.let { runCatching { parseShortcuts(it) }.getOrNull() }.orEmpty()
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
    val fileKeys = remember(keyCustom) { shownShortcuts(FILE_MENU.filterNotNull().filter { it.shortcut.isNotEmpty() }.associate { it.id to it.shortcut }, keyCustom) }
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
        fitZoom(viewState.fit, pg.width, pg.height, viewportPx.width - gutter, viewportPx.height - gutter, PAGE_SCALE * screenDensity.coerceIn(0.5f, 4f))
            ?.let { ((it * 100f).roundToInt() / 100f).coerceIn(MIN_ZOOM, maxZoomFor(screenDensity)) }
    }
    LaunchedEffect(revision, fitTarget) {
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
        snap.path?.let { p -> if (AppSettings.value.recents.firstOrNull()?.path != p) AppSettings.update { it.withRecent(p, nowMillis(), documentSource(p)) } }
        pages = snap.pages
        if (snap.layoutFailed) status = tr(PAGES_NOT_SHOWN)
        else if (status == tr(PAGES_NOT_SHOWN)) status = ""
    }
    // Scrolling brings other strips into view: they are drawn as it does, and those left far behind are let go.
    // The gap in pixels changes when the window moves to a screen of another density.
    val currentGapPx by rememberUpdatedState(pageGapPx)
    LaunchedEffect(Unit) {
        drawStripsInView(
            engine, engineLock, pages = { pages }, publish = { pages = it }, panes = { paneWindows.values.toList() }, gap = { currentGapPx },
            outdated = { revision++ },
            drawFailed = { e ->
                if (e != null) warnOnce("loki_render_slice", e, Unit)
                status = tr(PAGES_NOT_SHOWN)
            },
        )
    }

    var showAbout by remember { mutableStateOf(false) }
    var showUpdates by remember { mutableStateOf(false) }
    // Bumped when the recent list changes so the start screen redraws.
    var recentsRevision by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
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
            val path = withContext(Dispatchers.IO) { pickFile(save = false, failed = pickFailed) } ?: return@launch
            newFromTemplate(TemplateChoice.File(path, path.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')))
        }
    }

    suspend fun openHere(path: String) {
        perform { openFile(path, usersFiles) }
        if (status.isEmpty() && usersFiles.isUnsent(path)) saveFailure = neverReachedTheFile()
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
            perform(requests = false) { execute("file.options", changes) }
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
                sideBySideWith != null -> { host?.sideBySide(sideBySideWith!!, false); sideBySideWith = null; syncScroll = false; host?.setSyncScroll(false) }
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
            id == "shape.link" -> { linkMode = true; status = tr("Tap the empty text box the text should continue in") }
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
        val path = withContext(Dispatchers.IO) { pickFile(save = true, suggestedName = name, failed = pickFailed) } ?: return
        executeFromUi(c, JsonObject(params + ("path" to JsonPrimitive(path))), showResult = false)?.let { status = it }
    }

    suspend fun runFileMenu(id: String) {
        when (id) {
            // New and Open go to a new window unless this one is blank (Open) or the platform has only one.
            "file.new" -> if (onNewWindow != null) onNewWindow(null) else guarded {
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

    // What a command asked of the window: a picker, a dialog of this app's, the form of the command
    // that takes the values, the theme, or closing.
    suspend fun handleUiRequest(r: JsonObject) {
        fun text(k: String) = (r[k] as? JsonPrimitive)?.contentOrNull
        if ((r["close"] as? JsonPrimitive)?.booleanOrNull == true) { guarded(onClose); return }
        text("interfaceTheme")?.let { setTheme(it); return }
        if (text("toggle") == "split") { split = !split; return }
        if (text("toggle") == "interfaceTheme") { setTheme(if (darkTheme) "light" else "dark"); return }
        when (val open = text("open") ?: return) {
            "saveAs" -> runFileMenu("file.saveAs")
            "print" -> runFileMenu("file.print")
            "openFile" -> runFileMenu("file.open")
            // Installed fonts are part of the font list already; reading it again picks up any added since.
            "loadSystemFonts" -> { fontsRevision++; status = tr("The fonts installed on this device are in the font list") }
            "customizeKeyboard" -> openKeyboard()
            "customizeRibbon" -> openRibbonDialog()
            "exportPdf" -> exportTo("file.exportPdf")
            "exportPng" -> exportTo("file.exportPng")
            "newWindow" -> if (onNewWindow != null) onNewWindow(null) else status = tr("This device shows one document at a time")
            "commands" -> showCommands = ""
            "options" -> optionsPane = OptionsPane.forId(text("pane"))
            "find" -> findBar = (findBar ?: FindState()).copy(mode = FindMode.Find)
            "replace" -> findBar = (findBar ?: FindState()).copy(mode = FindMode.Replace)
            "goto" -> findBar = (findBar ?: FindState()).copy(mode = FindMode.GoTo)
            else -> (REQUEST_DIALOGS[open])?.let { id -> if (id in APP_DIALOGS) runCommand(id) else catalogById[id]?.let { commandForm = it } }
        }
    }
    // A command from the ribbon, a menu, a pane or the all-commands list.
    suspend fun runAny(id: String) { if (id in FILE_MENU_COMMANDS) runFileMenu(id) else runFromUi(id) }
    LaunchedEffect(Unit) { for (r in uiRequests) runCatching { handleUiRequest(r) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it } }

    // A key's command: file commands that need a picker or a window go through the File menu's path.
    fun runKey(k: KeyCommand) {
        // The same press may also reach the menu bar's key equivalent: whichever comes second is dropped.
        if (menuBridge?.allow(k.command, fromMenu = false) == false) return
        scope.launch { if (k.command in FILE_MENU_COMMANDS) runFileMenu(k.command) else runCommand(k.command, k.params) }
    }
    if (menuBridge != null) {
        SideEffect {
            menuBridge.catalog = catalogById
            menuBridge.disabled = commandState.disabled
            menuBridge.on = commandState.on + "app.theme.$themeChoice"
            menuBridge.runner = { id -> scope.launch { runFileMenu(id) } }
        }
    }
    val fileMenu: @Composable () -> Unit = if (menuBridge != null) ({}) else ({ FileMenuButton("app.theme.$themeChoice", fileKeys) { id -> scope.launch { runFileMenu(id) } } })
    val quickCommands: @Composable () -> Unit = {
        // The Quick Access Toolbar's commands as the person arranged them (the engine's list); Undo and Redo until it is read.
        val qat = ribbonLayout?.qat?.mapNotNull { id -> catalogById[id]?.let { Triple(it.label, id, displayShortcut(it.shortcut)) } } ?: QUICK_ACCESS.map { (label, id, keys) -> Triple(tr(label), id, keys) }
        qat.forEachIndexed { i, (label, command, shortcut) ->
            // Numbered from 1, as the toolbar's keytips are, beside the tab letters.
            CommandIconButton(command, label, shortcut, commandState.disabled[command], command in commandState.on, command in commandState.toggles, keytip = if (i < 9) "${i + 1}" else null) {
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
    // Android 15 draws edge to edge; keep content clear of the system bars, display cutout and keyboard.
    if (opening) OpeningDocument { stopWaiting.complete(Unit) }
    else BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
    if (showAbout) AboutDialog { showAbout = false }
    if (showUpdates) UpdatesDialog { showUpdates = false }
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
        scope.launch { exportTo("file.saveAs", copyName(docPath, format.extension), buildJsonObject { put("copy", true) }) }
    }, onDismiss = { exportCopyDialog = false })
    if (languageDialog) LanguageDialog(onPick = { code ->
        languageDialog = false
        AppSettings.update { it.copy(language = code) }
        scope.launch { I18n.load(code) }
    }) { languageDialog = false }
    var recoveryOffered by remember { mutableStateOf(false) }
    // After what the window has to say about its document: the offer would cover it.
    val telling = saveFailure != null || openFailure != null
    LaunchedEffect(recovery.copies.isNotEmpty(), opening, telling) {
        if (restoredWindow && !opening && !telling && !recoveryOffered && recovery.copies.isNotEmpty()) {
            recoveryOffered = true
            // The start screen lists them itself.
            if (!start) recoverDialog = true
        }
    }
    if (recoverDialog) RecoveryDialog(
        recovery, ::restoreCopy, ::discardCopy,
        restoreWaits = if (savesUnderWay > 0) tr("Wait for the save to finish, then try again.") else null,
    ) { recoverDialog = false }
    if (templateDialog) TemplateGalleryDialog(personalTemplates, ::newFromTemplate, ::browseTemplate) { templateDialog = false }
    showCommands?.let { section ->
        AllCommandsDialog(
            shownCatalog, LOKI_PROFILE, section.ifEmpty { null }, commandState.disabled, commandState.on,
            icon = { id -> if (hasRibbonIcon(id)) RibbonIcon(id) },
            // Home's groups in the ribbon's order; the other tabs keep the engine's.
            groupRank = { tab, group -> if (tab == "Home") HOME_GROUP_ORDER.indexOf(group).let { if (it < 0) HOME_GROUP_ORDER.size else it } else 0 },
            onRun = { id -> scope.launch { runAny(id) } },
            onOptions = { id -> commandForm = catalogById[id] },
            onDismiss = { showCommands = null },
        )
    }
    // The form opens once the current values it starts with have been read (a moment, or none for most commands).
    val formStart = formInitial
    commandForm?.let { c ->
        if (formStart != null && formStart.first == c.id) CommandFormDialog(c, pickFile = { save -> pickFile(save, failed = pickFailed) }, writesFile = ::writesFile, run = { params -> executeFromUi(c, params) }, onDismiss = { commandForm = null }, initial = formStart.second)
    }
    commandResult?.let { (c, result) ->
        ResultDialog(c, result, onChange = if (c.hasParams) ({ commandResult = null; commandForm = c }) else null, onDismiss = { commandResult = null })
    }
    listLevels?.let { start ->
        DefineListDialog(
            start,
            styleEntries.filter { (it.type == "paragraph" || it.type == "linked") && !it.hidden }.map { it.id to it.name }.sortedBy { it.second },
            onApply = { p -> listLevels = null; scope.launch { runCommand("list.define", p) } },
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
    pickFailure.value?.let { SaveFailureDialog(it, tr("Couldn't use that file")) { pickFailure.value = null } }
    pasteSpecial?.let { req ->
        PasteSpecialDialog(req, onPaste = { p -> pasteSpecial = null; scope.launch { runCommand("edit.pasteSpecial", p) } }, onDismiss = { pasteSpecial = null })
    }
    when (listDialog) {
        "para.defineBullet" -> DefineBulletDialog({ p -> listDialog = null; scope.launch { runCommand("para.defineBullet", p) } }, { listDialog = null })
        "para.defineNumber" -> DefineNumberDialog({ p -> listDialog = null; scope.launch { runCommand("para.defineNumber", p) } }, { listDialog = null })
        "para.setNumberingValue" -> NumberingValueDialog({ p -> listDialog = null; scope.launch { runCommand("para.setNumberingValue", p) } }, { listDialog = null })
    }
    if (manageStyles) {
        ManageStylesDialog(
            styleEntries, stylesAlphabetical, { stylesAlphabetical = it },
            run = { cmd, p -> scope.launch { runCommand(cmd, p) } },
            onModify = { modifyStyle = it },
            onNew = { newStyleBase = it; newStyleOpen = true },
            onClose = { manageStyles = false },
        )
    }
    modifyStyle?.let { st ->
        ModifyStyleDialog(st, onApply = { p ->
            modifyStyle = null
            if (p.isNotEmpty()) scope.launch { runCommand("styles.modify", p) }
        }, onDismiss = { modifyStyle = null })
    }
    if (newStyleOpen) {
        NewStyleDialog(newStyleBase?.name, onCreate = { p ->
            newStyleOpen = false
            scope.launch { runCommand("styles.create", p) }
        }, onDismiss = { newStyleOpen = false })
    }
    pageDialog?.let { start ->
        PageSetupDialog(start, onApply = { changes ->
            pageDialog = null
            if (changes.isNotEmpty()) scope.launch { runCommand("layout.pageLayout", changes) }
        }, onDismiss = { pageDialog = null })
    }
    if (symbolDialog) SymbolDialog(recentSymbols, fontFamilies, onInsert = { p, symbol ->
        recentSymbols = withRecentSymbol(recentSymbols, symbol)
        scope.launch { runCommand("insert.symbol", p) }
    }, onDismiss = { symbolDialog = false })
    if (dateDialog) DateTimeDialog(dateChoice, formatsFor = { language ->
        engineLock.withLock { withContext(Dispatchers.Default) { parseDateFormats(runCatching { engine.call("loki.dateFormats", buildJsonObject { put("language", language) }) }.getOrNull()) } }
    }, onInsert = { choice, p ->
        dateDialog = false; dateChoice = choice
        scope.launch { runCommand("insert.dateTime", p) }
    }, onDismiss = { dateDialog = false })
    columnsDialog?.let { start ->
        ColumnsDialog(start, selected = start.apply == "selection", onApply = { p ->
            columnsDialog = null
            scope.launch { runCommand("layout.columns", p) }
        }, onDismiss = { columnsDialog = null })
    }
    tabsDialog?.let { start ->
        TabsDialog(start, onApply = { p ->
            tabsDialog = null
            if (p != null) scope.launch { runCommand("para.tabs", p) }
        }, onDismiss = { tabsDialog = null })
    }
    bordersDialog?.let { start ->
        BordersDialog(start, onApply = { steps ->
            bordersDialog = null
            // Borders and shading changed together are one Undo.
            if (steps.size > 1) scope.launch { perform { call("loki.runSteps", stepsParams(steps)) } }
            else steps.singleOrNull()?.let { scope.launch { runCommand(it.command, it.params) } }
        }, onDismiss = { bordersDialog = null })
    }
    zoomDialog?.let { start ->
        ZoomDialog(start, zoomRange(screenDensity), onApply = { p ->
            zoomDialog = null
            scope.launch { runCommand("view.zoom", p) }
        }, onDismiss = { zoomDialog = null })
    }
    dropCapDialog?.let { start ->
        DropCapDialog(start, fontFamilies, onApply = { p ->
            dropCapDialog = null
            scope.launch { runCommand("insert.dropCap", p) }
        }, onDismiss = { dropCapDialog = null })
    }
    paraDialog?.let { start ->
        ParagraphDialog(start, onApply = { changes ->
            paraDialog = null
            if (changes.isNotEmpty()) scope.launch { runCommand("para.set", changes) }
        }, onDismiss = { paraDialog = null })
    }
    fontDialog?.let { start ->
        FontDialog(start, fontFamilies, onApply = { changes ->
            fontDialog = null
            if (changes.isNotEmpty()) scope.launch { runCommand("format.set", buildJsonObject { put("props", changes) }) }
        }, onDismiss = { fontDialog = null })
    }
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
    val keytips = remember { KeytipState() }
    SideEffect {
        keytips.onCommand = { id -> scope.launch { runAny(id) } }
        keytips.onSearch = { scope.launch { runAny("tools.search") } }
        // A Mac has its own menu bar: the old Alt menu sequences are for the other systems.
        keytips.legacy = if (menuBridge != null) emptyMap() else LEGACY_KEYTIPS
    }
    // A click on the page ends keytips, as any key they don't use does.
    LaunchedEffect(selection) { keytips.off() }
    // While keytips show, the keyboard comes to the window itself rather than the page: a page taking text hands printable
    // keys to the system's text input first (Android), so the letters would be typed instead of choosing. Focus goes
    // back to the page when they end.
    val keytipFocus = remember { FocusRequester() }
    val keytipsOn = keytips.phase != KeytipPhase.Off
    LaunchedEffect(keytipsOn) {
        runCatching { if (keytipsOn) keytipFocus.requestFocus() else if (!start) pageFocusRef[0]?.requestFocus() }
    }
    CompositionLocalProvider(LocalKeytips provides keytips) {
    Column(Modifier.fillMaxSize().focusRequester(keytipFocus).focusable().onPreviewKeyEvent { e -> keytips.onKey(e) }.onKeyEvent { e ->
        // Esc leaves Focus and Full Screen view, as their bar's button does.
        if (screen.immersive && e.key == Key.Escape && e.type == KeyEventType.KeyDown) { screen.exitCommand?.let { scope.launch { runCommand(it) } }; return@onKeyEvent true }
        // The desktop's keys for Collapse the Ribbon: Ctrl+F1, and on a Mac, which keeps that, Command+Option+R.
        if (e.type == KeyEventType.KeyDown && (e.key == Key.F1 && e.isCtrlPressed || menuBridge != null && e.key == Key.R && e.isMetaPressed && e.isAltPressed)) {
            RibbonCollapse.set(!RibbonCollapse.collapsed)
            return@onKeyEvent true
        }
        shortcutCommand(e, keyMap)?.let { runKey(it); true } ?: false
    }) {
        if (screen.immersive) ImmersiveBar(
            screen, peekRibbon,
            onExit = { screen.exitCommand?.let { scope.launch { runCommand(it) } } },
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
        if (chrome || peekRibbon) Ribbon(
            tabs = shownRibbon,
            styles = styles,
            state = commandState,
            sizeClass = sizeClass,
            leading = if (titleBar != null) ({}) else quickAccess,
            // The ribbon Focus offers for a moment is there to be used, whole.
            collapsed = chrome && RibbonCollapse.collapsed,
            onCollapse = if (chrome) RibbonCollapse::set else null,
            onApplyStyle = { id -> scope.launch { runCommand("styles.apply", buildJsonObject { put("style", id) }) } },
            onRun = { id -> scope.launch { runAny(id) } },
            format = formatState,
            fonts = fontFamilies,
            onRunWith = { id, params -> scope.launch { runCommand(id, params) } },
            tableTool = tableTool,
            onTableTool = ::setTableTool,
            equation = equationGallery,
        )
        findBar?.let { b ->
            FindBar(
                b, { findBar = it },
                run = { cmd, p ->
                    runCatching { engineLock.withLock { withContext(Dispatchers.Default) { engine.execute(cmd, p) } } }
                        .onSuccess { revision++ }
                        .recoverCatching { e -> throw (e as? EngineException ?: e) }
                },
                onClose = {
                    findBar = null
                    scope.launch { runCatching { engineLock.withLock { withContext(Dispatchers.Default) { engine.execute("edit.advancedFind", buildJsonObject { put("highlight", false) }) } } }; revision++ }
                },
            )
        }
        val pageFocus = remember { FocusRequester() }
        pageFocusRef[0] = pageFocus
        // With a keyboard (desktop), the page takes focus at once so typing and shortcuts work
        // before the first click. On a touch screen that would pop up the on-screen keyboard.
        val inputMode = LocalInputModeManager.current
        LaunchedEffect(pageFocus) { if (inputMode.inputMode == InputMode.Keyboard) runCatching { pageFocus.requestFocus() } }
        val keyboard = LocalSoftwareKeyboardController.current
        // The Navigation pane follows the engine's View › Navigation Pane toggle: beside the page, or above it in a narrow window.
        val navOpen = "view.navigationPane" in commandState.on
        val navRun: suspend (String, JsonObject) -> Result<kotlinx.serialization.json.JsonElement?> = { cmd, p ->
            runCatching { engineLock.withLock { withContext(Dispatchers.Default) { engine.execute(cmd, p) } } }.onSuccess { if (cmd != "nav.headings" && cmd != "nav.search" && cmd != "review.comments") revision++ }
        }
        if (chrome && navOpen && sizeClass == SizeClass.Compact) {
            NavPane(revision, counts?.pages ?: 0, selection.caret?.page?.plus(1), navRun, { scope.launch { runCommand("view.navigationPane") } }, Modifier.fillMaxWidth().height(240.dp))
        }
        // The other task panes share one place: beside the page, or above it in a narrow window.
        val openPanes = viewState.panes + PaneKind.entries.filter { it in localPanes }
        val closePane: (PaneKind) -> Unit = { k -> if (k.flag == null) localPanes = localPanes - k else scope.launch { runCommand(k.toggle) } }
        val paneRun: suspend (String, JsonObject) -> Result<JsonElement?> = { cmd, p ->
            runCatching { engineLock.withLock { withContext(Dispatchers.Default) { engine.execute(cmd, p) } } }.onSuccess { if (cmd !in PANE_READS) revision++ }
        }
        val paneUi: (String) -> Unit = { id -> scope.launch { runAny(id) } }
        if (chrome && openPanes.isNotEmpty() && sizeClass == SizeClass.Compact) {
            PaneHost(openPanes, revision, commandState, paneRun, paneUi, closePane, Modifier.fillMaxWidth().height(260.dp), obj = selection.obj)
        }
        readAloud?.takeIf { it.open }?.let { r -> ReadAloudBar(r) { id -> scope.launch { runCommand(id) } } }
        Row(Modifier.weight(1f).fillMaxWidth()) {
        if (chrome && navOpen && sizeClass != SizeClass.Compact) {
            NavPane(revision, counts?.pages ?: 0, selection.caret?.page?.plus(1), navRun, { scope.launch { runCommand("view.navigationPane") } }, Modifier.width(300.dp).fillMaxHeight())
        }
        val maxZoom = maxZoomFor(LocalDensity.current.density)
        val previewFonts = rememberPreviewFonts()
        val currentZoom by rememberUpdatedState(zoom)
        // The page area; Split (View › Window) shows it twice, one above the other, each scrolled on its own. The lower
        // one is the main one: it follows the caret and is where the page positions for the floating toolbar come from.
        val pageArea: @Composable (Modifier, Boolean) -> Unit = { areaModifier, primary -> CompositionLocalProvider(LocalDensity provides pageDensity) {
        val areaFocus = if (primary) pageFocus else remember { FocusRequester() }
        BoxWithConstraints(
            areaModifier.background(if (flat) pagePaper(pages.firstPt?.paper, pageTint(pages.firstPt, paperColor)) else if (screen == Screen.Focus) FOCUS_DESK else if (darkTheme) DESK_COLOR_DARK else DESK_COLOR)
                .onGloballyPositioned { if (primary) viewportOrigin = it.positionInRoot() }
                // Two fingers zoom; one finger is left alone so it scrolls and taps. Seen before the
                // pages are (Initial pass) and consumed only while pinching.
                .pointerInput(maxZoom) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var pinching = false
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                pinching = true
                                val z = event.calculateZoom()
                                if (z.isFinite() && z > 0f) pinch = (pinch * z).coerceIn(MIN_ZOOM / currentZoom, maxZoom / currentZoom)
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (pinching) {
                            // The engine holds the zoom: the pages stay scaled on screen until they come back re-rendered.
                            val target = settleZoom(currentZoom, pinch, maxZoom)
                            if (target == currentZoom) pinch = 1f else { pinchPending = true; scope.launch { setZoom(target) } }
                        }
                    }
                },
        ) {
        val viewport = maxWidth
        val density = LocalDensity.current
        val areaPx = IntSize(constraints.maxWidth, constraints.maxHeight)
        LaunchedEffect(areaPx) { if (primary) viewportPx = areaPx }
        val rulerShown = chrome && rulerInfo != null && viewState.ruler && !flat
        val inkTool = viewState.ink
        val gutterPx = with(density) { 32.dp.toPx() }
        val widthPt = ((constraints.maxWidth - gutterPx) / scale).coerceAtMost(MAX_WEB_WIDTH_PT)
        val heightPt = constraints.maxHeight / scale
        // Reflowing views wrap to the window. Debounced so dragging a window edge doesn't re-lay-out
        // and re-render every frame.
        LaunchedEffect(widthPt, heightPt) {
            if (!primary) return@LaunchedEffect
            delay(150)
            engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.setViewport(widthPt, heightPt) } } }
            revision++
        }
        // A page area too narrow for the whole page reads Print Layout as Web Layout; once it is wide enough the pages come
        // back. A view the person chose instead (Draft, Outline, Read Mode) stays. Looked at again when the area's width or
        // the document changes: not when the zoom does, nor as the caret moves between sections of other widths.
        LaunchedEffect(viewport, viewRestored, docPath) {
            if (!primary || !viewRestored) return@LaunchedEffect
            // A window's edge being dragged changes the width every frame.
            delay(150)
            // Asked of the engine: the picture of the view may not show the kept one yet.
            val (shown, paper) = engineLock.withLock {
                withContext(Dispatchers.Default) {
                    runCatching { parseViewState(engine.execute("view.state")) to parseRulerInfo(engine.execute("layout.section"))?.pageW }.getOrNull()
                }
            } ?: return@LaunchedEffect
            if (paper == null) return@LaunchedEffect
            val fits = pageFits(paper, shown.zoom, shown.fit, viewport.value)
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
        // Where each page sits in the scrolled content (top, pixels per point), to find the caret on screen.
        val pageGeo = remember { mutableMapOf<Int, Pair<Float, Float>>() }
        // The ruler covers the top of the page area: the caret is kept below it.
        val rulerPx = if (rulerShown) with(density) { RULER_HEIGHT.toPx() } else 0f
        val vScroll = rememberScrollState()
        val topPadding = if (rulerShown) 16.dp + RULER_HEIGHT else 16.dp
        val topPaddingPx = with(density) { topPadding.roundToPx() }
        LaunchedEffect(constraints.maxHeight, topPaddingPx) {
            // While a pinch shrinks the pages, more of them show than the area's height.
            snapshotFlow { PaneWindow(vScroll.value - topPaddingPx, ceil(constraints.maxHeight / pinch.coerceIn(0.1f, 1f)).toInt()) }
                .collect { paneWindows[primary] = it }
        }
        DisposableEffect(Unit) { onDispose { paneWindows.remove(primary) } }
        // The pages this area builds in full: those near what it shows. Read through derivedStateOf, so scrolling only
        // rebuilds the area when the range changes.
        val pageStack = remember(pages.sizes, pageGapPx) { PageStrips(pages.sizes, 0, pageGapPx) }
        val nearPages by remember(pageStack, constraints.maxHeight) {
            derivedStateOf { pageStack.pagesNear(paneWindows[primary] ?: PaneWindow(0, constraints.maxHeight)) }
        }
        // Synchronous Scrolling: the main pane tells the window beside it where it is, and follows it.
        if (primary) {
            LaunchedEffect(vScroll.value, vScroll.maxValue, syncScroll) { if (syncScroll) windowHost?.scrolled(scrollFraction(vScroll.value, vScroll.maxValue)) }
            val follow = windowHost?.followScroll
            LaunchedEffect(follow) {
                if (!syncScroll || follow == null) return@LaunchedEffect
                val target = (follow * vScroll.maxValue).roundToInt()
                // A pixel or two is the echo of this window's own scroll coming back.
                if (kotlin.math.abs(target - vScroll.value) > 2) vScroll.scrollTo(target)
            }
        }
        // Keep the caret in view as it moves, and when the keyboard shrinks the viewport.
        val viewportPx = constraints.maxHeight
        LaunchedEffect(selection, viewportPx) {
            if (!primary) return@LaunchedEffect
            val c = selection.caret ?: return@LaunchedEffect
            val (top, pxPerPt) = pageGeo[c.page] ?: return@LaunchedEffect
            val margin = with(density) { 24.dp.toPx() }
            val caretTop = top + c.y * pxPerPt
            val caretBottom = caretTop + c.h * pxPerPt
            val target = when {
                caretBottom + margin > vScroll.value + viewportPx -> (caretBottom + margin - viewportPx).toInt()
                caretTop - margin - rulerPx < vScroll.value -> (caretTop - margin - rulerPx).toInt()
                else -> return@LaunchedEffect
            }
            vScroll.animateScrollTo(target.coerceAtLeast(0))
        }
        Column(
            Modifier.fillMaxSize()
                .graphicsLayer { scaleX = pinch; scaleY = pinch; transformOrigin = TransformOrigin(0.5f, 0f) }
                .verticalScroll(vScroll).horizontalScroll(rememberScrollState())
                .widthIn(min = viewport)
                .onPreviewKeyEvent { e ->
                    if (tableTool != null && e.key == Key.Escape && e.type == KeyEventType.KeyDown) {
                        setTableTool(null)
                        return@onPreviewKeyEvent true
                    }
                    if (inkTool != null && e.key == Key.Escape && e.type == KeyEventType.KeyDown) {
                        // Puts the pen down, as the Draw tab's Select does.
                        scope.launch { runCommand("draw.select") }
                        return@onPreviewKeyEvent true
                    }
                    // The engine's shortcuts first (Ctrl+O, F7, …), then typing and moving the caret.
                    val k = shortcutCommand(e, keyMap) ?: keyCommand(e) ?: return@onPreviewKeyEvent false
                    runKey(k)
                    true
                }
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = topPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The page is a bitmap, so this hidden input is what the on-screen keyboard and IME talk to.
            ImeInput(Modifier.focusRequester(areaFocus)) { k -> scope.launch { runCommand(k.command, k.params) } }
            val penInk = MaterialTheme.colorScheme.primary
            // The engine draws the page's colours (page colour, Read Mode, Dark Mode); the app only adds its screen paper tint.
            val tint = pageTint(pages.firstPt, paperColor)
            val pageFilter = tint?.let { ColorFilter.tint(it, BlendMode.Multiply) }
            val paper = pagePaper(pages.firstPt?.paper, tint)
            val darkPaper = paper.luminance() < DARK_PAPER_LUMINANCE
            val caretColor = if (darkPaper) Color.White else Color.Black
            val gridInk = if (darkPaper) Color.White.copy(alpha = 0.13f) else Color(0xFF6F79A7).copy(alpha = 0.28f)
            val stripsByPage = pages.strips.entries.groupBy { it.key.page }
            // Pages kept whole wherever they are: the first (the ruler lines up with it), and those something is going on in.
            val keptPages = setOfNotNull(
                0, pressedPage, selection.rects.firstOrNull()?.page, selection.rects.lastOrNull()?.page, selection.obj?.page,
                ctxMenu?.page, penStroke?.page, inkPage,
            )
            pages.sizes.forEachIndexed { i, size ->
                key(i) {
                    if (i !in nearPages && i !in keptPages) {
                        // Away from the screen a page only keeps its place, so a long document costs little more than a short one.
                        Box(Modifier.padding(bottom = PAGE_GAP).onPlaced { pageGeo[i] = it.positionInParent().y to scale }) {
                            PagePlace(size, stripsByPage[i].orEmpty().map { it.key to it.value }, i + 1, pageFilter, Modifier.pageImage(i).background(paper))
                        }
                    } else {
                        // Where it was on screen is not where it is once it is a place again.
                        if (primary) DisposableEffect(Unit) { onDispose { pageOrigin.remove(i) } }
                        // The points-to-pixels factor is measured from the displayed size rather than assumed.
                        // Kept per page index, so a new layout doesn't reset it for a frame.
                        var shown by remember(i) { mutableStateOf(IntSize.Zero) }
                        val pxPerPt = if (shown.width > 0 && size.w > 0) shown.width * scale / size.w else scale
                        Box(Modifier.padding(bottom = PAGE_GAP).onGloballyPositioned { pageGeo[i] = it.positionInParent().y to pxPerPt; if (primary) pageOrigin[i] = it.positionInRoot() }) {
                        // The page's whole place, drawn or not; its strips lie in it, and everything else is drawn over them.
                        PagePlace(
                            size, stripsByPage[i].orEmpty().map { it.key to it.value }, i + 1, pageFilter,
                            // Full size: a window narrower than the page scrolls sideways instead of shrinking it.
                            modifier = Modifier
                                .pageImage(i)
                                .then(if (flat) Modifier else Modifier.shadow(4.dp, RectangleShape, clip = false))
                                .background(paper)
                                .onSizeChanged { shown = it }
                                .drawWithContent {
                                    drawContent()
                                    if (viewState.gridlines && !flat) drawGridlines(pxPerPt, gridInk)
                                    drawSelection(selection, i, pxPerPt, caretColor)
                                    mouseGuide?.takeIf { it.page == i }?.let { drawMouseGuide(it, caretColor) }
                                    penStroke?.takeIf { it.page == i }?.let { drawPenStroke(it, pxPerPt, penInk) }
                                    if (inkTool != null && inkPage == i) drawInkPreview(inkTool, inkPoints, pxPerPt, penInk)
                                }
                                .then(if (inkTool == null || tableTool != null) Modifier else Modifier.pointerHoverIcon(PointerIcon.Crosshair).pointerInput(i, pxPerPt, inkTool.name) {
                                    // A Draw tab tool: every press is ink, an erasure or a lasso loop (a finger's too), and the caret stays put.
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        inkPage = i
                                        inkPoints.clear()
                                        inkPoints.add(down.position)
                                        drag(down.id) { change ->
                                            change.consume()
                                            if (inkPoints.size < MAX_INK_POINTS) inkPoints.add(change.position)
                                        }
                                        val cmd = inkCommand(inkTool, i, inkPoints.map { it.x / pxPerPt to it.y / pxPerPt })
                                        scope.launch {
                                            if (cmd != null) runCommand(cmd.first, cmd.second)
                                            // The preview stays until the page with the ink on it is back.
                                            inkPoints.clear()
                                            inkPage = -1
                                        }
                                    }
                                })
                                .then(if (tableTool == null) Modifier else Modifier.pointerHoverIcon(PointerIcon.Crosshair).pointerInput(i, pxPerPt, tableTool) {
                                    // A page tool: every press is a stroke (a finger's too), and the caret stays put.
                                    val tool = tableTool ?: return@pointerInput
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        val x0 = down.position.x / pxPerPt
                                        val y0 = down.position.y / pxPerPt
                                        penStroke = PenStroke(i, x0, y0, x0, y0)
                                        drag(down.id) { change ->
                                            change.consume()
                                            penStroke = PenStroke(i, x0, y0, change.position.x / pxPerPt, change.position.y / pxPerPt)
                                        }
                                        val done = penStroke
                                        penStroke = null
                                        val cmd = done?.let { penCommand(tool, it) } ?: return@awaitEachGesture
                                        scope.launch {
                                            runCommand(cmd.first, cmd.second)
                                            // The hint stays while the tool does; a failed stroke's reason shows instead.
                                            if (tableTool == tool && status.isEmpty()) status = tableToolHint(tool)
                                        }
                                    }
                                })
                                .then(if (tableTool != null || inkTool != null) Modifier else Modifier.pointerInput(i, pxPerPt) {
                                    // Right-click: seen before the tap and drag handlers (Initial pass) and taken, so the
                                    // selection a click inside it would collapse is still there to be copied.
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                        if (down.type == PointerType.Mouse && currentEvent.buttons.isSecondaryPressed) {
                                            down.consume()
                                            areaFocus.requestFocus()
                                            scope.launch {
                                                if (!pointInSelection(selection.rects, i, down.position.x / pxPerPt, down.position.y / pxPerPt)) perform { setCaret(i, down.position, pxPerPt, false) }
                                                openContextMenu(i, down.position)
                                            }
                                        }
                                    }
                                }.pointerInput(i, pxPerPt) {
                                    detectTapGestures(
                                        // Long press selects the word under the finger; the handles then adjust it.
                                        onLongPress = { o ->
                                            areaFocus.requestFocus()
                                            scope.launch {
                                                // On the selection already: its menu. Elsewhere: select the word, and if it is a
                                                // misspelling offer its fixes at once (the handles and toolbar cover the rest).
                                                if (selectObjectAt(i, o, pxPerPt)) {
                                                    // An object is picked: its frame has the handles.
                                                } else if (pointInSelection(selection.rects, i, o.x / pxPerPt, o.y / pxPerPt)) {
                                                    openContextMenu(i, o)
                                                } else {
                                                    perform { setCaret(i, o, pxPerPt, false); execute("select.word") }
                                                    if (hasIssueAtCaret()) openContextMenu(i, o)
                                                }
                                            }
                                        },
                                    ) { o ->
                                        areaFocus.requestFocus()
                                        // Taps close together count up: the second selects a word (or enters a header or footer), the third a paragraph.
                                        val taps = tapCounter.press(o, tapSlopPx)
                                        val twice = taps == 2
                                        scope.launch {
                                            // A mouse press the engine is asked about first belongs to its own gesture (a table's border, the
                                            // selection bar): wait for the answer, which queues ahead of this, and leave the caret alone.
                                            engineLock.withLock { }
                                            if (mousePressOwned[0]) return@launch
                                            if (linkMode) {
                                                linkMode = false
                                                val box = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.hit(i, o.x / pxPerPt, o.y / pxPerPt).textBox }.getOrNull() } }
                                                if (box == null) status = tr("Not linked: tap a text box")
                                                else perform { execute("shape.link", buildJsonObject { put("target", box) }) }
                                                return@launch
                                            }
                                            if (twice && enterHeaderFooterAt(i, o, pxPerPt)) return@launch
                                            if (twice && selection.hf != null) { perform { execute("insert.closeHeader"); setCaret(i, o, pxPerPt, false) }; return@launch }
                                            // A picture, shape or text box under the finger is selected (its frame appears); anything else puts the caret there.
                                            if (taps == 1 && selectObjectAt(i, o, pxPerPt)) keyboard?.hide()
                                            else {
                                                keyboard?.show()
                                                perform { setCaret(i, o, pxPerPt, false); if (taps == 2) execute("select.word") else if (taps == 3) execute("select.paragraph") }
                                            }
                                        }
                                    }
                                }
                                .pointerInput(i, pxPerPt) {
                                    // A mouse or pen press: on a table's border, handle or selection area, in the selection bar, a double or
                                    // triple click, Alt held. The gesture runs in PageMouse.kt, fed the pointer's place as it moves. A finger's
                                    // drag is left alone so it scrolls, and a move inside the touch slop is still a click.
                                    val reachPt = 5f * density.density / pxPerPt
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        mousePressOwned[0] = false
                                        if (down.type == PointerType.Touch || currentEvent.buttons.isSecondaryPressed) return@awaitEachGesture
                                        val mods = currentEvent.keyboardModifiers
                                        val press = MousePress(i, pxPerPt, down.position, mouseCounter.press(down.position, tapSlopPx), mods.isShiftPressed, mods.isCtrlPressed || mods.isMetaPressed, mods.isAltPressed, reachPt)
                                        val moves = Channel<Offset>(Channel.CONFLATED)
                                        scope.launch { with(mouseHost) { mouseGesture(press, moves) } }
                                        var dragging = false
                                        pressedPage = i
                                        while (true) {
                                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                            if (!dragging && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) dragging = true
                                            if (dragging) { change.consume(); moves.trySend(change.position) }
                                            if (!change.pressed) break
                                        }
                                        moves.close()
                                        pressedPage = -1
                                    }
                                }
                                .pointerInput(i, pxPerPt) {
                                    // A mouse or pen resting on a tracked change shows who made it and when (#106). Only watched,
                                    // never taken, so taps, drags and selection are untouched; touch has no hover and asks nothing.
                                    awaitPointerEventScope {
                                        while (true) {
                                            val e = awaitPointerEvent()
                                            val c = e.changes.firstOrNull() ?: continue
                                            changeTipWait?.cancel()
                                            changeTip = null
                                            if ((e.type != PointerEventType.Move && e.type != PointerEventType.Enter) || c.type == PointerType.Touch || c.pressed) continue
                                            val at = c.position
                                            val point = buildJsonObject { put("page", i); put("x", at.x / pxPerPt); put("y", at.y / pxPerPt) }
                                            changeTipWait = scope.launch {
                                                delay(CHANGE_TIP_DELAY_MS)
                                                val answer = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.changeAt", point) }.getOrNull() } }
                                                changeTip = changeTipLines(answer)?.let { ChangeTip(i, at, it) }
                                            }
                                        }
                                    }
                                }),
                        )
                        changeTip?.takeIf { it.page == i }?.let { ChangeTipPopup(it) }
                        // Selection handles hang below the first and last line; dragging one moves that end.
                        selectionHandles(if (selection.obj == null) selection.rects else emptyList())?.let { (startPt, endPt) ->
                            for ((end, pt) in listOf(HandleEnd.Start to startPt, HandleEnd.End to endPt)) if (pt.page == i) {
                                SelectionHandle(
                                    end, pt, pxPerPt,
                                    // The far end stays put; this end follows the finger.
                                    onEnd = { handleDragging = false },
                                    onStart = { e -> handleDragging = true; scope.launch { perform { execute("select.grabEnd", buildJsonObject { put("end", if (e == HandleEnd.Start) "start" else "end") }) } } },
                                    onDrag = { _, pos -> scope.launch { perform { setCaret(i, pos, pxPerPt, true) } } },
                                )
                            }
                        }
                        // The selected object's frame: move, resize and rotate it.
                        selection.obj?.takeIf { it.page == i }?.let { o ->
                            ObjectFrameOverlay(
                                o, pxPerPt,
                                crop = if (cropMode && o.kind == "image") commandState.picture?.crop else null,
                                guides = sectionInfo?.let(::pageGuides),
                                onDropAt = { x, y, copy -> scope.launch {
                                    // An object in the text moves (or is copied) to the text position under the drop.
                                    val to = mouseHost.hit(o.page, x, y).pos
                                    if (to != null) mouseHost.exec(if (copy) "arrange.copyTo" else "arrange.bounds", buildJsonObject { put("to", to) })
                                } },
                            ) { id, p -> scope.launch { runCommand(id, p) } }
                        }
                        ctxMenu?.takeIf { it.page == i }?.let { m ->
                            Box(Modifier.offset { IntOffset(m.x.roundToInt(), m.y.roundToInt()) }) {
                                ContextMenu(m, commandState, { id, p -> scope.launch { runCommand(id, p) } }, { ctxMenu = null })
                            }
                        }
                        }
                    }
                }
            }
        }
        if (rulerShown) rulerInfo?.let { info ->
            val left = (pageOrigin[0]?.x ?: 0f) - viewportOrigin.x
            HorizontalRuler(info, commandState.layout, left, scale * pinch, { id, p -> scope.launch { runCommand(id, p) } }, Modifier.align(Alignment.TopStart))
        }
        selection.hf?.let { kind ->
            HeaderFooterBar(kind, { scope.launch { runCommand("insert.closeHeader") } }, Modifier.align(Alignment.TopCenter).padding(top = if (rulerShown) 8.dp + RULER_HEIGHT else 8.dp))
        }
        // The floating toolbar over a selection: above its first visible line, flipping below when
        // there is no room. Hidden while something else is moving the selection or has the screen.
        val miniShown = primary && readAloud?.playing != true && selection.rects.isNotEmpty() && selection.obj == null && ctxMenu == null && pinch == 1f && !handleDragging && !mouseSelecting &&
            commandState.disabled["format.bold"] == null && fontDialog == null && paraDialog == null &&
            pageDialog == null && !symbolDialog && !dateDialog && columnsDialog == null && dropCapDialog == null && tabsDialog == null && bordersDialog == null && zoomDialog == null && !manageStyles && listLevels == null && listDialog == null && commandForm == null && commandResult == null && showCommands == null && inkTool == null
        if (miniShown) {
            val miniEnv = remember(commandState, formatState, fontFamilies) {
                RibbonEnv(emptyMap(), commandState, formatState, fontFamilies, previewFonts, { id -> scope.launch { runCommand(id) } }, { id, p -> scope.launch { runCommand(id, p) } })
            }
            val rectsPx = selection.rects.mapNotNull { r ->
                val origin = pageOrigin[r.page] ?: return@mapNotNull null
                val k = pageGeo[r.page]?.second ?: return@mapNotNull null
                val left = origin.x + r.x * k - viewportOrigin.x
                val top = origin.y + r.y * k - viewportOrigin.y
                Rect(left, top, left + r.w * k, top + r.h * k)
            }
            val anchor = visibleAnchorRect(rectsPx, Rect(0f, 0f, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()))
            var barSize by remember { mutableStateOf(IntSize(1, 1)) }
            val at = anchor?.let {
                miniToolbarOffset(
                    it.top, it.bottom, it.left, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(),
                    barSize.width.toFloat(), barSize.height.toFloat(), MINI_BAR_GAP_DP * density.density, MINI_BAR_INSET_DP * density.density,
                )
            }
            if (at != null) {
                MiniToolbar(miniEnv, Modifier.align(Alignment.TopStart).offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.onSizeChanged { barSize = it })
            }
        }
        }
        } }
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
            onZoom = { z -> scope.launch { setZoom(z.coerceIn(MIN_ZOOM, maxZoomFor(screenDensity))) } },
            onView = { cmd -> scope.launch { runCommand(cmd) } },
        )
    }
    }
    if (start) StartScreen(
        recents = remember(recentsRevision, start) { AppSettings.value.recents }, exists = ::recentAvailable, now = nowMillis(),
        recoveryCopies = recovery.copies, onRestore = ::restoreCopy, onDiscard = ::discardCopy,
        personalTemplates = personalTemplates,
        onNew = { start = false },
        onTemplate = ::newFromTemplate,
        onBrowseTemplate = ::browseTemplate,
        onMoreTemplates = { templateDialog = true },
        onOpen = {
            scope.launch {
                // Cancelling the picker leaves the start screen where it is.
                val path = withContext(Dispatchers.IO) { pickFile(save = false, failed = pickFailed) } ?: return@launch
                start = false
                openHere(path)
            }
        },
        onOpenRecent = { r ->
            scope.launch {
                val path = withContext(Dispatchers.IO) { materializeRecent(r) }
                if (path == null) {
                    // Out of reach for now is not gone: it stays listed.
                    if (recentAvailable(r)) openFailure = tr("That file couldn't be read. It may be out of reach just now. If it has been moved or deleted, use Remove.")
                    else { AppSettings.update { it.withoutRecent(r) }; recentsRevision++ }
                    return@launch
                }
                start = false
                openHere(path)
            }
        },
        onForget = { r -> AppSettings.update { it.withoutRecent(r) }; recentsRevision++ },
        modifier = Modifier.padding(top = titleBar?.height ?: 0.dp),
    )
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
