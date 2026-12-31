package com.appthere.loki.text

import kotlinx.coroutines.sync.withLock
import com.appthere.loki.kit.*
import com.appthere.loki.text.engine.EngineException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.serialization.json.JsonElement
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Runs [action] now, or after the user has chosen what to do with unsaved changes.
// Not while a save is on its way: it could yet fail, with the window or the document gone.
internal fun DocumentWindow.guarded(action: () -> Unit) {
    pendingKeptLess = false
    if (savesUnderWay > 0) status = tr("Wait for the save to finish, then try again.")
    else if (unsaved) pendingAction = action else action()
}

// A document is blank when nothing was typed and it has no file; opening another then reuses this window.
internal fun DocumentWindow.isBlank() = docPath == null && !unsaved && (counts?.characters ?: 0) == 0

// A new document from [t]: here when this window is blank, else in a window of its own where there are windows.
internal fun DocumentWindow.newFromTemplate(t: TemplateChoice) {
    templateDialog = false
    start = false
    val newWindow = onNewWindow
    if (newWindow != null && !isBlank()) { newWindow(t.asRequest()); return }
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
internal fun DocumentWindow.browseTemplate() {
    scope.launch {
        val path = withContext(Dispatchers.IO) { PlatformFiles.pick(save = false, failed = pickFailed) } ?: return@launch
        newFromTemplate(TemplateChoice.File(path, path.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')))
    }
}

// A document with a password is not a failure: the dialog asks for it, and opens it again with what is typed.
internal suspend fun DocumentWindow.openHere(path: String, password: String? = null) {
    passwordAsk = null
    start = false
    perform(onRefused = { e -> passwordAskAfter(e, path)?.let { passwordAsk = it; "" } ?: engineFailed(e) }) { openFile(path, usersFiles, password) }
    if (status.isEmpty() && passwordAsk == null && usersFiles.isUnsent(path)) saveFailure = neverReachedTheFile()
    stylesRevision++
}

// The copy opens in place of what the window shows, which stays in the engine out of sight: so this is guarded as
// opening is. The engine is held until the copy has arrived, so nothing is typed or saved in between.
internal fun DocumentWindow.restoreCopy(c: RecoveryCopy) = guarded {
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

internal fun DocumentWindow.discardCopy(c: RecoveryCopy) {
    scope.launch {
        perform(requests = false) { execute("file.recover", buildJsonObject { put("discard", c.id) }) }
        recovery = recovery.copy(copies = recovery.copies.filter { it.id != c.id })
    }
}

internal fun DocumentWindow.reclaimBackups() {
    scope.launch {
        perform(requests = false) { execute("file.recover", buildJsonObject { put("reclaimBackups", true) }) }
        val fresh = engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.execute("file.recover") }.getOrNull() } }
        if (fresh != null) recovery = parseRecoveryState(fresh)
    }
}

// The engine lays the pages out and writes the PDF with the options chosen; the platform prints it.
internal suspend fun DocumentWindow.printWith(options: PrintOptions) {
    val path = withContext(Dispatchers.Default) { printJobPath() }
    perform(requests = false) { execute("file.printPdf", options.toParams(path)) }
    if (status.isEmpty()) status = withContext(Dispatchers.Default) { printPdf(path, "$APP_NAME document") } ?: ""
}

internal fun DocumentWindow.applyOptions(changes: JsonObject) {
    scope.launch {
        var answer: JsonElement? = null
        perform(requests = false) { answer = execute("file.options", changes) }
        keepUser("file.options", changes, answer)
        if (status.isNotEmpty()) { optionsError = status; status = ""; return@launch }
        optionsPane = null; optionsForm = null
    }
}

internal fun DocumentWindow.saveProperties(changes: JsonObject) {
    scope.launch {
        perform(requests = false) { execute("file.properties", changes) }
        if (status.isNotEmpty()) { infoError = status; status = ""; return@launch }
        infoDialog = false
    }
}

// Mailings › Edit Recipient List: read the list (the command reports it when given nothing), edit it as a table, write it back.
internal suspend fun DocumentWindow.openRecipients() {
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

internal fun DocumentWindow.saveRecipients(t: RecipientTable) {
    scope.launch {
        perform(requests = false) { execute("mailings.editRecipients", t.toParams()) }
        if (status.isNotEmpty()) { recipientsError = status; status = ""; return@launch }
        recipients = null
    }
}

// Customize Keyboard: what the person changed, read (the command reports it, and its request to open a dialog is
// dropped, since this is that dialog), then changed a step at a time.
internal suspend fun DocumentWindow.keyboardCall(params: JsonObject): Result<KeyCustom> {
    var r: JsonElement? = null
    customizing("tools.customizeKeyboard") { perform(requests = false) { r = execute("tools.customizeKeyboard", params) } }
    if (status.isNotEmpty()) return Result.failure(IllegalStateException(status.also { status = "" }))
    return Result.success(parseKeyCustom(r))
}

internal suspend fun DocumentWindow.openKeyboard() {
    keyboardCall(JsonObject(emptyMap())).onSuccess { keyboard = it }.onFailure { status = it.message.orEmpty() }
}

// Customize Ribbon: each change is sent on its own, and the answer holds the layout as it is now.
internal suspend fun DocumentWindow.ribbonCall(params: JsonObject): Result<JsonElement> {
    var r: JsonElement? = null
    customizing("tools.customizeRibbon") { perform(requests = false) { r = execute("tools.customizeRibbon", params) } }
    if (status.isNotEmpty()) return Result.failure(IllegalStateException(status.also { status = "" }))
    return r?.let { Result.success(it) } ?: Result.failure(IllegalStateException(tr("The ribbon layout could not be read")))
}

internal suspend fun DocumentWindow.openRibbonDialog() {
    ribbonCall(JsonObject(emptyMap()))
        .onSuccess { r -> ribbonDialog = parseRibbonLayout(r) }
        .onFailure { status = it.message.orEmpty() }
}
