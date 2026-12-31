package com.appthere.loki.kit

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Is the Control key a key of its own, beside Command? For an app whose engine lists `Ctrl+` shortcuts that mean a
 * Mac's Control key (WordCraft's, where Command is taken), on an Apple keyboard; such an app sets it as it starts. Left
 * off, Control and Command are one, as for the engines that write `Ctrl+` for the command key.
 */
var controlApart: Boolean = false

/**
 * A key with its modifiers. [mod] is the engine's `Mod`: Ctrl, or Command on a Mac. [ctrl] is set only where
 * [controlApart]: the Control key, which is then not [mod].
 */
data class Chord(val key: Key, val mod: Boolean = false, val alt: Boolean = false, val shift: Boolean = false, val ctrl: Boolean = false)

/** Key names as the engine writes them in a shortcut (`Mod+Shift+F12`, `Alt+=`). */
private val KEY_NAMES: Map<String, Key> = buildMap {
    val letters = listOf(
        Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
        Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
    )
    letters.forEachIndexed { i, k -> put(('A' + i).toString(), k) }
    val digits = listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)
    digits.forEachIndexed { i, k -> put(i.toString(), k) }
    val f = listOf(Key.F1, Key.F2, Key.F3, Key.F4, Key.F5, Key.F6, Key.F7, Key.F8, Key.F9, Key.F10, Key.F11, Key.F12)
    f.forEachIndexed { i, k -> put("F${i + 1}", k) }
    put("Enter", Key.Enter); put("Space", Key.Spacebar); put("Tab", Key.Tab); put("Escape", Key.Escape); put("Esc", Key.Escape)
    put("Up", Key.DirectionUp); put("Down", Key.DirectionDown); put("Left", Key.DirectionLeft); put("Right", Key.DirectionRight)
    put("Home", Key.MoveHome); put("End", Key.MoveEnd); put("PageUp", Key.PageUp); put("PageDown", Key.PageDown)
    put("Delete", Key.Delete); put("Backspace", Key.Backspace); put("Insert", Key.Insert)
    put("=", Key.Equals); put("-", Key.Minus); put(".", Key.Period); put(",", Key.Comma)
    put("[", Key.LeftBracket); put("]", Key.RightBracket); put("/", Key.Slash); put(";", Key.Semicolon)
}

/** The key an engine shortcut names (`O`, `F12`, `Left`, `=`), or null when this app doesn't know it. */
fun keyNamed(name: String): Key? = KEY_NAMES[name] ?: KEY_NAMES[name.uppercase()]

private val F_KEYS = (1..12).mapNotNull { KEY_NAMES["F$it"] }.toSet()

/** One chord of an engine shortcut, or null when it names a key this app doesn't know. */
fun parseChord(text: String, apart: Boolean = controlApart): Chord? {
    val parts = text.trim().split('+').map { it.trim() }
    val mods = parts.dropLast(1)
    val command = "Mod" in mods || "Cmd" in mods
    val key = parts.lastOrNull()?.let { keyNamed(it) }
    val usable = key != null &&
        // An empty part (`Mod++`) names no key this app maps.
        parts.none { it.isEmpty() } &&
        // The art engines write the same modifier as `Cmd`.
        mods.all { it in setOf("Mod", "Cmd", "Ctrl", "Alt", "Shift") } &&
        // Where the two are one, `Mod+Ctrl+F` (a Mac's full screen) would read as `Mod+F`: leave it to the platform.
        (apart || !command || "Ctrl" !in mods)
    return if (key == null || !usable) null
    else Chord(key, mod = command || !apart && "Ctrl" in mods, alt = "Alt" in mods, shift = "Shift" in mods, ctrl = apart && "Ctrl" in mods)
}

/**
 * Every engine command's shortcuts, from `engine.commands`: a shortcut field may list several
 * (`Mod+O / Mod+F12`). The first command to claim a chord keeps it. `ui.*` commands act on a
 * window this front end doesn't have, so they are left out.
 */
