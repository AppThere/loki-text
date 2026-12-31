package com.appthere.loki.text

import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.sync.withLock
import com.appthere.loki.text.engine.Engine
import com.appthere.loki.kit.*
import com.appthere.loki.text.engine.EngineException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.serialization.json.JsonElement
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal fun DocumentWindow.setTableTool(tool: String?) {
    tableTool = tool?.takeIf { it in TABLE_TOOLS }
    pagePointer.penStroke = null
    status = tableTool?.let(::tableToolHint).orEmpty()
}

// Engine calls block, so they run off the UI thread. The native session is not thread-safe,
// so every call (edits, geometry, rendering) goes through this lock, in the order issued.
internal suspend fun DocumentWindow.perform(requests: Boolean = true, onRefused: (EngineException) -> String = ::engineFailed, block: Engine.() -> Unit) {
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

// Keeps the user name or initials a command has just set, for this and every other window.
internal fun DocumentWindow.keepUser(command: String, params: JsonObject, result: JsonElement?) {
    val before = CurrentUser.value
    CurrentUser.set(before.after(command, params, result))
    // This window's engine has it already, unless it was still to be given what another window set.
    if (givenUser == before) givenUser = CurrentUser.value
}

internal suspend fun DocumentWindow.applyStickyHighlight() {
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

internal suspend fun DocumentWindow.openEmbeddedWith() {
    val err = engineLock.withLock {
        withContext(Dispatchers.Default) {
            runCatching { engine.call("loki.openEmbeddedWith") }.exceptionOrNull()?.let {
                if (it is EngineException) engineFailed(it) else (it.message ?: tr("Couldn't open the embedded file"))
            }
        }
    }
    status = err ?: tr("Choose an app to open the file with.")
}

private suspend fun DocumentWindow.readCustomization(save: Boolean) {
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

internal suspend fun DocumentWindow.takeUpCustomization() {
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
internal suspend fun DocumentWindow.customizing(command: String, change: suspend () -> Unit) {
    if (command !in CUSTOMIZE_COMMANDS) return change()
    CustomizationChanges.lock.withLock {
        val other = CustomizationChanges.last
        if (other != null && other.by !== thisWindow && defaultLayout != null) takeUpCustomization()
        change()
        readCustomization(save = true)
    }
}

// A command that opens one of this app's own dialogs, from what the engine says of the document now; false for others.
private suspend fun DocumentWindow.opensOwnDialog(command: String, params: JsonObject): Boolean =
    opensTextDialog(command, params) || opensLayoutDialog(command, params) || opensPlainDialog(command, params)

// The font, list and style dialogs.
private suspend fun DocumentWindow.opensTextDialog(command: String, params: JsonObject): Boolean {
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
        command == "styles.modify" && params["style"] == null -> openModifyStyle()
        else -> return false
    }
    return true
}

// Modify Style for the style at the caret, or Manage Styles when that can't be read.
private suspend fun DocumentWindow.openModifyStyle() {
    val id = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { (engine.execute("format.state") as? JsonObject)?.get("style")?.jsonPrimitive?.contentOrNull }.getOrNull() } }
    val all = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { parseStyleEntries(engine.styleList("recommended")) }.getOrDefault(emptyList()) } }
    all.firstOrNull { it.id == id }?.let { modifyStyle = it } ?: run { manageStyles = true }
}

// The dialogs that start from the section or paragraph: Page Setup, Columns, Drop Cap, Tabs and Borders.
private suspend fun DocumentWindow.opensLayoutDialog(command: String, params: JsonObject): Boolean {
    val bare = params.isEmpty()
    when {
        command == "layout.pageSetup" && params["section"] == null -> {
            val section = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("layout.section") as? JsonObject }.getOrNull() } }
            pageDialog = pageFormFrom(section ?: JsonObject(emptyMap()))
        }
        // Insert › Drop Cap and Layout › Columns, with nothing chosen yet: this app's dialogs.
        bare && command == "layout.columns" -> {
            val section = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("layout.section") as? JsonObject }.getOrNull() } }
            columnsDialog = columnsFormFrom(section ?: JsonObject(emptyMap()), selected = selection.rects.isNotEmpty())
        }
        bare && command == "insert.dropCap" -> {
            val state = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.dropCap") as? JsonObject }.getOrNull() } }
            dropCapDialog = dropCapFormFrom(state ?: JsonObject(emptyMap()))
        }
        bare && (command == "para.tabs" || command == "para.borders") -> openParagraphLines(tabs = command == "para.tabs")
        else -> return false
    }
    return true
}

