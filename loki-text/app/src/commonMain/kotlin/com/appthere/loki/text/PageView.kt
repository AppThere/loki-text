package com.appthere.loki.text

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.*
import com.appthere.loki.text.engine.Engine
import com.appthere.loki.text.engine.SelectionGeometry
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The colours a page is drawn in: its paper, the tint over its pictures, the caret's colour and the gridlines'. */
internal class PageInks(val paper: Color, val filter: ColorFilter?, val caret: Color, val grid: Color)

/** How the pages of one area look: the scale they are rendered at, flat or with shadows, gridlines or not, and their [inks]. */
internal class PageLook(val scale: Float, val flat: Boolean, val gridlines: Boolean, val inks: PageInks)

/** What every page of one page area has in common. */
internal class PageArea(
    val look: PageLook,
    val inkTool: InkTool?,
    /** The main area: the one that follows the caret and says where its pages are on screen. */
    val primary: Boolean,
    val focus: FocusRequester,
    /** Where each page sits in the area's scrolled content: its top, and its pixels per point. */
    val geo: MutableMap<Int, Pair<Float, Float>>,
    /** Where each page of the main area sits on screen. */
    val origins: MutableMap<Int, Offset>,
) {
    /** The scale the pages are rendered at; a page measures its own once it is on screen. */
    val scale get() = look.scale
    val flat get() = look.flat
    val gridlines get() = look.gridlines
    val paper get() = look.inks.paper
    val filter get() = look.inks.filter
    val caretColor get() = look.inks.caret
    val gridInk get() = look.inks.grid
}

/** What the pointer is doing on the pages, shared by every page of a window. */
internal class PagePointer {
    /** The stroke Draw Table or Eraser is making. */
    var penStroke by mutableStateOf<PenStroke?>(null)
    /** The page a Draw tab tool is making a stroke on (-1: none), and the stroke in that page's pixels. */
    var inkPage by mutableStateOf(-1)
    val inkPoints = mutableStateListOf<Offset>()
    var mouseGuide by mutableStateOf<MouseGuide?>(null)
    /** Create Link was asked for: the next tap on a text box is the one the selected box's text continues in. */
    var linkMode by mutableStateOf(false)
    /** The context menu (right-click, or long-press on a selection or a misspelled word), over a page. */
    var ctxMenu by mutableStateOf<ContextMenuData?>(null)
    /** The page a mouse or pen is held down on: it stays whole, so the drag goes on if it is scrolled far away. */
    var pressedPage by mutableStateOf(-1)
    /** A selection handle is being dragged: the floating toolbar hides meanwhile. */
    var handleDragging by mutableStateOf(false)
    /** The last taps and mouse presses, to tell a double one from two single ones. */
    val tapCounter = ClickCounter()
    val mouseCounter = ClickCounter()
    /**
     * Set while the engine is asked about a mouse press: the press is a gesture of its own (a table's border, the
     * selection bar), and the tap that follows must leave the caret alone. Plain, not state: read once the engine
     * has answered.
     */
    var pressOwned = false
    /** The last press was a mouse's or pen's with Ctrl alone: if it ends as a click, that selects the sentence. */
    var ctrlPress = false

    /** Presses that are over, whose work with the engine may not be. */
    private val finishing = mutableListOf<Job>()
    private val keyTurn = Mutex()

    /** [work] is what a press that is over still does: keys pressed from now on wait for it. */
    fun finishes(work: Job) {
        finishing.removeAll { it.isCompleted }
        finishing += work
    }

    /**
     * Returns once the presses made before now have done their work. A press takes several turns at the engine to place
     * the caret, and a key that got in between would act at the old caret, and then lose it to the press (#202). Keys
     * come out of here in the order they went in.
     */
    suspend fun awaitPresses() {
        val before = finishing.toList()
        keyTurn.withLock { before.joinAll() }
    }
}

