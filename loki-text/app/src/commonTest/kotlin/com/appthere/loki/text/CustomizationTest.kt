package com.appthere.loki.text

import com.appthere.loki.kit.CommandInfo
import com.appthere.loki.kit.RibbonGroup
import com.appthere.loki.kit.RibbonItem
import com.appthere.loki.kit.RibbonTab
import com.appthere.loki.kit.parseChord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CustomizationTest {
    private val layoutJson = """{"qat":["file.save","edit.undo","file.print"],"tabs":[{"name":"Home"},
        {"custom":true,"groups":[{"commands":[],"name":"New Group"},{"commands":["format.smallCaps","no.such"],"name":"Fav"}],"name":"Mine"},
        {"groups":[{"commands":["format.bold"],"name":"Extra"}],"name":"Insert"},{"hidden":true,"name":"Mailings"},{"name":"Review"},{"name":"Help"}]}"""
    private val layout = parseRibbonLayout(Json.parseToJsonElement(layoutJson))!!
    private val catalog = listOf(
        CommandInfo("format.smallCaps", "Small Caps", "Home › Font", "{}", "Mod+Shift+K", true),
        CommandInfo("format.bold", "Bold", "Home › Font", "{}", "Mod+B", true),
        CommandInfo("edit.find", "Find", "Home › Editing", "{}", "Mod+F / F5", false),
    ).associateBy { it.id }
    private fun tab(name: String) = RibbonTab(name, listOf(RibbonGroup("$name group", listOf(RibbonItem("x.$name", name, "")))))
    private val base = listOf(tab("Home"), tab("Insert"), tab("Mailings"), tab("Review"), tab("Table Design"))

    @Test fun theRibbonFollowsTheLayout() {
        val shown = applyRibbonLayout(base, layout, catalog)
        // Order as laid out, Mailings hidden, a tab the app has no ribbon for (Help) dropped, tool tabs kept after.
        assertEquals(listOf("Home", "Mine", "Insert", "Review", "Table Design"), shown.map { it.name })
        // The tab the person made has only their group with something in it, and only commands the engine has.
        assertEquals(listOf("Fav"), shown[1].groups.map { it.name })
        assertEquals(listOf("format.smallCaps"), shown[1].groups[0].items.map { it.id })
        // A built-in tab keeps its own groups and gets theirs at the end.
        assertEquals(listOf("Insert group", "Extra"), shown[2].groups.map { it.name })
    }

    @Test fun theLayoutRoundTrips() {
        assertEquals(layout, parseRibbonLayout(layout.toJson()))
        assertEquals(listOf("file.save", "edit.undo", "file.print"), layout.qat)
        assertNull(parseRibbonLayout(Json.parseToJsonElement("[]")))
    }

    @Test fun changedKeysReplaceACommandsKeysAndTakeTheKeyFromOthers() {
        val base = mapOf(parseChord("Mod+Shift+K")!! to "format.smallCaps", parseChord("Mod+B")!! to "format.bold", parseChord("F2")!! to "edit.find")
        val keys = applyKeyOverrides(base, KeyCustom(listOf("format.smallCaps" to listOf("F2"), "format.bold" to emptyList())))
        assertEquals("format.smallCaps", keys[parseChord("F2")])
        assertNull(keys[parseChord("Mod+Shift+K")])
        assertNull(keys[parseChord("Mod+B")])
    }

    // Menus, tooltips and the toolbar draw the shortcut text, so it has to say what the keys are now (issue #36).
    @Test fun shownShortcutsFollowTheKeyChanges() {
        val custom = KeyCustom(listOf("format.smallCaps" to listOf("F2"), "format.bold" to emptyList(), "edit.find" to listOf("Mod+Shift+F", "Cmd+F")))
        val shown = applyKeyText(catalog.values.toList(), custom).associate { it.id to it.shortcut }
        assertEquals("F2", shown["format.smallCaps"])
        assertEquals("", shown["format.bold"])
        // Every key the command has now, in the order the engine lists them.
        assertEquals("Mod+Shift+F / Cmd+F", shown["edit.find"])
        // A command the person didn't touch keeps its keys, unless another command was given one of them.
        val taken = applyKeyText(catalog.values.toList(), KeyCustom(listOf("format.smallCaps" to listOf("Mod+F"))))
        assertEquals("F5", taken.first { it.id == "edit.find" }.shortcut)
        assertEquals("Mod+B", taken.first { it.id == "format.bold" }.shortcut)
    }

    @Test fun aKeyGivenToACommandThatHadNoneIsShown() {
        val shown = applyKeyText(listOf(CommandInfo("view.ruler", "Ruler", "View", "{}", "", true)), KeyCustom(listOf("view.ruler" to listOf("Alt+R"))))
        assertEquals("Alt+R", shown.single().shortcut)
    }

    @Test fun theRibbonShowsTheKeyChangesToo() {
        val ribbon = listOf(RibbonTab("Home", listOf(RibbonGroup("Font", listOf(RibbonItem("format.bold", "Bold", "Mod+B"), RibbonItem("format.italic", "Italic", "Mod+I"))))))
        val items = applyRibbonKeyText(ribbon, KeyCustom(listOf("format.bold" to listOf("F2")))).single().groups.single().items
        assertEquals(listOf("F2", "Mod+I"), items.map { it.shortcut })
        assertEquals(listOf("Bold", "Italic"), items.map { it.label })
    }

    @Test fun savedKeysReplayAsRemovalsThenAssignments() {
        val custom = KeyCustom(listOf("format.smallCaps" to listOf("Cmd+Shift+K", "F2"), "edit.find" to listOf("Mod+F")))
        val ops = keyReplay(custom, builtInKeys(catalog.values))
        // Cmd and Mod are the same key, so Small Caps keeps its built-in one and gains F2; Find loses F5.
        assertEquals(
            listOf("""{"remove":{"command":"edit.find","key":"F5"}}""", """{"assign":{"command":"format.smallCaps","key":"F2"}}"""),
            ops.map(JsonObject::toString),
        )
        assertTrue(keyReplay(KeyCustom(emptyList()), builtInKeys(catalog.values)).isEmpty())
    }

    @Test fun keysRoundTripThroughTheSettingsFile() {
        val custom = KeyCustom(listOf("edit.find" to listOf("F2"), "format.bold" to emptyList()))
        assertEquals(custom, parseKeyCustom(JsonObject(mapOf("custom" to custom.toJson()))))
    }
}
