package com.appthere.loki.text

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The tabs' letters, as the desktop front end gives them (Word for Windows' after Alt): Home H, Insert N, Draw D,
 * Design G, Layout P, References S, Mailings M, Review R, View W, Help Y; the table tabs JT and JL. Other tool tabs
 * take J and a digit.
 */
internal val TAB_KEYTIPS = mapOf(
    "Home" to "H", "Insert" to "N", "Draw" to "D", "Design" to "G", "Layout" to "P", "References" to "S",
    "Mailings" to "M", "Review" to "R", "View" to "W", "Help" to "Y", "Developer" to "L",
    "Table Design" to "JT", "Table Layout" to "JL",
)

/** The Search box's keytip beside the tab letters (Word's Alt, Q). */
internal const val SEARCH_KEYTIP = "Q"

/** The File menu button's keytip beside the tab letters (Word's Alt, F). */
internal const val FILE_KEYTIP = "F"

/** The File menu's entries with the desktop Backstage's letters (`crates/ui-egui/src/backstage.rs`); the rest are given their own. */
internal val FILE_MENU_KEYTIPS = mapOf(
    "file.new" to "N", "file.open" to "O", "file.info" to "I", "file.save" to "S", "file.saveAs" to "A",
    "file.print" to "P", "file.exportPdf" to "E", "file.options" to "T",
)

/**
 * The hidden legacy menu sequences (Word 2003's menu keys, which Word for Windows still takes after Alt), as the
 * desktop front end lists them (`crates/ui-egui/src/keytips.rs`): the letters after Alt, and the command each runs.
 * They have no badges. They start only on letters no tab keytip or Search uses, and none is the start of another.
 */
internal val LEGACY_KEYTIPS = mapOf(
    "VU" to "view.fullScreenView", "VP" to "view.printLayout", "VW" to "view.webLayout", "VO" to "view.outline",
    "VN" to "view.draft", "VD" to "view.navigationPane", "VL" to "view.ruler", "VZ" to "view.zoom",
    "EL" to "select.all", "EF" to "edit.find", "EE" to "edit.findReplace", "EG" to "edit.goto",
    "IS" to "insert.symbol", "IPF" to "insert.picture",
    "OF" to "format.fontDialog", "OP" to "para.dialog",
    "TW" to "review.wordCount", "AIT" to "insert.table",
)

/** Each shown tab's keytip: its own letters, or J and a digit for a tool tab without them. */
internal fun tabKeytips(tabs: List<String>): Map<String, String> {
    var n = 1
    return tabs.associateWith { TAB_KEYTIPS[it] ?: "J${n++}" }
}

/**
 * Keytips for controls named [labels], in the order they are drawn: each gets its [preferred] letter if it has one,
 * else the first letter of its name (then the next letters of it, then any) that no other control has taken; once
 * single letters run out, Y1…Y9 and Z1…Z9, with X, W and so on joining them where even those are too few (a long
 * menu of symbols). Letters that begin two-letter keytips are never given alone, so no keytip is the start of
 * another and typing one acts at once.
 */
internal fun assignKeytips(labels: List<String>, preferred: List<String?> = emptyList()): List<String> {
    val used = HashSet<String>()
    val all = ('A'..'Z') + ('0'..'9')
    // Each prefix takes one single letter and gives nine pairs.
    val prefixCount = ((labels.size - all.size + 7) / 8).coerceIn(2, 26)
    val prefixes = ('A'..'Z').toList().takeLast(prefixCount)
    val singles = all.filter { it !in prefixes }
    val twos = prefixes.flatMap { p -> ('1'..'9').map { "$p$it" } }.iterator()
    // Preferred letters first, so a control drawn earlier can't take one.
    val kept = labels.indices.map { i -> preferred.getOrNull(i)?.takeIf { p -> p.first() !in prefixes && used.add(p) } }
    return labels.mapIndexed { i, label ->
        kept[i]?.let { return@mapIndexed it }
        val own = label.uppercase().filter { it in singles }
        val pick = (own.asSequence() + singles.asSequence()).map { it.toString() }.firstOrNull { it !in used }
            ?: (if (twos.hasNext()) twos.next() else "")
        if (pick.isNotEmpty()) used += pick
        pick
    }
}

/** Where keytips are: off, showing the tabs' letters, or showing the controls' letters on the open tab. */
enum class KeytipPhase { Off, Tabs, Controls }

/**
 * A control that can be reached by keytip: its name (which picks its letters) and what pressing it does. One with a
 * [fixed] keytip (the Quick Access Toolbar's numbers) is reached from the tabs' level, beside the tab letters; a
 * [preferred] one is its letter among the controls shown with it. One that [opensMenu] hands keytips on to that menu.
 */
