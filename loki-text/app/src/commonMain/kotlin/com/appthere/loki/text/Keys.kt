package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A WordCraft command to run for a key press: its id and params. */
class KeyCommand(val command: String, val params: JsonObject = JsonObject(emptyMap()))

/**
 * Maps a key press on the page to the command the engine runs for it, or null when the key is
 * not an editing key (the event then goes on to the rest of the UI). Shortcuts follow the engine's
 * own (`Mod+B`, `Mod+Z`, …); Ctrl or Meta both act as Mod. The engine's map is asked first, so this answers for the
 * keys it lists only when it can't be read: it must then give none of them another command (`KeysTest` compares the two).
 */
fun keyCommand(
    e: KeyEvent, apple: Boolean = appleKeys, ctrlAltTypes: Boolean = com.appthere.loki.kit.ctrlAltTypes,
    /** File › Options › Advanced: Insert on its own switches overtype. */
    insertKeyOvertype: Boolean = false,
): KeyCommand? {
    // A character being typed, not a command.
    if (e.type != KeyEventType.KeyDown || typesWithAltGr(e, ctrlAltTypes)) return null
    // The command key: on an Apple keyboard Command only, so Control never does Command's work.
    val mod = e.isMetaPressed || !apple && e.isCtrlPressed
    val extend = buildJsonObject { put("extend", e.isShiftPressed) }
    // Printable text is not a key command: it reaches the document through the focused ImeInput
    // field, the one path for hardware keys, soft keyboards and IME composition. Inserting it here
    // as well types every character twice (desktop delivers the key press and the typed character
    // as separate events, and consuming the press does not stop the field getting the character).
    return appleLineKey(e, apple, extend)
        ?: if (mod) modKey(e, apple, extend) else (paragraphArrow(e, apple) ?: altKey(e, apple, extend) ?: plainKey(e, extend, insertKeyOvertype))
}

/** Control held without Command or Option. */
private fun KeyEvent.onlyCtrl() = isCtrlPressed && !isMetaPressed && !isAltPressed

/** The system's own text keys on an Apple keyboard: Control+A and Control+E go to the start and end of the line. */
private fun appleLineKey(e: KeyEvent, apple: Boolean, extend: JsonObject): KeyCommand? =
    if (apple && e.onlyCtrl()) {
        when (e.key) {
            Key.A -> KeyCommand("caret.home", extend)
            Key.E -> KeyCommand("caret.end", extend)
            else -> null
        }
    } else null

/** A key with the command key ([keyCommand]'s Mod) held. */
private fun modKey(e: KeyEvent, apple: Boolean, extend: JsonObject): KeyCommand? {
    val shift = e.isShiftPressed
    val alt = e.isAltPressed
    val letter = MOD_LETTERS[e.key]?.takeIf { it.allows(shift, alt) }?.let { KeyCommand(it.command) }
    val mac = if (apple && !alt) macModKey(e.key, shift, extend) else null
    return mac ?: letter ?: undoOrPasteKey(e.key, shift, alt) ?: modMoveKey(e.key, shift, extend)
}

/** Undo, Redo and Go Back, and the Paste keys: not left to the hidden text field, which would take them for its own. */
private fun undoOrPasteKey(key: Key, shift: Boolean, alt: Boolean): KeyCommand? = when (key) {
    Key.Z -> KeyCommand(if (alt) "edit.goBack" else if (shift) "edit.redo" else "edit.undo")
    Key.V -> KeyCommand(if (shift && alt) "edit.pasteText" else if (shift) "edit.pasteFormat" else if (alt) "edit.pasteSpecial" else "edit.paste")
    else -> null
}

/** A command key's [command]; with Shift or Alt many are another of the engine's keys, which this table doesn't have. */
private class ModLetter(val command: String, val notWithShift: Boolean = false, val notWithAlt: Boolean = false) {
    fun allows(shift: Boolean, alt: Boolean) = !(shift && notWithShift) && !(alt && notWithAlt)
}

private val MOD_LETTERS = mapOf(
    Key.B to ModLetter("format.bold"),
    Key.I to ModLetter("format.italic", notWithAlt = true),
    Key.U to ModLetter("format.underline"),
    Key.Y to ModLetter("edit.redo"),
    Key.S to ModLetter("file.save", notWithShift = true, notWithAlt = true),
    Key.N to ModLetter("file.new", notWithShift = true, notWithAlt = true),
    Key.D to ModLetter("format.fontDialog", notWithShift = true, notWithAlt = true),
    Key.F to ModLetter("edit.find", notWithShift = true, notWithAlt = true),
    Key.H to ModLetter("edit.findReplace", notWithShift = true, notWithAlt = true),
    Key.G to ModLetter("edit.goto", notWithShift = true, notWithAlt = true),
    Key.O to ModLetter("file.open", notWithAlt = true),
    Key.A to ModLetter("select.all", notWithShift = true),
    Key.C to ModLetter("edit.copy", notWithShift = true, notWithAlt = true),
    Key.X to ModLetter("edit.cut", notWithShift = true),
)

