package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import com.appthere.loki.kit.Chord
import com.appthere.loki.kit.chordOf
import com.appthere.loki.kit.isShortcutChord

/** The engine command [e] is a shortcut for, if it is one and the engine has one for it. */
fun shortcutCommand(e: KeyEvent, shortcuts: Map<Chord, String>, apple: Boolean = appleKeys): KeyCommand? {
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

/** File commands that need a picker, a print dialog or a new window, so they go through the File menu's path. */
internal val FILE_MENU_COMMANDS = setOf("file.new", "file.open", "file.save", "file.saveAs", "file.print")
