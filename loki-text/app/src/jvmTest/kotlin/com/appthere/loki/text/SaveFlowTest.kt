package com.appthere.loki.text

import com.appthere.loki.text.engine.Engine
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import com.appthere.loki.text.engine.EngineException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
    private fun savingTo(path: File) = buildJsonObject { put("path", path.path) }

    private fun saving(publish: (Engine, String) -> String?, command: String = "file.saveAs", params: JsonObject = savingTo(staged), check: (Engine, SaveOutcome) -> Unit) =
        runBlocking {
            Engine().use { engine ->
                engine.insertText("Words worth keeping.")
                val outcome = saveToUsersFile(engine, Mutex(), command, params, prepare = { {} }) { publish(engine, it) }
                check(engine, outcome)
            }
        }

    @Test fun savedOnlyOnceTheUsersFileHoldsIt() = saving({ engine, path ->
        assertEquals(staged.path, path)
        assertEquals(true, engine.unsaved(), "while the copy is on its way, it is not saved")
        null
    }) { engine, outcome ->
        assertTrue(assertIs<SaveOutcome.Saved>(outcome).upToDate)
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

    // Not up to date: whoever saved in order to close or open something else must not go on as if all were saved.
    @Test fun whatIsTypedWhileCopyingStaysUnsaved() = saving({ engine, _ -> engine.insertText(" More."); null }) { engine, outcome ->
        assertFalse(assertIs<SaveOutcome.Saved>(outcome).upToDate)
        assertEquals(true, engine.unsaved())
    }

    @Test fun aPasswordSetWhileCopyingIsNotSaidToBeSaved() =
        saving({ engine, _ -> engine.execute("file.encrypt", buildJsonObject { put("password", "correct horse battery") }); null }) { engine, outcome ->
            assertFalse(assertIs<SaveOutcome.Saved>(outcome).upToDate)
            assertEquals(true, engine.unsaved())
        }

    // An exception's own words mean nothing to the person, and don't say what became of the file.
    @Test fun aThrownCopyIsExplainedByWhatBecameOfTheFile() = saving({ _, _ -> throw IllegalStateException("EIO 5 at 0x7f") }) { _, outcome ->
        assertEquals(fileMayBeDamaged(), assertIs<SaveOutcome.CopyFailed>(outcome).why)
    }

    // One provider that stops answering must not stop every window from saving. Two saves to one file still take turns.
    @Test fun anUploadThatHangsHoldsUpOnlySavesToTheSameFile() = runBlocking<Unit> {
        val engines = List(3) { Engine().apply { insertText("Words.") } }
        val files = List(3) { File.createTempFile("loki-turns-", ".docx").apply { delete(); deleteOnExit() } }
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        fun save(n: Int, destination: String, publish: () -> Unit = {}) = async {
            saveToUsersFile(engines[n], Mutex(), "file.saveAs", savingTo(files[n]), prepare = { {} }, destination = { destination }) { publish(); null }
        }
        try {
            val hung = save(0, "one") { started.countDown(); release.await(30, TimeUnit.SECONDS) }
            withContext(Dispatchers.IO) { assertTrue(started.await(10, TimeUnit.SECONDS)) }
            assertIs<SaveOutcome.Saved>(withTimeout(10_000) { save(1, "two").await() })
            val second = save(2, "one")
            delay(500)
            assertFalse(second.isCompleted, "it waits for the first to the same file")
            assertFalse(files[2].exists(), "and the engine writes nothing meanwhile")
            release.countDown()
            assertIs<SaveOutcome.Saved>(hung.await())
            assertIs<SaveOutcome.Saved>(second.await())
        } finally {
            release.countDown()
            coroutineContext.cancelChildren()
            engines.forEach { it.close() }
        }
    }

    private class Marks {
        val log = mutableListOf<String>()
        val prepare: (String) -> (() -> Unit)? = { path -> log += "marked, file ${if (File(path).exists()) "there" else "not written"}: $path"; { log += "abandoned" } }
    }

    // Marked before the engine writes: ended at any point after, a later run knows the person's file may not have it.
    @Test fun theCopyIsMarkedBeforeTheEngineWritesIt() = runBlocking {
        Engine().use { engine ->
            val marks = Marks()
            saveToUsersFile(engine, Mutex(), "file.saveAs", savingTo(staged), marks.prepare) { null }
            assertEquals(listOf("marked, file not written: ${staged.path}"), marks.log)
            // A plain Save names no path: the document's own is marked.
            marks.log.clear()
            engine.insertText("More.")
            saveToUsersFile(engine, Mutex(), "file.save", JsonObject(emptyMap()), marks.prepare) { null }
            assertEquals(listOf("marked, file there: ${staged.path}"), marks.log)
        }
    }

    @Test fun whenTheCopyCantBeMarkedNothingIsWritten() = runBlocking {
        Engine().use { engine ->
            engine.insertText("Words.")
            val outcome = saveToUsersFile(engine, Mutex(), "file.saveAs", savingTo(staged), prepare = { null }) { error("nothing to copy") }
            assertIs<SaveOutcome.CopyFailed>(outcome)
            assertFalse(staged.exists())
            assertEquals(true, engine.unsaved())
        }
    }

    @Test fun aSaveTheEngineRefusesTakesItsMarkBack() = runBlocking {
        Engine().use { engine ->
            val marks = Marks()
            val nowhere = File(staged.path, "no/such/folder.docx")
            staged.writeText("a file, so nothing can be made under it")
            assertFailsWith<EngineException> { saveToUsersFile(engine, Mutex(), "file.saveAs", savingTo(nowhere), marks.prepare) { null } }
            assertEquals("abandoned", marks.log.last())
        }
    }

    // Save with no file yet: the engine asks for a place, and nothing is copied anywhere.
    @Test fun aSaveWithNowhereToGoCopiesNothingAndPassesTheQuestionOn() =
        saving({ _, _ -> error("nothing to copy") }, command = "file.save", params = JsonObject(emptyMap())) { engine, outcome ->
            val asked = assertIs<SaveOutcome.NotSaved>(outcome).requests
            assertEquals("saveAs", asked.single().getValue("open").jsonPrimitive.content)
            assertEquals(true, engine.unsaved())
        }
}
