package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** One comment or reply from `review.comments`. [parent] is null for a comment that starts a thread. */
internal class CommentCard(
    val id: Int,
    val parent: Int?,
    val author: String,
    val date: String,
    val resolved: Boolean,
    val text: String,
    /** A `Pos` to hand to `caret.set`, or null when the comment isn't anchored (a reply). */
    val anchor: JsonObject?,
)

/** A comment and the replies to it, oldest first. */
internal class CommentThread(val root: CommentCard, val replies: List<CommentCard>)

private fun JsonElement?.str() = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull.orEmpty()

internal fun parseComments(list: JsonElement?): List<CommentCard> = (list as? JsonArray).orEmpty().mapNotNull { e ->
    val o = e as? JsonObject ?: return@mapNotNull null
    CommentCard(
        id = (o["id"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null,
        parent = (o["parent"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull,
        author = o["author"].str(),
        date = o["date"].str(),
        resolved = (o["resolved"] as? JsonPrimitive)?.booleanOrNull == true,
        text = o["text"].str(),
        anchor = o["anchor"] as? JsonObject,
    )
}

/**
 * Comments grouped into threads in document order. A reply to a reply joins the thread of the
 * comment at its root; a reply whose parent is missing becomes a thread of its own.
 */
internal fun commentThreads(cards: List<CommentCard>): List<CommentThread> {
    val byId = cards.associateBy { it.id }
    fun rootOf(c: CommentCard): CommentCard {
        var cur = c
        var guard = 0
        // A cycle in malformed data must not loop forever.
        while (guard++ < 1000) cur = cur.parent?.let { byId[it] } ?: return cur
        return cur
    }
    val groups = LinkedHashMap<Int, MutableList<CommentCard>>()
    for (c in cards) {
        val root = rootOf(c)
        if (root.id == c.id) groups.getOrPut(c.id) { mutableListOf() } else groups.getOrPut(root.id) { mutableListOf() }.add(c)
    }
    return groups.mapNotNull { (id, replies) -> byId[id]?.let { CommentThread(it, replies) } }
}

/** What a comment's row offers. */
internal enum class CommentAction { GoTo, Edit, Resolve, Reopen, Delete }

/**
 * The actions [c] offers in [thread]. A resolved thread is read-only, as upstream's comments are: its comment offers
 * Reopen and Delete and its replies Delete, none Edit. Go to, Resolve and Reopen belong to the thread's own comment.
 */
internal fun commentActions(c: CommentCard, thread: CommentThread): List<CommentAction> {
    val isRoot = c.id == thread.root.id
    val resolved = thread.root.resolved
    return buildList {
        if (isRoot && c.anchor != null) add(CommentAction.GoTo)
        if (!resolved) add(CommentAction.Edit)
        if (isRoot) add(if (resolved) CommentAction.Reopen else CommentAction.Resolve)
        add(CommentAction.Delete)
    }
}

/**
 * What resolving [thread] runs, in order, so nothing typed is lost: each edit in progress in the thread that changed
 * its comment ([edits], by comment id) is saved, a typed [reply] is posted, and then the thread is resolved.
 */
internal fun resolveSteps(thread: CommentThread, reply: String?, edits: Map<Int, String>): List<DialogStep> = buildList {
    for (c in listOf(thread.root) + thread.replies) {
        val edit = edits[c.id] ?: continue
        if (edit != c.text) add(DialogStep("review.editComment", buildJsonObject { put("id", c.id); put("text", edit) }))
    }
    reply?.trim()?.takeIf { it.isNotEmpty() }?.let { text -> add(DialogStep("review.reply", buildJsonObject { put("id", thread.root.id); put("text", text) })) }
    add(resolveStep(thread, true))
}

/** Resolve ([resolved]) or reopen [thread], said outright: left out, the engine toggles, which a stale list could get wrong. */
internal fun resolveStep(thread: CommentThread, resolved: Boolean) =
    DialogStep("review.resolveComment", buildJsonObject { put("id", thread.root.id); put("value", resolved) })

/** `2026-11-08T14:30:07Z` as `2026-11-08 14:30 UTC`; anything else as given. */
internal fun commentDate(iso: String): String {
    val m = Regex("""^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})""").find(iso) ?: return iso
    return "${m.groupValues[1]} ${m.groupValues[2]}" + if (iso.endsWith("Z")) " UTC" else ""
}

/**
 * The Comments pane: every comment with its replies, with Go to, Reply, Edit, Resolve and Delete,
 * and a New Comment box. [run] calls an engine command. [revision] changes with every edit.
 */
@Composable
internal fun CommentsPane(
    revision: Int,
    run: suspend (String, JsonObject) -> Result<JsonElement?>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var threads by remember { mutableStateOf<List<CommentThread>>(emptyList()) }
    var showResolved by remember { mutableStateOf(true) }
    var newText by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf("") }
    // What the last thread change did, read out by a screen reader as it changes (rule 21).
    var status by remember { mutableStateOf("") }

    suspend fun reload() {
        run("review.comments", JsonObject(emptyMap())).onSuccess { threads = commentThreads(parseComments(it)) }
    }
    LaunchedEffect(revision) { delay(150); reload() }

    // Runs a command, shows why it failed, and refreshes the list either way.
    fun act(cmd: String, params: JsonObject, then: () -> Unit = {}) = scope.launch {
        run(cmd, params).fold({ error = ""; then() }, { error = it.message ?: tr("Failed") })
        reload()
    }

    // Runs [steps] in order, stopping at the first that fails so a reply that wasn't posted never leaves its thread
    // resolved; [done] runs and [said] is announced only when every step ran.
    fun actAll(steps: List<DialogStep>, said: String, done: () -> Unit) = scope.launch {
        val failed = steps.firstNotNullOfOrNull { step -> run(step.command, step.params).exceptionOrNull() }
        if (failed == null) { error = ""; status = said; done() } else error = failed.message ?: tr("Failed")
        reload()
    }

    Surface(tonalElevation = 2.dp, modifier = modifier) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Comments"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                FilterChip(showResolved, { showResolved = !showResolved }, label = { Text(tr("Resolved")) })
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) { Icon(Lucide.X, contentDescription = tr("Close comments pane"), modifier = Modifier.size(18.dp)) }
            }
            val draft = newText
            if (draft == null) {
                Button(onClick = { newText = "" }) { Text(tr("New Comment")) }
            } else {
                OutlinedTextField(draft, { newText = it }, label = { Text(tr("Comment on the selection")) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(enabled = draft.isNotBlank(), onClick = { act("review.newComment", buildJsonObject { put("text", draft.trim()) }) { newText = null } }) { Text(tr("Post")) }
                    TextButton(onClick = { newText = null }) { Text(tr("Cancel")) }
                }
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium, modifier = Modifier.announces())
            else if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.labelMedium, modifier = Modifier.announces())
            val shown = threads.filter { showResolved || !it.root.resolved }
            if (shown.isEmpty()) {
                Text(if (threads.isEmpty()) tr("No comments yet. Select some text and choose New Comment.") else tr("All comments are resolved."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { it.root.id }) { t ->
                    ThreadCard(t, ::act, ::actAll)
                }
            }
        }
    }
}