// Tabs, or Borders and Shading, from the paragraph's own values.
private suspend fun DocumentWindow.openParagraphLines(tabs: Boolean) {
    val state = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.paraLines") as? JsonObject }.getOrNull() } }
    // Without the paragraph's own values, OK would write the dialog's blanks over them.
    if (state == null) status = tr("The paragraph's settings could not be read")
    else if (tabs) tabsDialog = tabsFormFrom(state) else bordersDialog = bordersFormFrom(state)
}

// Insert › Symbol and Date & Time, Zoom and Paragraph.
private suspend fun DocumentWindow.opensPlainDialog(command: String, params: JsonObject): Boolean {
    val bare = params.isEmpty()
    when {
        // Insert › Symbol and Date & Time with nothing chosen yet: this app's dialogs.
        bare && command == "insert.symbol" -> symbolDialog = true
        bare && command == "insert.dateTime" -> dateDialog = true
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

// Find and Replace opens the find bar at the tab it names, Replace when it names none.
private fun findReplaceTab(params: JsonObject): FindMode = when (params["tab"]?.jsonPrimitive?.contentOrNull) {
    "find" -> FindMode.Find
    "goto" -> FindMode.GoTo
    else -> FindMode.Replace
}

// Find, Replace and Go To live in a bar above the page: the bar a command opens, or null. Commands with text go
// straight to the engine. [noQuery]: the find bar has no text to find again.
private fun findModeFor(command: String, params: JsonObject, noQuery: Boolean): FindMode? {
    val bare = params.isEmpty()
    return when {
        command == "edit.find" && bare || command == "edit.advancedFind" && bare -> FindMode.Find
        command == "edit.findReplace" -> findReplaceTab(params)
        command == "edit.goto" && bare -> FindMode.GoTo
        (command == "edit.findNext" || command == "edit.findPrevious") && bare && noQuery -> FindMode.Find
        else -> null
    }
}

// A command this app answers itself, with a dialog or pane of its own or the find bar, or Zotero's; false for the
// rest, which the engine runs.
private suspend fun DocumentWindow.handledHere(command: String, params: JsonObject): Boolean {
    val bare = params.isEmpty()
    val open = findModeFor(command, params, findBar?.query.isNullOrEmpty())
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

private suspend fun DocumentWindow.runInEngine(command: String, params: JsonObject) {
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
private suspend fun DocumentWindow.runCommandNow(command: String, params: JsonObject) {
    if (isReadAloud(command)) readAloudRevision++
    // Find Next and Previous on their own find the find bar's text again.
    val findAgain = findBar?.takeIf { (command == "edit.findNext" || command == "edit.findPrevious") && params.isEmpty() && it.query.isNotEmpty() }
    when {
        findAgain != null -> runCommandNow(command, findParams(findAgain))
        command == "review.comments" -> runCommandNow("view.commentsPane", JsonObject(emptyMap()))
        !handledHere(command, params) -> runInEngine(command, params)
    }
}

internal suspend fun DocumentWindow.runCommand(command: String, params: JsonObject = JsonObject(emptyMap())) = customizing(command) { runCommandNow(command, params) }

// Sets the zoom where it lives, in the engine; the next render reads it back and draws at it.
internal suspend fun DocumentWindow.setZoom(z: Float) {
    runCommand("view.zoom", buildJsonObject { put("value", (z * PERCENT).roundToInt().coerceIn(MIN_ENGINE_ZOOM, MAX_ENGINE_ZOOM)) })
    if (status.isNotEmpty()) { pinch = 1f; pinchPending = false }
}

// Runs a command that writes a file, through to the person's own. Null when the engine refused it (the status says
// why). A copy that failed is shown in a dialog. [requests] false: the caller answers the engine's questions itself.
internal suspend fun DocumentWindow.writeFile(command: String, params: JsonObject, requests: Boolean = true): SaveOutcome? {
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
    noteWritten(command, params, outcome, requests)
    revision++
    return outcome
}

// What the window shows and keeps after a write: whether the document is now saved, notes about the save, the
// engine's questions, and a copy that failed.
private fun DocumentWindow.noteWritten(command: String, params: JsonObject, outcome: SaveOutcome, requests: Boolean) {
    val savesIt = savesDocument(command, params)
    val keptLess = savesIt && outcome is SaveOutcome.Saved && !outcome.keepsAll
    savedBehind = savesIt && outcome is SaveOutcome.Saved && !outcome.upToDate && !keptLess
    // Known now; the next picture of the engine is a moment off, and a close in that moment shouldn't ask.
    if (savesIt && outcome is SaveOutcome.Saved) unsaved = !outcome.upToDate
    if (savedBehind) status = tr("Saved, but the document has changes that are not in the file yet.")
    if (keptLess) status = keptLessThanAll()
    if (requests) outcome.requests.forEach { uiRequests.trySend(it) }
    noteWriteFailed(outcome, savesIt)
}

// Why a write was refused, in the status; a copy that failed has a dialog.
private fun DocumentWindow.noteWriteFailed(outcome: SaveOutcome, savesIt: Boolean) {
    if (outcome is SaveOutcome.Refused) status = outcome.why
    if (outcome is SaveOutcome.CopyFailed) {
        saveFailure = if (savesIt) outcome.why + "\n\n" + tr("Your document is still open, and not saved.") else outcome.why
    }
}

// What running a command for a form or a menu gave: its answer, and for one that writes a file, how that went.
private class UiRun(val result: JsonElement?, val copyFailed: Boolean = false, val written: Boolean = false)

// Runs [c] with [params]: a command that writes a file goes through to the person's own.
private suspend fun DocumentWindow.runForUi(c: CommandInfo, params: JsonObject): UiRun {
    if (writesFile(c.id)) {
        val outcome = writeFile(c.id, params)
        val result = (outcome as? SaveOutcome.Saved)?.result ?: (outcome as? SaveOutcome.NotSaved)?.result
        return UiRun(result, copyFailed = outcome is SaveOutcome.CopyFailed, written = outcome is SaveOutcome.Saved)
    }
    var result: JsonElement? = null
    customizing(c.id) {
        perform {
            result = execute(c.id, params)
            if (c.id == "view.paperColor") paperColor = (result as? JsonObject)?.get("paperColor")?.jsonPrimitive?.contentOrNull
        }
    }
    return UiRun(result)
}

// Runs [c] with [params] for a form or a menu and returns why it failed (null when it ran). An answer
// worth reading is shown; a file the command wrote is handed to the place the person picked.
internal suspend fun DocumentWindow.executeFromUi(c: CommandInfo, params: JsonObject, showResult: Boolean = true): String? {
    if (isReadAloud(c.id)) readAloudRevision++
    val ran = runForUi(c, params)
    val result = ran.result
    val copyFailed = ran.copyFailed
    // After a save that worked, anything in the status is a note about it and not why it failed.
    val written = ran.written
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

// Save, or Save As for a document that has no file yet; [asWord] asks for a place for a Word document whatever file
// it has. What came of the last write, null when there was none. Only once the person's file holds all of the
// document (saved, and up to date) may what comes next (closing, opening another) go ahead.
internal suspend fun DocumentWindow.saveDocument(asWord: Boolean = false): SaveOutcome? {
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
