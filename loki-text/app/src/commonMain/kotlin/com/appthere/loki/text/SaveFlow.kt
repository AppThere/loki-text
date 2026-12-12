package com.appthere.loki.text

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.announces
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.staticCompositionLocalOf
import com.appthere.loki.kit.tr
import com.appthere.loki.text.engine.Engine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** What came of a command that writes a file. [requests] are what the engine asked of the window meanwhile. */
internal sealed class SaveOutcome(val requests: List<JsonObject>) {
    /** The engine wrote nothing: it has no path yet, say, and asks for one. */
    class NotSaved(val result: JsonElement?, requests: List<JsonObject>) : SaveOutcome(requests)

    /**
     * The file is where the person put it. [upToDate] is false for a document that still counts as unsaved: it changed
     * while the copy was on its way, or [keepsAll] is false: it was saved in a format that doesn't keep everything (plain
     * text, say), as a copy.
     */
    class Saved(val result: JsonElement?, requests: List<JsonObject>, val upToDate: Boolean, val keepsAll: Boolean = true) :
        SaveOutcome(requests)

    /** Nothing was written: the window refused it before the engine was asked; [why] says why. */
    class Refused(val why: String) : SaveOutcome(emptyList())

    /** The engine wrote the app's copy, and it did not get from there to the person's file; [why] says what to tell them. */
    class CopyFailed(val why: String, requests: List<JsonObject>) : SaveOutcome(requests)
}

/**
 * Does [command] with [params] save the document itself, so that it counts as saved afterwards? Exports and templates
 * don't, and nor does a Save or Save As with `copy` (Export a Copy): the document keeps its own file and unsaved state.
 */
internal fun savesDocument(command: String, params: JsonObject): Boolean =
    (command == "file.save" || command == "file.saveAs") && !isCopy(params)

/** Do [params] ask for a copy (`copy: true`), which leaves the document its own file? */
internal fun isCopy(params: JsonObject): Boolean = (params["copy"] as? JsonPrimitive)?.booleanOrNull == true

/** Whether [a] and [b] are, or may be, one file: the same [destination], or the same file name. */
internal fun sameFile(a: String, b: String, destination: (String) -> String): Boolean =
    destination(a) == destination(b) || fileName(a).equals(fileName(b), ignoreCase = true)

private fun fileName(path: String) = path.substringAfterLast('/').substringAfterLast('\\')

/** Why a copy can't go where the document's own file is. */
internal fun copyOverOwnFile(): String = tr("A copy can't have the same name as this document's file. Choose another name, or use Save.")

/** What to tell the person when a platform's copy to their file fails. */
internal fun fileMayBeDamaged(): String = tr("The file couldn't be written, and may now be incomplete. Don't rely on it: save to somewhere else.")
internal fun keptLessThanAll(): String =
    tr("Saved as a copy: that format doesn't keep everything in the document, so it still counts as unsaved. To keep all of it, save it as a Word document.")
/** What to say when the engine refused a command without saying why. */
internal fun engineFailed(e: Throwable): String = e.message ?: tr("That didn't work, and no reason was given.")
internal fun fileKeptAsItWas(): String = tr("The file couldn't be written. It still holds what it held before. Try again, or save to somewhere else.")
internal fun neverReachedTheFile(): String =
    tr("This is your version that never reached your file, so it is not saved. Save to write it there.")
internal fun fileNotPrepared(): String = tr("Nothing was saved: the app couldn't keep a record of the save. Free some storage and try again.")
internal fun fileAccessLost(): String =
    tr("Loki Text may no longer change this file, so it still holds what it held before. Use Save As to choose the file again.")
internal fun fileLinkLost(): String = tr("Loki Text no longer knows which file this is a copy of. Use Save As to choose the file again.")

/**
 * What the app does with the person's files, by the platform's means (see [publishFile] and its neighbours). A test
 * provides its own in [LocalUsersFiles], to hold a save open or make it fail inside the running app.
 */
