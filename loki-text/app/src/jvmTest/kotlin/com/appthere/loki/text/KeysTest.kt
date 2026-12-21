package com.appthere.loki.text

import com.appthere.loki.text.engine.Engine
import kotlin.test.assertTrue
import com.appthere.loki.kit.*

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

// Compose has no stable way to build a key event outside its own modules; tests only.
@OptIn(InternalComposeUiApi::class)
class KeysTest {
    private fun press(key: Key, char: Char = '￿', meta: Boolean = false, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false) =
        KeyEvent(key = key, type = KeyEventType.KeyDown, codePoint = char.code, isCtrlPressed = ctrl, isMetaPressed = meta, isAltPressed = alt, isShiftPressed = shift)

    // Alt with a letter is the engine's shortcut where it types nothing, and typing where Option does.
    @Test fun altShortcutsRunOffAMacAndOptionStillTypesOnOne() {
        val shortcuts = mapOf(Chord(Key.D, alt = true, shift = true) to "insert.date", Chord(Key.E, alt = true) to "x.accent")
        assertEquals("insert.date", shortcutCommand(press(Key.D, 'D', alt = true, shift = true), shortcuts, optionTypes = false)?.command)
        assertNull(shortcutCommand(press(Key.E, '´', alt = true), shortcuts, optionTypes = true))
        // One the engine has no command for is left alone either way.
        assertNull(shortcutCommand(press(Key.J, 'j', alt = true), shortcuts, optionTypes = false))
    }

    // The desktop sends what a key typed as a second event: after an Alt shortcut it must not reach the document.
    @Test fun whatAnAltShortcutsKeyTypedIsTakenToo() {
        val typed = KeyEvent(key = Key.Unknown, type = KeyEventType.Unknown, codePoint = 'D'.code)
        val guard = ShortcutTyping()
        val date = press(Key.D, 'D', alt = true, shift = true)
        assertFalse(guard.swallows(date))
        guard.took(date)
        assertTrue(guard.swallows(typed))
        // Once only: what is typed next is the person's own.
        assertFalse(guard.swallows(typed))
        // Where the shortcut's key typed nothing, the next key's text is not eaten in its place.
        guard.took(date)
        assertFalse(guard.swallows(press(Key.X, 'x')))
        assertFalse(guard.swallows(typed))
        // A Ctrl shortcut types nothing to take.
        guard.took(press(Key.B, 'b', ctrl = true))
        assertFalse(guard.swallows(typed))
    }

    // Every Alt shortcut the engine lists can be pressed off a Mac (#132), whatever is added to it.
    @Test fun everyAltShortcutOfTheEngineIsAShortcutOffAMac() = Engine().use { engine ->
        val chords = parseShortcuts(engine.commands()).keys.filter { it.alt }
        assertTrue(chords.size > 20, "the engine's Alt shortcuts were not found: $chords")
        assertEquals(emptyList(), chords.filterNot { isShortcutChord(it, optionTypes = false) })
    }

    // Typed text goes through ImeInput only; a key command for it as well doubled every character.
    @Test fun printableKeyIsNotAKeyCommand() {
        assertNull(keyCommand(press(Key.A, 'a')))
        assertNull(keyCommand(press(Key.Spacebar, ' ')))
    }

    @Test fun editingKeysStillMapToCommands() {
        assertEquals("text.backspace", keyCommand(press(Key.Backspace, '\b'))?.command)
        assertEquals("caret.left", keyCommand(press(Key.DirectionLeft))?.command)
        assertEquals("format.bold", keyCommand(press(Key.B, 'b', meta = true))?.command)
    }

    // Shortcuts come from the engine's command list, with Ctrl or Command as Mod.
    @Test fun engineShortcutsMatchKeyPresses() {
        val shortcuts = mapOf(Chord(Key.O, mod = true) to "file.open", Chord(Key.Z, mod = true) to "edit.undo")
        assertEquals("file.open", shortcutCommand(press(Key.O, 'o', ctrl = true), shortcuts)?.command)
        assertEquals("edit.undo", shortcutCommand(press(Key.Z, 'z', meta = true), shortcuts)?.command)
        assertNull(shortcutCommand(press(Key.O, 'o'), shortcuts))
        assertNull(shortcutCommand(press(Key.Q, 'q', ctrl = true), shortcuts))
    }
}
