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

private val ALT_IS_ANOTHER_KEY = setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.Backspace, Key.Delete)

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
    if (e.type != KeyEventType.KeyDown) return null
    // A character being typed, not a command.
    if (typesWithAltGr(e, ctrlAltTypes)) return null
    // The command key: on an Apple keyboard Command only, so Control never does Command's work.
    val mod = e.isMetaPressed || !apple && e.isCtrlPressed
    val extend = buildJsonObject { put("extend", e.isShiftPressed) }

    // The system's own text keys on an Apple keyboard: Control+A and Control+E go to the start and end of the line.
    if (apple && e.isCtrlPressed && !e.isMetaPressed && !e.isAltPressed) {
        if (e.key == Key.A) return KeyCommand("caret.home", extend)
        if (e.key == Key.E) return KeyCommand("caret.end", extend)
    }

    if (mod) {
        val shift = e.isShiftPressed
        // With Shift or Alt a letter is another key (Mod+Shift+V pastes formatting, Mod+Alt+N is Draft view).
        val plain = !shift && !e.isAltPressed
        // Word for Mac's own keys, where Word for Windows has Apply Styles, Go To and Word Count.
        if (apple && !e.isAltPressed) {
            if (e.key == Key.S && shift) return KeyCommand("file.saveAs")
            if (e.key == Key.G) return KeyCommand(if (shift) "edit.findPrevious" else "edit.findNext")
        }
        return when (e.key) {
            Key.B -> KeyCommand("format.bold")
            Key.I -> if (e.isAltPressed) null else KeyCommand("format.italic")
            Key.U -> KeyCommand("format.underline")
            Key.Z -> if (e.isAltPressed) null else KeyCommand(if (shift) "edit.redo" else "edit.undo")
            Key.Y -> KeyCommand("edit.redo")
            Key.S -> if (plain) KeyCommand("file.save") else null
            Key.N -> if (plain) KeyCommand("file.new") else null
            Key.D -> if (plain) KeyCommand("format.fontDialog") else null
            Key.F -> if (plain) KeyCommand("edit.find") else null
            Key.H -> if (plain) KeyCommand("edit.findReplace") else null
            Key.G -> if (plain) KeyCommand("edit.goto") else null
            Key.O -> if (plain) KeyCommand("file.open") else null
            Key.A -> if (plain) KeyCommand("select.all") else null
            Key.C -> if (plain) KeyCommand("edit.copy") else null
            Key.X -> if (plain) KeyCommand("edit.cut") else null
            Key.V -> if (plain) KeyCommand("edit.paste") else null
            Key.DirectionLeft -> KeyCommand("caret.wordLeft", extend)
            Key.DirectionRight -> KeyCommand("caret.wordRight", extend)
            Key.Backspace -> if (shift) null else KeyCommand("text.deleteWordBack")
            Key.Delete -> KeyCommand("text.deleteWordForward")
            Key.MoveHome -> KeyCommand("caret.docStart", extend)
            Key.MoveEnd -> KeyCommand("caret.docEnd", extend)
            else -> null
        }
    }
    // Alt with these moves or deletes by more than a character, or moves the paragraph: the engine's keys.
    if (e.isAltPressed && e.key in ALT_IS_ANOTHER_KEY) return null
    when (e.key) {
        Key.DirectionLeft -> return KeyCommand("caret.left", extend)
        Key.DirectionRight -> return KeyCommand("caret.right", extend)
        Key.DirectionUp -> return KeyCommand("caret.up", extend)
        Key.DirectionDown -> return KeyCommand("caret.down", extend)
        Key.MoveHome -> return KeyCommand("caret.home", extend)
        Key.MoveEnd -> return KeyCommand("caret.end", extend)
        Key.PageUp -> return KeyCommand("caret.pageUp", extend)
        Key.PageDown -> return KeyCommand("caret.pageDown", extend)
        Key.Backspace -> return KeyCommand("text.backspace")
        Key.Delete -> return KeyCommand("text.delete")
        Key.Enter, Key.NumPadEnter -> return KeyCommand(if (e.isShiftPressed) "text.lineBreak" else "text.newParagraph")
        Key.Tab -> return KeyCommand(if (e.isShiftPressed) "text.backTab" else "text.tab")
        Key.Escape -> return KeyCommand("select.collapse")
        // The older key for Paste; Mod+Insert, Copy, is one of the engine's shortcuts.
        Key.Insert -> {
            if (e.isShiftPressed) return KeyCommand("edit.paste")
            if (insertKeyOvertype && !e.isAltPressed && !e.isCtrlPressed && !e.isMetaPressed) return KeyCommand("text.overtype")
        }
    }
    // Printable text is not a key command: it reaches the document through the focused ImeInput
    // field, the one path for hardware keys, soft keyboards and IME composition. Inserting it here
    // as well types every character twice (desktop delivers the key press and the typed character
    // as separate events, and consuming the press does not stop the field getting the character).
    return null
}
