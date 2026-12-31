package com.appthere.loki.text

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.*
import com.appthere.loki.text.engine.PageSize
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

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

/** Widest line of reflowed text, in points: about 90 characters at body size. */
private const val MAX_WEB_WIDTH_PT = 640f

/**
 * What a page area asks of the app, besides what its pages do ([PageHost]). Everything read here is as it is now: the
 * area's effects and gestures outlive recompositions.
 */
internal interface PageAreaHost : PageHost {
    /** The screen's own density, which the pages are drawn at whatever the interface size. */
    val pageDensity: Density
    val drawn: DrawnPages
    val view: ViewState
    val dark: Boolean
    /** The screen paper colour's name; null for none. */
    val tintName: String?
    /** How far a pinch under way scales the pages on screen; 1 when there is none. */
    var pinchScale: Float
    val shownZoom: Float
    val ruler: RulerInfo?
    val path: String?
    /** The kept view is back in the engine. */
    val viewReady: Boolean
    /** The start screen lies over the pages: they take no keys. */
    val covered: Boolean
    /** What each page area shows, by whether it is the main one. */
    val panes: MutableMap<Boolean, PaneWindow>
    val gapPx: Int
    val syncing: Boolean
    val window: WindowHost?
    /** Where each page of the main area sits on screen, and where that area does. */
    val origins: MutableMap<Int, Offset>
    var areaOrigin: Offset
    val format: FormatState
    val fonts: List<String>
    /** Nothing else is moving the selection or has the screen. */
    val selectionToolbarAllowed: Boolean
    fun viewportSized(size: IntSize)
    /** A pinch ended at another zoom: sets it, the pages staying scaled until they are re-rendered. */
    fun zoomPinched(target: Float)
    /** Tells the engine the room the reflowing views wrap to. */
    suspend fun reflowTo(widthPt: Float, heightPt: Float)
    /** Reads Print Layout as Web Layout while the area is too narrow for the page, and back once it is wide enough. */
    suspend fun fitViewTo(areaDp: Float)
    fun pageKey(e: KeyEvent): Boolean
}

