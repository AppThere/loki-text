package com.appthere.loki.text

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import com.appthere.loki.kit.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** What the ids of Zotero's commands start with (`loki-ffi` carries them out). */
internal const val ZOTERO_PREFIX = "ui.zotero."

/** Is [id] one of the Zotero commands, which return at once and are then followed with `loki.zoteroPoll`? */
internal fun isZotero(id: String): Boolean = id.startsWith(ZOTERO_PREFIX)

/** How often Zotero's calls are answered while a command runs; each waits on the app, and a refresh makes many. */
internal const val ZOTERO_POLL_MS = 20L

/** A question Zotero is waiting on; [buttons] is Zotero's kind: OK, OK/Cancel, Yes/No, Yes/No/Cancel (0–3). */
internal data class ZoteroQuestion(val text: String, val buttons: Int) {
    /** Each button's label and the number Zotero expects for it, in order. */
    val choices: List<Pair<String, Int>>
        get() = when (buttons) {
            1 -> listOf("OK" to 1, "Cancel" to 0)
            2 -> listOf("Yes" to 1, "No" to 0)
            3 -> listOf("Yes" to 2, "No" to 1, "Cancel" to 0)
            else -> listOf("OK" to 1)
        }
}

/** How a command ended, as it is said to the person; [failed] when it did not do what was asked. */
internal data class ZoteroEnd(val message: String, val failed: Boolean)

/** What `loki.zoteroPoll` reports; [ended] is set for a command that has just finished. */
internal class ZoteroPoll(val busy: Boolean, val question: ZoteroQuestion?, val changed: Boolean, val activate: Boolean, val ended: ZoteroEnd?)

internal fun parseZoteroPoll(r: JsonElement?): ZoteroPoll {
    val o = r as? JsonObject
    fun JsonObject.text(k: String) = (get(k) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    fun JsonObject.flag(k: String) = (get(k) as? JsonPrimitive)?.booleanOrNull == true
    val question = (o?.get("question") as? JsonObject)?.let { q ->
        ZoteroQuestion(q.text("text").orEmpty(), (q["buttons"] as? JsonPrimitive)?.intOrNull ?: 0)
    }
    val ended = (o?.get("ended") as? JsonObject)?.let { e ->
        val refused = ((e["errors"] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.contentOrNull
        // Why the command failed already names Zotero; an error in one of its calls doesn't.
        val failed = e.text("error")?.let { engineMessage(it) } ?: refused?.let { "Zotero: ${engineReason(it)}" }
        when {
            failed != null -> ZoteroEnd(failed, true)
            e.flag("completed") -> ZoteroEnd(tr("Zotero: done"), false)
            else -> ZoteroEnd(tr("Zotero: cancelled"), false)
        }
    }
    return ZoteroPoll(o?.text("busy") != null, question, o?.flag("changed") == true, o?.flag("activate") == true, ended)
}

/** Zotero's question. Dismissing it answers Cancel (No where there is no Cancel). */
@Composable
internal fun ZoteroQuestionDialog(question: ZoteroQuestion, onAnswer: (Int) -> Unit) {
    // The first choice is the one that goes ahead; it takes the confirming place.
    val (confirm, others) = question.choices.first() to question.choices.drop(1)
    AlertDialog(
        onDismissRequest = { onAnswer(0) },
        title = { Text("Zotero") },
        text = { Text(question.text.trimEnd()) },
        confirmButton = { TextButton({ onAnswer(confirm.second) }) { Text(tr(confirm.first)) } },
        dismissButton = if (others.isEmpty()) null else ({
            Row { for ((label, button) in others) TextButton({ onAnswer(button) }) { Text(tr(label)) } }
        }),
    )
}

/**
 * Why a command did not do what was asked. A dialog, since the status bar is hidden in Focus and Full Screen and a
 * phone's cuts a long line short.
 */
@Composable
internal fun ZoteroFailureDialog(message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zotero") },
        text = { Text(message) },
        confirmButton = { TextButton(onDismiss) { Text(tr("OK")) } },
    )
}
