package com.appthere.loki.text

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

    /** The file is where the person put it. */
    class Saved(val result: JsonElement?, requests: List<JsonObject>) : SaveOutcome(requests)

    /** The engine wrote the app's copy, and it did not get from there to the person's file; [why] says what to tell them. */
    class CopyFailed(val why: String, requests: List<JsonObject>) : SaveOutcome(requests)
}

/** Does [command] save the document itself, so that it counts as saved afterwards? Exports and templates don't. */
internal fun savesDocument(command: String): Boolean = command == "file.save" || command == "file.saveAs"

/** What to tell the person when a platform's copy to their file fails. */
internal fun fileMayBeDamaged(): String = tr("The file couldn't be written, and may now be incomplete. Don't rely on it: save to somewhere else.")
internal fun fileKeptAsItWas(): String = tr("The file couldn't be written. It still holds what it held before. Try again, or save to somewhere else.")
internal fun fileLinkLost(): String = tr("Loki Text no longer knows which file this is a copy of. Use Save As to choose the file again.")

/** Says that a file didn't get to where the person put it: a dialog, which can't be missed or cut short. */
@Composable
internal fun SaveFailureDialog(message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Not saved")) },
        text = { Text(message) },
        confirmButton = { TextButton(onDismiss) { Text(tr("OK")) } },
    )
}

// One at a time, in every window: a second save would rewrite the app's copy while the first is still reading it.
private val saveLock = Mutex()

/**
 * Runs [command], which writes a file, and gets that file to the person's own with [publish] (which answers null, or
 * why it couldn't). A saved document stays unsaved until that has worked, so that closing still asks and recovery
 * still keeps a copy, whether the copy fails or the app is ended part way. An engine refusal is thrown as it is.
 */
internal suspend fun saveToUsersFile(
    engine: Engine,
    engineLock: Mutex,
    command: String,
    params: JsonObject,
    publish: (String) -> String?,
): SaveOutcome = saveLock.withLock {
    class Written(val result: JsonElement?, val path: String?, val held: JsonElement?, val requests: List<JsonObject>)
    val written = engineLock.withLock {
        withContext(Dispatchers.Default) {
            val result = engine.execute(command, params)
            val answer = result as? JsonObject
            val wrote = listOf("saved", "exported").none { (answer?.get(it) as? JsonPrimitive)?.booleanOrNull == false }
            fun path(of: JsonObject?) = (of?.get("path") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            val path = if (wrote) path(answer) ?: path(params) else null
            // Held in the same turn with the engine as the save, so nothing sees it as saved in between.
            val held = if (path != null && savesDocument(command)) engine.call("loki.holdUnsaved") else null
            Written(result, path, held, runCatching { engine.uiRequests() }.getOrDefault(emptyList()))
        }
    }
    val path = written.path ?: return@withLock SaveOutcome.NotSaved(written.result, written.requests)
    val why = withContext(Dispatchers.Default) {
        runCatching { publish(path) }.getOrElse { it.message ?: it::class.simpleName.orEmpty() }
    }
    if (why != null) return@withLock SaveOutcome.CopyFailed(why, written.requests)
    val held = written.held as? JsonObject
    if (held != null) engineLock.withLock { withContext(Dispatchers.Default) { engine.call("loki.confirmSaved", held) } }
    SaveOutcome.Saved(written.result, written.requests)
}
