package com.appthere.loki.text

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.ZoomOut
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.TextButton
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
import com.appthere.loki.kit.announces
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.focusable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.drag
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
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import com.appthere.loki.kit.*
import com.appthere.loki.text.engine.EngineException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import androidx.compose.material3.DropdownMenuItem
import com.composables.icons.lucide.Search
import kotlinx.serialization.json.JsonElement
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.key

// The window once its document is there: the dialogs, the bars, the ribbon, the pages and the start screen over them.
@Composable
internal fun DocumentWindow.WindowView(titleBar: TitleBarConfig?, pageHost: PageAreaHost) {
    // Android 15 draws edge to edge; keep content clear of the system bars, display cutout and keyboard.
    if (opening) OpeningDocument { stopWaiting.complete(Unit) }
    else BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        FileDialogs()
        ExportDialogs()
        AppDialogs()
        CommandDialogs()
        ListAndNoticeDialogs()
        FormatDialogs()
        InsertDialogs()
        ParagraphDialogs()
        UnsavedDialogs()
        val sizeClass = when {
            maxWidth < 600.dp -> SizeClass.Compact
            maxWidth < 900.dp -> SizeClass.Medium
            else -> SizeClass.Expanded
        }
        optionsPane?.let { OptionsDialog(optionsForm, optionsError, it, sizeClass, { c -> applyOptions(c) }) { optionsPane = null; optionsForm = null } }
        WindowColumn(titleBar, sizeClass, pageHost)
        StartScreenView(titleBar)
    }
}

@Composable
private fun DocumentWindow.WindowColumn(titleBar: TitleBarConfig?, sizeClass: SizeClass, pageHost: PageAreaHost) {
    // Shortcuts work wherever focus is (the ribbon, the title bar): keys a focused text box doesn't
    // use come up to here. The page handles its own keys first (see its onPreviewKeyEvent).
    val screen = viewState.screen
    // Focus offers the ribbon for a moment from its bar; it goes again with the next command.
    val peekRibbon = remember { mutableStateOf(false) }
    LaunchedEffect(screen) { peekRibbon.value = false }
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
        Column(Modifier.fillMaxSize().focusRequester(keytipFocus).focusable().onPreviewKeyEvent { e -> shortcutTyping.swallows(e) || !start && keytips.onKey(e) }.onKeyEvent { e -> windowKey(e, screen) }) {
            TopBars(titleBar, sizeClass, screen, peekRibbon)
            if (chrome || peekRibbon.value) WindowRibbon(sizeClass, chrome, leading = if (titleBar != null) ({}) else ({ FileMenu(); QuickCommands() }))
            FindArea()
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
            WindowBody(Modifier.weight(1f).fillMaxWidth(), sizeClass, chrome, pageFocus, pageHost)
            if (chrome) StatusBar(
                // A Zotero command in flight is said whenever there is nothing newer to say.
                status = status.ifEmpty { if (savesUnderWay > 0) tr("Saving…") else if (zoteroBusy) tr("Waiting for Zotero…") else "" },
                page = selection.caret?.page?.plus(1),
                counts = counts,
                // A selected picture or shape has no words: the counts are then the document's.
                selected = selection.rects.isNotEmpty() && selection.obj == null,
                flat = flat,
                sizeClass = sizeClass,
                zoom = zoom,
                onZoom = { z -> sendZoom(z) },
                onView = { cmd -> send(cmd, JsonObject(emptyMap())) },
            )
            }
    }
}

// The keys the window takes when nothing in it uses them: leaving Focus, collapsing the ribbon, and shortcuts.
private fun DocumentWindow.windowKey(e: KeyEvent, screen: Screen): Boolean {
    // Esc leaves Focus and Full Screen view, as their bar's button does.
    if (screen.immersive && e.key == Key.Escape && e.type == KeyEventType.KeyDown) { screen.exitCommand?.let { send(it, JsonObject(emptyMap())) }; return true }
    // The desktop's keys for Collapse the Ribbon: Ctrl+F1, and on a Mac, which keeps that, Command+Option+R.
    val macCollapse = menuBridge != null && e.key == Key.R && e.isMetaPressed && e.isAltPressed
    val collapseKey = e.key == Key.F1 && e.isCtrlPressed || macCollapse
    if (e.type == KeyEventType.KeyDown && collapseKey) {
        RibbonCollapse.set(!RibbonCollapse.collapsed)
        return true
    }
    return takeShortcut(e)
}

