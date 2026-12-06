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
 * One side of Review › Changes, Accept or Reject, as Word draws it: a button that decides the change and moves to the
 * next ([next]), with a menu of that, the change alone ([one]) and every change ([all]). Fallbacks for the labels are
 * the engine's, used only if it has none.
 */
private class Decide(val next: String, val nextLabel: String, val one: String, val oneLabel: String, val all: String, val allLabel: String)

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

/** Review › Changes: the Accept and Reject split buttons, then Previous and Next Change. */
@Composable
internal fun ReviewGroup(group: String, env: RibbonEnv, items: List<RibbonItem>) {
    if (group !in REVIEW_GROUPS) return
    @Composable fun decide(d: Decide) {
        val nextLabel = env.label(d.next, d.nextLabel)
        SplitMenuButton(
            iconId = d.one,
            label = nextLabel,
            checked = false,
            disabledReason = env.reason(d.next),
            choices = listOf(MenuChoice(nextLabel, d.next), MenuChoice(tr(d.oneLabel), d.one), MenuChoice(env.label(d.all, d.allLabel), d.all)),
            onClick = { env.onRun(d.next) },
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
