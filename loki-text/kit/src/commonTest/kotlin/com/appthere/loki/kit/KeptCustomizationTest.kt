package com.appthere.loki.kit

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KeptCustomizationTest {
    private val tabs = listOf("Home", "Insert", "Design", "Review", "View")
    private val known = setOf("file.save", "edit.undo", "edit.redo", "format.bold", "format.italic", "slide.new", "view.notes")
    private val keys = mapOf("format.bold" to listOf("Mod+B"), "format.italic" to listOf("Mod+I"), "file.save" to listOf("Mod+S"))

    private fun kept(ribbon: String? = null, saved: String? = null) = KeptCustomization(
        tabs, setOf("Table Design", "Shape Format"), listOf("file.save", "edit.undo", "edit.redo"), known, keys,
        ribbon?.let { Json.parseToJsonElement(it) }, saved?.let { Json.parseToJsonElement(it) },
    )

    private fun run(k: KeptCustomization, json: String) = k.customizeRibbon(Json.parseToJsonElement(json) as JsonObject)
    private fun keys(k: KeptCustomization, json: String) = k.customizeKeyboard(Json.parseToJsonElement(json) as JsonObject)
    private fun names(k: KeptCustomization) = k.layout.tabs.map { it.name }
    private fun text(o: JsonObject, key: String) = (o[key] as? JsonPrimitive)?.contentOrNull
    private fun flag(o: JsonObject, key: String) = (o[key] as? JsonPrimitive)?.booleanOrNull

    @Test fun untouchedItIsTheBuiltInRibbonAndSavesNothing() {
        val k = kept()
        assertEquals(tabs, names(k))
        assertEquals(listOf("file.save", "edit.undo", "edit.redo"), k.layout.qat)
        assertNull(k.ribbonToSave())
        assertNull(k.keysToSave())
        // Reading answers what the dialog shows.
        assertEquals(k.layout, parseRibbonLayout(run(k, "{}")))
    }

    @Test fun aNewTabGetsANameOfItsOwnAndAGroup() {
        val k = kept()
        assertEquals("New Tab", text(run(k, """{"newTab":{"after":"Home"}}"""), "tab"))
        assertEquals("New Tab 2", text(run(k, """{"newTab":{}}"""), "tab"))
        assertEquals(listOf("Home", "New Tab") + tabs.drop(1) + "New Tab 2", names(k))
        assertEquals(listOf("New Group"), k.layout.tabs[1].groups.map { it.first })
        // A tool tab's name and a built-in tab's name, in any case, are taken.
        assertEquals("table design 2", text(run(k, """{"newTab":{"name":"table design"}}"""), "tab"))
        assertEquals("Review 2", text(run(k, """{"newTab":{"name":"  Review "}}"""), "tab"))
    }

    @Test fun commandsGoIntoGroupsOncePerGroupAndOnlyKnownOnes() {
        val k = kept()
        run(k, """{"newGroup":{"tab":"Insert","name":"Mine"}}""")
        assertEquals(true, flag(run(k, """{"add":{"tab":"Insert","group":"Mine","command":"format.bold"}}"""), "added"))
        assertEquals(false, flag(run(k, """{"add":{"tab":"Insert","group":"Mine","command":"format.bold"}}"""), "added"))
        run(k, """{"add":{"tab":"Insert","group":"Mine","command":"slide.new","after":"nothing.there"}}""")
        run(k, """{"add":{"tab":"Insert","group":"Mine","command":"view.notes","after":"format.bold"}}""")
        assertEquals(listOf("format.bold", "view.notes", "slide.new"), k.layout.tabs[1].groups.single().second)
        val e = assertFailsWith<IllegalArgumentException> { run(k, """{"add":{"tab":"Insert","group":"Mine","command":"no.such"}}""") }
        assertEquals("unknown command `no.such`", e.message)
        assertFailsWith<IllegalArgumentException> { run(k, """{"add":{"tab":"Insert","group":"Theirs","command":"format.bold"}}""") }
        run(k, """{"move":{"tab":"Insert","group":"Mine","command":"slide.new","by":-5}}""")
        assertEquals(listOf("slide.new", "format.bold", "view.notes"), k.layout.tabs[1].groups.single().second)
        run(k, """{"remove":{"tab":"Insert","group":"Mine","command":"format.bold"}}""")
        assertEquals(listOf("slide.new", "view.notes"), k.layout.tabs[1].groups.single().second)
    }

    @Test fun builtInTabsAreHiddenNotRemovedOrRenamed() {
        val k = kept()
        assertFailsWith<IllegalArgumentException> { run(k, """{"remove":{"tab":"Design"}}""") }
        assertFailsWith<IllegalArgumentException> { run(k, """{"rename":{"tab":"Design","to":"Looks"}}""") }
        run(k, """{"hide":"Design"}""")
        assertTrue(k.layout.tabs.single { it.name == "Design" }.hidden)
        run(k, """{"show":"Design"}""")
        // Shown again, nothing is left to keep.
        assertNull(k.ribbonToSave())
    }

    @Test fun theirOwnTabsAreRenamedMovedAndRemoved() {
        val k = kept()
        run(k, """{"newTab":{"name":"Mine"}}""")
        assertEquals("Fav", text(run(k, """{"rename":{"tab":"Mine","to":"Fav"}}"""), "name"))
        assertFailsWith<IllegalArgumentException> { run(k, """{"rename":{"tab":"Fav","to":"insert"}}""") }
        run(k, """{"move":{"tab":"Fav","by":-2}}""")
        assertEquals(listOf("Home", "Insert", "Design", "Fav", "Review", "View"), names(k))
        run(k, """{"remove":{"tab":"Fav"}}""")
        assertEquals(tabs, names(k))
        assertNull(k.ribbonToSave())
    }

    @Test fun theQuickAccessToolbar() {
        val k = kept()
        assertEquals(true, flag(run(k, """{"qatAdd":"format.bold"}"""), "added"))
        assertEquals(false, flag(run(k, """{"qatAdd":"format.bold"}"""), "added"))
        run(k, """{"qatMove":{"command":"format.bold","by":-1}}""")
        assertEquals(true, flag(run(k, """{"qatRemove":"edit.undo"}"""), "removed"))
        assertEquals(listOf("file.save", "format.bold", "edit.redo"), k.layout.qat)
        assertFailsWith<IllegalArgumentException> { run(k, """{"qatMove":{"command":"edit.undo","by":1}}""") }
        assertFailsWith<IllegalArgumentException> { run(k, """{"qatMove":{"command":"format.bold"}}""") }
        // Resetting the ribbon keeps the toolbar, and the other way round.
        run(k, """{"hide":"View"}""")
        run(k, """{"reset":"ribbon"}""")
        assertEquals(listOf("file.save", "format.bold", "edit.redo"), k.layout.qat)
        run(k, """{"reset":"qat"}""")
        assertNull(k.ribbonToSave())
        assertFailsWith<IllegalArgumentException> { run(k, """{"reset":"keys"}""") }
    }

    @Test fun whatIsSavedComesBackAndTheLayoutCanBeSetWhole() {
        val k = kept()
        run(k, """{"newTab":{"name":"Mine","after":"Insert"}}""")
        run(k, """{"add":{"tab":"Mine","group":"New Group","command":"format.italic"}}""")
        run(k, """{"hide":"Review"}""")
        val again = kept(ribbon = k.ribbonToSave().toString())
        assertEquals(k.layout, again.layout)
        // The toolbar wasn't changed, so it isn't saved and follows the default.
        assertNull(k.ribbonToSave()!!["qat"])
        // A layout set whole (the dialog's undo) replaces everything.
        val fresh = kept()
        run(fresh, """{"layout":${k.layout.toJson()}}""")
        assertEquals(k.layout, fresh.layout)
    }

    @Test fun aDamagedOrStaleSaveStillGivesEveryBuiltInTab() {
        val k = kept(ribbon = """{"tabs":[{"name":"Home"},{"name":"Gone"},{"name":"Mine","custom":true,"groups":[{"name":"G","commands":["format.bold","no.such",3]}]},
            {"name":"Home","custom":true},{"name":"View"}],"qat":["no.such","file.save"]}""")
        // Missing built-in tabs come back after the tab before them; a made tab can't take a built-in name.
        assertEquals(listOf("Home", "Insert", "Design", "Review", "Mine", "View"), names(k))
        assertEquals(listOf("format.bold"), k.layout.tabs[4].groups.single().second)
        assertEquals(listOf("file.save"), k.layout.qat)
        // Something that isn't a layout at all is no layout.
        assertEquals(tabs, names(kept(ribbon = "[1,2]")))
    }

    @Test fun aKeyGivenToACommandIsTakenFromTheOneThatHadIt() {
        val k = kept()
        val r = keys(k, """{"assign":{"command":"format.italic","key":"Mod+B"}}""")
        assertEquals("format.bold", text(r, "replaced"))
        assertEquals("format.italic", text(keys(k, """{"key":"Mod+B"}"""), "assignedTo"))
        assertEquals(listOf("format.bold" to emptyList(), "format.italic" to listOf("Mod+I", "Mod+B")), k.keys.commands)
        assertEquals(k.keys, parseKeyCustom(r))
        // A key nothing has is assigned to nothing.
        assertNull(text(keys(k, """{"key":"Mod+Shift+F2"}"""), "assignedTo"))
        val e = assertFailsWith<IllegalArgumentException> { keys(k, """{"assign":{"command":"format.bold","key":"Mod+Nope"}}""") }
        assertEquals("`Mod+Nope` isn't a key (e.g. Mod+Shift+K, Alt+F7, F2)", e.message)
    }

    @Test fun keysBackAsTheyWereAreNotKeptAsChanges() {
        val k = kept()
        keys(k, """{"remove":{"command":"file.save","key":"Mod+S"}}""")
        assertEquals(listOf("file.save" to emptyList<String>()), k.keys.commands)
        assertEquals(false, flag(keys(k, """{"remove":{"command":"file.save","key":"Mod+S"}}"""), "removed"))
        keys(k, """{"assign":{"command":"file.save","key":"Cmd+S"}}""")
        assertNull(k.keysToSave())
        keys(k, """{"assign":{"command":"slide.new","key":"Mod+M"}}""")
        val again = kept(saved = k.keysToSave().toString())
        assertEquals(listOf("Mod+M"), (keys(again, """{"command":"slide.new"}""")["keys"] as kotlinx.serialization.json.JsonArray).map { (it as JsonPrimitive).content })
        keys(again, """{"reset":true}""")
        assertNull(again.keysToSave())
    }
}