/** What a press at a page point can do besides moving the caret; each returns true when it did, or opened, something. */
internal interface PagePresses {
    suspend fun selectObjectAt(page: Int, at: Offset, pxPerPt: Float): Boolean
    /** Selects an embedded object at ([page], [at]) and opens its prompt; returns true when one was opened. */
    suspend fun activateEmbeddedAt(page: Int, at: Offset, pxPerPt: Float): Boolean
    suspend fun enterHeaderFooterAt(page: Int, at: Offset, pxPerPt: Float): Boolean
    /** Follows the hyperlink at ([page], [at]), or says why it can't; false when there is none. */
    suspend fun followLinkAt(page: Int, at: Offset, pxPerPt: Float): Boolean
    suspend fun openContextMenu(page: Int, at: Offset)
}

/** How far from a table border or handle a mouse press still reaches it, in density-independent pixels. */
private const val MOUSE_REACH_PX = 5f

/** What a page asks of the app. Everything read here is as it is now, not as it was when a gesture began. */
internal interface PageHost : PagePresses {
    /** The window's scope: work a gesture starts goes on when its page is no longer built. */
    val appScope: CoroutineScope
    val pointer: PagePointer
    val mouse: MouseHost
    val tips: ChangeTips
    /** How far apart two taps may be and still count together, in pixels. */
    val tapSlop: Float
    val shownSelection: SelectionGeometry
    val commands: CommandState
    val section: RulerInfo?
    val cropping: Boolean
    /** Draw Table or Eraser while one is on. */
    val tool: String?
    /** Sticky text-highlighter mode is active. */
    val highlighting: Boolean
    fun say(text: String)
    /** Puts the tool's hint back after a stroke, unless the stroke left something else to say. */
    fun hintAfterStroke(tool: String)
    suspend fun command(command: String, params: JsonObject)
    suspend fun edit(block: Engine.() -> Unit)
    /** Returns once the engine calls already queued have been made. */
    suspend fun awaitEngine()
    /** Applies the active sticky highlighter colour if text is currently selected. */
    suspend fun applyHighlighterIfSelected()
    suspend fun hasIssueAtCaret(): Boolean
}

/**
 * One page of the document as a page area shows it: its picture, what is drawn over it, and the gestures on it.
 *
 * A composable of its own taking grouped inputs, not a lambda inside the app: Android's verifier refuses a method that
 * has captured too many values (#118, #119). The pointer handlers here outlive recompositions, so what changes under
 * them is read through [PageHost] and [PagePointer] when it is needed, never passed in as a value.
 */
@Composable
internal fun PageView(i: Int, size: PagePx, strips: List<Pair<Strip, ImageBitmap>>, area: PageArea, host: PageHost) {
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val penInk = MaterialTheme.colorScheme.primary
    val inkTool = area.inkTool
    // Where it was on screen is not where it is once it is a place again.
    if (area.primary) DisposableEffect(Unit) { onDispose { area.origins.remove(i) } }
    // The points-to-pixels factor is measured from the displayed size rather than assumed.
    // Kept per page index, so a new layout doesn't reset it for a frame.
    var shown by remember(i) { mutableStateOf(IntSize.Zero) }
    val pxPerPt = if (shown.width > 0 && size.w > 0) shown.width * area.scale / size.w else area.scale
    Box(Modifier.padding(bottom = PAGE_GAP).onGloballyPositioned { area.geo[i] = it.positionInParent().y to pxPerPt; if (area.primary) area.origins[i] = it.positionInRoot() }) {
        // The page's whole place, drawn or not; its strips lie in it, and everything else is drawn over them.
        PagePlace(
            size, strips, i + 1, area.filter,
            // Full size: a window narrower than the page scrolls sideways instead of shrinking it.
            modifier = Modifier
                .pageImage(i)
                .then(if (area.flat) Modifier else Modifier.shadow(4.dp, RectangleShape, clip = false))
                .background(area.paper)
                .onSizeChanged { shown = it }
                .drawWithContent {
                    drawContent()
                    if (area.gridlines && !area.flat) drawGridlines(pxPerPt, area.gridInk)
                    drawSelection(host.shownSelection, i, pxPerPt, area.caretColor)
                    host.pointer.mouseGuide?.takeIf { it.page == i }?.let { drawMouseGuide(it, area.caretColor) }
                    host.pointer.penStroke?.takeIf { it.page == i }?.let { drawPenStroke(it, pxPerPt, penInk) }
                    if (inkTool != null && host.pointer.inkPage == i) drawInkPreview(inkTool, host.pointer.inkPoints, pxPerPt, penInk)
                }
                .then(if (host.highlighting && host.tool == null && inkTool == null) Modifier.pointerHoverIcon(PointerIcon.Crosshair) else Modifier)
                .inkInput(i, pxPerPt, inkTool, host)
                .penInput(i, pxPerPt, host)
                .then(
                    if (host.tool != null || inkTool != null) Modifier
                    else Modifier.rightClickInput(i, pxPerPt, area, host).tapInput(i, pxPerPt, area, host, keyboard).mouseInput(i, pxPerPt, host, density.density).changeTipsOnHover(host.tips, i, pxPerPt),
                ),
        )
        host.tips.shown?.takeIf { it.page == i }?.let { ChangeTipPopup(it) }
        PageOverlays(i, pxPerPt, host)
    }
}

