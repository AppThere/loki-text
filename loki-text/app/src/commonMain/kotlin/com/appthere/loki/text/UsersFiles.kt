package com.appthere.loki.text

import androidx.compose.runtime.staticCompositionLocalOf
import com.appthere.loki.kit.tr
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// What stays with Loki Text when the save flow is in the kit (see kit's SaveFlow.kt): how this app reaches the
// person's files on each platform, and the messages that name the app or its formats.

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

/** Where [pickFile] says that: the app shows it, so that it isn't taken for a picker the person closed. */
internal val LocalPickFailed = staticCompositionLocalOf<(String) -> Unit> { { println("a picked file couldn't be used: $it") } }

internal fun keptLessThanAll(): String =
    tr("Saved as a copy: that format doesn't keep everything in the document, so it still counts as unsaved. To keep all of it, save it as a Word document.")

internal fun fileAccessLost(): String =
    tr("Loki Text may no longer change this file, so it still holds what it held before. Use Save As to choose the file again.")
internal fun fileLinkLost(): String = tr("Loki Text no longer knows which file this is a copy of. Use Save As to choose the file again.")
