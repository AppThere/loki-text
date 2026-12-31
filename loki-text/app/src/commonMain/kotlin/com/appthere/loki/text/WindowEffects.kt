package com.appthere.loki.text

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.withLock
import com.appthere.loki.kit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// What the window keeps in step with what it shows: the engine's life, the settings, the platform's window.
@Composable
internal fun DocumentWindow.EngineEffects() {
    DisposableEffect(Unit) {
        onDispose {
            @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
            kotlinx.coroutines.GlobalScope.launch(Dispatchers.Default) { engineLock.withLock { engine.close() } }
        }
    }

    LaunchedEffect(paperColor) { AppSettings.update { it.copy(paperColor = paperColor) } }
    // The panes the app remembers itself change without the engine, so without a new picture of its view.
    LaunchedEffect(localPanes) { if (viewRestored) viewKeeper.panesChanged(KeptView.of(viewState, localPanes)) }
    // Full Screen, Focus and Full Screen view fill the screen; the platform does that to the window.
    val fullScreenWanted = wantsFullScreen(viewState)
    LaunchedEffect(fullScreenWanted) { windowHost?.setFullScreen(fullScreenWanted) }
    // The app's theme, which the File menu can set apart from the system's.
    LaunchedEffect(darkTheme, windowHost) { windowHost?.setDark(darkTheme) }
    LaunchedEffect(selection.obj?.kind, selection.obj?.page) { if (selection.obj?.kind != "image") cropMode = false }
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
    LaunchedEffect(docPath, unsaved, shownNumber, I18n.version) { windowHost?.setTitle(windowTitle(docPath, unsaved, shownNumber)) }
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
}

// Start-up: recovery copies kept from here on, the kept view, the document the window was opened for, and the lists
// the engine reads once.
@Composable
internal fun DocumentWindow.StartupEffects() {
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

    LaunchedEffect(Unit) { startUp() }
    // A name set in any window is every window's. One this window's document refuses is tried again as things change
    // here: its protection may stop, or another document take its place.
    val user = CurrentUser.value
    LaunchedEffect(user, viewRestored, if (user == givenUser) 0 else revision) {
        if (!viewRestored || user == givenUser) return@LaunchedEffect
        if (engineLock.withLock { withContext(Dispatchers.Default) { engine.applyUser(user) } }) givenUser = user
    }
    LaunchedEffect(fontsRevision) {
        fontFamilies = engineLock.withLock {
            withContext(Dispatchers.Default) {
                runCatching { parseFontFamilies(engine.execute("font.list", buildJsonObject { put("all", true) })) }.getOrDefault(emptyList())
            }
        }
    }

    // Read again when the interface language changes, for the labels.
    LaunchedEffect(I18n.version) {
        val commands = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.commands() }.getOrNull() } }
        ribbon = commands?.let { runCatching { parseRibbon(it) }.getOrNull() }.orEmpty()
        catalog = runCatching { parseCommands(commands) }.getOrDefault(emptyList())
        shortcuts = commands?.let { runCatching { parseShortcuts(it, apart = appleKeys) }.getOrNull() }.orEmpty()
    }
}

// The ribbon layout and keys the person changed, the Equation tab's gallery and the styles.
@Composable
internal fun DocumentWindow.CatalogEffects() {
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
}

// A new picture of the document after each change, and the strips scrolled into view.
@Composable
internal fun DocumentWindow.RenderEffects() {
    val fitTarget = fitTarget()
    // Read again when the interface language changes, for why commands are off.
    LaunchedEffect(revision, fitTarget, I18n.version) { takePicture(fitTarget) }
    // Scrolling brings other strips into view: they are drawn as it does, and those left far behind are let go.
    // The gap in pixels changes when the window moves to a screen of another density.
    LaunchedEffect(Unit) {
        val shown = ShownPages(pages = { pages }, publish = { pages = it }, panes = { paneWindows.values.toList() }, gap = { pageGapPx })
        val news = StripNews(
            outdated = { revision++ },
            drawFailed = { e ->
                if (e != null) warnOnce("loki_render_slice", e, Unit)
                status = tr(PAGES_NOT_SHOWN)
            },
        )
        drawStripsInView(engine, engineLock, shown, news)
    }

    // Any change to the document or the view (an edit, an accept, undo, zoom) takes a shown tip away: what it named may be
    // gone. A tip still waiting is left to come: it asks the engine after the change, so it reads what is there then.
    LaunchedEffect(revision) { changeTips.clearShown() }
}

// Read Aloud and Zotero, which go on in the background while the window waits for them.
@Composable
internal fun DocumentWindow.ReadingEffects() {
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
}

// Closing, what the platform is told of the window, and the lists and settings dialogs read as they open.
@Composable
internal fun DocumentWindow.WindowEffects(closeRequest: Int) {
    LaunchedEffect(closeRequest) { if (closeRequest > 0) guarded(onClose) }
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
    LaunchedEffect(Unit) { for (r in uiRequests) runCatching { handleUiRequest(r) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it } }

    val bridge = menuBridge
    if (bridge != null) {
        SideEffect {
            bridge.catalog = catalogById
            bridge.disabled = commandState.disabled
            bridge.on = commandState.on + "app.theme.$themeChoice"
            bridge.runner = { id -> keytips.off(); scope.launch { runFileMenu(id) } }
        }
    }
}
