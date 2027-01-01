package com.appthere.loki.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** A copy of unsaved work the engine kept from an earlier run (a crash, or a window closed without saving); [savedAt] is in local time where the engine binding gives it. */
data class RecoveryCopy(val id: String, val name: String, val savedAt: String)

/** What `file.recover` reports: whether recovery runs, whether a job is under way, the copies, retained save backups, and the engine's complaint if any. */
data class RecoveryState(
    val enabled: Boolean,
    val busy: Boolean,
    val copies: List<RecoveryCopy>,
    val error: String?,
    val retainedBackupCount: Int = 0,
) {
    companion object { val NONE = RecoveryState(false, false, emptyList(), null, 0) }
}

fun parseRecoveryState(r: JsonElement?): RecoveryState {
    val o = r as? JsonObject ?: return RecoveryState.NONE
    fun str(e: JsonObject, k: String) = (e[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    val copies = (o["documents"] as? JsonArray).orEmpty().mapNotNull { e ->
        val d = e as? JsonObject ?: return@mapNotNull null
        RecoveryCopy(str(d, "id") ?: return@mapNotNull null, str(d, "name")?.ifBlank { null } ?: tr("Untitled"), (str(d, "when") ?: str(d, "savedAt")).orEmpty())
    }
    return RecoveryState(
        (o["enabled"] as? JsonPrimitive)?.booleanOrNull == true,
        (o["busy"] as? JsonPrimitive)?.booleanOrNull == true,
        copies,
        str(o, "error"),
        (o["retainedBackupCount"] as? JsonPrimitive)?.intOrNull?.coerceAtLeast(0) ?: 0,
    )
}

/** An ISO-8601 time as "2026-11-23 10:44", in the zone it is written in (the engine binding gives the local time); anything else as it came. */
fun savedAtLabel(savedAt: String): String {
    val m = Regex("""^(\d{4}-\d{2}-\d{2})[T ](\d{2}:\d{2})""").find(savedAt) ?: return savedAt
    return "${m.groupValues[1]} ${m.groupValues[2]}"
}

/** The copies, each with Restore and Discard. */
@Composable
fun RecoveryList(
    copies: List<RecoveryCopy>,
    onRestore: (RecoveryCopy) -> Unit,
    onDiscard: (RecoveryCopy) -> Unit,
    modifier: Modifier = Modifier,
    canRestore: Boolean = true,
) {
    Column(modifier.fillMaxWidth()) {
        for (c in copies) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (c.savedAt.isNotEmpty()) Text(trf("Kept {when}", "when" to savedAtLabel(c.savedAt)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { onRestore(c) }, enabled = canRestore) { Text(tr("Restore")) }
                TextButton(onClick = { onDiscard(c) }) { Text(tr("Discard")) }
            }
            HorizontalDivider()
        }
    }
}

/** File › Recover Unsaved Documents. */
@Composable
fun RecoveryDialog(
    state: RecoveryState,
    onRestore: (RecoveryCopy) -> Unit,
    onDiscard: (RecoveryCopy) -> Unit,
    /** Why nothing can be restored just now; null when it can. */
    restoreWaits: String? = null,
    onReclaimBackups: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var confirmReclaim by remember { mutableStateOf(false) }
    if (confirmReclaim && state.retainedBackupCount > 0 && onReclaimBackups != null) {
        AlertDialog(
            onDismissRequest = { confirmReclaim = false },
            title = { Text(tr("Reclaim temporary save backups")) },
            text = {
                Text(
                    trn(
                        state.retainedBackupCount,
                        "{n} previous version kept beside your documents will be deleted permanently. The saved documents themselves are not touched.",
                        "{n} previous versions kept beside your documents will be deleted permanently. The saved documents themselves are not touched.",
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmReclaim = false; onReclaimBackups() }) { Text(tr("Reclaim")) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReclaim = false }) { Text(tr("Cancel")) }
            },
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Recover unsaved documents")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    !state.enabled -> Text(tr("Recovery is not running on this device, so no copies are kept."))
                    state.copies.isEmpty() -> Text(tr("There are no unsaved documents to recover."))
                    else -> {
                        Text(tr("Restore opens a copy as a new, unsaved document; Save As keeps it. Discard deletes the copy for good."), style = MaterialTheme.typography.bodySmall)
                        restoreWaits?.let { Text(it, Modifier.announces(), color = MaterialTheme.colorScheme.error) }
                        RecoveryList(state.copies, onRestore, onDiscard, canRestore = restoreWaits == null)
                    }
                }
                if (state.retainedBackupCount > 0 && onReclaimBackups != null) {
                    TextButton(onClick = { confirmReclaim = true }, enabled = !state.busy) {
                        Text(trf("Reclaim temporary save backups ({count})", "count" to state.retainedBackupCount))
                    }
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Close")) } },
    )
}