// Runs the shortcut [e] presses. On the start screen only New and Open, which it has buttons for: the rest act on a
// document, and the one there is out of sight.
internal fun DocumentWindow.takeShortcut(e: KeyEvent): Boolean {
    val key = shortcutCommand(e, keyMap)?.takeIf { !start || it.command == "file.new" || it.command == "file.open" }
    if (key != null) { shortcutTyping.took(); runKey(key) }
    return key != null
}

// Focus and Full Screen's bar, and the title bar or the row of quick commands above the ribbon.
@Composable
private fun DocumentWindow.TopBars(titleBar: TitleBarConfig?, sizeClass: SizeClass, screen: Screen, peekRibbon: MutableState<Boolean>) {
    val chrome = !screen.immersive
    if (screen.immersive) ImmersiveBar(
        screen, peekRibbon.value,
        onExit = { screen.exitCommand?.let { send(it, JsonObject(emptyMap())) } },
        onPeek = { peekRibbon.value = !peekRibbon.value },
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
            Row(Modifier.titleBarControl(hits)) { QuickCommands() }
            Text(
                windowTitle(docPath, unsaved, shownNumber),
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            Row(Modifier.titleBarControl(hits)) { FileMenu() }
            titleBar.windowButtons?.let { buttons -> Row(Modifier.titleBarControl(hits)) { buttons() } }
        }
    // Collapsed, the ribbon's tab bar holds these, and the row of their own goes too.
    } else if (chrome && sizeClass == SizeClass.Expanded && !RibbonCollapse.collapsed) Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) { FileMenu(); QuickCommands() }
}

@Composable
private fun DocumentWindow.WindowRibbon(sizeClass: SizeClass, chrome: Boolean, leading: @Composable () -> Unit) {
    LokiRibbon(
        tabs = shownRibbon,
        styles = styles,
        state = commandState,
        sizeClass = sizeClass,
        leading = leading,
        // The ribbon Focus offers for a moment is there to be used, whole.
        collapsed = chrome && RibbonCollapse.collapsed,
        onCollapse = if (chrome) RibbonCollapse::set else null,
        onApplyStyle = { id -> send("styles.apply", buildJsonObject { put("style", id) }) },
        onRun = { id -> sendAny(id) },
        format = formatState,
        fonts = fontFamilies,
        onRunWith = { id, params -> send(id, params) },
        tableTool = tableTool,
        onTableTool = { setTableTool(it) },
        equation = equationGallery,
        highlighterColor = highlighterColor,
        onHighlightFace = { c -> highlightFace(c) },
        onHighlightPick = { c -> highlightPick(c) },
    )
}

// The highlighter's face: highlights the selection, or turns sticky highlighting on (or off again).
private fun DocumentWindow.highlightFace(c: String?) {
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
}

// A colour picked from the highlighter's menu: the selection takes it, or it becomes the sticky one.
private fun DocumentWindow.highlightPick(c: String?) {
    val chosen = c ?: "None"
    val disabled = commandState.disabled["format.highlight"]
    if (selection.rects.isNotEmpty()) send("format.highlight", buildJsonObject { put("color", chosen) })
    else if (disabled != null) status = disabled
    else {
        highlighterColor = chosen
        status = tr("Drag across text to highlight. Press Esc to stop.")
    }
}

@Composable
private fun DocumentWindow.FindArea() {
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
}

// The panes and the page areas, with what is above them in a narrow window.
@Composable
private fun DocumentWindow.WindowBody(modifier: Modifier, sizeClass: SizeClass, chrome: Boolean, pageFocus: FocusRequester, pageHost: PageAreaHost) = Column(modifier) {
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
}

// Starts the window: the kept view, the user's name, and the document or template it was opened for.
internal suspend fun DocumentWindow.startUp() {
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

// The window's commands from its controls: each first puts the key tips away.
internal fun DocumentWindow.send(id: String, params: JsonObject) { keytips.off(); scope.launch { runCommand(id, params) } }

internal fun DocumentWindow.sendAny(id: String) { keytips.off(); scope.launch { runAny(id) } }

private fun DocumentWindow.sendZoom(z: Float) { keytips.off(); scope.launch { setZoom(z.coerceIn(MIN_ZOOM, maxZoomFor(screenDensity))) } }

// The in-window File menu; on a Mac the menu bar has it instead.
@Composable
private fun DocumentWindow.FileMenu() {
    if (menuBridge == null) FileMenuButton("app.theme.$themeChoice", fileKeys) { id -> keytips.off(); scope.launch { runFileMenu(id) } }
}

@Composable
private fun DocumentWindow.QuickCommands() {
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
