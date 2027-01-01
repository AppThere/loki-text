package com.appthere.loki.text

import androidx.compose.foundation.layout.size
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.Key
import com.appthere.loki.text.engine.SelectionGeometry
import com.appthere.loki.text.engine.Engine
import com.appthere.loki.text.engine.PointerHit
import com.appthere.loki.text.engine.TableSpot
import com.appthere.loki.text.engine.linkAt
import com.appthere.loki.text.engine.setViewport
import com.appthere.loki.text.engine.tableSpot
import com.appthere.loki.kit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonElement
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import androidx.compose.runtime.key

// Page Width and One Page: the zoom that fits the first page to the page area, to two decimals so
// a pixel of jitter in the window's size doesn't re-render.
internal fun DocumentWindow.fitTarget(): Float? = pagePt?.takeIf { viewState.fit.isNotEmpty() }?.let { pg ->
    val gutter = FIT_GUTTER_DP * screenDensity
    fitZoom(viewState.fit, Size(pg.width, pg.height), Size(viewportPx.width - gutter, viewportPx.height - gutter), PAGE_SCALE * screenDensity.coerceIn(MIN_DENSITY, MAX_DENSITY))
        ?.let { ((it * PERCENT).roundToInt() / PERCENT).coerceIn(MIN_ZOOM, maxZoomFor(screenDensity)) }
}

// A new picture of the document: its geometry, pixels and state, from one engine state.
internal suspend fun DocumentWindow.takePicture(fitTarget: Float?) {
    // Geometry and pixels come from the same engine state and are published together, so the
    // caret is never drawn over a page image from before the edit.
    val shownZoom = zoom
    val panes = paneWindows.values.toList()
    val generation = ++layoutCount[0]
    var restored = false
    val snap = engineLock.withLock {
        // Asked while the engine is held: a picture taken earlier shows a view not yet put back.
        restored = viewRestored
        withContext(Dispatchers.Default) { readSnapshot(fitTarget, shownZoom, panes, generation) }
    }
    showSnapshot(snap, restored)
}

// Reads what the picture shows from the engine. Called with the engine held.
private fun DocumentWindow.readSnapshot(fitTarget: Float?, shownZoom: Float, panes: List<PaneWindow>, generation: Int): Snapshot {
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
    return Snapshot(
        sel, drawn, view, z, counts, cmdState, dirty, fmt, path,
        pagePt = drawn.firstPt?.let { Size(it.width, it.height) }, ruler = ruler, section = section,
        layoutFailed = attempt.isFailure,
    )
}

// Publishes a picture: geometry and pixels together, so the caret is never drawn over a page from before the edit.
private fun DocumentWindow.showSnapshot(snap: Snapshot, restored: Boolean) {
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

// What the mouse gestures of PageMouse.kt ask of the app: the engine, in order, and the state they show.
internal fun DocumentWindow.mouseHost(): MouseHost = object : MouseHost {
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

// What the page areas (PageAreaView.kt) and their pages (PageView.kt) ask of the app. One value, so that their lambdas
// capture it and not the state behind it: Android's verifier refuses a method that has captured too much (#118, #119).
internal fun DocumentWindow.pageHost(mouseHost: MouseHost): PageAreaHost {
    val w = this
    return object : PageAreaHost {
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
        override suspend fun selectObjectAt(page: Int, at: Offset, pxPerPt: Float): Boolean = objectSelectedAt(page, at, pxPerPt)
        override suspend fun activateEmbeddedAt(page: Int, at: Offset, pxPerPt: Float): Boolean = embeddedActivatedAt(page, at, pxPerPt)
        override suspend fun applyHighlighterIfSelected() = applyStickyHighlight()
        // Enters the header or footer under a double tap (Print Layout only), and leaves it again from the body.
        override suspend fun enterHeaderFooterAt(page: Int, at: Offset, pxPerPt: Float): Boolean = headerFooterEnteredAt(page, at, pxPerPt)
        override suspend fun followLinkAt(page: Int, at: Offset, pxPerPt: Float): Boolean = linkFollowedAt(page, at, pxPerPt)
        // What the engine says about the word at the caret, for the context menu.
        override suspend fun hasIssueAtCaret(): Boolean =
            engineLock.withLock { withContext(Dispatchers.Default) { runCatching { parseIssue(engine.execute("review.suggestions")) != null }.getOrDefault(false) } }
        override suspend fun openContextMenu(page: Int, at: Offset) = readContextMenu(page, at)
        override val pageDensity = w.pageDensity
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
        override val selectionToolbarAllowed get() = selectionToolbarFits
        override fun viewportSized(size: IntSize) { viewportPx = size }
        override fun zoomPinched(target: Float) { pinchPending = true; scope.launch { setZoom(target) } }
        override suspend fun reflowTo(widthPt: Float, heightPt: Float) {
            engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.setViewport(widthPt, heightPt) } } }
            revision++
        }
        override suspend fun fitViewTo(areaDp: Float) = fitLayoutTo(areaDp)
        // The page takes its keys before the rest of the window does.
        override fun pageKey(e: KeyEvent): Boolean = takePageKey(e)
    }
}

