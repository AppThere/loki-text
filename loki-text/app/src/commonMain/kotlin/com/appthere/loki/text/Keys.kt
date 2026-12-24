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
        val alt = e.isAltPressed
        // Word for Mac's own keys: elsewhere they are Apply Styles, Go To, Word Count and moving by words.
        if (apple && !alt) when (e.key) {
            Key.S -> if (shift) return KeyCommand("file.saveAs")
            Key.G -> return KeyCommand(if (shift) "edit.findPrevious" else "edit.findNext")
            Key.DirectionLeft -> return KeyCommand("caret.home", extend)
            Key.DirectionRight -> return KeyCommand("caret.end", extend)
        }
        // With Shift or Alt many of these are another of the engine's keys, which this table doesn't have.
        fun unless(another: Boolean, id: String) = if (another) null else KeyCommand(id)
        return when (e.key) {
            Key.B -> KeyCommand("format.bold")
            Key.I -> unless(alt, "format.italic")
            Key.U -> KeyCommand("format.underline")
            // Not left to the hidden text field, which would undo its own typing.
            Key.Z -> KeyCommand(if (alt) "edit.goBack" else if (shift) "edit.redo" else "edit.undo")
            Key.Y -> KeyCommand("edit.redo")
            Key.S -> unless(shift || alt, "file.save")
            Key.N -> unless(shift || alt, "file.new")
            Key.D -> unless(shift || alt, "format.fontDialog")
            Key.F -> unless(shift || alt, "edit.find")
            Key.H -> unless(shift || alt, "edit.findReplace")
            Key.G -> unless(shift || alt, "edit.goto")
            Key.O -> unless(alt, "file.open")
            Key.A -> unless(shift, "select.all")
            Key.C -> unless(shift || alt, "edit.copy")
            Key.X -> unless(shift, "edit.cut")
            // Nor these, which it would take for its own Paste.
            Key.V -> KeyCommand(if (shift && alt) "edit.pasteText" else if (shift) "edit.pasteFormat" else if (alt) "edit.pasteSpecial" else "edit.paste")
            Key.DirectionLeft -> KeyCommand("caret.wordLeft", extend)
            Key.DirectionRight -> KeyCommand("caret.wordRight", extend)
            Key.Backspace -> KeyCommand(if (shift) "text.deleteSentenceBack" else "text.deleteWordBack")
            Key.Delete -> KeyCommand("text.deleteWordForward")
            Key.MoveHome -> KeyCommand("caret.docStart", extend)
            Key.MoveEnd -> KeyCommand("caret.docEnd", extend)
            else -> null
        }
    }
    // The arrows that move a paragraph, or change its level.
    if (e.isShiftPressed && if (apple) e.isCtrlPressed else e.isAltPressed) when (e.key) {
        Key.DirectionLeft -> return KeyCommand("para.promote")
        Key.DirectionRight -> return KeyCommand("para.demote")
        Key.DirectionUp -> return KeyCommand("para.moveUp")
        Key.DirectionDown -> return KeyCommand("para.moveDown")
    }
    // Alt goes by words and paragraphs.
    if (e.isAltPressed) when (e.key) {
        Key.DirectionLeft -> return KeyCommand("caret.wordLeft", extend)
        Key.DirectionRight -> return KeyCommand("caret.wordRight", extend)
        Key.DirectionUp -> return KeyCommand("caret.paraUp", extend)
        Key.DirectionDown -> return KeyCommand("caret.paraDown", extend)
        Key.Backspace -> return KeyCommand("text.deleteWordBack")
        Key.Delete -> return KeyCommand("text.deleteWordForward")
        Key.Tab -> if (apple) return KeyCommand("text.insertTab")
    }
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
