package com.appthere.loki.text

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.appthere.loki.kit.CommandInfo
import com.appthere.loki.kit.SheetDialog
import com.appthere.loki.kit.announces
import com.appthere.loki.kit.tr
import com.appthere.loki.kit.trf
import com.composables.icons.lucide.GripVertical
import com.composables.icons.lucide.Lucide
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/** Something the Customize Ribbon tree can have selected: a tab, a custom group or command, or the Quick Access Toolbar and its commands. */
internal sealed interface RibbonNode {
    data class Tab(val tab: String) : RibbonNode
    data class Group(val tab: String, val group: String) : RibbonNode
    data class Command(val tab: String, val group: String, val id: String) : RibbonNode
    data object Toolbar : RibbonNode
    data class ToolbarCommand(val id: String) : RibbonNode
}

/** The tab [node] is on, or null for the toolbar. */
internal fun tabOf(node: RibbonNode?): String? = when (node) {
    is RibbonNode.Tab -> node.tab
    is RibbonNode.Group -> node.tab
    is RibbonNode.Command -> node.tab
    else -> null
}

/** [node] and the others it can be reordered among, in order; empty for the toolbar itself. */
internal fun siblingsOf(layout: RibbonLayout, node: RibbonNode): List<RibbonNode> {
    fun tab(name: String) = layout.tabs.firstOrNull { it.name == name }
    return when (node) {
        is RibbonNode.Tab -> layout.tabs.map { RibbonNode.Tab(it.name) }
        is RibbonNode.Group -> tab(node.tab)?.groups.orEmpty().map { RibbonNode.Group(node.tab, it.first) }
        is RibbonNode.Command -> tab(node.tab)?.groups?.firstOrNull { it.first == node.group }?.second.orEmpty()
            .map { RibbonNode.Command(node.tab, node.group, it) }
        RibbonNode.Toolbar -> emptyList()
        is RibbonNode.ToolbarCommand -> layout.qat.map { RibbonNode.ToolbarCommand(it) }
    }
}

/** Whether [node] can move [by] places and still be on the list. */
internal fun canMove(layout: RibbonLayout, node: RibbonNode, by: Int): Boolean {
    val siblings = siblingsOf(layout, node)
    val i = siblings.indexOf(node)
    return by != 0 && i >= 0 && i + by in siblings.indices
}

private fun JsonObject.Companion.of(name: String, fields: Map<String, String?>, by: Int? = null) = buildJsonObject {
    put(name, buildJsonObject {
        for ((k, v) in fields) if (v != null) put(k, v)
        if (by != null) put("by", by)
    })
}

private fun nodeFields(node: RibbonNode): Map<String, String?> = when (node) {
    is RibbonNode.Tab -> mapOf("tab" to node.tab)
    is RibbonNode.Group -> mapOf("tab" to node.tab, "group" to node.group)
    is RibbonNode.Command -> mapOf("tab" to node.tab, "group" to node.group, "command" to node.id)
    is RibbonNode.ToolbarCommand -> mapOf("command" to node.id)
    RibbonNode.Toolbar -> emptyMap()
}

/** The `tools.customizeRibbon` arguments that move [node] [by] places among its siblings. */
internal fun ribbonMove(node: RibbonNode, by: Int): JsonObject =
    JsonObject.of(if (node is RibbonNode.ToolbarCommand) "qatMove" else "move", nodeFields(node), by)

/** The arguments that take [node] away, or null when it can't be (a built-in tab can only be hidden). */
internal fun ribbonRemove(layout: RibbonLayout, node: RibbonNode): JsonObject? = when (node) {
    RibbonNode.Toolbar -> null
    is RibbonNode.ToolbarCommand -> buildJsonObject { put("qatRemove", node.id) }
    is RibbonNode.Tab -> if (layout.tabs.any { it.name == node.tab && it.custom }) JsonObject.of("remove", nodeFields(node)) else null
    else -> JsonObject.of("remove", nodeFields(node))
}

