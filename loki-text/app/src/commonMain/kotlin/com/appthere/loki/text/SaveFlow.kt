package com.appthere.loki.text

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.appthere.loki.text.engine.Engine
import kotlinx.coroutines.Dispatchers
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
     * while the copy was on its way, or was saved as a copy that doesn't keep everything.
     */
    class Saved(val result: JsonElement?, requests: List<JsonObject>, val upToDate: Boolean) : SaveOutcome(requests)

    /** The engine wrote the app's copy, and it did not get from there to the person's file; [why] says what to tell them. */
    class CopyFailed(val why: String, requests: List<JsonObject>) : SaveOutcome(requests)
}

/** Does [command] save the document itself, so that it counts as saved afterwards? Exports and templates don't. */
internal fun savesDocument(command: String): Boolean = command == "file.save" || command == "file.saveAs"

/** What to tell the person when a platform's copy to their file fails. */
internal fun fileMayBeDamaged(): String = tr("The file couldn't be written, and may now be incomplete. Don't rely on it: save to somewhere else.")
internal fun fileKeptAsItWas(): String = tr("The file couldn't be written. It still holds what it held before. Try again, or save to somewhere else.")
internal fun neverReachedTheFile(): String =
    tr("This is your version that never reached your file, so it is not saved. Save to write it there.")
internal fun fileNotPrepared(): String = tr("Nothing was saved: the app couldn't keep a record of the save. Free some storage and try again.")
internal fun fileLinkLost(): String = tr("Loki Text no longer knows which file this is a copy of. Use Save As to choose the file again.")

/**
 * What the app does with the person's files, by the platform's means (see [publishFile] and its neighbours). A test
 * provides its own in [LocalUsersFiles], to hold a save open or make it fail inside the running app.
 */
internal interface UsersFiles {
    fun prepare(path: String): (() -> Unit)? = preparePublish(path)
    fun publish(path: String): String? = publishFile(path)
    fun isUnsent(path: String): Boolean = hasUnpublishedChanges(path)
    fun discard(path: String) = discardUnpublished(path)
    fun currentCopy(path: String): String? = reopenedCopy(path)
}

internal object PlatformFiles : UsersFiles

internal val LocalUsersFiles = staticCompositionLocalOf<UsersFiles> { PlatformFiles }

/** Opens [path]; a staged copy that never got to the person's file is shown as unsaved. */
internal fun Engine.openFile(path: String, files: UsersFiles) {
    execute("file.open", JsonObject(mapOf("path" to JsonPrimitive(path))))
    if (files.isUnsent(path)) call("loki.holdUnsaved")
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

// One at a time, in every window: a second save would rewrite the app's copy while the first is still reading it.
private val saveLock = Mutex()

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
    onHeld: () -> Unit = {},
    publish: (String) -> String?,
): SaveOutcome = saveLock.withLock {
    class Written(val result: JsonElement?, val path: String?, val held: JsonElement?, val requests: List<JsonObject>)
    fun path(of: JsonObject?) = (of?.get("path") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    val written: Written? = engineLock.withLock {
        withContext(Dispatchers.Default) {
            var abandon: () -> Unit = {}
            if (savesDocument(command)) {
                // A plain Save names no path: it writes the document's own, if it has one.
                val target = path(params) ?: path(engine.execute("file.info") as? JsonObject)
                if (target != null) abandon = prepare(target) ?: return@withContext null
            }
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
            val held = if (to != null && savesDocument(command)) engine.call("loki.holdUnsaved") else null
            Written(result, to, held, runCatching { engine.uiRequests() }.getOrDefault(emptyList()))
        }
    }
    if (written == null) return@withLock SaveOutcome.CopyFailed(fileNotPrepared(), emptyList())
    val path = written.path ?: return@withLock SaveOutcome.NotSaved(written.result, written.requests)
    // The document counts as unsaved from here: the window must know before the copy, which may take long.
    if (written.held != null) onHeld()
    val why = withContext(Dispatchers.Default) {
        // What became of the file after a crash in the copy isn't known.
        runCatching { publish(path) }.getOrElse { println("copying $path failed: $it"); fileMayBeDamaged() }
    }
    if (why != null) return@withLock SaveOutcome.CopyFailed(why, written.requests)
    val held = written.held as? JsonObject
    val upToDate = held == null || engineLock.withLock {
        withContext(Dispatchers.Default) { ((engine.call("loki.confirmSaved", held) as? JsonObject)?.get("saved") as? JsonPrimitive)?.booleanOrNull == true }
    }
    SaveOutcome.Saved(written.result, written.requests, upToDate)
}
