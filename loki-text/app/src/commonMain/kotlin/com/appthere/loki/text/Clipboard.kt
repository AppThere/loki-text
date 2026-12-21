package com.appthere.loki.text

import com.appthere.loki.kit.ClipContent
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The commands that paste what the system clipboard holds. */
private val PASTES = setOf("edit.paste", "edit.pasteSpecial", "edit.pasteMerge", "edit.pasteNestedTable", "edit.pasteText")

/** Clipboards round-trip text with different line endings and trailing newlines; ignore those. */
private fun sameClipboardText(a: String, b: String) =
    a.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n') == b.replace("\r\n", "\n").replace('\r', '\n').trimEnd('\n')

/** What Copy or Cut answered, as the system clipboard takes it; null when nothing was copied. */
internal fun copied(answer: JsonElement?): ClipContent? {
    fun str(key: String) = ((answer as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull?.ifEmpty { null }
    return str("text")?.let { ClipContent(it, str("html"), str("rtf")) }
}

/**
 * The params to run [command] with, for [clip] on the system clipboard. When it still holds our own copy
 * ([lastCopied]) nothing is sent and the engine pastes what it kept, which loses nothing on the way. Otherwise the
 * engine gets every form offered and takes the richest it can read; Keep Text Only gets the text.
 */
internal fun pasteParams(command: String, params: JsonObject, clip: ClipContent?, lastCopied: String?): JsonObject {
    val asked = when (command) {
        "edit.paste" -> true
        "edit.pasteSpecial" -> params["as"] == null
        // Params given with these are the caller's own.
        else -> command in PASTES && params.isEmpty()
    }
    if (!asked || clip == null) return params
    if (lastCopied != null && sameClipboardText(clip.text, lastCopied)) return JsonObject(emptyMap())
    val forms = buildMap {
        if (clip.text.isNotEmpty()) put("text", JsonPrimitive(clip.text))
        if (command != "edit.pasteText") {
            clip.html?.let { put("html", JsonPrimitive(it)) }
            clip.rtf?.let { put("rtf", JsonPrimitive(it)) }
        }
    }
    return if (forms.isEmpty()) params else JsonObject(forms)
}