/** A Draw tab tool on page [i]: every press is ink, an erasure or a lasso loop (a finger's too), and the caret stays put. */
private fun Modifier.inkInput(i: Int, pxPerPt: Float, inkTool: InkTool?, host: PageHost): Modifier =
    if (inkTool == null || host.tool != null) this else pointerHoverIcon(PointerIcon.Crosshair).pointerInput(i, pxPerPt, inkTool.name) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        host.pointer.inkPage = i
        host.pointer.inkPoints.clear()
        host.pointer.inkPoints.add(down.position)
        drag(down.id) { change ->
            change.consume()
            if (host.pointer.inkPoints.size < MAX_INK_POINTS) host.pointer.inkPoints.add(change.position)
        }
        val cmd = inkCommand(inkTool, i, host.pointer.inkPoints.map { it.x / pxPerPt to it.y / pxPerPt })
        host.appScope.launch {
            if (cmd != null) host.command(cmd.first, cmd.second)
            // The preview stays until the page with the ink on it is back.
            host.pointer.inkPoints.clear()
            host.pointer.inkPage = -1
        }
    }
    }

/** A page tool (Draw Table, Eraser) on page [i]: every press is a stroke (a finger's too), and the caret stays put. */
private fun Modifier.penInput(i: Int, pxPerPt: Float, host: PageHost): Modifier =
    if (host.tool == null) this else pointerHoverIcon(PointerIcon.Crosshair).pointerInput(i, pxPerPt, host.tool) {
    val tool = host.tool ?: return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        val x0 = down.position.x / pxPerPt
        val y0 = down.position.y / pxPerPt
        host.pointer.penStroke = PenStroke(i, x0, y0, x0, y0)
        drag(down.id) { change ->
            change.consume()
            host.pointer.penStroke = PenStroke(i, x0, y0, change.position.x / pxPerPt, change.position.y / pxPerPt)
        }
        val done = host.pointer.penStroke
        host.pointer.penStroke = null
        val cmd = done?.let { penCommand(tool, it) } ?: return@awaitEachGesture
        host.appScope.launch {
            host.command(cmd.first, cmd.second)
            // The hint stays while the tool does; a failed stroke's reason shows instead.
            host.hintAfterStroke(tool)
        }
    }
    }

/**
 * Right-click on page [i]: seen before the tap and drag handlers (Initial pass) and taken, so the selection a click
 * inside it would collapse is still there to be copied.
 */
private fun Modifier.rightClickInput(i: Int, pxPerPt: Float, area: PageArea, host: PageHost): Modifier = pointerInput(i, pxPerPt) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.type == PointerType.Mouse && currentEvent.buttons.isSecondaryPressed) {
            down.consume()
            area.focus.requestFocus()
            host.pointer.finishes(host.appScope.launch {
                if (!pointInSelection(host.shownSelection.rects, i, down.position.x / pxPerPt, down.position.y / pxPerPt)) {
                    if (!host.selectObjectAt(i, down.position, pxPerPt)) host.edit { setCaret(i, down.position, pxPerPt, false) }
                }
                host.openContextMenu(i, down.position)
            })
        }
    }
}

