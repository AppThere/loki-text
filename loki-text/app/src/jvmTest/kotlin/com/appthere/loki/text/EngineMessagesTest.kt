package com.appthere.loki.text

import com.appthere.loki.kit.EngineException
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the engine says when a command fails, as the person reads it (#144). */
class EngineMessagesTest {
    @Test fun anUnreadableFileIsRefusedInTheAppsWordsNotTheEngines() {
        val bad = File.createTempFile("broken", ".docx").apply { writeText("this is not a zip"); deleteOnExit() }
        Engine().use { engine ->
            val said = assertFailsWith<EngineException> { engine.execute("file.open", buildJsonObject { put("path", bad.path) }) }.message!!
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
}
