package com.appthere.loki.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowDownRight
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.Lucide
import kotlinx.coroutines.launch

/** How much room the window gives the ribbon: a phone, a tablet, a desktop. */
enum class SizeClass { Compact, Medium, Expanded }

/**
 * What the engine says about its commands right now, as the ribbon's controls show it: those that can't run (with the
 * reason), the toggles that are on, and every command that is a toggle. From `loki.commandState`; an app's own state
 * type may carry more.
 */
interface RibbonCommandState {
    val disabled: Map<String, String>
    val on: Set<String>
    val toggles: Set<String>
}

/** A [RibbonCommandState] of just these sets. */
fun ribbonCommandState(disabled: Map<String, String>, on: Set<String>, toggles: Set<String>): RibbonCommandState =
    object : RibbonCommandState {
        override val disabled = disabled
        override val on = on
        override val toggles = toggles
    }

/**
 * What an app adds to the kit's [Ribbon]: which commands have icons, the groups it draws itself (font boxes, colour
 * buttons, galleries), the value controls beside a group's buttons, and each group's corner control. Every part but
 * [hasIcon] is optional.
 */
interface RibbonParts {
    /** Does [id] have an icon (and so appear as a button rather than only in its group's menu)? */
    fun hasIcon(id: String): Boolean

    /** Does the app draw this group itself, with [Group]? */
    fun drawsGroup(tab: String, group: String): Boolean = false

    /** The group [drawsGroup] names, drawn by the app: controls that take a value. */
    @Composable
    fun Group(tab: String, group: RibbonGroup) {}

    /** Does this group have value controls ([Extras]) beside its ordinary buttons? */
    fun hasExtras(tab: String, group: String): Boolean = false

    /** The value controls [hasExtras] names. */
    @Composable
    fun Extras(tab: String, group: String) {}

    /** The command the group's corner control runs (its dialog or pane), or null for none. */
    fun launcher(tab: String, group: String): String? = null

    /** Commands of [tab] that a narrow window leaves to their group's panel, though they have icons. */
    fun panelOnly(tab: String): Set<String> = emptySet()

    /** What a narrow window's row shows first for [tab], after the quick-access buttons (the font boxes on Home, say). */
    @Composable
    fun NarrowLead(tab: String, sizeClass: SizeClass) {}
}

/** Whether this gallery has items and sits in [group] of [tab]. */
private fun RibbonGallery.shownIn(tab: String, group: String) = this.tab == tab && this.group == group && items.isNotEmpty()

/**
 * A gallery on the ribbon, such as the Styles gallery: each item drawn as it looks ([chip]), in the group [group] of
 * [tab]. [items] are (id, name); [current] is the item to mark and keep in view, and [onPick] applies one.
 */
class RibbonGallery(
    val tab: String,
    val group: String,
    val items: List<Pair<String, String>>,
    val current: String?,
    val onPick: (String) -> Unit,
    /** Draws the item at this index of [items]; `current` marks it, `onClick` picks it. */
    val chip: @Composable (index: Int, current: Boolean, onClick: () -> Unit) -> Unit,
)

/** Height of the tab strip with a mouse or trackpad (a desktop window), close to a desktop app's. */
val TAB_HEIGHT_POINTER = 32.dp

/**
 * Height of the tab strip in phone and tablet windows, where fingers hit it. Below the 48 dp that
 * Material recommends, but above the 24 px floor of WCAG 2.2; the strip scrolls sideways, so a
 * miss costs a second tap, not a wrong command.
 */
val TAB_HEIGHT_TOUCH = 40.dp

/** The tab strip's height for a window of [sizeClass]. */
fun tabStripHeight(sizeClass: SizeClass) = if (sizeClass == SizeClass.Expanded) TAB_HEIGHT_POINTER else TAB_HEIGHT_TOUCH