class KeytipControl(val label: String, val fixed: String? = null, val preferred: String? = null, val opensMenu: Boolean = false, val action: () -> Unit) {
    /** Whether it can be pressed now; a greyed-out control keeps its place and letter, and its keytip only ends keytips. */
    var enabled = true
}

/** What ties a menu's keytips to the menu: how to close it, and how to go back to the keytips that opened it. */
private class KeytipMenu(val close: () -> Unit, val resume: () -> Unit, val parent: KeytipState)

/**
 * The keytips of one window, or of one open menu in it: the phase, what has been typed of a two-letter keytip, the
 * open tab's (or the menu's) controls as they registered (in drawing order), and the shown tabs with the way to open
 * one (the ribbon sets both; a menu has none).
 */
class KeytipState private constructor(private val menu: KeytipMenu?) {
    constructor() : this(null)

    var phase by mutableStateOf(KeytipPhase.Off)
        private set
    var typed by mutableStateOf("")
        private set
    val controls = mutableStateListOf<KeytipControl>()
    var tabs: List<String> = emptyList()
    var openTab: (String) -> Unit = {}
    /** The legacy menu sequences in force (none where the platform has its own menu bar), and what runs a command. */
    var legacy: Map<String, String> = LEGACY_KEYTIPS
    var onCommand: (String) -> Unit = {}
    /** What the Search box's keytip does. */
    var onSearch: () -> Unit = {}
    private var altArmed = false
    /** The phase a keytip that opens a menu was typed in, until that menu takes it. */
    private var menuFrom: KeytipPhase? = null

    val tabCodes: Map<String, String> get() = tabKeytips(tabs)

    /** The open tab's controls (not the fixed ones) with their keytips. */
    private fun tabControls(): Pair<List<KeytipControl>, List<String>> {
        val list = controls.filter { it.fixed == null }
        return list to assignKeytips(list.map { it.label }, list.map { it.preferred })
    }

    fun codeOf(c: KeytipControl): String? = when {
        c.fixed != null -> c.fixed.takeIf { phase == KeytipPhase.Tabs }
        phase != KeytipPhase.Controls -> null
        else -> tabControls().let { (list, codes) -> list.indexOf(c).takeIf { it >= 0 }?.let { codes[it] } }
    }

    /** The letters typed of a legacy sequence so far, for the hint under the tabs; empty otherwise. */
    val legacyPending: String get() = if (phase == KeytipPhase.Tabs && legacy.keys.any { it.startsWith(typed) } && typed.isNotEmpty() && typed !in tabCodes.values) typed else ""

    fun off() { phase = KeytipPhase.Off; typed = "" }

    /** Shows the tabs' letters (as Alt does). */
    fun showTabs() { phase = KeytipPhase.Tabs; typed = ""; menuFrom = null }

    /**
     * Called by a menu as it opens: its own keytips when a keytip opened it (null otherwise). [close] closes the menu.
     */
    fun takeMenu(close: () -> Unit): KeytipState? {
        val from = menuFrom ?: return null
        menuFrom = null
        return KeytipState(KeytipMenu(close, { phase = from; typed = "" }, this)).also { it.phase = KeytipPhase.Controls }
    }

    /** Back a step, as Esc goes: from the controls to the tabs, or out of a menu to the keytips that opened it. */
    fun back() {
        val m = menu
        when {
            m != null -> { off(); m.close(); m.resume() }
            phase == KeytipPhase.Controls -> showTabs()
            else -> off()
        }
    }

    /** Ends keytips altogether (as Alt does in a menu), closing this menu and those it was opened from. */
    fun leave() {
        off()
        menu?.let { it.close(); it.parent.leave() }
    }

    private fun press(c: KeytipControl) {
        val from = phase
        // A menu may stay open after a choice (a border's style, before its sides), so it keeps its keytips until it
        // closes or hands them to a menu of its own.
        if (menu != null && !(c.enabled && c.opensMenu)) typed = "" else off()
        if (!c.enabled) return
        if (c.opensMenu) menuFrom = from
        c.action()
    }

    /**
     * A key in the window, before anything else sees it. Alt pressed and let go on its own (or F10) shows the tabs'
     * letters; then letters open a tab and press a control; Esc goes back a step. Returns whether the key was keytips'.
     */
    fun onKey(e: KeyEvent): Boolean {
        val alt = e.key == Key.AltLeft || e.key == Key.AltRight
        if (e.type == KeyEventType.KeyDown) {
            if (alt) { altArmed = true; return false }
            altArmed = false
            if (e.key == Key.F10 && !e.isAltPressed && !e.isCtrlPressed && !e.isShiftPressed) { toggle(); return true }
            if (phase == KeytipPhase.Off) return false
            if (e.key == Key.Escape) { back(); return true }
            val ch = e.utf16CodePoint.toChar().uppercaseChar()
            if (e.isCtrlPressed || e.isMetaPressed || !ch.isLetterOrDigit()) { off(); return false }
            type(ch)
            return true
        }
        if (e.type == KeyEventType.KeyUp && alt) {
            val wasArmed = altArmed
            altArmed = false
            if (wasArmed) { toggle(); return true }
        }
        return false
    }