fun parseShortcuts(commands: JsonElement, foreignPrefix: String = "ui.", apart: Boolean = controlApart): Map<Chord, String> {
    val out = LinkedHashMap<Chord, String>()
    for ((id, shortcut) in (commands as? JsonArray).orEmpty().mapNotNull { commandShortcut(it, foreignPrefix) }) {
        for (part in shortcut.split(" / ")) parseChord(part, apart)?.let { out.getOrPut(it) { id } }
    }
    return out
}

/** A command's id and shortcut field, or null for one with neither or one that is [foreignPrefix]'s. */
private fun commandShortcut(c: JsonElement, foreignPrefix: String): Pair<String, String>? {
    val o = c as? JsonObject ?: return null
    val id = o["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return null
    if (foreignPrefix.isNotEmpty() && id.startsWith(foreignPrefix)) return null
    return o["shortcut"]?.jsonPrimitive?.contentOrNull?.let { id to it }
}

/** The chord of a key press, or null for anything but a press. */
fun chordOf(e: KeyEvent, apart: Boolean = controlApart): Chord? {
    if (e.type != KeyEventType.KeyDown) return null
    return Chord(
        e.key, mod = e.isMetaPressed || !apart && e.isCtrlPressed, alt = e.isAltPressed, shift = e.isShiftPressed,
        ctrl = apart && e.isCtrlPressed,
    )
}

/**
 * Is [c] a shortcut rather than typing or moving the caret? Anything with Ctrl or Command, a
 * function key, Shift+Enter (a line break), or Alt with a non-text key. Alt with a letter, digit
 * or symbol is a shortcut too, except where it types (Option+E, Option+5 on a Mac): [optionTypes].
 */
fun isShortcutChord(c: Chord, optionTypes: Boolean = appleKeys): Boolean = when {
    c.mod || c.ctrl -> true
    c.key in F_KEYS -> true
    c.shift && c.key == Key.Enter -> true
    // A key the engine can name; Alt pressed by itself is none.
    c.alt -> c.key in ALT_KEYS || !optionTypes && c.key in KEY_NAMES.values
    else -> false
}

/** Keys that are never text, so Alt with them is a shortcut even on a Mac. */
private val ALT_KEYS = setOf(
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.MoveHome, Key.MoveEnd,
    Key.PageUp, Key.PageDown, Key.Tab, Key.Enter, Key.Backspace, Key.Delete, Key.Escape,
)


/**
 * Keyboard shortcuts for a whole window: a key press nothing inside used (a text field keeps its
 * own typing, copy and paste) runs what [shortcuts] names for it through [onRun]. The window's root
 * takes the keyboard focus when nothing inside has it, again after each change of [refocus] (a
 * number that moves when a command ran), so shortcuts keep working after a field or a menu closes.
 */
@Composable
fun Modifier.shortcutKeys(shortcuts: Map<Chord, String>, refocus: Any?, onRun: (String) -> Unit): Modifier {
    val focus = remember { FocusRequester() }
    var inside by remember { mutableStateOf(false) }
    LaunchedEffect(refocus) { if (!inside) runCatching { focus.requestFocus() } }
    return onFocusChanged { inside = it.hasFocus }.focusRequester(focus).focusable()
        .onKeyEvent { e -> chordOf(e)?.let { shortcuts[it] }?.let { onRun(it); true } ?: false }
}

/** [c] as the engine writes a shortcut (`Mod+Shift+K`, `Alt+F7`), or null for a key the engine has no name for. */
fun chordText(c: Chord): String? {
    val name = KEY_NAMES.entries.firstOrNull { it.value == c.key && it.key != "Esc" }?.key ?: return null
    return buildList {
        if (c.mod) add("Mod")
        if (c.ctrl) add("Ctrl")
        if (c.alt) add("Alt")
        if (c.shift) add("Shift")
        add(name)
    }.joinToString("+")
}