/** Taps and long presses on page [i]: the caret, a word or paragraph, an object, a header or footer, or the context menu. */
private fun Modifier.tapInput(i: Int, pxPerPt: Float, area: PageArea, host: PageHost, keyboard: SoftwareKeyboardController?): Modifier = pointerInput(i, pxPerPt) {
    detectTapGestures(
        // Long press selects the word under the finger; the handles then adjust it.
        onLongPress = { o ->
            area.focus.requestFocus()
            host.pointer.finishes(host.appScope.launch { host.longPressAt(i, o, pxPerPt) })
        },
    ) { o ->
        area.focus.requestFocus()
        // Taps close together count up: the second selects a word (or enters a header or footer), the third a paragraph.
        val taps = host.pointer.tapCounter.press(o, host.tapSlop)
        val unit = textUnit(taps, ctrl = host.pointer.ctrlPress, shift = false)
        host.pointer.finishes(host.appScope.launch { host.tapAt(i, o, pxPerPt, unit, keyboard) })
    }
}

/**
 * A long press at [o] on page [i]. On the selection already: its menu. Elsewhere: select the word, and if it is a
 * misspelling offer its fixes at once (the handles and toolbar cover the rest).
 */
private suspend fun PageHost.longPressAt(i: Int, o: Offset, pxPerPt: Float) {
    if (selectObjectAt(i, o, pxPerPt)) {
        // An object is picked: its frame has the handles.
    } else if (pointInSelection(shownSelection.rects, i, o.x / pxPerPt, o.y / pxPerPt)) {
        openContextMenu(i, o)
    } else {
        edit { setCaret(i, o, pxPerPt, false); execute("select.word") }
        if (hasIssueAtCaret()) openContextMenu(i, o)
    }
}

/** A tap at [o] on page [i], the last of those close together; [unit] is what they select in text (see [textUnit]). */
private suspend fun PageHost.tapAt(i: Int, o: Offset, pxPerPt: Float, unit: String?, keyboard: SoftwareKeyboardController?) {
    val twice = unit == "word"
    val once = unit == null || unit == "sentence"
    // A mouse press the engine is asked about first belongs to its own gesture (a table's border, the
    // selection bar): wait for the answer, which queues ahead of this, and leave the caret alone.
    awaitEngine()
    when {
        pointer.pressOwned -> Unit
        pointer.linkMode -> linkTextBoxAt(i, o, pxPerPt)
        followIfLink(unit, i, o, pxPerPt) -> Unit
        twice && activateEmbeddedAt(i, o, pxPerPt) -> keyboard?.hide()
        twice && enterHeaderFooterAt(i, o, pxPerPt) -> Unit
        twice && shownSelection.hf != null -> edit { execute("insert.closeHeader"); setCaret(i, o, pxPerPt, false) }
        // A picture, shape or text box under the finger is selected (its frame appears); anything else puts the caret there.
        once && selectObjectAt(i, o, pxPerPt) -> keyboard?.hide()
        else -> {
            keyboard?.show()
            placeCaretAt(i, o, pxPerPt, unit)
        }
    }
}

/** Ctrl+click on a hyperlink follows it; anywhere else it selects the sentence, which is the [unit] it asks for. */
private suspend fun PageHost.followIfLink(unit: String?, i: Int, o: Offset, pxPerPt: Float): Boolean =
    unit == "sentence" && followLinkAt(i, o, pxPerPt)

/** Puts the caret at [o] on page [i] and selects the [unit] there, if any, which a highlighter then marks. */
private suspend fun PageHost.placeCaretAt(i: Int, o: Offset, pxPerPt: Float, unit: String?) {
    edit { setCaret(i, o, pxPerPt, false); if (unit != null) execute("select.$unit") }
    if (unit != null && highlighting) applyHighlighterIfSelected()
}

/** Create Link's tap: the text box at [o] on page [i] is the one the selected box's text continues in. */
private suspend fun PageHost.linkTextBoxAt(i: Int, o: Offset, pxPerPt: Float) {
    pointer.linkMode = false
    val box = mouse.hit(i, o.x / pxPerPt, o.y / pxPerPt).textBox
    if (box == null) say(tr("Not linked: tap a text box"))
    else edit { execute("shape.link", buildJsonObject { put("target", box) }) }
}

