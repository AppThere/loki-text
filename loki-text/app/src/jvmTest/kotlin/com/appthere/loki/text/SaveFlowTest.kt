package com.appthere.loki.text

import com.appthere.loki.text.engine.Engine
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Saving against a real engine, with the copy to the user's file standing in for Android's. */
class SaveFlowTest {
    private val staged = File.createTempFile("loki-saveflow-", ".docx").apply { delete(); deleteOnExit() }

    private fun Engine.unsaved() = execute("file.info").jsonObject.getValue("dirty").jsonPrimitive.booleanOrNull
    private fun to(path: File) = buildJsonObject { put("path", path.path) }

    private fun saving(publish: (Engine, String) -> String?, command: String = "file.saveAs", params: JsonObject = to(staged), check: (Engine, SaveOutcome) -> Unit) =
        runBlocking {
            Engine().use { engine ->
                engine.insertText("Words worth keeping.")
                val outcome = saveToUsersFile(engine, Mutex(), command, params) { publish(engine, it) }
                check(engine, outcome)
            }
        }

    @Test fun savedOnlyOnceTheUsersFileHoldsIt() = saving({ engine, path ->
        assertEquals(staged.path, path)
        assertEquals(true, engine.unsaved(), "while the copy is on its way, it is not saved")
        null
    }) { engine, outcome ->
        assertIs<SaveOutcome.Saved>(outcome)
        assertEquals(false, engine.unsaved())
    }

    @Test fun aFailedCopyLeavesTheDocumentUnsaved() = saving({ _, _ -> "the drive is gone" }) { engine, outcome ->
        assertEquals("the drive is gone", assertIs<SaveOutcome.CopyFailed>(outcome).why)
        assertEquals(true, engine.unsaved())
    }

    @Test fun aCopyThatThrowsIsAFailureNotASave() = saving({ _, _ -> throw IllegalStateException("provider crashed") }) { engine, outcome ->
        assertIs<SaveOutcome.CopyFailed>(outcome)
        assertEquals(true, engine.unsaved())
    }

    @Test fun whatIsTypedWhileCopyingStaysUnsaved() = saving({ engine, _ -> engine.insertText(" More."); null }) { engine, outcome ->
        assertIs<SaveOutcome.Saved>(outcome)
        assertEquals(true, engine.unsaved())
    }

    // Save with no file yet: the engine asks for a place, and nothing is copied anywhere.
    @Test fun aSaveWithNowhereToGoCopiesNothingAndPassesTheQuestionOn() =
        saving({ _, _ -> error("nothing to copy") }, command = "file.save", params = JsonObject(emptyMap())) { engine, outcome ->
            val asked = assertIs<SaveOutcome.NotSaved>(outcome).requests
            assertEquals("saveAs", asked.single().getValue("open").jsonPrimitive.content)
            assertEquals(true, engine.unsaved())
        }
}
