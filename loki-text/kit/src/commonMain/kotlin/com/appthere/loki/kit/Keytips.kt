package com.appthere.loki.kit

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.ScrollableState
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

/** Each shown tab's keytip: its own [letters] (tab name to keytip), or J and a digit for a tool tab without them. */
fun tabKeytips(tabs: List<String>, letters: Map<String, String>): Map<String, String> {
    var n = 1
    return tabs.associateWith { letters[it] ?: "J${n++}" }
}

/** The pairs a prefix letter gives: itself and 1 to 9. */
private const val PAIRS_PER_PREFIX = 9

/**
 * Keytips for controls named [labels], in the order they are drawn: each gets its [preferred] letter if it has one,
 * else the first letter of its name (then the next letters of it, then any) that no other control has taken; once
 * single letters run out, Y1…Y9 and Z1…Z9, with X, W and so on joining them where even those are too few (a long
 * menu of symbols). Letters that begin two-letter keytips are never given alone, so no keytip is the start of
 * another and typing one acts at once.
 */
fun assignKeytips(labels: List<String>, preferred: List<String?> = emptyList()): List<String> {
    val used = HashSet<String>()
    val letters = ('A'..'Z').toList()
    val all = letters + ('0'..'9')
    // Each prefix takes one single letter and gives nine pairs.
    val gain = PAIRS_PER_PREFIX - 1
    val prefixCount = ((labels.size - all.size + gain - 1) / gain).coerceIn(2, letters.size)
    val prefixes = letters.takeLast(prefixCount)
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
 * [preferred] one is its letter among the controls shown with it. One that [opensMenu] hands keytips on to that menu; one
 * that [takesFocus] (a text box) ends them and keeps the keyboard.
 */
class KeytipControl(
    val label: String,
    val fixed: String? = null,
    val preferred: String? = null,
    val opensMenu: Boolean = false,
    val takesFocus: Boolean = false,
    val action: () -> Unit,
) {
    /** Whether it can be pressed now; a greyed-out control keeps its place and letter, and its keytip only ends keytips. */
    var enabled = true
}

/**
 * What ties a menu's keytips to the menu: how to close it, and how to go back to the keytips that opened it
 * ([parent]; none for a menu opened with the pointer).
 */
private class KeytipMenu(val close: () -> Unit, val resume: () -> Unit = {}, val parent: KeytipState? = null)

/**
 * The keytips of one window, or of one open menu in it: the phase, what has been typed of a two-letter keytip, the
 * open tab's (or the menu's) controls as they registered (in drawing order), and the shown tabs with the way to open
 * one (the ribbon sets both; a menu has none).
 */
class KeytipState private constructor(private val menu: KeytipMenu?) {
    constructor() : this(null)

    companion object {
        /** The keytips of a menu no keytip opened (a pointer, a long press): off until Alt asks for them. */
        fun forPointerMenu(close: () -> Unit) = KeytipState(KeytipMenu(close))
    }

    /** Scrolls the menu's long list a page forward (1) or back (-1), where it has one: only what shows has letters. */
    var onPage: ((Int) -> Unit)? = null

    /** Page Down or Page Up in a menu; false where there is nothing to scroll. */
    fun page(direction: Int): Boolean {
        val scroll = onPage ?: return false
        typed = ""
        scroll(direction)
        return true
    }

    var phase by mutableStateOf(KeytipPhase.Off)
        private set
    var typed by mutableStateOf("")
        private set
    val controls = mutableStateListOf<KeytipControl>()
    var tabs: List<String> = emptyList()
    /** The tabs' own letters (tab name to keytip); a tab without one takes J and a digit ([tabKeytips]). */
    var tabLetters: Map<String, String> = emptyMap()
    var openTab: (String) -> Unit = {}
    /**
     * The hidden menu sequences in force (letters to a command id; none where the platform has its own menu bar), and
     * what runs a command. They start only on letters no tab keytip or Search uses, and none is the start of another.
     */
    var legacy: Map<String, String> = emptyMap()
    var onCommand: (String) -> Unit = {}
    /** The Search box's keytip beside the tab letters, if there is one, and what it does. */
    var searchKeytip: String? = null
    var onSearch: () -> Unit = {}
    private var altArmed = false
    /** The letter of the key keytips last took, until another key goes down or one comes up. */
    private var takenLetter: Char? = null
    /** Whether that letter put the keyboard in a box, which its key repeating must not then type into. */
    private var takenForBox = false
    /** The phase a keytip that opens a menu was typed in, until that menu takes it. */
    private var menuFrom: KeytipPhase? = null
    /** Whether keytips ended by putting the keyboard in a control. */
    private var gaveFocus = false

    /** Asked once as keytips end: if so, whoever would take the keyboard back leaves it where it is. */
    fun takeKeyboardGiven(): Boolean = gaveFocus.also { gaveFocus = false }

    val tabCodes: Map<String, String> get() = tabKeytips(tabs, tabLetters)

    /** The letters typed of a legacy sequence so far, for the hint under the tabs; empty otherwise. */
    val legacyPending: String get() = typed.takeIf { phase == KeytipPhase.Tabs && it.isNotEmpty() && startsLegacy(it) } ?: ""

    /** Whether [t] is the start of a legacy sequence and not a tab's own letters. */
    private fun startsLegacy(t: String) = legacy.keys.any { it.startsWith(t) } && t !in tabCodes.values

    fun off() { phase = KeytipPhase.Off; typed = "" }

    /** Shows the tabs' letters (as Alt does). */
    fun showTabs() { phase = KeytipPhase.Tabs; typed = ""; menuFrom = null; gaveFocus = false }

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
        menu?.let { it.close(); it.parent?.leave() }
    }

    private fun press(c: KeytipControl) {
        val from = phase
        // A menu may stay open after a choice (a border's style, before its sides), so it keeps its keytips until it
        // closes or hands them to a menu of its own.
        val handsOn = c.enabled && (c.opensMenu || c.takesFocus)
        if (menu != null && !handsOn) typed = "" else off()
        if (!c.enabled) return
        if (c.takesFocus) gaveFocus = true
        if (c.opensMenu) menuFrom = from
        c.action()
    }

    /**
     * A key in the window, before anything else sees it. Alt pressed and let go on its own (or F10) shows the tabs'
     * letters; then letters open a tab and press a control; Esc goes back a step. Returns whether the key was keytips'.
     */
    fun onKey(e: KeyEvent): Boolean {
        val alt = e.key == Key.AltLeft || e.key == Key.AltRight
        // The desktop says what a key typed after saying it went down. A letter keytips took must not then arrive in a
        // box its keytip has just given the keyboard to.
        val letter = e.utf16CodePoint.toChar().uppercaseChar()
        if (e.type == KeyEventType.Unknown) return letter == takenLetter
        if (e.type == KeyEventType.KeyDown && takenForBox && letter == takenLetter) return true
        takenLetter = null
        takenForBox = false
        return when {
            e.type == KeyEventType.KeyDown -> keyDown(e, alt, letter)
            e.type == KeyEventType.KeyUp && alt -> altUp()
            else -> false
        }
    }

    /** A key going down, from [onKey]: [alt] is Alt itself, [letter] what the key types. */
    private fun keyDown(e: KeyEvent, alt: Boolean, letter: Char): Boolean {
        altArmed = alt
        return when {
            alt -> false
            e.key == Key.F10 && !e.isAltPressed && !e.isCtrlPressed && !e.isShiftPressed -> { toggle(); true }
            e.key == Key.PageDown && page(1) || e.key == Key.PageUp && page(-1) -> true
            else -> phase != KeytipPhase.Off && keyWhileShown(e, letter)
        }
    }

    /** A key going down while keytips show: Esc goes back a step, a letter or digit chooses, anything else ends them. */
    private fun keyWhileShown(e: KeyEvent, letter: Char): Boolean = when {
        e.key == Key.Escape -> { back(); true }
        e.isCtrlPressed || e.isMetaPressed || !letter.isLetterOrDigit() -> { off(); false }
        else -> {
            takenLetter = letter
            type(letter)
            takenForBox = gaveFocus
            true
        }
    }

    /** Alt let go: keytips' when it went down with nothing else pressed in between. */
    private fun altUp(): Boolean {
        val wasArmed = altArmed
        altArmed = false
        if (wasArmed) toggle()
        return wasArmed
    }

    /** Alt on its own, or F10. */
    fun toggle() {
        when {
            phase != KeytipPhase.Off -> if (menu != null) leave() else off()
            menu != null -> { phase = KeytipPhase.Controls; typed = ""; gaveFocus = false }
            else -> showTabs()
        }
    }

    fun type(ch: Char) {
        val now = typed + ch
        when (phase) {
            KeytipPhase.Tabs -> typeOnTabs(now)
            KeytipPhase.Controls -> typeOnControls(now)
            KeytipPhase.Off -> {}
        }
    }

    /** [now], typed while the tabs' keytips show: a tab, a fixed control, search or a legacy sequence, or the start of one. */
    private fun typeOnTabs(now: String) {
        val codes = tabCodes
        val tab = codes.entries.firstOrNull { it.value == now }?.key
        val fixed = controls.firstOrNull { it.fixed == now }
        val legacyCommand = legacy[now]
        when {
            tab != null -> { openTab(tab); phase = KeytipPhase.Controls; typed = "" }
            fixed != null -> press(fixed)
            now == searchKeytip -> { off(); onSearch() }
            legacyCommand != null -> { off(); onCommand(legacyCommand) }
            codes.values.any { it.startsWith(now) } || legacy.keys.any { it.startsWith(now) } -> typed = now
            else -> off()
        }
    }

    /** [now], typed while the open tab's (or the menu's) controls show their keytips. */
    private fun typeOnControls(now: String) {
        val (list, codes) = tabControls()
        val i = codes.indexOf(now)
        when {
            i >= 0 -> press(list[i])
            // A letter nothing has ends keytips; in a menu, which would be left open without them, it is dropped.
            codes.any { it.isNotEmpty() && it.startsWith(now) } -> typed = now
            menu != null -> typed = ""
            else -> off()
        }
    }
}