    private fun toggle() {
        when {
            menu != null -> leave()
            phase == KeytipPhase.Off -> showTabs()
            else -> off()
        }
    }

    internal fun type(ch: Char) {
        val now = typed + ch
        when (phase) {
            KeytipPhase.Tabs -> {
                val codes = tabCodes
                codes.entries.firstOrNull { it.value == now }?.let { (tab, _) -> openTab(tab); phase = KeytipPhase.Controls; typed = ""; return }
                controls.firstOrNull { it.fixed == now }?.let { press(it); return }
                if (now == SEARCH_KEYTIP) { off(); onSearch(); return }
                legacy[now]?.let { id -> off(); onCommand(id); return }
                if (codes.values.any { it.startsWith(now) } || legacy.keys.any { it.startsWith(now) }) typed = now else off()
            }
            KeytipPhase.Controls -> {
                val (list, codes) = tabControls()
                val i = codes.indexOf(now)
                if (i >= 0) { press(list[i]); return }
                // A letter nothing has ends keytips; in a menu, which would be left open without them, it is dropped.
                if (codes.any { it.isNotEmpty() && it.startsWith(now) }) typed = now else if (menu != null) typed = "" else off()
            }
            KeytipPhase.Off -> {}
        }
    }
}

/** The window's keytips, for the ribbon's controls; null where there are none (dialogs, the tests). */
val LocalKeytips = staticCompositionLocalOf<KeytipState?> { null }

/**
 * Makes a control reachable by keytip while it is shown, and returns its keytip while keytips show it (null
 * otherwise). See [KeytipControl] for [fixed], [preferred] and [opensMenu].
 */
@Composable
fun rememberKeytip(label: String, enabled: Boolean, onClick: () -> Unit, fixed: String? = null, preferred: String? = null, opensMenu: Boolean = false): String? {
    val state = LocalKeytips.current ?: return null
    val click by rememberUpdatedState(onClick)
    val control = remember(state, label, fixed, preferred, opensMenu) { KeytipControl(label, fixed, preferred, opensMenu) { click() } }
    control.enabled = enabled
    // Registered while shown, enabled or not, so the letters follow drawing order and don't move when one greys out.
    DisposableEffect(control) {
        state.controls.add(control)
        onDispose { state.controls.remove(control) }
    }
    return state.codeOf(control)
}

/** [content] reachable by keytip, with its badge over it: for what isn't a ribbon button, such as a menu's rows. */
@Composable
fun KeytipTarget(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    fixed: String? = null,
    preferred: String? = null,
    opensMenu: Boolean = false,
    badge: Alignment = Alignment.BottomCenter,
    content: @Composable () -> Unit,
) {
    val code = rememberKeytip(label, enabled, onClick, fixed, preferred, opensMenu)
    Box {
        content()
        KeytipBadge(code, badge)
    }
}

/**
 * A [DropdownMenu] that keytips go on into. Opened by a keytip, it shows letters for what is in it and takes the keys
 * itself (a menu is a popup, which the window's key handler never hears). Opened with the pointer it shows none, and
 * its rows stay out of the window's keytips.
 */
@Composable
fun KeytipDropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier) {
        val parent = LocalKeytips.current
        val dismiss by rememberUpdatedState(onDismissRequest)
        val keytips = remember { parent?.takeMenu { dismiss() } }
        if (keytips == null) {
            CompositionLocalProvider(LocalKeytips provides null) { content() }
        } else {
            val focus = remember { FocusRequester() }
            // Again after a menu opened from this one closes.
            val on = keytips.phase != KeytipPhase.Off
            LaunchedEffect(on) { if (on) runCatching { focus.requestFocus() } }
            Column(Modifier.focusRequester(focus).onPreviewKeyEvent { keytips.onKey(it) }.focusable()) {
                CompositionLocalProvider(LocalKeytips provides keytips) { content() }
            }
        }
    }
}

/** A keytip's badge over a control or a tab: the letters in a small dark box. */
@Composable
fun BoxScope.KeytipBadge(code: String?, align: Alignment = Alignment.BottomCenter) {
    if (code.isNullOrEmpty()) return
    Box(
        Modifier.align(align).background(Color(0xE6202020), RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp)
            .semantics { contentDescription = trf("Keytip {code}", "code" to code) },
    ) { Text(code, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
}

/** Search's badge, over the button that searches: shown with the tab letters. */
@Composable
fun BoxScope.SearchKeytipBadge() {
    KeytipBadge(SEARCH_KEYTIP.takeIf { LocalKeytips.current?.phase == KeytipPhase.Tabs })
}