/** The pages, scrolled, with the ruler and bars over them. [primary]: the main area, which follows the caret. */
@Composable
internal fun PageAreaView(
    areaModifier: Modifier,
    primary: Boolean,
    pageFocus: FocusRequester,
    maxZoom: Float,
    previewFonts: Map<String, FontFamily>,
    host: PageAreaHost,
) = CompositionLocalProvider(LocalDensity provides host.pageDensity) {
    val areaFocus = if (primary) pageFocus else remember { FocusRequester() }
    val keytips = LocalKeytips.current
    BoxWithConstraints(
        areaModifier.background(if (host.view.flat) pagePaper(host.drawn.firstPt?.paper, pageTint(host.drawn.firstPt, host.tintName)) else if (host.view.screen == Screen.Focus) FOCUS_DESK else if (host.dark) DESK_COLOR_DARK else DESK_COLOR)
            .onGloballyPositioned { if (primary) host.areaOrigin = it.positionInRoot() }
            // A press on the page ends keytips, as any key they don't use does. It is only seen here, not taken.
            .pointerInput(keytips) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); keytips?.off() } }
            .pinchZoom(maxZoom, host),
    ) {
        val viewport = maxWidth
        val density = LocalDensity.current
        val screen = host.view.screen
        val chrome = !screen.immersive
        val scale = pagePxPerPt(host.shownZoom, host.pageDensity.density)
        val areaPx = IntSize(constraints.maxWidth, constraints.maxHeight)
        LaunchedEffect(areaPx) { if (primary) host.viewportSized(areaPx) }
        val rulerShown = chrome && host.ruler != null && host.view.ruler && !host.view.flat
        val inkTool = host.view.ink
        val gutterPx = with(density) { 32.dp.toPx() }
        val widthPt = ((constraints.maxWidth - gutterPx) / scale).coerceAtMost(MAX_WEB_WIDTH_PT)
        val heightPt = constraints.maxHeight / scale
        ReflowEffects(primary, host, widthPt, heightPt, viewport)
        // Where each page sits in the scrolled content (top, pixels per point), to find the caret on screen.
        val pageGeo = remember { mutableMapOf<Int, Pair<Float, Float>>() }
        // The ruler covers the top of the page area: the caret is kept below it.
        val rulerPx = if (rulerShown) with(density) { RULER_HEIGHT.toPx() } else 0f
        val vScroll = rememberScrollState()
        val topPadding = if (rulerShown) 16.dp + RULER_HEIGHT else 16.dp
        val topPaddingPx = with(density) { topPadding.roundToPx() }
        val nearPages = rememberNearPages(primary, host, vScroll, topPaddingPx, constraints.maxHeight)
        if (primary) ScrollSync(host, vScroll)
        if (primary) KeepCaretInView(host, vScroll, pageGeo, constraints.maxHeight, rulerPx)
        Column(
            Modifier.fillMaxSize()
                .graphicsLayer { scaleX = host.pinchScale; scaleY = host.pinchScale; transformOrigin = TransformOrigin(0.5f, 0f) }
                .verticalScroll(vScroll).horizontalScroll(rememberScrollState())
                .widthIn(min = viewport)
                .onPreviewKeyEvent(host::pageKey)
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = topPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The page is a bitmap, so this hidden input is what the on-screen keyboard and IME talk to.
            ImeInput(Modifier.focusRequester(areaFocus).focusProperties { canFocus = !host.covered }) { k -> host.appScope.launch { host.pointer.awaitPresses(); host.command(k.command, k.params) } }
            AreaPages(host, scale, inkTool, primary, areaFocus, pageGeo, nearPages)
        }
        AreaBars(host, primary, rulerShown, scale, inkTool, previewFonts, pageGeo, Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()))
    }
}

/**
 * Two fingers zoom; one finger is left alone so it scrolls and taps. Seen before the pages are (Initial pass) and
 * consumed only while pinching.
 */
private fun Modifier.pinchZoom(maxZoom: Float, host: PageAreaHost): Modifier = pointerInput(maxZoom) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var pinching = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                pinching = true
                val z = event.calculateZoom()
                if (z.isFinite() && z > 0f) host.pinchScale = (host.pinchScale * z).coerceIn(MIN_ZOOM / host.shownZoom, maxZoom / host.shownZoom)
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
        if (pinching) {
            // The engine holds the zoom: the pages stay scaled on screen until they come back re-rendered.
            val target = settleZoom(host.shownZoom, host.pinchScale, maxZoom)
            if (target == host.shownZoom) host.pinchScale = 1f else host.zoomPinched(target)
        }
    }
}

/** Reflowing views wrap to the area, and a page area too narrow for the page reads Print Layout as Web Layout. */
@Composable
private fun ReflowEffects(primary: Boolean, host: PageAreaHost, widthPt: Float, heightPt: Float, viewport: Dp) {
    // Reflowing views wrap to the window. Debounced so dragging a window edge doesn't re-lay-out
    // and re-render every frame.
    LaunchedEffect(widthPt, heightPt) {
        if (!primary) return@LaunchedEffect
        delay(150)
        host.reflowTo(widthPt, heightPt)
    }
    // A page area too narrow for the whole page reads Print Layout as Web Layout; once it is wide enough the pages come
    // back. A view the person chose instead (Draft, Outline, Read Mode) stays. Looked at again when the area's width or
    // the document changes: not when the zoom does, nor as the caret moves between sections of other widths.
    LaunchedEffect(viewport, host.viewReady, host.path) {
        if (!primary || !host.viewReady) return@LaunchedEffect
        // A window's edge being dragged changes the width every frame.
        delay(150)
        host.fitViewTo(viewport.value)
    }
}