/** The open tab's controls (not the fixed ones) with their keytips. */
private fun KeytipState.tabControls(): Pair<List<KeytipControl>, List<String>> {
    val list = controls.filter { it.fixed == null }
    return list to assignKeytips(list.map { it.label }, list.map { it.preferred })
}

/** The keytip [c] shows now, or null when it shows none. */
fun KeytipState.codeOf(c: KeytipControl): String? = when {
    c.fixed != null -> c.fixed.takeIf { phase == KeytipPhase.Tabs }
    phase != KeytipPhase.Controls -> null
    else -> tabControls().let { (list, codes) -> list.indexOf(c).takeIf { it >= 0 }?.let { codes[it] } }
}

/** The window's keytips, for the ribbon's controls; null where there are none (dialogs, the tests). */
val LocalKeytips = staticCompositionLocalOf<KeytipState?> { null }

/**
 * While keytips show, the keyboard comes to the [window] itself rather than the page: a page taking text hands printable
 * keys to the system's text input first (Android), so the letters would be typed instead of choosing. [returnToPage]
 * gives it back when they end.
 */
@Composable
fun KeytipFocus(keytips: KeytipState, window: FocusRequester, returnToPage: () -> Unit) {
    val on = keytips.phase != KeytipPhase.Off
    LaunchedEffect(on) { runCatching { if (on) window.requestFocus() else if (!keytips.takeKeyboardGiven()) returnToPage() } }
}