/**
 * A mouse or pen press on page [i]: on a table's border, handle or selection area, in the selection bar, a double or
 * triple click, Alt held. The gesture runs in PageMouse.kt, fed the pointer's place as it moves. A finger's drag is
 * left alone so it scrolls, and a move inside the touch slop is still a click. [dpPerPx] is the screen's density.
 */
private fun Modifier.mouseInput(i: Int, pxPerPt: Float, host: PageHost, dpPerPx: Float): Modifier = pointerInput(i, pxPerPt) {
    val reachPt = MOUSE_REACH_PX * dpPerPx / pxPerPt
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        host.pointer.pressOwned = false
        host.pointer.ctrlPress = false
        if (down.type == PointerType.Touch || currentEvent.buttons.isSecondaryPressed) return@awaitEachGesture
        val mods = currentEvent.keyboardModifiers
        val press = MousePress(i, pxPerPt, down.position, host.pointer.mouseCounter.press(down.position, host.tapSlop), mods.isShiftPressed, mods.isCtrlPressed || mods.isMetaPressed, mods.isAltPressed, reachPt)
        host.pointer.ctrlPress = press.ctrl && !press.shift && !press.alt
        val moves = Channel<Offset>(Channel.CONFLATED)
        val gesture = host.appScope.launch { with(host.mouse) { mouseGesture(press, moves) } }
        var dragging = false
        host.pointer.pressedPage = i
        var pressed = true
        while (pressed) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!dragging && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) dragging = true
            if (dragging) { change.consume(); moves.trySend(change.position) }
            pressed = change.pressed
        }
        moves.close()
        host.pointer.finishes(gesture)
        host.pointer.pressedPage = -1
    }
}

/** What is drawn over page [i] besides its picture: the selection handles, the selected object's frame and the context menu. */
@Composable
private fun BoxScope.PageOverlays(i: Int, pxPerPt: Float, host: PageHost) {
    // Selection handles hang below the first and last line; dragging one moves that end.
    selectionHandles(if (host.shownSelection.obj == null) host.shownSelection.rects else emptyList())?.let { (startPt, endPt) ->
        for ((end, pt) in listOf(HandleEnd.Start to startPt, HandleEnd.End to endPt)) if (pt.page == i) {
            SelectionHandle(
                end, pt, pxPerPt,
                // The far end stays put; this end follows the finger.
                onEnd = {
                    host.pointer.handleDragging = false
                    if (host.highlighting) host.appScope.launch { host.applyHighlighterIfSelected() }
                },
                onStart = { e -> host.pointer.handleDragging = true; host.appScope.launch { host.edit { execute("select.grabEnd", buildJsonObject { put("end", if (e == HandleEnd.Start) "start" else "end") }) } } },
                onDrag = { _, pos -> host.appScope.launch { host.edit { setCaret(i, pos, pxPerPt, true) } } },
            )
        }
    }
    // The selected object's frame: move, resize and rotate it.
    host.shownSelection.obj?.takeIf { it.page == i }?.let { o ->
        ObjectFrameOverlay(
            o, pxPerPt,
            crop = if (host.cropping && o.kind == "image") host.commands.picture?.crop else null,
            guides = host.section?.let(::pageGuides),
            onDropAt = { x, y, copy -> host.appScope.launch {
                // An object in the text moves (or is copied) to the text position under the drop.
                val to = host.mouse.hit(o.page, x, y).pos
                if (to != null) host.mouse.exec(if (copy) "arrange.copyTo" else "arrange.bounds", buildJsonObject { put("to", to) })
            } },
        ) { id, p -> host.appScope.launch { host.command(id, p) } }
    }
    host.pointer.ctxMenu?.takeIf { it.page == i }?.let { m ->
        Box(Modifier.offset { IntOffset(m.x.roundToInt(), m.y.roundToInt()) }) {
            ContextMenu(m, host.commands, { id, p -> host.appScope.launch { host.command(id, p) } }, { host.pointer.ctxMenu = null })
        }
    }
}

/** What a screen reader is told about page [i] (from 0), drawn or not. */
internal fun Modifier.pageImage(i: Int): Modifier = semantics { contentDescription = trf("Page {page}", "page" to i + 1); role = Role.Image }

