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
import com.appthere.loki.kit.SaveOutcome
import com.appthere.loki.kit.SaveSteps
import com.appthere.loki.kit.fileMayBeDamaged
import com.appthere.loki.kit.parseRecoveryState
import com.appthere.loki.kit.restoreAndWait
import com.appthere.loki.kit.saveToUsersFile

/** Saving against a real engine, with the copy to the user's file standing in for Android's. */
class SaveFlowTest {
    private val staged = File.createTempFile("loki-saveflow-", ".docx").apply { delete(); deleteOnExit() }

    private fun Engine.unsaved() = execute("file.info").jsonObject.getValue("dirty").jsonPrimitive.booleanOrNull
    private fun savingTo(path: File) = buildJsonObject { put("path", path.path) }

    private fun saving(publish: (Engine, String) -> String?, command: String = "file.saveAs", params: JsonObject = savingTo(staged), check: (Engine, SaveOutcome) -> Unit) =
        runBlocking {
            Engine().use { engine ->
                engine.insertText("Words worth keeping.")
                val outcome = saveToUsersFile(engine, Mutex(), command, params, SaveSteps(prepare = { {} }) { path, _ -> publish(engine, path) })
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
            saveToUsersFile(engines[n], Mutex(), "file.saveAs", savingTo(files[n]), SaveSteps(prepare = { {} }, destination = { destination }) { _, _ -> publish(); null })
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

    // Providers that stop answering block their threads for good. Those must not be the ones the editor works on.
    @Test fun stalledProvidersDontTakeTheThreadsEditingRunsOn() = runBlocking<Unit> {
        val many = Runtime.getRuntime().availableProcessors() + 2
        val engines = List(many) { Engine().apply { insertText("Words.") } }
        val files = List(many) { File.createTempFile("loki-stalled-", ".docx").apply { delete(); deleteOnExit() } }
        val started = CountDownLatch(many)
        val release = CountDownLatch(1)
        try {
            val saves = List(many) { n ->
                async { saveToUsersFile(engines[n], Mutex(), "file.saveAs", savingTo(files[n]), SaveSteps(prepare = { {} }) { _, _ -> started.countDown(); release.await(40, TimeUnit.SECONDS); null }) }
            }
            delay(5_000)
            val editing = async(Dispatchers.Default) { true }
            assertTrue(withTimeout(5_000) { editing.await() })
            release.countDown()
            saves.forEach { assertIs<SaveOutcome.Saved>(it.await()) }
            assertEquals(0L, started.count)
        } finally {
            release.countDown()
            coroutineContext.cancelChildren()
            engines.forEach { it.close() }
        }
    }

    // Recovery does one thing at a time, on its own schedule too: asked while at it, the engine refuses a restore.
    @Test fun aCopyAskedForWhileRecoveryIsBusyIsStillRestored() = runBlocking<Unit> {
        val dir = java.nio.file.Files.createTempDirectory("loki-restore").toFile()
        fun Engine.state() = parseRecoveryState(execute("file.recover"))
        fun Engine.enable() = call("loki.enableRecovery", buildJsonObject { put("dir", dir.path) })
        fun Engine.tickUntil(done: () -> Boolean) {
            val until = System.currentTimeMillis() + 20_000
            while (!done() && System.currentTimeMillis() < until) { call("loki.recoveryTick"); Thread.sleep(20) }
        }
        try {
            Engine().use { ended ->
                ended.enable()
                ended.insertText("Typed and never saved.")
                // The engine makes the first copy ten seconds after a change.
                val enough = System.currentTimeMillis() + 11_000
                ended.tickUntil { System.currentTimeMillis() > enough }
            }
            Engine().use { engine ->
                engine.enable()
                engine.tickUntil { !engine.state().busy }
                engine.execute("file.recover", buildJsonObject { put("refresh", true) })
                engine.tickUntil { !engine.state().busy && engine.state().copies.isNotEmpty() }
                val copy = engine.state().copies.single()
                engine.execute("file.recover", buildJsonObject { put("refresh", true) })
                assertTrue(engine.state().busy)
                engine.restoreAndWait(copy.id)
                assertEquals(true, engine.unsaved())
                assertEquals(4, (engine.execute("review.wordCount").jsonObject.getValue("words").jsonPrimitive.content).toInt())
            }
        } finally {
            dir.deleteRecursively()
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
            saveToUsersFile(engine, Mutex(), "file.saveAs", savingTo(staged), SaveSteps(marks.prepare) { _, _ -> null })
            assertEquals(listOf("marked, file not written: ${staged.path}"), marks.log)
            // A plain Save names no path: the document's own is marked.
            marks.log.clear()
            engine.insertText("More.")
            saveToUsersFile(engine, Mutex(), "file.save", JsonObject(emptyMap()), SaveSteps(marks.prepare) { _, _ -> null })
            assertEquals(listOf("marked, file there: ${staged.path}"), marks.log)
        }
    }

    @Test fun whenTheCopyCantBeMarkedNothingIsWritten() = runBlocking {
        Engine().use { engine ->
            engine.insertText("Words.")
            val outcome = saveToUsersFile(engine, Mutex(), "file.saveAs", savingTo(staged), SaveSteps(prepare = { null }) { _, _ -> error("nothing to copy") })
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
            assertFailsWith<EngineException> { saveToUsersFile(engine, Mutex(), "file.saveAs", savingTo(nowhere), SaveSteps(marks.prepare) { _, _ -> null }) }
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

    /** Export a Copy (#102): a copy is not the document. It goes to its place as a file of its own, and the document
     *  keeps its own file and stays unsaved. */
    @Test fun aCopyLeavesTheDocumentItsOwnFileAndUnsaved() = runBlocking {
        Engine().use { engine ->
            engine.insertText("Words worth keeping.")
            val own = File.createTempFile("loki-own-", ".docx").apply { delete(); deleteOnExit() }
            saveToUsersFile(engine, Mutex(), "file.saveAs", savingTo(own), SaveSteps(prepare = { {} }) { _, _ -> null })
            engine.insertText(" More, not saved yet.")
            val copy = File.createTempFile("loki-copy-", ".odt").apply { delete(); deleteOnExit() }
            var prepared = false
            var asDocument: Boolean? = null
            val params = buildJsonObject { put("path", copy.path); put("copy", true) }
            val outcome = saveToUsersFile(engine, Mutex(), "file.saveAs", params, SaveSteps(prepare = { prepared = true; {} }) { _, document -> asDocument = document; null })
            assertIs<SaveOutcome.Saved>(outcome)
            assertTrue(copy.length() > 0, "the copy is written")
            assertEquals(false, asDocument, "the copy is sent as a file of its own, not as the document")
            assertFalse(prepared, "nothing is staged as the document's file")
            val info = engine.execute("file.info").jsonObject
            assertEquals(own.path, info.getValue("path").jsonPrimitive.content, "the document keeps its own file")
            assertEquals(true, engine.unsaved(), "and its unsaved changes")
        }
    }

    /** A copy over the document's own file is refused, with the reason, before anything is written or sent: it would put
     *  the unsaved text into the document's file while the document still counts as unsaved. So is a copy with the
     *  same file name, as upstream refuses it, which a path that differs only in case or by a link can't get past. */
    @Test fun aCopyOverTheDocumentsOwnFileIsRefused() = runBlocking {
        Engine().use { engine ->
            engine.insertText("Words worth keeping.")
            val own = File.createTempFile("loki-own-", ".docx").apply { delete(); deleteOnExit() }
            saveToUsersFile(engine, Mutex(), "file.saveAs", savingTo(own), SaveSteps(prepare = { {} }) { _, _ -> null })
            engine.insertText(" More, not saved yet.")
            val before = own.readBytes()
            for (over in listOf(own.path, own.parentFile.resolve(".").resolve(own.name.uppercase()).path)) {
                var sent = false
                val params = buildJsonObject { put("path", over); put("copy", true) }
                val refused = saveToUsersFile(engine, Mutex(), "file.saveAs", params, SaveSteps(prepare = { {} }) { _, _ -> sent = true; null })
                assertTrue(assertIs<SaveOutcome.Refused>(refused).why.isNotBlank(), "the refusal says why: $over")
                assertFalse(sent, over)
            }
            assertTrue(before.contentEquals(own.readBytes()), "the document's file is untouched")
        }
    }
}