@Composable
private fun ThreadCard(
    t: CommentThread,
    act: (String, JsonObject, () -> Unit) -> Unit,
    actAll: (List<DialogStep>, String, () -> Unit) -> Unit,
) {
    var replying by remember { mutableStateOf<String?>(null) }
    // Edits in progress in this thread, by comment id: resolving saves them first.
    var edits by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    val resolve = {
        if (t.root.resolved) actAll(listOf(resolveStep(t, false)), tr("Comment reopened")) {}
        else actAll(resolveSteps(t, replying, edits), tr("Comment resolved")) { replying = null; edits = emptyMap() }
    }
    Surface(shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (c in listOf(t.root) + t.replies) {
                Column(Modifier.padding(start = if (c.id == t.root.id) 0.dp else 12.dp)) {
                    CommentBody(
                        c, commentActions(c, t), edits[c.id], act, resolve,
                        setEdit = { text -> edits = if (text == null) edits - c.id else edits + (c.id to text) },
                    )
                }
            }
            val draft = replying
            if (t.root.resolved) {
                // Read-only: Reopen first to reply.
            } else if (draft != null) {
                OutlinedTextField(draft, { replying = it }, label = { Text(tr("Reply")) }, modifier = Modifier.fillMaxWidth(), minLines = 1)
                Row {
                    TextButton(enabled = draft.isNotBlank(), onClick = { act("review.reply", buildJsonObject { put("id", t.root.id); put("text", draft.trim()) }) { replying = null } }) { Text(tr("Post")) }
                    TextButton(onClick = { replying = null }) { Text(tr("Cancel")) }
                }
            } else {
                TextButton(onClick = { replying = "" }) { Text(tr("Reply")) }
            }
        }
    }
}

@Composable
private fun CommentBody(
    c: CommentCard,
    actions: List<CommentAction>,
    editing: String?,
    act: (String, JsonObject, () -> Unit) -> Unit,
    resolve: () -> Unit,
    setEdit: (String?) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(c.author, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Text(commentDate(c.date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        if (c.resolved) Text(tr("Resolved"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
    }
    if (editing != null && CommentAction.Edit in actions) {
        OutlinedTextField(editing, { setEdit(it) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        Row {
            TextButton(onClick = { act("review.editComment", buildJsonObject { put("id", c.id); put("text", editing) }) { setEdit(null) } }) { Text(tr("Save")) }
            TextButton(onClick = { setEdit(null) }) { Text(tr("Cancel")) }
        }
    } else {
        Text(c.text, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
            // Keyed so the Resolve button is the same button once it reads Reopen, and keeps the keyboard focus.
            for (a in actions) key(if (a == CommentAction.Reopen) CommentAction.Resolve else a) {
                when (a) {
                    CommentAction.GoTo -> c.anchor?.let { pos -> TextButton(onClick = { act("caret.set", buildJsonObject { put("pos", pos) }) {} }) { Text(tr("Go to")) } }
                    CommentAction.Edit -> TextButton(onClick = { setEdit(c.text) }) { Text(tr("Edit")) }
                    CommentAction.Resolve, CommentAction.Reopen ->
                        TextButton(onClick = resolve) { Text(if (a == CommentAction.Resolve) tr("Resolve") else tr("Reopen")) }
                    CommentAction.Delete -> TextButton(onClick = { act("review.deleteComment", buildJsonObject { put("id", c.id) }) {} }) { Text(tr("Delete")) }
                }
            }
        }
    }
}