internal interface UsersFiles {
    fun pick(save: Boolean, suggestedName: String = "", failed: (String) -> Unit): String? = pickFile(save, suggestedName, failed)
    fun prepare(path: String): (() -> Unit)? = preparePublish(path)
    fun publish(path: String, document: Boolean): String? = publishFile(path, document)
    fun isUnsent(path: String): Boolean = hasUnpublishedChanges(path)
    fun discard(path: String) = discardUnpublished(path)
    /** What [path] is sent to: saves to one destination take turns. */
    fun destination(path: String): String = documentSource(path) ?: path
    fun currentCopy(path: String): String? = reopenedCopy(path)
}

internal object PlatformFiles : UsersFiles

internal val LocalUsersFiles = staticCompositionLocalOf<UsersFiles> { PlatformFiles }

/** Opens [path]; a staged copy that never got to the person's file is shown as unsaved. */
internal fun Engine.openFile(path: String, files: UsersFiles) {
    execute("file.open", JsonObject(mapOf("path" to JsonPrimitive(path))))
    if (files.isUnsent(path)) call("loki.holdUnsaved")
}

/**
 * Restores the recovery copy [id] and waits until it has been loaded and opened. Recovery does one thing at a time and
 * refuses a restore while at its own work, so that is waited out first. There is no time limit: a restore can't be
 * called off, and a copy that arrived after the wait was given up would replace what the window shows by then. The
 * copies are files of the app's own.
 */
internal suspend fun Engine.restoreAndWait(id: String) {
    suspend fun waitUntilIdle() {
        while (parseRecoveryState(execute("file.recover")).busy) {
            delay(20)
            call("loki.recoveryTick")
        }
    }
    waitUntilIdle()
    execute("file.recover", JsonObject(mapOf("restore" to JsonPrimitive(id))))
    waitUntilIdle()
    runCatching { uiRequests() }
}

/** Why a picked file couldn't be got ready: for saving to, or for reading. */
internal fun pickedFileNotReady(save: Boolean): String =
    if (save) tr("That file couldn't be got ready, so nothing was saved to it. Free some storage and try again.")
    else tr("That file couldn't be read. Try again when it is available.")

/** Where [pickFile] says that: the app shows it, so that it isn't taken for a picker the person closed. */
internal val LocalPickFailed = staticCompositionLocalOf<(String) -> Unit> { { println("a picked file couldn't be used: $it") } }

/** Stands in for the editor while a window brought back fetches its document: there is nothing to type on yet. */
@Composable
internal fun OpeningDocument(onStopWaiting: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        // The only thing to do here, so the keyboard starts on it.
        val focus = remember { FocusRequester() }
        CircularProgressIndicator()
        Text(tr("Opening your document…"), Modifier.announces(), color = MaterialTheme.colorScheme.onBackground)
        TextButton(onStopWaiting, Modifier.focusRequester(focus)) { Text(tr("Stop waiting")) }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

/** Says that a file didn't get to or from where the person has it: a dialog, which can't be missed or cut short. */
@Composable
internal fun SaveFailureDialog(message: String, title: String = tr("Not saved"), onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onDismiss) { Text(tr("OK")) } },
    )
}

/**
 * Saves to one destination take turns, in every window: they write the same file, and keep the same copies of what it
 * held. Saves to different destinations don't wait on each other, so a provider that stops answering holds up no others.
 */
private val turns = mutableMapOf<String, Mutex>()
private val turnsLock = Mutex()

private suspend fun turnFor(destination: String): Mutex = turnsLock.withLock { turns.getOrPut(destination) { Mutex() } }

/**
 * Runs [command], which writes a file, and gets that file to the person's own with [publish] (which answers null, or
 * why it couldn't). A saved document stays unsaved until that has worked, so that closing still asks and recovery
 * still keeps a copy, whether the copy fails or the app is ended part way. Before the engine writes a document,
 * [prepare] marks the app's copy of it as not yet in the person's file; it answers how to take that back, or null when
 * the mark can't be made, and then nothing is written. An engine refusal is thrown as it is.
 */
