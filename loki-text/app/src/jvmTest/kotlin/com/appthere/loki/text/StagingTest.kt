package com.appthere.loki.text

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The rules of `docs/saving.md` for the app's copies, followed through sequences of actions. Numbers are the rules'. */
class StagingTest {
    private val dir = Files.createTempDirectory("loki-staging").toFile()
    private val roots = File(dir, "documents")
    private val cache = File(dir, "cache/open")
    private val backups = File(dir, "backups")

    /** As a later run of the app makes it: nothing is carried over but what is on disk. */
    private fun staging(keep: Int = 10) = Staging(roots, listOf(cache), backups, keep)

    @AfterTest fun clean() { dir.deleteRecursively() }

    /** The user's file, which can be offline (unreadable and unwritable) or break part way through a write. */
    private class UsersFile(var holds: String) : CopyTarget {
        var offline = false
        var writable = true
        /** The next openings to write: each lets this many bytes through, then breaks. */
        val breaks = ArrayDeque<Int>()
        /** Run once, with a send under way: its file chosen, and nothing of it written yet. */
        var duringSend: (() -> Unit)? = null
        override fun read(): InputStream? = if (offline) null else ByteArrayInputStream(holds.toByteArray())
        override fun overwrite(): OutputStream {
            duringSend?.also { duringSend = null }?.invoke()
            if (offline || !writable) throw IOException("can't write")
            val limit = breaks.removeFirstOrNull()
            holds = ""
            return object : ByteArrayOutputStream() {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (limit != null && size() + len > limit) {
                        super.write(b, off, limit - size()); holds = toByteArray().decodeToString()
                        throw IOException("lost")
                    }
                    super.write(b, off, len); holds = toByteArray().decodeToString()
                }
            }
        }
    }

    private val source = "content://docs/report"
    private fun Staging.openFrom(file: UsersFile, name: String = "report.docx", at: String = source) = open(at, name) { file.read() }

    /** A save as the app does it: marked, written by the engine, then sent. */
    private fun Staging.save(path: File, text: String, file: UsersFile): PublishResult {
        assertNotNull(prepare(path.path))
        path.writeText(text)
        return publish(path.path) { file }
    }

    private fun Staging.failedSave(path: File, text: String, file: UsersFile) {
        file.writable = false
        assertEquals(PublishResult.EarlierVersionKept, save(path, text, file))
        file.writable = true
    }

    private fun kept(text: String) = dir.walk().any { it.isFile && it.readText() == text }

    // 1, 2
    @Test fun openingAfterAFailedSaveGivesTheUnsentVersionEveryTime() {
        val file = UsersFile("old")
        val first = staging().openFrom(file)!!
        staging().failedSave(first, "my new words", file)
        for (turn in 1..3) {
            val again = staging().openFrom(file)!!
            assertEquals("my new words", again.readText(), "turn $turn")
            assertTrue(staging().isUnsent(again.path))
            assertNotEquals(first, again, "every opening has a copy of its own")
        }
    }

    // 2: even with the file out of reach, and then with nothing unsent there is nothing to stand in for it.
    @Test fun openingGivesNoOlderCopyInPlaceOfAFileThatCantBeRead() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)!!
        file.offline = true
        assertNull(staging().openFrom(file))
        file.offline = false
        staging().failedSave(staged, "unsent", file)
        file.offline = true
        assertEquals("unsent", staging().openFrom(file)!!.readText(), "the unsent version needs no file")
    }

    @Test fun onceItIsSentOpeningFetchesTheFileAfresh() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)!!
        staging().failedSave(staged, "mine", file)
        assertEquals(PublishResult.Done, staging().save(staged, "mine", file))
        file.holds = "changed elsewhere"
        val again = staging().openFrom(file)!!
        assertEquals("changed elsewhere", again.readText())
        assertTrue(!staging().isUnsent(again.path))
    }

    // 3: ended after the engine's write and before the copy, and ended before the engine wrote anything.
    @Test fun aRunEndedBetweenTheWriteAndTheCopyLosesNothing() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)!!
        staging().prepare(staged.path)!!
        staged.writeText("written by the engine, never sent")
        assertEquals("written by the engine, never sent", staging().openFrom(file)!!.readText())
    }

    @Test fun aRunEndedBeforeTheEngineWroteLeavesNothingUnsent() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)!!
        staging().prepare(staged.path)!!
        file.holds = "changed elsewhere"
        val again = staging().openFrom(file)!!
        assertEquals("changed elsewhere", again.readText())
        assertTrue(!staging().isUnsent(again.path))
    }

    // A crashed write must be taken up before a later save, or it would come back over that newer one.
    @Test fun aWriteLeftByACrashDoesNotComeBackOverANewerSave() {
        val file = UsersFile("old")
        val crashed = staging().openFrom(file)!!
        staging().prepare(crashed.path)!!
        crashed.writeText("from the run that ended")
        val next = staging().forSave(source, "report.docx")!!
        assertEquals(PublishResult.Done, staging().save(next, "newer", file))
        assertEquals("newer", staging().openFrom(file)!!.readText())
        assertTrue(kept("from the run that ended"), "and is set aside")
    }

    // 1: choosing Save As, and a save that then never happens, change nothing.
    @Test fun savingAsOverAFileDoesNotTouchItsUnsentVersionUntilSomethingIsSent() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)!!
        staging().failedSave(staged, "unsent", file)
        val chosen = staging().forSave(source, "report.docx")!!
        assertEquals("unsent", staging().openFrom(file)!!.readText(), "chosen, nothing written")
        // The engine refuses.
        staging().prepare(chosen.path)!!.invoke()
        assertEquals("unsent", staging().openFrom(file)!!.readText(), "refused")
    }

    @Test fun anotherWindowsSaveToTheSameFileSetsTheEarlierUnsentVersionAside() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)!!
        staging().failedSave(staged, "first unsent", file)
        val other = staging().forSave(source, "report.docx")!!
        staging().failedSave(other, "second unsent", file)
        assertEquals("second unsent", staging().openFrom(file)!!.readText())
        assertTrue(kept("first unsent"))
    }

    // 1: only the owner gives it up. A provider may rename the file between two openings.
    @Test fun oneCopyCannotGiveUpOrUnmarkAnothersUnsentVersion() {
        val file = UsersFile("old")
        val a = staging().openFrom(file, "a.docx")!!
        val b = staging().openFrom(file, "b.docx")!!
        staging().failedSave(b, "b's words", file)
        staging().prepare(a.path)!!.invoke()
        staging().discard(a.path)
        assertTrue(staging().isUnsent(b.path))
        assertEquals("b's words", staging().openFrom(file)!!.readText())
    }

    // 7: given up text must not come back, also when the file can't be reached.
    @Test fun givenUpTextNeverComesBack() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)!!
        staging().failedSave(staged, "given up", file)
        staging().discard(staged.path)
        assertTrue(!kept("given up"))
        file.offline = true
        assertNull(staging().openFrom(file))
        file.offline = false
        assertEquals("old", staging().openFrom(file)!!.readText())
    }

    // The window that opened the unsent version owns it now, so it can give it up.
    @Test fun whoOpenedTheUnsentVersionCanGiveItUp() {
        val file = UsersFile("old")
        staging().failedSave(staging().openFrom(file)!!, "unsent", file)
        val again = staging().openFrom(file)!!
        staging().discard(again.path)
        assertEquals("old", staging().openFrom(file)!!.readText())
    }

    // 4: another window opening the file between the engine's write and the copy changes nothing that is sent.
    @Test fun openingDuringASaveDoesNotChangeWhatIsSent() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)!!
        staging().prepare(staged.path)!!
        staged.writeText("being saved")
        staging().openFrom(file)
        assertEquals(PublishResult.Done, staging().publish(staged.path) { file })
        assertEquals("being saved", file.holds)
    }

    // A slow provider in one window must not hold up saving in another.
    @Test fun aDownloadUnderWayHoldsUpNothing() {
        val one = staging()
        val staged = one.openFrom(UsersFile("x"), at = "content://docs/other")!!
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val slow = thread {
            one.open(source, "slow.docx") {
                object : InputStream() {
                    override fun read(): Int { started.countDown(); release.await(); return -1 }
                }
            }
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        val saved = CountDownLatch(1)
        val saving = thread { one.prepare(staged.path); one.forSave(source, "slow.docx"); saved.countDown() }
        val inTime = saved.await(5, TimeUnit.SECONDS)
        release.countDown()
        slow.join(); saving.join()
        assertTrue(inTime)
    }

    @Test fun aDownloadThatBreaksGivesNothing() {
        val broken = staging().open(source, "report.docx") {
            object : InputStream() {
                var sent = false
                override fun read(): Int = if (sent) throw IOException("lost") else 'x'.code.also { sent = true }
            }
        }
        assertNull(broken)
        assertTrue(dir.walk().none { it.isFile && it.name == "report.docx" })
    }

    // 6: every way a later save can fail, after one that left the file damaged.
    @Test fun afterDamageNoFailureSaysTheFileIsAsItWas() {
        val file = UsersFile("the good version")
        val staged = staging().openFrom(file)!!
        file.breaks.addAll(listOf(3, 2))
        assertEquals(PublishResult.FileMayBeDamaged, staging().save(staged, "new text, quite long", file))
        fun stillDamaged(how: String, result: PublishResult) {
            assertEquals(PublishResult.FileMayBeDamaged, result, how)
            assertTrue(kept("the good version"), how)
        }
        file.offline = true
        stillDamaged("offline", staging().save(staged, "again", file))
        file.offline = false
        file.writable = false
        stillDamaged("refused", staging().save(staged, "again", file))
        file.writable = true
        staged.delete()
        stillDamaged("nothing to send", staging().publish(staged.path) { file })
        staging().discard(staged.path)
        val next = staging().forSave(source, "report.docx")!!
        file.offline = true
        stillDamaged("after giving up and saving as", staging().save(next, "other", file))
        file.offline = false
        assertEquals(PublishResult.Done, staging().save(next, "finally", file))
        assertTrue(!kept("the good version"), "a save that reads back clears it")
    }

    @Test fun whenTheWriteCantBeRecordedNothingIsSent() {
        val file = UsersFile("old")
        val staged = staging().openFrom(file)!!
        // Where the record goes there is a folder, so it can't be written.
        File(staged.parentFile, ".writing").mkdirs()
        assertNull(staging().prepare(staged.path))
    }

    @Test fun aCopyThatHasLostItsLinkSaysSoAndOtherFilesAreLeftAlone() {
        val orphan = File(cache, "abc/report.docx").apply { parentFile.mkdirs(); writeText("x") }
        assertEquals(PublishResult.LinkLost, staging().publish(orphan.path) { error("no file to copy to") })
        val own = File(dir, "print/job.pdf").apply { parentFile.mkdirs(); writeText("x") }
        assertEquals(PublishResult.Done, staging().publish(own.path) { error("it is the file itself") })
    }

    // 1: the app ended while the unsent version was passing to a new copy, leaving a half-made file beside its record.
    @Test fun aRecordLeftHalfMadeLosesNoUnsentVersion() {
        val file = UsersFile("old")
        staging().failedSave(staging().openFrom(file)!!, "unsent", file)
        val records = dir.walk().filter { it.isFile && it.name == ".owner" }.toList()
        assertTrue(records.isNotEmpty())
        records.forEach { File(it.parentFile, ".owner.part").writeText("half") }
        val again = staging().openFrom(file)!!
        assertEquals("unsent", again.readText())
        assertTrue(staging().isUnsent(again.path))
    }

    // 3: an export is not recorded beforehand, and must still take up what a crash left, or that comes back over it.
    @Test fun aWriteLeftByACrashDoesNotComeBackOverANewerExport() {
        val file = UsersFile("old")
        val crashed = staging().openFrom(file)!!
        staging().prepare(crashed.path)!!
        crashed.writeText("from the run that ended")
        val export = staging().forSave(source, "report.docx")!!.apply { writeText("exported") }
        assertEquals(PublishResult.Done, staging().publish(export.path, document = false) { file })
        val again = staging().openFrom(file)!!
        assertEquals("exported", again.readText())
        assertTrue(!staging().isUnsent(again.path))
        assertTrue(kept("from the run that ended"), "and is set aside")
    }

    /** As the app sends an export: nothing is marked beforehand. */
    private fun Staging.export(text: String, file: UsersFile): PublishResult {
        val path = forSave(source, "report.docx")!!.apply { writeText(text) }
        return publish(path.path, document = false) { file }
    }

    // Another window opens the document while it is being sent, and gives it up there.
    @Test fun givingUpElsewhereDuringASendDoesNotTakeTheFileBeingSent() {
        val file = UsersFile("old")
        val one = staging()
        val staged = one.openFrom(file)!!
        file.duringSend = { one.discard(one.openFrom(file)!!.path) }
        assertEquals(PublishResult.Done, one.save(staged, "being saved", file))
        assertEquals("being saved", file.holds)
        assertTrue(!one.hasUnsent(source))
    }

    @Test fun givingUpElsewhereDuringASendThatFailsKeepsWhatWasBeingSaved() {
        val file = UsersFile("old")
        val one = staging()
        val staged = one.openFrom(file)!!
        file.breaks.add(2)
        file.duringSend = { one.discard(one.openFrom(file)!!.path) }
        assertEquals(PublishResult.EarlierVersionKept, one.save(staged, "being saved", file))
        assertEquals("old", file.holds)
        assertTrue(one.isUnsent(staged.path))
        assertEquals("being saved", one.openFrom(file)!!.readText())
    }

    // A write another run left is taken up while this send is under way.
    @Test fun aWriteTakenUpDuringASendDoesNotTakeTheFileBeingSent() {
        val file = UsersFile("old")
        val one = staging()
        val staged = one.openFrom(file)!!
        val other = one.forSave(source, "report.docx")!!
        file.duringSend = {
            one.prepare(other.path)!!
            other.writeText("written meanwhile")
            one.openFrom(file)
        }
        assertEquals(PublishResult.Done, one.save(staged, "being saved", file))
        assertEquals("being saved", file.holds)
        assertEquals("written meanwhile", one.openFrom(file)!!.readText())
    }

    // An export can be made again: a failed one is not unsent work, and leaves what is.
    @Test fun aFailedExportIsNotKeptAsUnsent() {
        val file = UsersFile("old").apply { writable = false }
        assertEquals(PublishResult.EarlierVersionKept, staging().export("a picture of the pages", file))
        assertTrue(!staging().hasUnsent(source))
        assertEquals("old", staging().openFrom(file)!!.readText())
        file.writable = true
        staging().failedSave(staging().openFrom(file)!!, "unsent work", file)
        file.writable = false
        assertEquals(PublishResult.EarlierVersionKept, staging().export("a picture of the pages", file))
        assertEquals("unsent work", staging().openFrom(file)!!.readText())
        staging().tidy(System.currentTimeMillis())
        assertTrue(dir.walk().none { it.path.contains("sending") }, "nothing is left from sending")
    }

    // An export that got to the file is reported as done even when the version it replaced can't be set aside; that
    // version then stays unsent rather than go.
    @Test fun anExportThatGotThereIsDoneEvenWhenWhatItReplacedCantBeSetAside() {
        val file = UsersFile("old")
        staging().failedSave(staging().openFrom(file)!!, "unsent work", file)
        backups.mkdirs()
        File(backups, "set-aside").writeText("not a folder")
        assertEquals(PublishResult.Done, staging().export("a picture of the pages", file))
        assertEquals("a picture of the pages", file.holds)
        assertEquals("unsent work", staging().openFrom(file)!!.readText())
    }

    // A window reopening a file must not, even for a moment, take away which file the other windows' copies are of.
    @Test fun theLinkCanBeReadWhileTheFileIsOpenedAgain() {
        val one = staging()
        val link = "content://docs/" + "a-long-name-".repeat(2000)
        val held = one.open(link, "long.docx") { "x".byteInputStream() }!!
        val done = java.util.concurrent.atomic.AtomicBoolean()
        val reopening = thread { while (!done.get()) { one.forSave(link, "long.docx"); one.forSave(source, "report.docx") } }
        try {
            repeat(20_000) { assertEquals(link, one.sourceOf(held.path), "read $it") }
        } finally {
            done.set(true)
            reopening.join()
        }
    }

    // Copies made within one millisecond are still let go oldest first.
    @Test fun theLatestCopiesAreTheOnesKept() {
        val one = staging(keep = 5)
        val made = (1..200).map { one.forSave(source, "report.docx")!!.apply { writeText("copy $it") } }
        assertEquals(made.takeLast(5), made.filter { it.isFile })
    }

    @Test fun aWindowWhoseCopyWasLetGoCanStillSave() {
        val file = UsersFile("old")
        val held = staging(keep = 2).openFrom(file)!!
        repeat(5) { staging(keep = 2).forSave(source, "report.docx")!!.writeText("later $it") }
        assertTrue(!held.parentFile.exists(), "it was let go")
        assertEquals(PublishResult.Done, staging(keep = 2).save(held, "from the old window", file))
        assertEquals("from the old window", file.holds)
    }

    private val monthsLater get() = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(90)

    // Documents don't stay in the app for good, but a window or a recent entry still finds its file.
    @Test fun tidyingLetsOldCopiesGoAndKeepsTheLink() {
        val file = UsersFile("private words")
        val staged = staging().openFrom(file)!!
        File(staged.parentFile.parentFile.parentFile, "incoming-cut-off").writeText("half a download")
        staging().tidy(System.currentTimeMillis())
        assertTrue(staged.isFile, "recent ones stay")
        staging().tidy(monthsLater)
        assertTrue(!kept("private words") && !kept("half a download"))
        assertEquals(source, staging().sourceOf(staged.path))
        assertEquals(PublishResult.Done, staging().save(staged, "saved by a window still open", file))
    }

    @Test fun tidyingNeverLetsGoOfWhatIsUnsentOrMightRepairAFile() {
        val file = UsersFile("the good version")
        val staged = staging().openFrom(file)!!
        file.breaks.addAll(listOf(3, 2))
        assertEquals(PublishResult.FileMayBeDamaged, staging().save(staged, "unsent and long enough to break", file))
        val other = "content://docs/other"
        val crashed = staging().openFrom(UsersFile("x"), at = other)!!
        staging().prepare(crashed.path)!!
        crashed.writeText("written before a crash")
        staging().tidy(monthsLater)
        assertTrue(kept("the good version"))
        assertEquals("unsent and long enough to break", staging().openFrom(file)!!.readText())
        assertEquals("written before a crash", staging().openFrom(UsersFile("x"), at = other)!!.readText())
        assertTrue(staging().hasUnsent(source))
    }

    @Test fun oldWorkingCopiesGoButNeverOneThatStillMatters() {
        val file = UsersFile("old")
        val unsentOwner = staging(keep = 2).openFrom(file)!!
        staging(keep = 2).failedSave(unsentOwner, "unsent", file)
        val writing = staging(keep = 2).forSave(source, "report.docx")!!
        staging(keep = 2).prepare(writing.path)!!
        val made = (1..6).map { staging(keep = 2).forSave(source, "report.docx")!!.apply { writeText("copy $it") } }
        assertTrue(made.count { it.isFile } < made.size, "the oldest are gone")
        assertTrue(writing.parentFile.isDirectory, "one with a write under way stays")
        assertEquals("unsent", staging(keep = 2).openFrom(file)!!.readText())
    }
}
