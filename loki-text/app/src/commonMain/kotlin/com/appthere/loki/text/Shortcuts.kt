package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.key.type
import com.appthere.loki.kit.Chord
import com.appthere.loki.kit.chordOf
import com.appthere.loki.kit.isShortcutChord

/** The engine command [e] is a shortcut for, if it is one and the engine has one for it. */
fun shortcutCommand(e: KeyEvent, shortcuts: Map<Chord, String>, apple: Boolean = appleKeys, ctrlAltTypes: Boolean = com.appthere.loki.kit.ctrlAltTypes): KeyCommand? {
    if (typesWithAltGr(e, ctrlAltTypes)) return null
    val c = chordOf(e, apple)?.takeIf { isShortcutChord(it, optionTypes = apple) } ?: return null
    return shortcuts[c]?.let { KeyCommand(it) }
}

/**
 * The desktop says what a key typed after saying it went down, and consuming the press does not stop that, with Ctrl
 * held or Alt. So where a shortcut took a press, [swallows] takes what the key typed too; otherwise Alt+Shift+D puts in
 * the date and a "D", and Ctrl+= turns on subscript and replaces the selected words with "=".
 */
internal class ShortcutTyping {
    private var pending = false

    /** A shortcut took a press. */
    fun took() { pending = true }

    /** Is [e] what a shortcut's key typed? Call it for every key event, before anything that takes text sees it. */
    fun swallows(e: KeyEvent): Boolean {
        if (e.type == KeyEventType.Unknown) return pending.also { pending = false }
        if (e.type == KeyEventType.KeyDown) pending = false
        return false
    }
}

/** AWT's code point for a key that types no character. */
private const val AWT_UNDEFINED = 0xFFFF

/**
 * Is [e] a character typed with AltGr, where that arrives as Ctrl+Alt? It is when the press made a character that is not
 * the key's own: AltGr+S makes "ś" with a Polish layout, while Ctrl+Alt+S elsewhere makes none, or "s". True only of
 * the press: the character arrives after it as an event of its own, which is left alone.
 */
internal fun typesWithAltGr(e: KeyEvent, ctrlAltTypes: Boolean = com.appthere.loki.kit.ctrlAltTypes): Boolean {
    if (!ctrlAltTypes || e.type != KeyEventType.KeyDown) return false
    if (!e.isCtrlPressed || !e.isAltPressed || e.isMetaPressed) return false
    val code = e.utf16CodePoint
    // No character (0xFFFF is AWT's "undefined"), or a control code.
    if (code <= 0 || code == AWT_UNDEFINED || code.toChar().isISOControl()) return false
    val typed = code.toChar()
    if (e.key == Key.Spacebar) return typed != ' '
    val own = chordText(Chord(e.key))?.singleOrNull()
    return own == null || !typed.equals(own, ignoreCase = true)
}

/** File commands that need a picker, a print dialog or a new window, so they go through the File menu's path. */
internal val FILE_MENU_COMMANDS = setOf("file.new", "file.open", "file.save", "file.saveAs", "file.print")