/** Height of a group's content area: three rows of icon buttons. */
val GROUP_CONTENT_HEIGHT = 96.dp
/** Room for a group's name under its buttons. */
private val GROUP_NAME_HEIGHT = 16.dp

/** An icon button with a tooltip naming the command and its shortcut. Its icon is drawn by [LocalCommandIcon]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommandIconButton(
    id: String,
    label: String,
    shortcut: String,
    /** Why the command can't run now (greys the button and is shown in the tooltip); null when it can. */
    disabledReason: String? = null,
    /** A toggle that is on, drawn pressed. */
    checked: Boolean = false,
    /** Is it a toggle? Then it says whether it is on or off. */
    toggleable: Boolean = false,
    /** A keytip of its own (the Quick Access Toolbar's numbers); null to be given one with the open tab's controls. */
    keytip: String? = null,
    onClick: () -> Unit,
) {
    val name = if (shortcut.isEmpty()) label else "$label  (${displayShortcut(shortcut)})"
    val keytip = rememberKeytip(label, disabledReason == null, onClick, fixed = keytip)
    Box {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(if (disabledReason == null) name else "$name — $disabledReason") } },
        state = rememberTooltipState(),
    ) {
        IconButton(
            onClick = onClick,
            enabled = disabledReason == null,
            colors = IconButtonDefaults.iconButtonColors(containerColor = if (checked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
            // The icon says nothing, and the tooltip that does isn't part of the button.
            modifier = Modifier.size(32.dp).semantics {
                contentDescription = label
                if (toggleable) toggleableState = ToggleableState(checked)
            },
        ) { LocalCommandIcon.current(id, 18.dp) }
    }
    KeytipBadge(keytip)
    }
}

/** [CommandIconButton] for a ribbon item, with its state from [state]. */
@Composable
fun StatefulIconButton(item: RibbonItem, state: RibbonCommandState, onRun: (String) -> Unit) =
    CommandIconButton(item.id, item.label, item.shortcut, state.disabled[item.id], item.id in state.on, item.id in state.toggles) { onRun(item.id) }

/** A large button with the command's name under its icon, with its state from [state]. */
@Composable
fun StatefulBigButton(item: RibbonItem, state: RibbonCommandState, onRun: (String) -> Unit) =
    RibbonButton(item.id, item.label, ButtonSize.Big, item.shortcut, state.disabled[item.id], item.id in state.on, toggleable = item.id in state.toggles) { onRun(item.id) }

/** A small button with the command's name beside its icon. */
@Composable
fun StatefulLabeledButton(item: RibbonItem, state: RibbonCommandState, onRun: (String) -> Unit) =
    RibbonButton(item.id, item.label, ButtonSize.Labeled, item.shortcut, state.disabled[item.id], item.id in state.on, toggleable = item.id in state.toggles) { onRun(item.id) }

/** The "more commands" entry of a group, as a labelled button. */
@Composable
fun MoreLabeledButton(onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 6.dp), modifier = Modifier.height(28.dp)) {
        Icon(Lucide.Ellipsis, contentDescription = null, modifier = Modifier.size(16.dp))
        Text(kt("More"), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
    }
}

/** The "more commands" button that opens a group's menu. */
@Composable
private fun MoreButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(Lucide.Ellipsis, contentDescription = kt("More commands"), modifier = Modifier.size(18.dp))
    }
}