/** Synchronous Scrolling: the main pane tells the window beside it where it is, and follows it. */
@Composable
private fun ScrollSync(host: PageAreaHost, vScroll: ScrollState) {
    LaunchedEffect(vScroll.value, vScroll.maxValue, host.syncing) { if (host.syncing) host.window?.scrolled(scrollFraction(vScroll.value, vScroll.maxValue)) }
    val follow = host.window?.followScroll
    LaunchedEffect(follow) {
        if (!host.syncing || follow == null) return@LaunchedEffect
        val target = (follow * vScroll.maxValue).roundToInt()
        // A pixel or two is the echo of this window's own scroll coming back.
        if (kotlin.math.abs(target - vScroll.value) > 2) vScroll.scrollTo(target)
    }
}

/** Keeps the caret in view as it moves, and when the keyboard shrinks the viewport, below the ruler's [rulerPx]. */
@Composable
private fun KeepCaretInView(host: PageAreaHost, vScroll: ScrollState, pageGeo: Map<Int, Pair<Float, Float>>, viewportPx: Int, rulerPx: Float) {
    val density = LocalDensity.current
    LaunchedEffect(host.shownSelection, viewportPx) {
        val c = host.shownSelection.caret ?: return@LaunchedEffect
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
}

/** The pages of the area: in full near what it shows and where something is going on, and only their places elsewhere. */
@Composable
private fun AreaPages(host: PageAreaHost, scale: Float, inkTool: InkTool?, primary: Boolean, areaFocus: FocusRequester, pageGeo: MutableMap<Int, Pair<Float, Float>>, nearPages: IntRange) {
    // The engine draws the page's colours (page colour, Read Mode, Dark Mode); the app only adds its screen paper tint.
    val tint = pageTint(host.drawn.firstPt, host.tintName)
    val pageFilter = tint?.let { ColorFilter.tint(it, BlendMode.Multiply) }
    val paper = pagePaper(host.drawn.firstPt?.paper, tint)
    val darkPaper = paper.luminance() < DARK_PAPER_LUMINANCE
    val caretColor = if (darkPaper) Color.White else Color.Black
    val gridInk = if (darkPaper) Color.White.copy(alpha = 0.13f) else Color(0xFF6F79A7).copy(alpha = 0.28f)
    val stripsByPage = host.drawn.strips.entries.groupBy { it.key.page }
    val look = PageLook(scale, host.view.flat, host.view.gridlines, PageInks(paper, pageFilter, caretColor, gridInk))
    val area = PageArea(look, inkTool, primary, areaFocus, pageGeo, host.origins)
    // Pages kept whole wherever they are: the first (the ruler lines up with it), and those something is going on in.
    val keptPages = setOfNotNull(
        0, host.pointer.pressedPage, host.shownSelection.rects.firstOrNull()?.page, host.shownSelection.rects.lastOrNull()?.page, host.shownSelection.obj?.page,
        host.pointer.ctxMenu?.page, host.pointer.penStroke?.page, host.pointer.inkPage,
    )
    host.drawn.sizes.forEachIndexed { i, size ->
        key(i) {
            if (i !in nearPages && i !in keptPages) {
                // Away from the screen a page only keeps its place, so a long document costs little more than a short one.
                Box(Modifier.padding(bottom = PAGE_GAP).onPlaced { pageGeo[i] = it.positionInParent().y to scale }) {
                    PagePlace(size, stripsByPage[i].orEmpty().map { it.key to it.value }, i + 1, pageFilter, Modifier.pageImage(i).background(paper))
                }
            } else {
                PageView(i, size, stripsByPage[i].orEmpty().map { it.key to it.value }, area, host)
            }
        }
    }
}

/**
 * Says where the area is scrolled to, and returns the pages it builds in full: those near what it shows. Read through
 * derivedStateOf, so scrolling only rebuilds the area when the range changes.
 */
@Composable
private fun rememberNearPages(primary: Boolean, host: PageAreaHost, vScroll: ScrollState, topPaddingPx: Int, areaHeight: Int): IntRange {
    LaunchedEffect(areaHeight, topPaddingPx) {
        // While a pinch shrinks the pages, more of them show than the area's height.
        snapshotFlow { PaneWindow(vScroll.value - topPaddingPx, ceil(areaHeight / host.pinchScale.coerceIn(0.1f, 1f)).toInt()) }
            .collect { host.panes[primary] = it }
    }
    DisposableEffect(Unit) { onDispose { host.panes.remove(primary) } }
    val pageStack = remember(host.drawn.sizes, host.gapPx) { PageStrips(host.drawn.sizes, 0, host.gapPx) }
    val near by remember(pageStack, areaHeight) {
        derivedStateOf { pageStack.pagesNear(host.panes[primary] ?: PaneWindow(0, areaHeight)) }
    }
    return near
}

/** What sits over the pages: the ruler, the header and footer bar, and the floating toolbar over a selection. */
@Composable
private fun BoxScope.AreaBars(host: PageAreaHost, primary: Boolean, rulerShown: Boolean, scale: Float, inkTool: InkTool?, previewFonts: Map<String, FontFamily>, pageGeo: Map<Int, Pair<Float, Float>>, areaSize: Size) {
    if (rulerShown) host.ruler?.let { info ->
        val left = (host.origins[0]?.x ?: 0f) - host.areaOrigin.x
        HorizontalRuler(info, host.commands.layout, left, scale * host.pinchScale, { id, p -> host.appScope.launch { host.command(id, p) } }, Modifier.align(Alignment.TopStart))
    }
    host.shownSelection.hf?.let { kind ->
        HeaderFooterBar(kind, { host.appScope.launch { host.command("insert.closeHeader", JsonObject(emptyMap())) } }, Modifier.align(Alignment.TopCenter).padding(top = if (rulerShown) 8.dp + RULER_HEIGHT else 8.dp))
    }
    // The floating toolbar over a selection. Hidden while something else is moving the selection or has the screen.
    val miniShown = primary && inkTool == null && host.pinchScale == 1f && host.selectionToolbarAllowed
    if (miniShown) SelectionToolbar(host, previewFonts, pageGeo, areaSize, Modifier.align(Alignment.TopStart))
}

/** The floating toolbar over a selection: above its first visible line, flipping below when there is no room. */
@Composable
private fun SelectionToolbar(host: PageAreaHost, previewFonts: Map<String, FontFamily>, pageGeo: Map<Int, Pair<Float, Float>>, area: Size, modifier: Modifier) {
    val density = LocalDensity.current
    val miniEnv = remember(host.commands, host.format, host.fonts) {
        RibbonEnv(emptyMap(), host.commands, host.format, host.fonts, previewFonts, { id -> host.appScope.launch { host.command(id, JsonObject(emptyMap())) } }, { id, p -> host.appScope.launch { host.command(id, p) } })
    }
    val rectsPx = host.shownSelection.rects.mapNotNull { r ->
        val origin = host.origins[r.page] ?: return@mapNotNull null
        val k = pageGeo[r.page]?.second ?: return@mapNotNull null
        val left = origin.x + r.x * k - host.areaOrigin.x
        val top = origin.y + r.y * k - host.areaOrigin.y
        Rect(left, top, left + r.w * k, top + r.h * k)
    }
    val anchor = visibleAnchorRect(rectsPx, Rect(0f, 0f, area.width, area.height))
    var barSize by remember { mutableStateOf(IntSize(1, 1)) }
    val at = anchor?.let {
        miniToolbarOffset(
            it, area, Size(barSize.width.toFloat(), barSize.height.toFloat()), MINI_BAR_GAP_DP * density.density, MINI_BAR_INSET_DP * density.density,
        )
    }
    if (at != null) {
        MiniToolbar(miniEnv, modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.onSizeChanged { barSize = it })
    }
}