/** The command key with the keys that move or delete: by words, or to the ends of the document. */
private fun modMoveKey(key: Key, shift: Boolean, extend: JsonObject): KeyCommand? = when (key) {
    Key.DirectionLeft -> KeyCommand("caret.wordLeft", extend)
    Key.DirectionRight -> KeyCommand("caret.wordRight", extend)
    Key.Backspace -> KeyCommand(if (shift) "text.deleteSentenceBack" else "text.deleteWordBack")
    Key.Delete -> KeyCommand("text.deleteWordForward")
    Key.MoveHome -> KeyCommand("caret.docStart", extend)
    Key.MoveEnd -> KeyCommand("caret.docEnd", extend)
    else -> null
}

/** Word for Mac's own keys with Command: elsewhere they are Apply Styles, Go To, Word Count and moving by words. */
private fun macModKey(key: Key, shift: Boolean, extend: JsonObject): KeyCommand? = when (key) {
    Key.S -> if (shift) KeyCommand("file.saveAs") else null
    Key.G -> KeyCommand(if (shift) "edit.findPrevious" else "edit.findNext")
    Key.DirectionLeft -> KeyCommand("caret.home", extend)
    Key.DirectionRight -> KeyCommand("caret.end", extend)
    else -> null
}

/** The arrows that move a paragraph, or change its level. */
private fun paragraphArrow(e: KeyEvent, apple: Boolean): KeyCommand? =
    if (e.isShiftPressed && if (apple) e.isCtrlPressed else e.isAltPressed) {
        when (e.key) {
            Key.DirectionLeft -> KeyCommand("para.promote")
            Key.DirectionRight -> KeyCommand("para.demote")
            Key.DirectionUp -> KeyCommand("para.moveUp")
            Key.DirectionDown -> KeyCommand("para.moveDown")
            else -> null
        }
    } else null

/** Alt goes by words and paragraphs. */
private fun altKey(e: KeyEvent, apple: Boolean, extend: JsonObject): KeyCommand? =
    if (e.isAltPressed) {
        when (e.key) {
            Key.DirectionLeft -> KeyCommand("caret.wordLeft", extend)
            Key.DirectionRight -> KeyCommand("caret.wordRight", extend)
            Key.DirectionUp -> KeyCommand("caret.paraUp", extend)
            Key.DirectionDown -> KeyCommand("caret.paraDown", extend)
            Key.Backspace -> KeyCommand("text.deleteWordBack")
            Key.Delete -> KeyCommand("text.deleteWordForward")
            Key.Tab -> if (apple) KeyCommand("text.insertTab") else null
            else -> null
        }
    } else null

/** The keys that move the caret and edit, with Shift at most. */
private fun plainKey(e: KeyEvent, extend: JsonObject, insertKeyOvertype: Boolean): KeyCommand? = CARET_KEYS[e.key]?.let { KeyCommand(it, extend) } ?: when (e.key) {
    Key.Backspace -> KeyCommand("text.backspace")
    Key.Delete -> KeyCommand("text.delete")
    Key.Enter, Key.NumPadEnter -> KeyCommand(if (e.isShiftPressed) "text.lineBreak" else "text.newParagraph")
    Key.Tab -> KeyCommand(if (e.isShiftPressed) "text.backTab" else "text.tab")
    Key.Escape -> KeyCommand("select.collapse")
    Key.Insert -> insertKey(e, insertKeyOvertype)
    else -> null
}

/** The keys that move the caret, extending the selection with Shift. */
private val CARET_KEYS = mapOf(
    Key.DirectionLeft to "caret.left",
    Key.DirectionRight to "caret.right",
    Key.DirectionUp to "caret.up",
    Key.DirectionDown to "caret.down",
    Key.MoveHome to "caret.home",
    Key.MoveEnd to "caret.end",
    Key.PageUp to "caret.pageUp",
    Key.PageDown to "caret.pageDown",
)

/** The older key for Paste; Mod+Insert, Copy, is one of the engine's shortcuts. */
private fun insertKey(e: KeyEvent, insertKeyOvertype: Boolean): KeyCommand? = when {
    e.isShiftPressed -> KeyCommand("edit.paste")
    insertKeyOvertype && !e.isAltPressed && !e.isCtrlPressed && !e.isMetaPressed -> KeyCommand("text.overtype")
    else -> null
}