/** A button that opens a menu of commands; [keytip] is the button's name for keytips, null if [button] has its own. */
@Composable
fun CommandMenu(items: List<RibbonItem>, state: RibbonCommandState, onRun: (String) -> Unit, keytip: String? = "More", button: @Composable (onClick: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        if (keytip == null) button { open = true } else KeytipTarget(tr(keytip), { open = true }, opensMenu = true) { button { open = true } }
        KeytipDropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.widthIn(min = 240.dp)) {
            // Own rows rather than DropdownMenuItem, which caps an item at 280 dp and cuts long names.
            for (item in items) {
                val off = item.id in state.disabled
                KeytipTarget(item.menuLabel, { open = false; onRun(item.id) }, enabled = !off, badge = Alignment.CenterEnd) {
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !off) { open = false; onRun(item.id) }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            (if (item.id in state.on) "✓ " else "") + item.menuLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (off) MaterialTheme.colorScheme.outline else Color.Unspecified,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.weight(1f),
                        )
                        if (item.shortcut.isNotEmpty()) {
                            Text(
                                displayShortcut(item.shortcut),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(start = 24.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The short rule between a narrow ribbon's groups. */
@Composable
fun RibbonRule() = VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp))

/**
 * A group: its [content] with the [footer] row (the name, and the corner control) under it. The
 * footer is as wide as the group, whichever is wider, content or name, so the corner control sits
 * at the group's right edge. Content is centred over the footer when the name is the wider.
 */
@Composable
private fun GroupFrame(modifier: Modifier = Modifier, content: @Composable () -> Unit, footer: @Composable () -> Unit) {
    Layout(content = { Box { content() }; Box { footer() } }, modifier = modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val body = measurables[0].measure(loose)
        val foot = measurables[1]
        val width = maxOf(body.width, foot.maxIntrinsicWidth(Int.MAX_VALUE))
        val footPlaceable = foot.measure(Constraints.fixedWidth(width))
        layout(width, body.height + footPlaceable.height) {
            body.placeRelative((width - body.width) / 2, 0)
            footPlaceable.placeRelative(0, body.height)
        }
    }
}

/**
 * The ribbon's tab bar: white labels on [barColor], a white bar under the selected tab. At its end is the button that
 * collapses the ribbon to this bar and brings it back ([onCollapse]; null for no button). [leading] goes before the tabs:
 * the quick-access buttons while the ribbon is collapsed, so File and Undo stay at hand.
 */
@Composable
private fun RibbonTabRow(
    tabs: List<RibbonTab>,
    selectedIndex: Int,
    height: Dp,
    collapsed: Boolean,
    onCollapse: ((Boolean) -> Unit)?,
    leading: (@Composable () -> Unit)?,
    barColor: Color,
    onSelect: (Int) -> Unit,
) = Box {
    Row(Modifier.fillMaxWidth().background(barColor), verticalAlignment = Alignment.CenterVertically) {
    // On a patch of the controls' own colour: their icons and menus are made for it, not for the bar's.
    if (leading != null) Surface(color = MaterialTheme.colorScheme.background, shape = RoundedCornerShape(4.dp), modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { leading() }
    }
    ScrollableTabRow(
        modifier = Modifier.weight(1f),
        selectedTabIndex = selectedIndex,
        edgePadding = 0.dp,
        containerColor = barColor,
        contentColor = Color.White,
        indicator = { positions ->
            positions.getOrNull(selectedIndex)?.let { TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(it), height = 3.dp, color = Color.White) }
        },
        divider = {},
    ) {
        tabs.forEachIndexed { i, t ->
            // The content form of Tab has no built-in 48 dp minimum, so the height is ours to set.
            Tab(
                selected = i == selectedIndex,
                onClick = { onSelect(i) },
                selectedContentColor = Color.White,
                unselectedContentColor = Color.White.copy(alpha = 0.78f),
            ) {
                Box(Modifier.height(height).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(displayTab(t.name)), style = MaterialTheme.typography.labelLarge, fontWeight = if (i == selectedIndex) FontWeight.Bold else FontWeight.Medium)
                        // The tab's letters while keytips show them, beside its name: the strip is too low to hang them under it.
                        LocalKeytips.current?.takeIf { it.phase == KeytipPhase.Tabs }?.tabCodes?.get(t.name)?.let { code ->
                            Box(Modifier.padding(start = 4.dp)) { KeytipBadge(code, Alignment.Center) }
                        }
                    }
                }
            }
        }
    }
    if (onCollapse != null) {
        val label = if (collapsed) kt("Expand the ribbon") else kt("Collapse the ribbon")
        KeytipTarget(label, { onCollapse(!collapsed) }) {
            IconButton(onClick = { onCollapse(!collapsed) }, modifier = Modifier.size(height)) {
                Icon(if (collapsed) Lucide.ChevronDown else Lucide.ChevronUp, contentDescription = label, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
    }
    // A legacy menu sequence waiting for its next letter says what it is, as the desktop's hint does.
    LocalKeytips.current?.legacyPending?.takeIf { it.isNotEmpty() }?.let { typed ->
        Text(
            trf("Old menu keys: Alt, {keys}. Keep typing, or press Esc to cancel.", "keys" to typed.toList().joinToString(", ")),
            color = Color.White, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.CenterEnd).background(barColor).padding(horizontal = 8.dp),
        )
    }
}

/**
 * The full ribbon of a wide window, and a single scrolling row in a narrow one, with keytips throughout. [tabs] are
 * the tabs to show now (an app leaves out the contextual tabs the selection doesn't bring up); [parts] are what the
 * app draws itself. The selected tab is kept by name, so a contextual tab that goes with the selection falls back to
 * the first tab; [bringUp] names a tab to select as soon as it is given (null for none).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Ribbon(
    tabs: List<RibbonTab>,
    state: RibbonCommandState,
    onRun: (String) -> Unit,
    parts: RibbonParts,
    sizeClass: SizeClass = SizeClass.Expanded,
    /** Quick-access buttons; the full ribbon leaves them to the caller, the smaller ones put them in their row. */
    leading: @Composable () -> Unit = {},
    /** A gallery to draw in its group (the Styles gallery); null for none. */
    gallery: RibbonGallery? = null,
    /** The tab bar's colour; its labels are white. */
    barColor: Color = MaterialTheme.colorScheme.primary,
    bringUp: String? = null,
    /** Only the tab bar shows. */
    collapsed: Boolean = false,
    /** Collapses or expands the ribbon, from its button or by choosing a tab; null where it can't be collapsed. */
    onCollapse: ((Boolean) -> Unit)? = null,
) {
    val shown = tabs
    if (shown.isEmpty()) return
    // Selected by name: a contextual tab can vanish with the selection, which falls back to the first tab.
    var selectedName by remember { mutableStateOf(shown.first().name) }
    LaunchedEffect(bringUp) { if (bringUp != null) selectedName = bringUp }
    val tab = shown.firstOrNull { it.name == selectedName } ?: shown.first()
    // Choosing a tab of a collapsed ribbon is asking to see it.
    fun open(name: String) {
        selectedName = name
        if (collapsed) onCollapse?.invoke(false)
    }
    LocalKeytips.current?.let { k -> k.tabs = shown.map { it.name }; k.openTab = ::open }
    if (collapsed) {
        RibbonTabRow(shown, shown.indexOf(tab), tabStripHeight(sizeClass), true, onCollapse, leading, barColor) { i -> shown.getOrNull(i)?.let { open(it.name) } }
        return
    }
    if (sizeClass != SizeClass.Expanded) {
        SimpleRibbon(shown, tab, { selectedName = shown.getOrNull(it)?.name ?: selectedName }, onCollapse, gallery, onRun, state, leading, parts, sizeClass, barColor)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        // The row's own divider stops at the last tab; a divider of our own spans the whole width.
        RibbonTabRow(shown, shown.indexOf(tab), tabStripHeight(sizeClass), false, onCollapse, null, barColor) { selectedName = shown.getOrNull(it)?.name ?: selectedName }
        HorizontalDivider()
        ScrollRow(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            tab.groups.forEachIndexed { gi, g ->
                // A rule between neighbouring groups, as tall as a group's buttons plus its name.
                if (gi > 0) VerticalDivider(Modifier.height(GROUP_CONTENT_HEIGHT + GROUP_NAME_HEIGHT), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                val featured = g.items.filter { parts.hasIcon(it.id) && !it.needsInput }
                val rest = g.items - featured.toSet()
                val drawn = parts.drawsGroup(tab.name, g.name)
                GroupFrame(Modifier.padding(horizontal = 6.dp), content = {
                    // Every group's content gets the same height, so the names below line up.
                    Box(Modifier.height(GROUP_CONTENT_HEIGHT), contentAlignment = if (drawn) Alignment.Center else Alignment.TopCenter) {
                      // Controls that take a value sit beside the group's ordinary buttons.
                      val extras = parts.hasExtras(tab.name, g.name)
                      @Composable
                      fun Body() {
                        if (drawn) {
                            // Font and size boxes, colour buttons, a large Paste: controls that take a value.
                            parts.Group(tab.name, g)
                        } else if (gallery != null && gallery.shownIn(tab.name, g.name)) {
                            // The gallery: each item drawn as it looks. The rest of the group is a menu.
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // A grid that scrolls vertically, so every item is reachable. The current item is
                                // marked, and scrolled into view when it changes.
                                val current = gallery.current
                                val grid = rememberLazyGridState()
                                LaunchedEffect(current, gallery.items) {
                                    val at = gallery.items.indexOfFirst { it.first == current }
                                    if (at >= 0 && grid.layoutInfo.visibleItemsInfo.none { it.index == at }) grid.animateScrollToItem(at)
                                }
                                // By keytip the gallery opens as a menu, which has letters and scrolls by keys.
                                var menu by remember { mutableStateOf(false) }
                                Box {
                                    KeytipTarget(tr(gallery.group), { menu = true }, opensMenu = true) {
                                        LazyVerticalGrid(columns = GridCells.Fixed(4), state = grid, modifier = Modifier.width(80.dp * 4).height(GROUP_CONTENT_HEIGHT)) {
                                            itemsIndexed(gallery.items) { i, (id, _) -> gallery.chip(i, id == current) { gallery.onPick(id) } }
                                        }
                                    }
                                    GalleryMenu(menu, gallery) { menu = false }
                                }
                                CommandMenu(g.items, state, onRun, keytip = g.name.ifEmpty { tab.name }) { openMenu -> MoreButton(openMenu) }
                            }
                        } else if (featured.isEmpty() && g.items.size == 1) {
                            // A menu of one is pointless: the group is just that command's button.
                            val only = g.items.single()
                            KeytipTarget(only.menuLabel, { onRun(only.id) }, enabled = only.id !in state.disabled) {
                                TextButton(onClick = { onRun(only.id) }, enabled = only.id !in state.disabled, contentPadding = PaddingValues(horizontal = 10.dp)) {
                                    Text(only.menuLabel, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        } else if (featured.isEmpty()) {
                            // Nothing here has an icon yet: one button opens the group's commands by name.
                            CommandMenu(g.items, state, onRun, keytip = g.name.ifEmpty { tab.name }) { openMenu -> MoreButton(openMenu) }
                        } else if (featured.size <= 3 && rest.isEmpty()) {
                            // A few commands: large buttons, each with its name under the icon.
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                for (item in featured) StatefulBigButton(item, state, onRun)
                            }
                        } else {
                            // Many commands: columns of three, each with its name beside the icon.
                            Row(verticalAlignment = Alignment.Top) {
                                val cells = featured.size + (if (rest.isNotEmpty()) 1 else 0)
                                for (c in 0 until (cells + 2) / 3) {
                                    Column {
                                        for (i in c * 3 until minOf(c * 3 + 3, cells)) {
                                            if (i < featured.size) StatefulLabeledButton(featured[i], state, onRun)
                                            else CommandMenu(rest, state, onRun) { openMenu -> MoreLabeledButton(openMenu) }
                                        }
                                    }
                                }
                            }
                        }
                      }
                      if (extras) Row(verticalAlignment = Alignment.CenterVertically) { Body(); parts.Extras(tab.name, g.name) } else Body()
                    }
                }, footer = {
                    val launcher = parts.launcher(tab.name, g.name)
                    Box(Modifier.height(GROUP_NAME_HEIGHT)) {
                        // The room either side keeps the name clear of the corner control, so the group is never narrower than both.
                        Text(
                            tr(g.name.ifEmpty { displayTab(tab.name) }), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1,
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = if (launcher != null || drawn) GROUP_NAME_HEIGHT + 2.dp else 0.dp),
                        )
                        // A group the app draws shows its chosen controls; this lists every command of the group by name.
                        if (drawn && g.items.isNotEmpty()) {
                            Box(Modifier.align(Alignment.CenterStart)) {
                                CommandMenu(g.items, state, onRun, keytip = g.name.ifEmpty { tab.name }) { openMenu ->
                                    Icon(
                                        Lucide.Ellipsis, contentDescription = trf("All {group} commands", "group" to tr(g.name.ifEmpty { displayTab(tab.name) })), tint = MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(GROUP_NAME_HEIGHT).clickable(onClick = openMenu),
                                    )
                                }
                            }
                        }
                        // The corner control opens the group's own dialog or pane.
                        if (launcher != null) {
                            val why = state.disabled[launcher]
                            Box(Modifier.align(Alignment.CenterEnd)) {
                                KeytipTarget(trf("{name} options", "name" to tr(g.name)), { onRun(launcher) }, enabled = why == null) {
                                    Icon(
                                        Lucide.ArrowDownRight,
                                        contentDescription = trf("{group} options", "group" to tr(g.name)),
                                        tint = MaterialTheme.colorScheme.outline.copy(alpha = if (why == null) 1f else 0.4f),
                                        modifier = Modifier.size(GROUP_NAME_HEIGHT).clickable(enabled = why == null) { onRun(launcher) },
                                    )
                                }
                            }
                        }
                    }
                })
            }
        }
        HorizontalDivider()
    }
}

/** The gallery as a button, named after the current item, that opens a grid of every item. */
@Composable
private fun GalleryButton(gallery: RibbonGallery) {
    var open by remember { mutableStateOf(false) }
    // Names the current item, as the full gallery's marked chip does.
    val label = gallery.items.firstOrNull { it.first == gallery.current }?.second ?: gallery.group
    Box {
        // Named after the group for keytips whatever item it shows, so its letter stays put.
        KeytipTarget(tr(gallery.group), { open = true }, opensMenu = true) {
            TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        }
        GalleryMenu(open, gallery) { open = false }
    }
}

/** Every item of the gallery in a grid that drops down, each with a keytip while it is in view; picking one closes it. */
@Composable
private fun GalleryMenu(open: Boolean, gallery: RibbonGallery, onDismiss: () -> Unit) {
    KeytipDropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        val grid = rememberLazyGridState()
        KeytipPaging(grid) { grid.layoutInfo.viewportSize.height }
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.width(80.dp * 3 + 8.dp).height(240.dp), state = grid) {
            itemsIndexed(gallery.items) { i, (id, name) ->
                val apply = { onDismiss(); gallery.onPick(id) }
                KeytipTarget(name, apply) { gallery.chip(i, id == gallery.current, apply) }
            }
        }
    }
}

/**
 * A group's own controls (font boxes, colours, spacing, table sizes…) behind a button named after
 * the group, for windows too narrow to lay the group out: the same controls as the full ribbon,
 * in a panel that scrolls sideways.
 */
@Composable
private fun GroupPanelButton(tab: String, group: RibbonGroup, parts: RibbonParts) {
    var open by remember { mutableStateOf(false) }
    Box {
        KeytipTarget(tr(group.name.ifEmpty { displayTab(tab) }), { open = true }, opensMenu = true) {
            TextButton(onClick = { open = true }, contentPadding = PaddingValues(start = 8.dp, end = 2.dp), modifier = Modifier.height(32.dp)) {
                Text(tr(group.name.ifEmpty { displayTab(tab) }), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                Icon(Lucide.ChevronDown, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
        KeytipDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp).height(GROUP_CONTENT_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
                if (parts.drawsGroup(tab, group.name)) parts.Group(tab, group)
                if (parts.hasExtras(tab, group.name)) parts.Extras(tab, group.name)
            }
        }
    }
}

/**
 * The ribbon for small windows: the tabs, and under them one row instead of grouped panels. Each
 * group shows its icon commands, and a button named after the group opens its value controls
 * ([GroupPanelButton]). The row scrolls, and the all-commands list ([leading] has its button)
 * holds every command by name, so no feature is out of reach on a phone.
 */
@Composable
private fun SimpleRibbon(
    tabs: List<RibbonTab>,
    tab: RibbonTab,
    onSelect: (Int) -> Unit,
    onCollapse: ((Boolean) -> Unit)?,
    gallery: RibbonGallery?,
    onRun: (String) -> Unit,
    state: RibbonCommandState,
    leading: @Composable () -> Unit,
    parts: RibbonParts,
    sizeClass: SizeClass,
    barColor: Color,
) {
    val shown = tab
    Column(Modifier.fillMaxWidth()) {
        RibbonTabRow(tabs, tabs.indexOf(tab), TAB_HEIGHT_TOUCH, false, onCollapse, null, barColor, onSelect)
        HorizontalDivider()
        ScrollRow(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
            leading()
            parts.NarrowLead(shown.name, sizeClass)
            if (gallery != null && shown.name == gallery.tab && gallery.items.isNotEmpty()) GalleryButton(gallery)
            for (g in shown.groups) {
                val featured = g.items.filter { parts.hasIcon(it.id) && !it.needsInput && it.id !in parts.panelOnly(shown.name) }
                val panel = parts.drawsGroup(shown.name, g.name) || parts.hasExtras(shown.name, g.name)
                val rest = g.items - featured.toSet()
                if (featured.isEmpty() && !panel && rest.isEmpty()) continue
                RibbonRule()
                for (item in featured) StatefulIconButton(item, state, onRun)
                if (panel) GroupPanelButton(shown.name, g, parts)
                // What has no icon is a menu under the group's name, so the row holds the whole tab.
                else if (rest.isNotEmpty()) CommandMenu(rest, state, onRun, keytip = if (featured.isEmpty()) g.name.ifEmpty { shown.name } else kt("More")) { openMenu ->
                    TextButton(onClick = openMenu, contentPadding = PaddingValues(start = 8.dp, end = 2.dp), modifier = Modifier.height(32.dp)) {
                        Text(if (featured.isEmpty()) g.name.ifEmpty { shown.name } else kt("More"), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        Icon(Lucide.ChevronDown, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        HorizontalDivider()
    }
}

/**
 * A row that scrolls sideways. Touch can drag it; a mouse can't, so arrow buttons appear at an
 * end that has more to show.
 */
@Composable
private fun ScrollRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val state = rememberScrollState()
    val scope = rememberCoroutineScope()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (state.canScrollBackward) {
            IconButton(onClick = { scope.launch { state.animateScrollBy(-320f) } }, modifier = Modifier.size(28.dp)) {
                Icon(Lucide.ChevronLeft, contentDescription = kt("Scroll left"), modifier = Modifier.size(18.dp))
            }
        }
        Row(Modifier.weight(1f).horizontalScroll(state), verticalAlignment = Alignment.CenterVertically, content = content)
        if (state.canScrollForward) {
            IconButton(onClick = { scope.launch { state.animateScrollBy(320f) } }, modifier = Modifier.size(28.dp)) {
                Icon(Lucide.ChevronRight, contentDescription = kt("Scroll right"), modifier = Modifier.size(18.dp))
            }
        }
    }
}