internal suspend fun saveToUsersFile(
    engine: Engine,
    engineLock: Mutex,
    command: String,
    params: JsonObject,
    prepare: (String) -> (() -> Unit)?,
    destination: (String) -> String = { it },
    onHeld: () -> Unit = {},
    publish: (String, Boolean) -> String?,
): SaveOutcome {
    fun path(of: JsonObject?) = (of?.get("path") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    // Where the command will write, as far as can be told beforehand. A plain Save names no path: it writes the
    // document's own, if it has one. Asked with the engine held.
    // The document's own file, if it has one. Asked with the engine held.
    fun ownPath(): String? = path(engine.execute("file.info") as? JsonObject)
    fun aim(): String? = path(params) ?: if (savesDocument(command, params)) ownPath() else null
    // A copy (Export a Copy) never goes over the document's own file: that would put the unsaved text there while the
    // document still counts as unsaved. Refused where the files really go (a staged copy is caught too) and, as
    // upstream does, by name alone, which a path that differs only in case, a link or a relative part can't get past.
    val copyTo = path(params)
    if (isCopy(params) && copyTo != null) {
        val own = engineLock.withLock { withContext(Dispatchers.Default) { ownPath() } }
        if (own != null && withContext(Dispatchers.Default) { sameFile(own, copyTo, destination) }) return SaveOutcome.Refused(copyOverOwnFile())
    }
    while (true) {
        val target = engineLock.withLock { withContext(Dispatchers.Default) { aim() } }
        val turn = turnFor(withContext(Dispatchers.Default) { target?.let(destination).orEmpty() })
        // Null: the document was given another file while this waited its turn, so it waits for that one's instead.
        val outcome = turn.withLock { writeAndSend(engine, engineLock, command, params, target, ::aim, prepare, onHeld, publish) }
        if (outcome != null) return outcome
    }
}

private suspend fun writeAndSend(
    engine: Engine,
    engineLock: Mutex,
    command: String,
    params: JsonObject,
    target: String?,
    aim: () -> String?,
    prepare: (String) -> (() -> Unit)?,
    onHeld: () -> Unit,
    publish: (String, Boolean) -> String?,
): SaveOutcome? {
    class Written(val result: JsonElement?, val path: String?, val held: JsonElement?, val requests: List<JsonObject>)
    fun path(of: JsonObject?) = (of?.get("path") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    var moved = false
    val written: Written? = engineLock.withLock {
        withContext(Dispatchers.Default) {
            if (aim() != target) {
                moved = true
                return@withContext null
            }
            var abandon: () -> Unit = {}
            if (savesDocument(command, params) && target != null) abandon = prepare(target) ?: return@withContext null
            val result = try {
                engine.execute(command, params)
            } catch (e: Throwable) {
                abandon()
                throw e
            }
            val answer = result as? JsonObject
            val wrote = listOf("saved", "exported").none { (answer?.get(it) as? JsonPrimitive)?.booleanOrNull == false }
            val to = if (wrote) path(answer) ?: path(params) else null
            if (to == null) abandon()
            // Held in the same turn with the engine as the save, so nothing sees it as saved in between.
            val held = if (to != null && savesDocument(command, params)) engine.call("loki.holdUnsaved") else null
            Written(result, to, held, runCatching { engine.uiRequests() }.getOrDefault(emptyList()))
        }
    }
    if (moved) return null
    if (written == null) return SaveOutcome.CopyFailed(fileNotPrepared(), emptyList())
    val path = written.path ?: return SaveOutcome.NotSaved(written.result, written.requests)
    // The document counts as unsaved from here: the window must know before the copy, which may take long.
    if (written.held != null) onHeld()
    val why = withContext(Dispatchers.IO) {
        // What became of the file after a crash in the copy isn't known.
        // Only the kind of failure is logged: the path and the exception's message name the person's document.
        runCatching { publish(path, savesDocument(command, params)) }.getOrElse { println("copying a file failed: ${it::class.simpleName}"); fileMayBeDamaged() }
    }
    if (why != null) return SaveOutcome.CopyFailed(why, written.requests)
    val held = written.held as? JsonObject
    val upToDate = held == null || engineLock.withLock {
        withContext(Dispatchers.Default) { ((engine.call("loki.confirmSaved", held) as? JsonObject)?.get("saved") as? JsonPrimitive)?.booleanOrNull == true }
    }
    val keepsAll = (held?.get("keepsAll") as? JsonPrimitive)?.booleanOrNull != false
    return SaveOutcome.Saved(written.result, written.requests, upToDate, keepsAll)
}