// Picks the picture, shape or text box under a press, if any (a press elsewhere is a caret placement).
private suspend fun DocumentWindow.objectSelectedAt(page: Int, at: Offset, pxPerPt: Float): Boolean {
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

private suspend fun DocumentWindow.embeddedActivatedAt(page: Int, at: Offset, pxPerPt: Float): Boolean {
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

// Enters the header or footer under a double tap (Print Layout only), and leaves it again from the body.
private suspend fun DocumentWindow.headerFooterEnteredAt(page: Int, at: Offset, pxPerPt: Float): Boolean {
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

// Follows the hyperlink under a Ctrl+click, as the desktop front end does: a place in this document takes the caret, a web
// or email address goes to the system, and the engine lets no other kind through.
private suspend fun DocumentWindow.linkFollowedAt(page: Int, at: Offset, pxPerPt: Float): Boolean {
    val link = engineLock.withLock {
        withContext(Dispatchers.Default) { runCatching { engine.linkAt(page, at.x / pxPerPt, at.y / pxPerPt) }.getOrNull() }
    } ?: return false
    when (link.kind) {
        // Go To selects the bookmark's text; the caret goes to its start.
        "bookmark" -> perform { execute("edit.goto", buildJsonObject { put("bookmark", link.to) }); execute("select.collapse") }
        "url" -> status = if (runCatching { openUrl(link.to) }.isSuccess) "" else tr("This link could not be opened")
        "invalid" -> status = tr("This link is not a valid web or email address")
        else -> status = tr("Only web (http, https) and email (mailto) links can be followed")
    }
    return true
}

private suspend fun DocumentWindow.readContextMenu(page: Int, at: Offset) {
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

// The layout to switch to, as the name kept for the window and the command: Web Layout when the page doesn't fit in
// Print Layout, and Print Layout again once it fits, if the switch was this app's ([autoWeb]); null to stay.
private fun layoutSwitch(shown: ViewState, fits: Boolean, autoWeb: Boolean): Pair<String, String>? {
    fun inMode(mode: String) = shown.mode == mode && !shown.readMode
    return when {
        !fits && inMode("print") -> "web" to "view.webLayout"
        fits && autoWeb && inMode("web") -> "print" to "view.printLayout"
        else -> null
    }
}

private suspend fun DocumentWindow.fitLayoutTo(areaDp: Float) {
    // Asked of the engine: the picture of the view may not show the kept one yet.
    val (shown, paper) = engineLock.withLock {
        withContext(Dispatchers.Default) {
            runCatching { parseViewState(engine.execute("view.state")) to parseRulerInfo(engine.execute("layout.section"))?.pageW }.getOrNull()
        }
    } ?: return
    if (paper == null) return
    val fits = pageFits(paper, shown.zoom, shown.fit, areaDp)
    val switch = layoutSwitch(shown, fits, autoWeb)
    if (!fits && switch != null) autoWeb = true else if (fits) autoWeb = false
    if (switch != null) {
        viewKeeper.windowSets(switch.first)
        // In a scope of its own: another change of width mustn't cut the switch off half done.
        scope.launch { runCommand(switch.second) }
    }
}

// Esc puts down the highlighter, the table pen or the drawing pen, whichever is in hand; false when none is.
private fun DocumentWindow.stopsTool(): Boolean {
    when {
        highlighterColor != null -> { highlighterColor = null; status = "" }
        tableTool != null -> setTableTool(null)
        // Puts the pen down, as the Draw tab's Select does.
        viewState.ink != null -> scope.launch { runCommand("draw.select") }
        else -> return false
    }
    return true
}

// The page takes its keys before the rest of the window does.
private fun DocumentWindow.takePageKey(e: KeyEvent): Boolean {
    if (e.key == Key.Escape && e.type == KeyEventType.KeyDown && stopsTool()) return true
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

// Whether the floating toolbar may show over the selection: not while anything else is open over the page.
private val DocumentWindow.selectionToolbarFits: Boolean get() = readAloud?.playing != true && selection.rects.isNotEmpty() && selection.obj == null &&
    pagePointer.ctxMenu == null && !pagePointer.handleDragging && !mouseSelecting && highlighterColor == null && commandState.disabled["format.bold"] == null &&
    fontDialog == null && paraDialog == null && pageDialog == null && !symbolDialog && !dateDialog && columnsDialog == null &&
    dropCapDialog == null && tabsDialog == null && bordersDialog == null && zoomDialog == null && !manageStyles && listLevels == null &&
    listDialog == null && commandForm == null && commandResult == null && showCommands == null && embeddedFileDialog == null && pendingRadioExport == null