/**
 * Makes a control reachable by keytip while it is shown, and returns its keytip while keytips show it (null
 * otherwise). See [KeytipControl] for [fixed], [preferred], [opensMenu] and [takesFocus].
 */
@Composable
fun rememberKeytip(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    fixed: String? = null,
    preferred: String? = null,
    opensMenu: Boolean = false,
    takesFocus: Boolean = false,
): String? {
    val state = LocalKeytips.current ?: return null
    val click by rememberUpdatedState(onClick)
    val control = remember(state, label, fixed, preferred, opensMenu, takesFocus) { KeytipControl(label, fixed, preferred, opensMenu, takesFocus) { click() } }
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
    takesFocus: Boolean = false,
    badge: Alignment = Alignment.BottomCenter,
    content: @Composable () -> Unit,
) {
    val code = rememberKeytip(label, enabled, onClick, fixed, preferred, opensMenu, takesFocus)
    Box {
        content()
        KeytipBadge(code, badge)
    }
}

/**
 * A [DropdownMenu] with keytips of its own, taking the keys itself (a menu is a popup, which the window's key handler
 * never hears). Opened by a keytip, it shows letters for what is in it at once; opened with the pointer, when Alt or
 * F10 asks.
 */
@Composable
fun KeytipDropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier) {
        val parent = LocalKeytips.current
        val dismiss by rememberUpdatedState(onDismissRequest)
        val keytips = remember { parent?.takeMenu { dismiss() } ?: KeytipState.forPointerMenu { dismiss() } }
        val focus = remember { FocusRequester() }
        // Taken as the menu opens, and again after a menu opened from this one closes.
        val on = keytips.phase != KeytipPhase.Off
        LaunchedEffect(on) { if (!keytips.takeKeyboardGiven()) runCatching { focus.requestFocus() } }
        Column(Modifier.focusRequester(focus).onPreviewKeyEvent { keytips.onKey(it) }.focusable()) {
            CompositionLocalProvider(LocalKeytips provides keytips) { content() }
        }
    }
}

/**
 * Lets Page Up and Page Down scroll a menu's long [list], [height] pixels tall, so that every row can be brought into
 * view and given a letter; says so while the letters show. Goes above the list.
 */
@Composable
fun KeytipPaging(list: ScrollableState, height: () -> Int) {
    val keytips = LocalKeytips.current ?: return
    val scope = rememberCoroutineScope()
    val tall by rememberUpdatedState(height)
    DisposableEffect(keytips, list) {
        // A little under a page, so a row cut off at the edge isn't skipped.
        keytips.onPage = { direction -> scope.launch { list.scrollBy(direction * tall() * 0.9f) } }
        onDispose { keytips.onPage = null }
    }
    if (keytips.phase != KeytipPhase.Off) {
        Text(tr("Page Up and Page Down scroll the list"), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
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
    val keytips = LocalKeytips.current
    KeytipBadge(keytips?.takeIf { it.phase == KeytipPhase.Tabs }?.searchKeytip)
}
