package com.appthere.loki.kit

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.FlowColumn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Lucide

/**
 * A button that opens a menu of [items] by name, each with its tick, its shortcut and, when it can't
 * run, greyed. [icon] draws an item's icon before its name; items without one keep the space empty
 * when any item of the menu has one, so the names line up.
 */
@Composable
fun CommandMenuButton(
    label: String,
    items: List<RibbonItem>,
    disabled: Map<String, String>,
    on: Set<String>,
    onRun: (String) -> Unit,
    hasIcon: (id: String) -> Boolean = { false },
    icon: @Composable (id: String) -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(start = 8.dp, end = 2.dp), modifier = Modifier.height(36.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            Icon(Lucide.ChevronDown, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.widthIn(min = 240.dp)) {
            val iconColumn = items.any { hasIcon(it.id) }
            for (item in items) {
                val off = item.id in disabled
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !off) { open = false; onRun(item.id) }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (iconColumn) Box(Modifier.size(28.dp), contentAlignment = Alignment.CenterStart) { if (hasIcon(item.id)) icon(item.id) }
                    Text(
                        (if (item.id in on) "✓ " else "") + item.menuLabel,
                        style = MaterialTheme.typography.bodyMedium, color = if (off) MaterialTheme.colorScheme.outline else Color.Unspecified,
                        maxLines = 1, softWrap = false, modifier = Modifier.weight(1f),
                    )
                    if (item.shortcut.isNotEmpty()) {
                        Text(displayShortcut(item.shortcut), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 24.dp))
                    }
                }
            }
        }
    }
}

/**
 * The command bar every Craft front end can start from, at every window width: the tabs (an
 * engine's top-level menus, or its ribbon tabs), and under them ONE row that scrolls sideways. In
 * the row each group shows its commands that have an icon as buttons and the rest as a menu under
 * the group's name, so every command of the tab is in the row. [leading] is for the app's own
 * buttons (undo, the all-commands magnifier). An app replaces a group with real controls where it
 * has them; this is the floor.
 */
@Composable
fun CommandBar(
    tabs: List<RibbonTab>,
    disabled: Map<String, String>,
    on: Set<String>,
    /** Every command that is on or off, on or not: their buttons say which. */
    toggles: Set<String> = emptySet(),
    /** Has this command an icon? One with an icon and no value to ask for is a button. */
    hasIcon: (id: String) -> Boolean = { false },
    icon: @Composable (id: String) -> Unit = {},
    leading: @Composable () -> Unit = {},
    /**
     * A wide window (a tablet, a desktop): the whole tab at once, as Loki Text's ribbon shows it.
     * Each group is a frame with its name under it and every command of the group in it, as an
     * icon and its name (a command with no icon, its name alone), in columns of three; only a tab
     * wider than the window scrolls.
     */
    expanded: Boolean = false,
    onRun: (String) -> Unit,
) {
    if (tabs.isEmpty()) return
    var chosen by remember { mutableStateOf(tabs.first().name) }
    val tab = tabs.firstOrNull { it.name == chosen } ?: tabs.first()
    Column(Modifier.fillMaxWidth()) {
        ScrollableTabRow(selectedTabIndex = tabs.indexOf(tab).coerceAtLeast(0), edgePadding = 0.dp, divider = {}) {
            for (t in tabs) Tab(selected = t.name == tab.name, onClick = { chosen = t.name }) {
                Box(Modifier.height(40.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    Text(displayTab(t.name), style = MaterialTheme.typography.labelLarge, fontWeight = if (t.name == tab.name) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
        HorizontalDivider()
        if (expanded) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.height(GROUP_CONTENT + GROUP_NAME)) { Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) { leading() } }
                tab.groups.forEach { g ->
                    VerticalDivider(Modifier.height(GROUP_CONTENT + GROUP_NAME).padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                    RibbonGroupFrame(g, tab.name, disabled, on, hasIcon, icon, onRun)
                }
            }
            HorizontalDivider()
            return@Column
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            leading()
            tab.groups.forEach { g ->
                VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp))
                val buttons = g.items.filter { hasIcon(it.id) && !it.needsInput }
                val rest = g.items - buttons.toSet()
                for (item in buttons) CommandIconButton(item, disabled[item.id], item.id in on, icon, onRun, toggleable = item.id in toggles)
                // The menu keeps the group's name even beside its buttons: "More" would say nothing about what is in it.
                if (rest.isNotEmpty()) CommandMenuButton(g.name.ifEmpty { tab.name }, rest, disabled, on, onRun, hasIcon, icon)
            }
        }
        HorizontalDivider()
    }
}

/**
 * A command as an icon button: its name, shortcut and (when it can't run) the reason in a tooltip,
 * as Loki Text's ribbon does, and drawn on when it is a toggle that is on.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommandIconButton(
    item: RibbonItem, disabledReason: String?, checked: Boolean, icon: @Composable (id: String) -> Unit, onRun: (String) -> Unit,
    /** Is it a toggle? Then it says whether it is on or off. */
    toggleable: Boolean = false,
) {
    val tip = if (item.shortcut.isEmpty()) item.label else "${item.label}  (${displayShortcut(item.shortcut)})"
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(if (disabledReason == null) tip else "$tip — $disabledReason") } },
        state = rememberTooltipState(),
    ) {
        IconButton(
            onClick = { onRun(item.id) }, enabled = disabledReason == null,
            // The icon says nothing, and the tooltip that does isn't part of the button.
            modifier = Modifier.size(36.dp).semantics {
                contentDescription = item.label
                if (toggleable) toggleableState = ToggleableState(checked)
            },
            colors = if (checked) IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else IconButtonDefaults.iconButtonColors(),
        ) { icon(item.id) }
    }
}

/** Height of a group's buttons: three rows. */
private val GROUP_CONTENT = 90.dp
/** Room for a group's name under its buttons. */
private val GROUP_NAME = 18.dp

/** One group of an expanded ribbon: its commands in columns of three, its name underneath. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RibbonGroupFrame(
    group: RibbonGroup, tabName: String, disabled: Map<String, String>, on: Set<String>,
    hasIcon: (String) -> Boolean, icon: @Composable (String) -> Unit, onRun: (String) -> Unit,
) {
    Column(Modifier.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FlowColumn(Modifier.height(GROUP_CONTENT), maxItemsInEachColumn = 3, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (item in group.items) RibbonLabelButton(item, disabled[item.id], item.id in on, hasIcon(item.id), icon, onRun)
        }
        Text(group.name.ifEmpty { displayTab(tabName) }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.height(GROUP_NAME))
    }
}

/**
 * A command as a small button with its name: its icon first when it has one. The tooltip says its
 * shortcut and, when it can't run, why; a toggle that is on is drawn on.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RibbonLabelButton(item: RibbonItem, disabledReason: String?, checked: Boolean, hasIcon: Boolean, icon: @Composable (String) -> Unit, onRun: (String) -> Unit) {
    val tip = if (item.shortcut.isEmpty()) item.label else "${item.label}  (${displayShortcut(item.shortcut)})"
    val enabled = disabledReason == null
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(if (enabled) tip else "$tip — $disabledReason") } },
        state = rememberTooltipState(),
    ) {
        Row(
            Modifier.height(30.dp).clip(RoundedCornerShape(6.dp))
                .background(if (checked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                .clickable(enabled = enabled) { onRun(item.id) }.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasIcon) Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { icon(item.id) }
            Text(
                item.menuLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false,
                color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(start = if (hasIcon) 6.dp else 0.dp),
            )
        }
    }
}
