package com.appthere.loki.text

import kotlin.test.assertNotEquals
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.add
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
        assertEquals("insert.date", shortcutCommand(press(Key.D, 'D', alt = true, shift = true), shortcuts, apple = false)?.command)
        assertNull(shortcutCommand(press(Key.E, '´', alt = true), shortcuts, apple = true))
        // One the engine has no command for is left alone either way.
        assertNull(shortcutCommand(press(Key.J, 'j', alt = true), shortcuts, apple = false))
    }

    // On a Mac the engine puts some commands on Control because Command is taken; each key runs only its own (#136).
    @Test fun controlAndCommandAreDifferentKeysOnAnAppleKeyboard() {
        // As the engine lists them when it is built for a Mac.
        val engine = buildJsonArray {
            for ((id, keys) in listOf("para.reset" to "Ctrl+Q", "format.resetChar" to "Ctrl+Space", "edit.findReplace" to "Mod+H / Ctrl+H", "select.all" to "Mod+A", "para.alignCenter" to "Mod+E")) {
                add(buildJsonObject { put("id", id); put("shortcut", keys) })
            }
        }
        val mac = parseShortcuts(engine, apart = true)
        fun run(e: KeyEvent) = shortcutCommand(e, mac, apple = true)?.command

        assertEquals("para.reset", run(press(Key.Q, 'q', ctrl = true)))
        assertNull(run(press(Key.Q, 'q', meta = true)))
        assertEquals("format.resetChar", run(press(Key.Spacebar, ' ', ctrl = true)))
        assertNull(run(press(Key.Spacebar, ' ', meta = true)))
        // One with a binding of each kind answers to both.
        assertEquals("edit.findReplace", run(press(Key.H, 'h', ctrl = true)))
        assertEquals("edit.findReplace", run(press(Key.H, 'h', meta = true)))
        assertEquals("select.all", run(press(Key.A, 'a', meta = true)))
        // Control+A and Control+E are the system's line keys, not Select All and Center.
        for ((key, command) in listOf(Key.A to "caret.home", Key.E to "caret.end")) {
            assertNull(run(press(key, ctrl = true)))
            assertEquals(command, keyCommand(press(key, ctrl = true), apple = true)?.command)
        }
        // And the app's own table does nothing Command does for a Control key.
        assertNull(keyCommand(press(Key.B, 'b', ctrl = true), apple = true))
        assertEquals("format.bold", keyCommand(press(Key.B, 'b', meta = true), apple = true)?.command)

        // Elsewhere the two are the one command key, as before.
        val other = parseShortcuts(engine, apart = false)
        assertEquals("para.reset", shortcutCommand(press(Key.Q, 'q', ctrl = true), other, apple = false)?.command)
        assertEquals("select.all", shortcutCommand(press(Key.A, 'a', ctrl = true), other, apple = false)?.command)
    }

    // Other Loki apps' engines write `Ctrl+N` for Command+N, so the split is each app's to ask for.
    @Test fun theKitKeepsControlAndCommandAsOneUnlessAnAppAsks() {
        assertEquals(parseChord("Mod+N"), parseChord("Ctrl+N"))
        assertEquals(chordOf(press(Key.N, 'n', meta = true)), chordOf(press(Key.N, 'n', ctrl = true)))
        assertNotEquals(parseChord("Mod+N", apart = true), parseChord("Ctrl+N", apart = true))
    }

    // Windows sends AltGr as Ctrl+Alt: with a Polish layout AltGr+S is how "ś" is typed, not a shortcut (#137).
    @Test fun aCharacterTypedWithAltGrRunsNoEngineShortcut() {
        val shortcuts = mapOf(Chord(Key.S, mod = true, alt = true) to "view.split")
        val typed = press(Key.S, 'ś', ctrl = true, alt = true)
        assertNull(shortcutCommand(typed, shortcuts, apple = false, ctrlAltTypes = true))
    }

    // The app's own table looks at Ctrl alone, so AltGr+N ("ń") would otherwise have made a new document.
    @Test fun aCharacterTypedWithAltGrRunsNothingFromTheAppsKeyTable() {
        for ((key, typed) in listOf(Key.N to 'ń', Key.O to 'ó', Key.Z to 'ż', Key.A to 'ą', Key.C to 'ć', Key.X to 'ź', Key.S to 'ś')) {
            assertNull(keyCommand(press(key, typed, ctrl = true, alt = true), apple = false, ctrlAltTypes = true), "AltGr+$typed")
        }
    }

    // What is not an AltGr character stays a shortcut: no character, the key's own, or a system without AltGr as Ctrl+Alt.
    @Test fun aCtrlAltPressThatTypesNothingElseIsStillAShortcut() {
        val shortcuts = mapOf(
            Chord(Key.S, mod = true, alt = true) to "view.split", Chord(Key.One, mod = true, alt = true) to "para.heading1",
            Chord(Key.Spacebar, mod = true, alt = true) to "x.space",
        )
        fun run(e: KeyEvent, altGr: Boolean = true) = shortcutCommand(e, shortcuts, apple = false, ctrlAltTypes = altGr)?.command
        for (typed in listOf('\uFFFF', 's', 'S', '\u0013')) assertEquals("view.split", run(press(Key.S, typed, ctrl = true, alt = true)), "code ${typed.code}")
        assertEquals("para.heading1", run(press(Key.One, '1', ctrl = true, alt = true)))
        assertEquals("x.space", run(press(Key.Spacebar, ' ', ctrl = true, alt = true)))
        assertEquals("view.split", run(press(Key.S, 'ś', ctrl = true, alt = true), altGr = false))
        // Ctrl alone is never AltGr, whatever it typed.
        assertEquals("format.bold", keyCommand(press(Key.B, 'β', ctrl = true), apple = false, ctrlAltTypes = true)?.command)
    }

    // The page takes the press, so the hidden text field can't run its own Ctrl+V or Ctrl+Z on it. The character comes
    // after, as an event of its own with Ctrl+Alt still held, and that one must get through.
    @Test fun onlyTheAltGrPressIsTakenNotTheCharacterItTypes() {
        val down = press(Key.V, '@', ctrl = true, alt = true)
        val typed = KeyEvent(key = Key.Unknown, type = KeyEventType.Unknown, codePoint = '@'.code, isCtrlPressed = true, isAltPressed = true)
        assertTrue(typesWithAltGr(down, ctrlAltTypes = true))
        assertFalse(typesWithAltGr(typed, ctrlAltTypes = true))
        assertFalse(typesWithAltGr(down, ctrlAltTypes = false))
    }

    // The app's own table answers when the engine's map can't be read: a key must not do something else then (#147).
    @Test fun theAppsKeyTableGivesNoKeyAnotherCommandThanTheEngine() {
        val engine = Engine().use { parseShortcuts(it.commands(), apart = appleKeys) }
        assertTrue(engine.isNotEmpty())
        val different = engine.mapNotNull { (c, id) ->
            val e = press(c.key, meta = c.mod && appleKeys, ctrl = c.ctrl || c.mod && !appleKeys, alt = c.alt, shift = c.shift)
            keyCommand(e)?.command?.takeIf { it != id }?.let { "${chordText(c)}: the engine has $id, the table $it" }
        }
        assertEquals(emptyList(), different)
    }

    // The test above sees only the keys of the system it runs on. These are the engine's where it is built for a Mac.
    @Test fun onAMacTheAppsKeyTableHasTheEnginesMacKeys() {
        fun run(keys: String) = parseChord(keys, apart = true)!!.let { c ->
            keyCommand(press(c.key, meta = c.mod, ctrl = c.ctrl, alt = c.alt, shift = c.shift), apple = true)
        }
        val engine = mapOf(
            "Mod+Shift+S" to "file.saveAs", "Mod+G" to "edit.findNext", "Mod+Shift+G" to "edit.findPrevious",
            "Mod+Left" to "caret.home", "Mod+Right" to "caret.end", "Alt+Tab" to "text.insertTab",
            "Ctrl+Shift+Left" to "para.promote", "Ctrl+Shift+Right" to "para.demote",
            "Ctrl+Shift+Up" to "para.moveUp", "Ctrl+Shift+Down" to "para.moveDown",
        )
        assertEquals(engine, engine.mapValues { (keys, _) -> run(keys)?.command })
        // Option with Shift selects by word, as every Mac text field does.
        assertEquals("caret.wordLeft", run("Alt+Shift+Left")?.command)
        assertEquals("true", run("Alt+Shift+Left")?.params?.get("extend").toString())
    }

    @Test fun escCollapsesTheSelection() {
        assertEquals("select.collapse", keyCommand(press(Key.Escape), apple = false)?.command)
        assertEquals("select.collapse", keyCommand(press(Key.Escape), apple = true)?.command)
    }

    @Test fun shiftInsertPastes() {
        assertEquals("edit.paste", keyCommand(press(Key.Insert, shift = true), apple = false)?.command)
        // Insert on its own is not Paste.
        assertNull(keyCommand(press(Key.Insert), apple = false))
    }

    @Test fun insertSwitchesOvertypeWhenTheOptionIsOn() {
        fun run(e: KeyEvent, on: Boolean = true) = keyCommand(e, apple = false, insertKeyOvertype = on)?.command
        assertEquals("text.overtype", run(press(Key.Insert)))
        assertNull(run(press(Key.Insert), on = false))
        // With a modifier it is another key: Paste with Shift, and nothing of this with Alt.
        assertEquals("edit.paste", run(press(Key.Insert, shift = true)))
        assertNull(run(press(Key.Insert, alt = true)))
    }

    // The desktop sends what a key typed as a second event: after a shortcut it must not reach the document, where it
    // would replace the selection the shortcut was for.
    @Test fun whatAShortcutsKeyTypedIsTakenToo() {
        val typed = KeyEvent(key = Key.Unknown, type = KeyEventType.Unknown, codePoint = '='.code)
        val guard = ShortcutTyping()
        for (chord in listOf(press(Key.Equals, '=', ctrl = true), press(Key.D, 'D', alt = true, shift = true))) {
            assertFalse(guard.swallows(chord))
            guard.took()
            assertTrue(guard.swallows(typed))
            // Once only: what is typed next is the person's own.
            assertFalse(guard.swallows(typed))
        }
        // Where the shortcut's key typed nothing, the next key's text is not eaten in its place.
        guard.took()
        assertFalse(guard.swallows(press(Key.X, 'x')))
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
