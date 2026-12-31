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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
internal data class CommentCard(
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
internal class CommentThread(val root: CommentCard, val replies: List<CommentCard>) {
    /** The comment that starts the thread, then its replies. */
    val cards get() = listOf(root) + replies
}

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

/** The most parents a comment's thread is followed through, so a cycle in malformed data can't loop forever. */
private const val MAX_REPLY_DEPTH = 1000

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
        while (guard++ < MAX_REPLY_DEPTH) cur = cur.parent?.let { byId[it] } ?: return cur
        return cur
    }
    val groups = LinkedHashMap<Int, MutableList<CommentCard>>()
    for (c in cards) {
        val root = rootOf(c)
        if (root.id == c.id) groups.getOrPut(c.id) { mutableListOf() } else groups.getOrPut(root.id) { mutableListOf() }.add(c)
    }
    return groups.mapNotNull { (id, replies) -> byId[id]?.let { CommentThread(it, replies) } }
}

/**
 * What to tell the person after deleting many comments at once ([result] is `review.deleteComment`'s answer, which
 * lists every comment and reply that went): how many, or that there were none to delete.
 */
internal fun deletedSummary(result: JsonElement?, resolvedOnly: Boolean): String {
    val n = ((result as? JsonObject)?.get("deleted") as? JsonArray)?.size ?: 0
    return when {
        n > 0 -> trn(n, "{n} comment deleted", "{n} comments deleted")
        resolvedOnly -> tr("There are no resolved comments to delete.")
        else -> tr("There are no comments to delete.")
    }
}

/**
 * What to say after [command] ran with [params] and answered [result]: how many comments went, when it deleted many at
 * once (`review.deleteComment` with `resolved` or `all`); null for anything else.
 */
internal fun deletedManySummary(command: String, params: JsonObject, result: JsonElement?): String? {
    fun on(key: String) = (params[key] as? JsonPrimitive)?.booleanOrNull == true
    if (command != "review.deleteComment" || !(on("resolved") || on("all"))) return null
    return deletedSummary(result, resolvedOnly = on("resolved"))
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
    for (c in thread.cards) {
        val edit = edits[c.id] ?: continue
        if (edit != c.text) add(editStep(c, edit))
    }
    reply?.trim()?.takeIf { it.isNotEmpty() }?.let { add(replyStep(thread, it)) }
    add(resolveStep(thread, true))
}

/** Save [text] as [c]'s. */
internal fun editStep(c: CommentCard, text: String) = DialogStep("review.editComment", buildJsonObject { put("id", c.id); put("text", text) })

/** Post [text] as a reply in [thread]. */
internal fun replyStep(thread: CommentThread, text: String) = DialogStep("review.reply", buildJsonObject { put("id", thread.root.id); put("text", text) })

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

    // Where the keyboard goes when the thread it was in leaves the list (resolved while resolved ones are hidden).
    val filterFocus = remember { FocusRequester() }

    // Runs [steps] in order, stopping at the first that fails so a reply that wasn't posted never leaves its thread
    // resolved; then refreshes the list. [done] runs and [announce] is read out only when every step ran. The status
    // is cleared first, so the same message twice is read twice and an old one never stands under a later action.
    fun runSteps(steps: List<DialogStep>, announce: String = "", done: () -> Unit = {}) = scope.launch {
        status = ""
        val failed = steps.firstNotNullOfOrNull { step -> run(step.command, step.params).exceptionOrNull() }
        if (failed == null) { error = ""; status = announce; done() } else error = failed.message ?: tr("Failed")
        reload()
    }

    fun act(cmd: String, params: JsonObject, then: () -> Unit = {}) = runSteps(listOf(DialogStep(cmd, params)), done = then)

    // Delete All Resolved Comments (#104): one command, so one undo step; the status says how many went.
    fun deleteResolved() = scope.launch {
        status = ""
        run("review.deleteComment", buildJsonObject { put("resolved", true) })
            .fold({ error = ""; status = deletedSummary(it, resolvedOnly = true) }, { error = it.message ?: tr("Failed") })
        reload()
        // The button went with the resolved comments: the keyboard goes to the Resolved filter beside the title.
        if (threads.none { it.root.resolved }) filterFocus.requestFocus()
    }

    // Resolving or reopening [t]; with resolved threads hidden, a resolved one leaves the list, so the keyboard moves
    // to the Resolved filter beside the title instead of being lost.
    fun setResolved(t: CommentThread, steps: List<DialogStep>, done: () -> Unit) {
        val resolving = !t.root.resolved
        runSteps(steps, if (resolving) tr("Comment resolved") else tr("Comment reopened")) {
            done()
            if (resolving && !showResolved) filterFocus.requestFocus()
        }
    }

    Surface(tonalElevation = 2.dp, modifier = modifier) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Comments"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                FilterChip(showResolved, { showResolved = !showResolved }, label = { Text(tr("Resolved")) }, modifier = Modifier.focusRequester(filterFocus))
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
            // Shown with the resolved comments it would delete.
            if (showResolved && threads.any { it.root.resolved }) TextButton(onClick = { deleteResolved() }) { Text(tr("Delete resolved")) }
            val shown = threads.filter { showResolved || !it.root.resolved }
            if (shown.isEmpty()) {
                Text(if (threads.isEmpty()) tr("No comments yet. Select some text and choose New Comment.") else tr("All comments are resolved."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { it.root.id }) { t ->
                    ThreadCard(t, ::act) { steps, done -> setResolved(t, steps, done) }
                }
            }
        }
    }
}

