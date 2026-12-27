package com.appthere.loki.text

import androidx.compose.runtime.staticCompositionLocalOf
import com.appthere.loki.kit.FilesConfig
import com.appthere.loki.kit.tr
import com.appthere.loki.kit.trf
import com.appthere.loki.kit.usersFiles
import com.appthere.loki.text.engine.Engine
import com.appthere.loki.text.engine.EngineException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// What stays with Loki Text when the save flow and the platform's files are in the kit (see the kit's SaveFlow.kt and
// UsersFiles.kt): what the kit needs to know of the app's files, and the messages that name the app or its formats.

private const val DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

/** Loki Text's files, for the kit's pickers: a new file is a Word document, and each format it writes has its media type. */
internal val TEXT_FILES = FilesConfig(
    id = "com.appthere.loki.text",
    defaultName = "Untitled.docx",
    unnamed = "document.docx",
    mimeTypes = mapOf(
        "docx" to DOCX,
        "pdf" to "application/pdf",
        "png" to "image/png",
        "dotx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.template",
        "odt" to "application/vnd.oasis.opendocument.text",
        "rtf" to "application/rtf",
        "txt" to "text/plain",
        "md" to "text/markdown",
        "html" to "text/html",
        "htm" to "text/html",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "csv" to "text/csv",
        "xls" to "application/vnd.ms-excel",
        "ppt" to "application/vnd.ms-powerpoint",
        "doc" to "application/msword",
    ),
    linkLost = ::fileLinkLost,
    accessLost = ::fileAccessLost,
)

/** The person's files by this platform's means: the kit's file dialog, Storage Access Framework or document picker. */
internal val PlatformFiles: com.appthere.loki.kit.UsersFiles = usersFiles(TEXT_FILES)

/**
 * What the app does with the person's files: [PlatformFiles] unless a test provides its own in [LocalUsersFiles], to hold
 * a save open or make it fail inside the running app.
 */
internal interface UsersFiles {
    fun pick(save: Boolean, suggestedName: String = "", failed: (String) -> Unit): String? = PlatformFiles.pick(save, suggestedName, failed)
    fun prepare(path: String): (() -> Unit)? = PlatformFiles.prepare(path)
    fun publish(path: String, document: Boolean): String? = PlatformFiles.publish(path, document)
    fun isUnsent(path: String): Boolean = PlatformFiles.isUnsent(path)
    fun discard(path: String) = PlatformFiles.discard(path)
    /** What [path] is sent to: saves to one destination take turns. */
    fun destination(path: String): String = PlatformFiles.destination(path)
    fun currentCopy(path: String): String? = PlatformFiles.currentCopy(path)
}

internal object AppFiles : UsersFiles

internal val LocalUsersFiles = staticCompositionLocalOf<UsersFiles> { AppFiles }

/** [e] with the file it is about: a damaged document is refused with what its reader said alone (#144). One with a code is a question to ask. */
private fun notOpened(e: EngineException, path: String): EngineException {
    val name = path.substringAfterLast('/').substringAfterLast('\\')
    val why = e.message.orEmpty()
    if (e.code != null || name in why) return e
    return EngineException(trf("{app} can't open {name}. {why}", "app" to APP_NAME, "name" to name, "why" to why))
}

/** Opens [path], with [password] for a document that has one; a staged copy that never got to the person's file is shown as unsaved. */
internal fun Engine.openFile(path: String, files: UsersFiles, password: String? = null) {
    try {
        execute("file.open", JsonObject(buildMap {
            put("path", JsonPrimitive(path))
            if (password != null) put("password", JsonPrimitive(password))
        }))
    } catch (e: EngineException) {
        throw notOpened(e, path)
    }
    if (files.isUnsent(path)) call("loki.holdUnsaved")
}

/** Where a picker says that: the app shows it, so that it isn't taken for a picker the person closed. */
internal val LocalPickFailed = staticCompositionLocalOf<(String) -> Unit> { { println("a picked file couldn't be used: $it") } }

internal fun keptLessThanAll(): String =
    tr("Saved as a copy: that format doesn't keep everything in the document, so it still counts as unsaved. To keep all of it, save it as a Word document.")

internal fun fileAccessLost(): String =
    tr("Loki Text may no longer change this file, so it still holds what it held before. Use Save As to choose the file again.")
internal fun fileLinkLost(): String = tr("Loki Text no longer knows which file this is a copy of. Use Save As to choose the file again.")
