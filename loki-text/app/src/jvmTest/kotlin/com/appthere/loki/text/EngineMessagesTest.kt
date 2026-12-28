package com.appthere.loki.text

import com.appthere.loki.kit.EngineException
import com.appthere.loki.kit.I18n
import com.appthere.loki.kit.TranslationSource
import com.appthere.loki.text.engine.Engine
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** What the engine says when a command fails, as the person reads it (#144). */
class EngineMessagesTest {
    @Test fun anUnreadableFileIsRefusedInTheAppsWordsNotTheEngines() {
        val bad = File.createTempFile("broken", ".docx").apply { writeText("this is not a zip"); deleteOnExit() }
        Engine().use { engine ->
            val said = assertFailsWith<EngineException> { engine.openFile(bad.path, AppFiles) }.message!!
            assertFalse("WordCraft" in said, said)
            assertTrue(APP_NAME in said, said)
            assertTrue(bad.name in said, said)
            assertTrue(said.first().isUpperCase(), said)
        }
    }

    @Test fun otherMessagesThatNameTheEngineNameTheAppInstead() {
        val engines = listOf(
            "this chart was made in another program: WordCraft shows it but can't edit it",
            "this diagram was made in another program: WordCraft shows it but can't edit it",
            "Research Sources needs an online service; WordCraft keeps your documents offline.",
            "WordCraft won't let this program edit the document: refused",
            "no other WordCraft window is open",
        )
        for (said in engines.map(::engineMessage)) {
            assertFalse("WordCraft" in said, said)
            assertTrue(APP_NAME in said, said)
            assertTrue(said.first().isUpperCase(), said)
        }
    }

    @Test fun whyACommandIsOffNamesTheAppNotTheEngine() {
        val reply = """{"disabled":{"chart.editData":"this chart was made in another program: WordCraft shows it but can't edit it"},"on":[]}"""
        val why = parseCommandState(Json.parseToJsonElement(reply)).disabled.getValue("chart.editData")
        assertFalse("WordCraft" in why, why)
        assertTrue(APP_NAME in why, why)
    }

    /** [block] with the interface in a language whose catalog has only [rows]. */
    private fun inGerman(vararg rows: Pair<String, String>, block: () -> Unit) {
        val before = I18n.source
        val files = mapOf("files/i18n/locales.txt" to "de", "files/i18n/de/test.tsv" to rows.joinToString("\n") { (en, de) -> "\t$en\t$de" })
        I18n.source = TranslationSource(listOf("test.tsv"), { files[it]?.encodeToByteArray() })
        try {
            runBlocking { I18n.load("de") }
            block()
        } finally {
            I18n.source = TranslationSource.English
            runBlocking { I18n.load("en") }
            I18n.source = before
        }
    }

    @Test fun whyACommandIsOffIsInTheInterfaceLanguage() = inGerman(
        "the cursor isn't in a table" to "der Cursor ist in keiner Tabelle",
        "this chart was made in another program: WordCraft shows it but can't edit it" to "WordCraft zeigt dieses Diagramm nur an",
    ) {
        // The engine's own words are the catalog's key, so they are asked of the engine and not written out here.
        val row = Engine().use { parseCommandState(it.commandState()).disabled.getValue("table.deleteRow") }
        assertEquals("der Cursor ist in keiner Tabelle", row)
        val reply = """{"disabled":{"chart.editData":"this chart was made in another program: WordCraft shows it but can't edit it"},"on":[]}"""
        val chart = parseCommandState(Json.parseToJsonElement(reply)).disabled.getValue("chart.editData")
        assertEquals("$APP_NAME zeigt dieses Diagramm nur an", chart)
    }

    @Test fun aCommandRefusedBecauseItIsOffSaysWhyInTheInterfaceLanguage() = inGerman("the cursor isn't in a table" to "der Cursor ist in keiner Tabelle") {
        val said = Engine().use { engine -> assertFailsWith<EngineException> { engine.execute("table.deleteRow") }.message }
        assertEquals("Der Cursor ist in keiner Tabelle", said)
    }

    @Test fun aFileThatIsGoneIsSaidInTheAppsWords() {
        val gone = File.createTempFile("gone", ".docx").apply { delete() }
        val said = Engine().use { engine -> assertFailsWith<EngineException> { engine.openFile(gone.path, AppFiles) }.message!! }
        assertTrue(APP_NAME in said && gone.name in said, said)
        assertFalse("os error" in said || gone.parent in said, said)
    }

    // What the system said is told apart by its number, which means one thing on Windows and another elsewhere.
    @Test fun aFileTheSystemRefusesIsSaidInTheAppsWords() {
        val refused = listOf("/home/me/a.docx: Permission denied (os error 13)", "C:\\Docs\\a.docx: Access is denied. (os error 5)").map(::engineMessage)
        assertEquals(1, refused.toSet().size, "$refused")
        val full = listOf("/home/me/a.docx: No space left on device (os error 28)", "C:\\Docs\\a.docx: There is not enough space on the disk. (os error 112)").map(::engineMessage)
        assertEquals(1, full.toSet().size, "$full")
        assertNotEquals(refused.first(), full.first())
        for (said in refused + full) assertTrue("a.docx" in said && "os error" !in said, said)
        // One it has no words for keeps the system's, which may be all there is to go on.
        assertTrue("Input/output error" in engineMessage("/home/me/a.docx: Input/output error (os error 5)"))
    }

    // `guided` and `explain` in the engine's safe_save.rs, each ending: they need a folder no test can count on.
    @Test fun aFolderThatRefusesASaveStillSaysHowToSave() {
        val refused = "/home/me/a.docx: Permission denied (os error 13)."
        val said = listOf("WordCraft can't create files in this folder.", "This folder doesn't let WordCraft create the temporary file a safe save needs, so the existing file was left unchanged.")
            .flatMap { why ->
                listOf("get write access to this folder", "allow WordCraft to use this folder in System Settings › Privacy & Security › Files and Folders")
                    .map { "$refused $why Use Save As to save the document in another folder, or $it, then save again." }
            }.map(::engineMessage)
        assertEquals(4, said.toSet().size, "$said")
        for (it in said) assertTrue("Save As" in it && "os error" !in it && "WordCraft" !in it, it)
        val mac = engineMessage("$refused macOS may be blocking WordCraft from this folder: allow it in System Settings › Privacy & Security › Files and Folders, or save somewhere else")
        assertTrue("System Settings" in mac && APP_NAME in mac && "os error" !in mac, mac)
    }

    @Test fun aFailureThatNamesNoFileIsNotTakenForOne() {
        val said = engineMessage("Could not rename document: No such file or directory (os error 2)")
        assertTrue(said.startsWith("Could not rename document"), said)
    }

    @Test fun aFileOfNoKnownKindIsRefusedInTheAppsWords() {
        val odd = File.createTempFile("odd", ".xyz").apply { writeBytes(ByteArray(64) { (it * 7).toByte() }); deleteOnExit() }
        val said = Engine().use { engine -> assertFailsWith<EngineException> { engine.openFile(odd.path, AppFiles) }.message!! }
        assertTrue(APP_NAME in said && odd.name in said, said)
        assertFalse("unsupported format" in said || odd.parent in said, said)
    }

    // Opening asks for the password; the other ways to use a file, such as a template, only say it needs one.
    @Test fun aDocumentWithAPasswordSaysSoInTheInterfaceLanguage() = inGerman("A password is required to open this document." to "Kennwort erforderlich") {
        val locked = File.createTempFile("locked", ".docx").apply { delete(); deleteOnExit() }
        Engine().use { it.execute("file.saveAs", buildJsonObject { put("path", locked.path); put("password", "secret") }) }
        Engine().use { engine ->
            val refused = assertFailsWith<EngineException> { engine.openFile(locked.path, AppFiles) }
            assertEquals("Kennwort erforderlich", refused.message)
            assertEquals(EngineCode.PasswordRequired, refused.code)
            val wrong = assertFailsWith<EngineException> { engine.openFile(locked.path, AppFiles, "guess") }
            assertEquals(wrongPasswordMessage(), wrong.message)
        }
    }

    @Test fun aZoteroFailureNamesTheAppNotTheEngine() {
        for (ended in listOf(""""error":"WordCraft won't let this program edit the document: refused"""", """"errors":["WordCraft doesn't support that"]""")) {
            val said = parseZoteroPoll(Json.parseToJsonElement("""{"ended":{$ended}}""")).ended!!.message
            assertTrue(APP_NAME in said && "WordCraft" !in said, said)
        }
    }
}
