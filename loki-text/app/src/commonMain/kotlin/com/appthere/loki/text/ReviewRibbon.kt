package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp

/** Review groups this app draws itself. */
internal val REVIEW_GROUPS = setOf("Changes")

/**
 * On the one-row ribbon of a tablet or phone, the commands that stay in a group's panel although they have an icon:
 * there the check and the cross are Accept (Reject) and Move to Next, as the split buttons are, and these are in the
 * panel as they are in those buttons' menus.
 */
internal val NARROW_PANEL_ONLY = setOf("review.accept", "review.reject", "review.acceptAll", "review.rejectAll")

/** The commands of Review › Changes the group draws itself; anything else the engine adds there goes in its More menu. */
private val CHANGES_PLACED = setOf(
    "review.acceptAndNext", "review.accept", "review.acceptAll",
    "review.rejectAndNext", "review.reject", "review.rejectAll",
    "review.previousChange", "review.nextChange",
)

/**
 * Review › Changes, as Word draws it: Accept and Reject are buttons with a menu. The button accepts (rejects) the change
 * and moves to the next; the menu has that, the change alone, and every change.
 */
@Composable
internal fun ReviewGroup(group: String, env: RibbonEnv, items: List<RibbonItem>) {
    if (group != "Changes") return
    @Composable fun decide(verb: String) {
        val next = "review.${verb}AndNext"
        val one = "review.$verb"
        val all = "review.${verb}All"
        val word = verb.replaceFirstChar { it.uppercase() }
        SplitMenuButton(
            iconId = one,
            label = env.label(next, "$word and Move to Next"),
            checked = false,
            disabledReason = env.reason(next),
            choices = listOf(
                MenuChoice(env.label(next, "$word and Move to Next"), next),
                MenuChoice(if (verb == "accept") tr("Accept This Change") else tr("Reject This Change"), one),
                MenuChoice(env.label(all, "$word All Changes"), all),
            ),
            onClick = { env.onRun(next) },
        ) { c -> env.onRun(c.command) }
    }
    val rest = items.filter { it.id !in CHANGES_PLACED }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        decide("accept")
        decide("reject")
        Column {
            Cmd(env, "review.previousChange", "Previous Change", ButtonSize.Labeled)
            Cmd(env, "review.nextChange", "Next Change", ButtonSize.Labeled)
            if (rest.isNotEmpty()) CommandMenu(rest, env.state, env.onRun) { open -> MoreLabeledButton(open) }
        }
    }
}