/** Moves the caret to a pixel position on a rendered page; the engine takes points. */
internal fun Engine.setCaret(page: Int, o: Offset, pxPerPt: Float, extend: Boolean) {
    execute("caret.set", buildJsonObject {
        put("page", page)
        put("x", o.x / pxPerPt)
        put("y", o.y / pxPerPt)
        if (extend) put("extend", true)
    })
}

/** The dashed line of a stroke being drawn or dragged: its width, and its dash and gap lengths, in density-independent pixels. */
private const val GUIDE_WIDTH = 1.5f
private const val GUIDE_DASH = 6f
private const val GUIDE_GAP = 4f

/** A dashed guide line [density] pixels to the dp. */
private fun guideStroke(density: Float) =
    Stroke(width = GUIDE_WIDTH * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(GUIDE_DASH * density, GUIDE_GAP * density)))

/** The stroke a page tool is drawing: a dashed rectangle (a new table) or a line (a cell border). */
private fun DrawScope.drawPenStroke(st: PenStroke, pxPerPt: Float, ink: Color) {
    val a = Offset(st.x0 * pxPerPt, st.y0 * pxPerPt)
    val b = Offset(st.x1 * pxPerPt, st.y1 * pxPerPt)
    val dash = guideStroke(density)
    if (penPreviewIsLine(st)) drawLine(ink, a, b, strokeWidth = dash.width, pathEffect = dash.pathEffect)
    else drawRect(ink, topLeft = Offset(minOf(a.x, b.x), minOf(a.y, b.y)), size = Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y)), style = dash)
}

/** The line from a press to the pointer while a table border or move handle is dragged. */
private fun DrawScope.drawMouseGuide(g: MouseGuide, ink: Color) {
    val dash = guideStroke(density)
    drawLine(ink, g.from, g.to, strokeWidth = dash.width, pathEffect = dash.pathEffect)
}

/** A highlighter's ink lets the text show through; other pens' ink is solid. Out of 255. */
private const val HIGHLIGHTER_ALPHA = 110
private const val OPAQUE_ALPHA = 255

/** The ink being drawn: the pen's own colour and width for a pen, a dashed loop for the lasso. */
private fun DrawScope.drawInkPreview(tool: InkTool, points: List<Offset>, pxPerPt: Float, accent: Color) {
    if (points.size < 2 || !tool.draws && tool.name != "lasso") return
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (pt in points.drop(1)) lineTo(pt.x, pt.y)
    }
    if (tool.name == "lasso") {
        drawPath(path, accent, style = guideStroke(density))
    } else {
        val ink = Color(tool.red, tool.green, tool.blue, if (tool.name == "highlighter") HIGHLIGHTER_ALPHA else OPAQUE_ALPHA)
        drawPath(path, ink, style = Stroke(width = (tool.width * pxPerPt).coerceAtLeast(1f), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** The drawing grid's spacing, an eighth of an inch in points, and the closest its lines may get on screen, in pixels. */
private const val GRID_STEP = POINTS_PER_INCH / 8
private const val GRID_MIN_GAP = 3f

/** Drawing gridlines over a page (View › Gridlines): a line every eighth of an inch, as the default drawing grid. */
private fun DrawScope.drawGridlines(pxPerPt: Float, ink: Color) {
    val step = GRID_STEP * pxPerPt
    if (step < GRID_MIN_GAP) return
    var x = step
    while (x < size.width) { drawLine(ink, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f); x += step }
    var y = step
    while (y < size.height) { drawLine(ink, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f); y += step }
}

/** Selected text's tint: a see-through blue. */
private val SELECTION_TINT = Color(0x557282FF)

/** The narrowest the caret is drawn, in pixels. */
private const val MIN_CARET_WIDTH = 1.5f

private fun DrawScope.drawSelection(sel: SelectionGeometry, page: Int, scale: Float, caretColor: Color = Color.Black) {
    for (r in sel.rects) if (r.page == page) {
        drawRect(SELECTION_TINT, Offset(r.x * scale, r.y * scale), Size(r.w * scale, r.h * scale))
    }
    sel.caret?.takeIf { it.page == page }?.let { c ->
        drawRect(caretColor, Offset(c.x * scale, c.y * scale), Size(maxOf(c.w * scale, MIN_CARET_WIDTH), c.h * scale))
    }
}
