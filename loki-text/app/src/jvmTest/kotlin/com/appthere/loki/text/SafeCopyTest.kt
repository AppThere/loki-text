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
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SafeCopyTest {
    private val dir = Files.createTempDirectory("loki-safecopy").toFile()
    private val backups = File(dir, "backups")
    private val old = "the user's earlier version".toByteArray()
    private val new = "the new version, which is rather longer than the earlier one".toByteArray()
    private val staged = File(dir, "staged.docx").apply { writeBytes(new) }

    @AfterTest fun clean() { dir.deleteRecursively() }

    /** A file as a document provider gives it: opening to write empties it, as "wt" does. */
    private inner class Provider(var holds: ByteArray = old) : CopyTarget {
        /** For each opening to write in turn: how many bytes get through before it breaks; null for all of them. */
        val breaks = ArrayDeque<Int?>()
        var refusesWriting = false
        var unreadable = false
        /** Bytes the provider drops without saying so. */
        var silentlyKeeps: Int? = null

        override fun read(): InputStream? = if (unreadable) null else ByteArrayInputStream(holds)

        override fun overwrite(): OutputStream? {
            if (refusesWriting) throw IOException("read-only")
            val limit = if (breaks.isEmpty()) null else breaks.removeFirst()
            holds = ByteArray(0)
            return object : ByteArrayOutputStream() {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (limit != null && size() + len > limit) {
                        super.write(b, off, limit - size())
                        holds = toByteArray()
                        throw IOException("connection lost")
                    }
                    super.write(b, off, len)
                    holds = toByteArray().let { all -> silentlyKeeps?.let { all.copyOf(minOf(it, all.size)) } ?: all }
                }
            }
        }
    }

    private fun leftBackups() = backups.listFiles().orEmpty().toList()

    @Test fun aGoodCopyPutsTheNewVersionThereAndKeepsNoBackup() {
        val provider = Provider()
        assertNull(safeCopy(staged, provider, backups))
        assertContentEquals(new, provider.holds)
        assertTrue(leftBackups().isEmpty())
    }

    @Test fun aCopyThatBreaksPartWayPutsTheEarlierVersionBack() {
        val provider = Provider().apply { breaks.add(5) }
        assertEquals(CopyFailure.EarlierVersionKept, safeCopy(staged, provider, backups))
        assertContentEquals(old, provider.holds)
    }

    @Test fun aCopyTheProviderQuietlyCutsShortIsNotTakenAsSaved() {
        val provider = Provider().apply { silentlyKeeps = old.size + 3 }
        val failure = safeCopy(staged, provider, backups)
        assertTrue(failure != null && !provider.holds.contentEquals(new), "$failure")
    }

    @Test fun whenTheEarlierVersionCantBePutBackItSaysSoAndKeepsIt() {
        // Breaks while saving, and again while putting the earlier version back.
        val provider = Provider().apply { breaks.add(5); breaks.add(2) }
        assertEquals(CopyFailure.FileMayBeDamaged, safeCopy(staged, provider, backups))
        assertContentEquals(old, leftBackups().single().readBytes(), "the earlier version is still somewhere")
    }

    @Test fun aFileThatCantBeWrittenIsLeftAsItWas() {
        val provider = Provider().apply { refusesWriting = true }
        assertEquals(CopyFailure.EarlierVersionKept, safeCopy(staged, provider, backups))
        assertContentEquals(old, provider.holds)
    }

    // With nothing read first there is nothing to put back, and nothing to check the copy against.
    @Test fun aCopyThatCantBeCheckedIsNotTakenAsSaved() {
        val provider = Provider().apply { unreadable = true }
        assertEquals(CopyFailure.FileMayBeDamaged, safeCopy(staged, provider, backups))
    }

    // Access taken away: it can be neither read nor opened, so nothing was written over.
    @Test fun aFileThatCantBeOpenedAtAllIsNotSaidToBeDamaged() {
        val provider = Provider().apply { unreadable = true; refusesWriting = true }
        assertEquals(CopyFailure.EarlierVersionKept, safeCopy(staged, provider, backups))
    }

    @Test fun nothingToCopyTouchesNothing() {
        val provider = Provider()
        assertEquals(CopyFailure.EarlierVersionKept, safeCopy(File(dir, "gone.docx"), provider, backups))
        assertContentEquals(old, provider.holds)
    }

    // The link to the user's file is kept beside the staged copy, so a later run still has it.
    @Test fun theLinkToTheUsersFileOutlivesTheProcess() {
        val open = File(dir, "open/abc").apply { mkdirs() }
        val copy = File(open, "report.docx").apply { writeText("x") }
        assertTrue(rememberSource(copy, "content://docs/report"))
        // Nothing but the files is carried over: this is what the next run reads.
        assertEquals("content://docs/report", sourceOf(copy.path))
    }

    // A later run that opens the staged copy must know the user's file never got it.
    @Test fun aStagedCopyIsMarkedUntilTheUsersFileHoldsIt() {
        val open = File(dir, "open/abc").apply { mkdirs() }
        val copy = File(open, "report.docx").apply { writeBytes(new) }
        val provider = Provider().apply { breaks.add(5) }
        publishStaged(copy, provider, backups)
        assertTrue(isUnpublished(copy.path), "after a failed copy")
        assertNull(publishStaged(copy, provider, backups))
        assertTrue(!isUnpublished(copy.path), "once it got there")
    }

    @Test fun theMarkIsThereWhileTheCopyIsUnderWay() {
        val open = File(dir, "open/def").apply { mkdirs() }
        val copy = File(open, "report.docx").apply { writeBytes(new) }
        var markedWhenWritten = false
        val provider = object : CopyTarget {
            var holds = old
            override fun read(): InputStream = ByteArrayInputStream(holds)
            override fun overwrite(): OutputStream {
                // The app may be ended here.
                markedWhenWritten = isUnpublished(copy.path)
                return object : ByteArrayOutputStream() { override fun close() { holds = toByteArray() } }
            }
        }
        assertNull(publishStaged(copy, provider, backups))
        assertTrue(markedWhenWritten)
    }

    @Test fun aStagedCopyWithoutItsLinkIsToldApartFromAFileOfTheAppsOwn() {
        val roots = listOf(File(dir, "open"), File(dir, "save"))
        assertTrue(isStaged(File(dir, "open/abc/report.docx").path, roots))
        assertTrue(isStaged(File(dir, "save/abc/report.docx").path, roots))
        assertTrue(!isStaged(File(dir, "print/job.pdf").path, roots))
        assertTrue(!isStaged(File(dir, "opened-elsewhere.docx").path, roots))
        assertNull(sourceOf(File(dir, "open/abc/report.docx").path))
    }
}