/**
 * The arguments that add command [id] where [node] says: into the selected group (after the selected command), or onto
 * the Quick Access Toolbar. Null when a tab or nothing is selected: commands go in groups.
 */
internal fun ribbonAdd(node: RibbonNode?, id: String): JsonObject? = when (node) {
    is RibbonNode.Group -> JsonObject.of("add", mapOf("tab" to node.tab, "group" to node.group, "command" to id))
    is RibbonNode.Command -> JsonObject.of("add", mapOf("tab" to node.tab, "group" to node.group, "command" to id, "after" to node.id))
    RibbonNode.Toolbar, is RibbonNode.ToolbarCommand -> buildJsonObject { put("qatAdd", id) }
    is RibbonNode.Tab, null -> null
}

/** Whether [node] has a name the person can change: their own tabs, and their groups. */
internal fun canRename(layout: RibbonLayout, node: RibbonNode?): Boolean = when (node) {
    is RibbonNode.Tab -> layout.tabs.any { it.name == node.tab && it.custom }
    is RibbonNode.Group -> true
    else -> false
}

internal fun ribbonRename(node: RibbonNode, to: String): JsonObject = JsonObject.of("rename", nodeFields(node) + ("to" to to))

internal fun ribbonNewTab(after: String?): JsonObject = JsonObject.of("newTab", mapOf("after" to after))

internal fun ribbonNewGroup(tab: String): JsonObject = JsonObject.of("newGroup", mapOf("tab" to tab))

/**
 * How many places a row dragged to [draggedTo] moves: [centers] are the middles of the rows it is ordered among, top
 * to bottom, and it was the one at [from]. It lands after every other row whose middle it has passed.
 */
internal fun dragSteps(centers: List<Float>, from: Int, draggedTo: Float): Int =
    centers.indices.count { it != from && centers[it] < draggedTo } - from

/** Every command [query] finds, or all of them by name when it is blank. */
internal fun commandChoices(catalog: Collection<CommandInfo>, query: String): List<CommandInfo> =
    if (query.isBlank()) catalog.sortedWith(compareBy({ it.label.lowercase() }, { it.location }))
    else findCommands(catalog, query, Int.MAX_VALUE)

