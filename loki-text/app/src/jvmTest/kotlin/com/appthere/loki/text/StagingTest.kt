package com.appthere.loki.text

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The app's own copies of the user's files, through reopening, failing saves and the app being ended. */
class StagingTest {
    private val dir = Files.createTempDirectory("loki-staging").toFile()
    private val roots = File(dir, "documents")
    private val cache = File(dir, "cache/open")
    private val backups = File(dir, "backups")

    /** As a later run of the app makes it: nothing is carried over but what is on disk. */
    private fun staging() = Staging(roots, listOf(cache), backups)

    @AfterTest fun clean() { dir.deleteRecursively() }

    /** The user's file. [writable] false: every opening to write is refused. */
    private class UsersFile(var holds: String, var writable: Boolean = true) : CopyTarget {
        override fun read(): InputStream = ByteArrayInputStream(holds.toByteArray())
        override fun overwrite(): OutputStream {
            if (!writable) throw IOException("read-only")
            return object : ByteArrayOutputStream() { override fun close() { holds = toByteArray().decodeToString() } }
        }
    }

    private val source = "content://docs/report"
    private fun Staging.openFrom(file: UsersFile, at: String = source) = open(at, "report.docx") { file.read() }!!

    /** A save that doesn't reach [file]: the engine has written the staged copy, and the copy to the file fails. */
    private fun Staging.failedSave(staged: File, text: String, file: UsersFile) {
        prepare(staged.path)!!
        staged.writeText(text)
        file.writable = false
        assertEquals(PublishResult.EarlierVersionKept, publish(staged.path) { file })
        file.writable = true
    }

    @Test fun reopeningNeverReplacesWhatDidntReachTheFile() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)
        staging().failedSave(staged, "my new words", file)
        // From Recents or the picker, in a later run.
        val again = staging().openFrom(file)
        assertEquals(staged, again)
        assertEquals("my new words", again.readText())
        assertTrue(staging().isUnsent(again.path))
    }

    @Test fun onceItIsThereReopeningFetchesTheFileAfresh() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)
        staging().failedSave(staged, "mine", file)
        assertEquals(PublishResult.Done, staging().publish(staged.path) { file })
        file.holds = "changed elsewhere"
        assertEquals("changed elsewhere", staging().openFrom(file).readText())
    }

    // Marked before the engine writes: ended right after that write, the copy is still known not to have got there.
    @Test fun aRunEndedBeforeTheCopyStartedLosesNothing() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)
        staging().prepare(staged.path)!!
        staged.writeText("written by the engine, never copied")
        assertEquals("written by the engine, never copied", staging().openFrom(file).readText())
    }

    @Test fun aMarkTakenBackLeavesNoneButKeepsAnEarlierOne() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)
        staging().prepare(staged.path)!!.invoke()
        assertTrue(!staging().isUnsent(staged.path))
        staging().failedSave(staged, "mine", file)
        staging().prepare(staged.path)!!.invoke()
        assertTrue(staging().isUnsent(staged.path), "the earlier failure still stands")
    }

    @Test fun afterAFailedSaveAsOpeningThatFileGivesTheNewVersion() {
        val file = UsersFile("")
        val staged = staging().forSave(source, "report.docx")!!
        staging().failedSave(staged, "saved as, never arrived", file)
        assertEquals("saved as, never arrived", staging().openFrom(file).readText())
    }

    // Saving another document over the same file must not be what throws the unsent version away.
    @Test fun savingOverAFileWithAnUnsentVersionSetsThatAside() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)
        staging().failedSave(staged, "unsent", file)
        val next = staging().forSave(source, "report.docx")!!
        next.writeText("another document")
        assertTrue(dir.walk().any { it.isFile && it.readText() == "unsent" })
        assertEquals(PublishResult.Done, staging().publish(next.path) { file })
        assertTrue(dir.walk().any { it.isFile && it.readText() == "unsent" }, "and keeps it after the next save works")
    }

    @Test fun givingTheChangesUpFetchesTheFileAgain() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)
        staging().failedSave(staged, "mine", file)
        staging().discard(staged.path)
        assertEquals("old", staging().openFrom(file).readText())
    }

    @Test fun aDownloadThatBreaksLeavesTheAppsCopyAsItWas() {
        val staged = staging().openFrom(UsersFile("whole"))
        val broken = staging().open(source, "report.docx") {
            object : InputStream() {
                var sent = false
                override fun read(): Int = if (sent) throw IOException("lost") else 'x'.code.also { sent = true }
            }
        }
        assertEquals(null, broken)
        assertEquals("whole", staged.readText())
    }

    @Test fun twoFilesOfOneNameNeverShareACopy() {
        assertNotEquals(staging().openFrom(UsersFile("a")), staging().openFrom(UsersFile("b"), "content://docs/elsewhere/report"))
    }

    @Test fun aCopyThatHasLostItsLinkSaysSoAndOtherFilesAreLeftAlone() {
        val orphan = File(cache, "abc/report.docx").apply { parentFile.mkdirs(); writeText("x") }
        assertEquals(PublishResult.LinkLost, staging().publish(orphan.path) { error("no file to copy to") })
        val own = File(dir, "print/job.pdf").apply { parentFile.mkdirs(); writeText("x") }
        assertEquals(PublishResult.Done, staging().publish(own.path) { error("it is the file itself") })
    }

    // The app may be ended while the file is being written: the mark has to be there already.
    @Test fun theMarkIsThereWhileTheCopyIsUnderWay() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)
        staged.writeText("new")
        var marked = false
        val watched = object : CopyTarget {
            override fun read() = file.read()
            override fun overwrite(): OutputStream { marked = staging().isUnsent(staged.path); return file.overwrite() }
        }
        assertEquals(PublishResult.Done, staging().publish(staged.path) { watched })
        assertTrue(marked && !staging().isUnsent(staged.path))
    }

    @Test fun whenTheMarkCantBeMadeNothingIsCopied() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)
        // Where the mark goes there is a folder, so it can't be written.
        File(staged.parentFile, ".loki-unpublished").mkdirs()
        assertEquals(null, staging().prepare(staged.path))
        assertEquals(PublishResult.EarlierVersionKept, staging().publish(staged.path) { error("nothing may be written") })
    }
}