@Composable
private fun ThreadCard(
    t: CommentThread,
    act: (String, JsonObject, () -> Unit) -> Unit,
    setResolved: (steps: List<DialogStep>, done: () -> Unit) -> Unit,
) {
    var replying by remember { mutableStateOf<String?>(null) }
    // Edits in progress in this thread, by comment id: resolving saves them first.
    var edits by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    val resolve = {
        if (t.root.resolved) setResolved(listOf(resolveStep(t, false))) {}
        else setResolved(resolveSteps(t, replying, edits)) { replying = null; edits = emptyMap() }
    }
    Surface(shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (c in t.cards) {
                Column(Modifier.padding(start = if (c.id == t.root.id) 0.dp else 12.dp)) {
                    CommentBody(
                        c, commentActions(c, t), edits[c.id], act, resolve,
                        setEdit = { text -> edits = if (text == null) edits - c.id else edits + (c.id to text) },
                    )
                }
            }
            val draft = replying
            if (draft != null) {
                OutlinedTextField(draft, { replying = it }, label = { Text(tr("Reply")) }, modifier = Modifier.fillMaxWidth(), minLines = 1)
                Row {
                    TextButton(enabled = draft.isNotBlank(), onClick = { replyStep(t, draft.trim()).let { act(it.command, it.params) { replying = null } } }) { Text(tr("Post")) }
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
            TextButton(onClick = { editStep(c, editing).let { act(it.command, it.params) { setEdit(null) } } }) { Text(tr("Save")) }
            TextButton(onClick = { setEdit(null) }) { Text(tr("Cancel")) }
        }
    } else {
        Text(c.text, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
            // Keyed so the Resolve button is the same button once it reads Reopen, and keeps the keyboard focus.
            for (a in actions) when (a) {
                CommentAction.GoTo -> c.anchor?.let { pos -> TextButton(onClick = { act("caret.set", buildJsonObject { put("pos", pos) }) {} }) { Text(tr("Go to")) } }
                CommentAction.Edit -> TextButton(onClick = { setEdit(c.text) }) { Text(tr("Edit")) }
                // One keyed button for both, so it is the same button once Resolve reads Reopen and keeps the keyboard.
                CommentAction.Resolve, CommentAction.Reopen -> key("resolve") {
                    TextButton(onClick = resolve) { Text(if (a == CommentAction.Resolve) tr("Resolve") else tr("Reopen")) }
                }
                CommentAction.Delete -> TextButton(onClick = { act("review.deleteComment", buildJsonObject { put("id", c.id) }) {} }) { Text(tr("Delete")) }
            }
        }
    }
}