/**
 * Customize Ribbon: the commands on one side; on the other the ribbon's tabs, the person's groups and their commands,
 * and the Quick Access Toolbar. Rows are reordered by dragging their handle or with Move up and Move down. [run] sends
 * `tools.customizeRibbon` arguments and returns what it answered (which holds the new layout), or why it failed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RibbonDialog(
    start: RibbonLayout,
    catalog: Map<String, CommandInfo>,
    run: suspend (JsonObject) -> Result<JsonElement>,
    launch: (suspend () -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    var layout by remember { mutableStateOf(start) }
    var selected by remember { mutableStateOf<RibbonNode?>(null) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var renameTo by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }

    fun label(id: String) = catalog[id]?.label ?: id
    fun nameOf(node: RibbonNode) = when (node) {
        is RibbonNode.Tab -> node.tab
        is RibbonNode.Group -> node.group
        is RibbonNode.Command -> label(node.id)
        RibbonNode.Toolbar -> tr("Quick Access Toolbar")
        is RibbonNode.ToolbarCommand -> label(node.id)
    }
    fun select(node: RibbonNode?) { selected = node; renameTo = null }
    fun send(params: JsonObject, done: String, after: (JsonObject?) -> Unit = {}) = launch {
        run(params).onSuccess { r ->
            parseRibbonLayout(r)?.let { layout = it }
            error = null
            message = done
            after(r as? JsonObject)
        }.onFailure { error = it.message; message = "" }
    }
    fun answered(r: JsonObject?, k: String) = (r?.get(k) as? JsonPrimitive)?.contentOrNull
    fun move(node: RibbonNode, by: Int) {
        if (canMove(layout, node, by)) send(ribbonMove(node, by), if (by < 0) trf("Moved {name} up", "name" to nameOf(node)) else trf("Moved {name} down", "name" to nameOf(node)))
    }

    // Where each row was last drawn, for finding what a drag passed. Not state: only a finished drag reads it.
    val middles = remember { HashMap<RibbonNode, Float>() }

    @Composable
    fun TreeRow(node: RibbonNode, text: String, indent: Int, hidden: Boolean = false, before: @Composable () -> Unit = {}) = key(node) {
        var dragged by remember { mutableStateOf(0f) }
        val isSelected = selected == node
        val drop by rememberUpdatedState { distance: Float ->
            val siblings = siblingsOf(layout, node)
            val centers = siblings.mapNotNull { middles[it] }
            val from = siblings.indexOf(node)
            if (from >= 0 && centers.size == siblings.size) move(node, dragSteps(centers, from, centers[from] + distance))
        }
        Row(
            Modifier.fillMaxWidth()
                .onGloballyPositioned { middles[node] = it.positionInRoot().y + it.size.height / 2f }
                .zIndex(if (dragged != 0f) 1f else 0f)
                .offset { IntOffset(0, dragged.roundToInt()) }
                .background(if (isSelected || dragged != 0f) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                .padding(start = (indent * 20).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            before()
            Text(
                if (hidden) trf("{name} (hidden)", "name" to text) else text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).selectable(isSelected) { select(node) }.padding(vertical = 8.dp, horizontal = 4.dp),
            )
            // Dragging is one way to reorder; Move up and Move down do the same by keyboard or touch.
            if (node != RibbonNode.Toolbar) Icon(
                Lucide.GripVertical, contentDescription = null,
                modifier = Modifier.testTag("drag:$text").size(32.dp).padding(6.dp).pointerInput(node) {
                    detectDragGestures(
                        onDragEnd = { val d = dragged; dragged = 0f; drop(d) },
                        onDragCancel = { dragged = 0f },
                    ) { change, amount -> change.consume(); dragged += amount.y }
                },
            )
        }
    }

    @Composable
    fun Commands(modifier: Modifier) = Column(modifier) {
        Text(tr("Commands"), style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(query, { query = it }, singleLine = true, label = { Text(tr("Find a command")) }, modifier = Modifier.fillMaxWidth())
        val choices = remember(catalog, query) { commandChoices(catalog.values, query) }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).border(1.dp, MaterialTheme.colorScheme.outline)) {
            items(choices, key = { it.id }) { c ->
                val isChosen = chosen == c.id
                Text(
                    "${c.label}  ·  ${c.location}", style = MaterialTheme.typography.bodyMedium,
                    color = if (isChosen) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                        .background(if (isChosen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                        .selectable(isChosen) { chosen = c.id }.padding(8.dp),
                )
            }
        }
        val add = chosen?.let { ribbonAdd(selected, it) }
        TextButton(
            onClick = {
                val id = chosen ?: return@TextButton
                val into = selected ?: return@TextButton
                send(add ?: return@TextButton, trf("Added {name}", "name" to label(id))) {
                    // The next command goes after this one.
                    if (into is RibbonNode.Command) select(RibbonNode.Command(into.tab, into.group, id))
                }
            },
            enabled = add != null,
        ) { Text(tr("Add")) }
        Text(tr("To add a command, select one of your groups or the Quick Access Toolbar."), style = MaterialTheme.typography.bodySmall)
    }

    @Composable
    fun Tree(modifier: Modifier) = Column(modifier) {
        Text(tr("Tabs and groups"), style = MaterialTheme.typography.titleSmall)
        Column(Modifier.fillMaxWidth().weight(1f).border(1.dp, MaterialTheme.colorScheme.outline).verticalScroll(rememberScrollState())) {
            for (t in layout.tabs) {
                TreeRow(RibbonNode.Tab(t.name), t.name, 0, t.hidden) {
                    Checkbox(
                        checked = !t.hidden,
                        onCheckedChange = { show -> send(buildJsonObject { put(if (show) "show" else "hide", t.name) }, if (show) trf("Showing {name}", "name" to t.name) else trf("Hid {name}", "name" to t.name)) },
                        modifier = Modifier.semantics { contentDescription = trf("Show {name}", "name" to t.name) },
                    )
                }
                for ((group, ids) in t.groups) {
                    TreeRow(RibbonNode.Group(t.name, group), group, 2)
                    for (id in ids) TreeRow(RibbonNode.Command(t.name, group, id), label(id), 3)
                }
            }
            HorizontalDivider()
            TreeRow(RibbonNode.Toolbar, tr("Quick Access Toolbar"), 0)
            for (id in layout.qat) TreeRow(RibbonNode.ToolbarCommand(id), label(id), 2)
        }
        val node = selected
        FlowRow {
            TextButton({ node?.let { move(it, -1) } }, enabled = node != null && canMove(layout, node, -1)) { Text(tr("Move up")) }
            TextButton({ node?.let { move(it, 1) } }, enabled = node != null && canMove(layout, node, 1)) { Text(tr("Move down")) }
            val remove = node?.let { ribbonRemove(layout, it) }
            TextButton({ if (node != null && remove != null) send(remove, trf("Removed {name}", "name" to nameOf(node))) { select(null) } }, enabled = remove != null) { Text(tr("Remove")) }
            TextButton({ node?.let { renameTo = nameOf(it) } }, enabled = canRename(layout, node)) { Text(tr("Rename")) }
            TextButton({
                send(ribbonNewTab(tabOf(node)), tr("Added a tab")) { r -> answered(r, "tab")?.let { select(RibbonNode.Tab(it)) } }
            }) { Text(tr("New tab")) }
            val tab = tabOf(node)
            TextButton({
                if (tab != null) send(ribbonNewGroup(tab), trf("Added a group to {tab}", "tab" to tab)) { r -> answered(r, "group")?.let { select(RibbonNode.Group(tab, it)) } }
            }, enabled = tab != null) { Text(tr("New group")) }
        }
        renameTo?.let { name ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { renameTo = it }, singleLine = true, label = { Text(tr("New name")) }, modifier = Modifier.weight(1f))
                TextButton({
                    val target = selected ?: return@TextButton
                    send(ribbonRename(target, name), trf("Renamed to {name}", "name" to name.trim())) { r ->
                        val to = answered(r, "name") ?: return@send
                        select(if (target is RibbonNode.Group) RibbonNode.Group(target.tab, to) else RibbonNode.Tab(to))
                    }
                }, enabled = name.isNotBlank()) { Text(tr("OK")) }
                TextButton({ renameTo = null }) { Text(tr("Cancel")) }
            }
        }
    }

    SheetDialog(
        tr("Customize ribbon"), tr("Tabs, your own groups, and the Quick Access Toolbar"), onDismiss,
        buttons = {
            TextButton({ send(buildJsonObject { put("reset", "ribbon") }, tr("The ribbon is reset")) { select(null) } }) { Text(tr("Reset ribbon")) }
            TextButton({ send(buildJsonObject { put("reset", "qat") }, tr("The toolbar is reset")) { select(null) } }) { Text(tr("Reset toolbar")) }
            TextButton(onClick = onDismiss) { Text(tr("Close")) }
        },
        maxWidth = 860,
    ) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp)) {
            BoxWithConstraints(Modifier.weight(1f, fill = false)) {
                // Side by side where there is room; one above the other on a phone, scrolling as one.
                if (maxWidth >= 600.dp) Row(Modifier.height(440.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Commands(Modifier.weight(1f))
                    Tree(Modifier.weight(1f))
                } else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Commands(Modifier.fillMaxWidth().height(320.dp))
                    Tree(Modifier.fillMaxWidth().height(420.dp))
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.announces()) }
            if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.announces())
        }
    }
}
