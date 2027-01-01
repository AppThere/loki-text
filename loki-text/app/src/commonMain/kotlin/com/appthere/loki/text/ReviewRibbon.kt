package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp

/** Review groups this app draws itself. */
internal val REVIEW_GROUPS = setOf("Comments", "Changes")

/**
 * One side of Review › Changes, Accept or Reject, as Word draws it: a button that decides the change and moves to the
 * next ([next]), with a menu of that, the change alone ([one]) and every change ([all]). The button shows [caption], as
 * Word's does; its name is still [next]'s. Fallbacks for the labels are the engine's, used only if it has none.
 */
private class Decide(val next: String, val nextLabel: String, val one: String, val oneLabel: String, val all: String, val allLabel: String) {
    /** Accept or Reject: the word that starts [nextLabel]. */
    val caption = nextLabel.substringBefore(' ')
}

private val ACCEPT = Decide("review.acceptAndNext", "Accept and Move to Next", "review.accept", "Accept This Change", "review.acceptAll", "Accept All Changes")
private val REJECT = Decide("review.rejectAndNext", "Reject and Move to Next", "review.reject", "Reject This Change", "review.rejectAll", "Reject All Changes")

/**
 * Commands of [tab] that the one-row ribbon of a tablet or phone leaves in their group's panel although they have an
 * icon: on Review, Accept and Reject on their own and for all changes, so the check and the cross there are Accept
 * (Reject) and Move to Next, as the split buttons are, and the rest are in the panel as they are in those menus.
 */
internal fun narrowPanelOnly(tab: String): Set<String> =
    if (tab == "Review") listOf(ACCEPT, REJECT).flatMapTo(mutableSetOf()) { listOf(it.one, it.all) } else emptySet()

/** The commands Review › Changes draws itself; anything else the engine adds there goes in its More menu. */
private val CHANGES_PLACED = listOf(ACCEPT, REJECT).flatMap { listOf(it.next, it.one, it.all) }.toSet() + setOf("review.previousChange", "review.nextChange")

/** Review groups: Comments and Changes. */
@Composable
internal fun ReviewGroup(group: String, env: RibbonEnv, items: List<RibbonItem>) {
    when (group) {
        "Comments" -> CommentsGroup(env, items)
        "Changes" -> ChangesGroup(env, items)
    }
}

/** The ways Review › Comments' Delete deletes: the comment at the caret, every resolved one, or every one. */
private val DELETE_CHOICES = listOf(
    "Delete" to JsonObject(emptyMap()),
    "Delete All Resolved Comments" to buildJsonObject { put("resolved", true) },
    "Delete All Comments in Document" to buildJsonObject { put("all", true) },
)

/**
 * Review › Comments: New Comment, and Delete as a button with a menu (#104): the button deletes the comment at the
 * caret; the menu adds every resolved comment, or every comment. The group's other commands keep their buttons, and
 * those without an icon a More menu.
 */
@Composable
private fun CommentsGroup(env: RibbonEnv, items: List<RibbonItem>) {
    var dialog by remember { mutableStateOf<InsertDialog?>(null) }
    dialog?.let { d -> InsertDialogView(d, { p -> dialog = null; env.onRunWith(d.command, p) }, { dialog = null }) }
    val placed = setOf("review.newComment", "review.deleteComment")
    val rest = items.filter { it.id !in placed }
    val buttons = rest.filter { hasRibbonIcon(it.id) && !it.needsInput }
    val more = rest - buttons.toSet()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        RibbonButton("review.newComment", env.label("review.newComment", "New Comment"), ButtonSize.Big, env.shortcut("review.newComment"), env.reason("review.newComment")) {
            dialog = InsertDialog.NewComment
        }
        Column {
            SplitMenuButton(
                iconId = "review.deleteComment",
                label = env.label("review.deleteComment", "Delete"),
                checked = false,
                disabledReason = env.reason("review.deleteComment"),
                choices = DELETE_CHOICES.map { (label, params) -> MenuChoice(tr(label), "review.deleteComment", params) },
                onClick = { env.onRun("review.deleteComment") },
                size = ButtonSize.Labeled,
            ) { c -> env.onRunWith(c.command, c.params) }
            for (item in buttons.take(2)) StatefulLabeledButton(item, env.state, env.onRun)
        }
        Column {
            for (item in buttons.drop(2)) StatefulLabeledButton(item, env.state, env.onRun)
            if (more.isNotEmpty()) CommandMenu(more, env.state, env.onRun) { open -> MoreLabeledButton(open) }
        }
    }
}

/** Review › Changes: the Accept and Reject split buttons, large and with their names, then Previous and Next Change. */
@Composable
private fun ChangesGroup(env: RibbonEnv, items: List<RibbonItem>) {
    @Composable fun decide(d: Decide) {
        val nextLabel = env.label(d.next, d.nextLabel)
        SplitMenuButton(
            iconId = d.one,
            label = nextLabel,
            checked = false,
            disabledReason = env.reason(d.next),
            choices = listOf(MenuChoice(nextLabel, d.next), MenuChoice(tr(d.oneLabel), d.one), MenuChoice(env.label(d.all, d.allLabel), d.all)),
            onClick = { env.onRun(d.next) },
            size = ButtonSize.Big,
            // The name that starts Accept and Move to Next, in the reader's language; the whole name when it doesn't.
            caption = tr(d.caption).takeIf { nextLabel.startsWith(it) } ?: nextLabel,
        ) { c -> env.onRun(c.command) }
    }
    val rest = items.filter { it.id !in CHANGES_PLACED }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        decide(ACCEPT)
        decide(REJECT)
        Column {
            Cmd(env, "review.previousChange", "Previous Change", ButtonSize.Labeled)
            Cmd(env, "review.nextChange", "Next Change", ButtonSize.Labeled)
            if (rest.isNotEmpty()) CommandMenu(rest, env.state, env.onRun) { open -> MoreLabeledButton(open) }
        }
    }
}
