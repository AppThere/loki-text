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
        /** Can be read this many times, then no more. */
        var readsLeft = Int.MAX_VALUE
        /** As "wt" may: the file is emptied and then the opening fails, once. */
        var emptiesThenRefuses = false
        /** Bytes the provider drops without saying so. */
        var silentlyKeeps: Int? = null

        override fun read(): InputStream? = if (unreadable || readsLeft-- <= 0) null else ByteArrayInputStream(holds)

        override fun overwrite(): OutputStream? {
            if (refusesWriting) throw IOException("read-only")
            if (emptiesThenRefuses) {
                emptiesThenRefuses = false
                holds = ByteArray(0)
                throw IOException("gone as it opened")
            }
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

    private fun leftBackups() = backups.walk().filter { it.isFile }.toList()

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

    @Test fun aFileThatCantBeReadFirstIsNotWrittenOver() {
        val provider = Provider().apply { unreadable = true }
        assertEquals(CopyFailure.EarlierVersionKept, safeCopy(staged, provider, backups))
        assertContentEquals(old, provider.holds)
    }

    @Test fun aCopyThatCantBeReadBackIsNotTakenAsSaved() {
        val provider = Provider().apply { readsLeft = 1 }
        assertEquals(CopyFailure.FileMayBeDamaged, safeCopy(staged, provider, backups))
        assertContentEquals(old, leftBackups().single().readBytes())
    }

    @Test fun anOpeningThatEmptiesTheFileAndFailsIsPutRight() {
        val provider = Provider().apply { emptiesThenRefuses = true }
        assertEquals(CopyFailure.EarlierVersionKept, safeCopy(staged, provider, backups))
        assertContentEquals(old, provider.holds)
    }

    // The next try finds the damaged file: it must neither take that as the version to keep, nor call it the earlier one.
    @Test fun theGoodVersionIsKeptUntilASaveSucceeds() {
        val provider = Provider().apply { breaks.add(5); breaks.add(2) }
        assertEquals(CopyFailure.FileMayBeDamaged, safeCopy(staged, provider, backups))
        provider.breaks.add(3)
        assertEquals(CopyFailure.FileMayBeDamaged, safeCopy(staged, provider, backups))
        assertContentEquals(old, leftBackups().single().readBytes())
        assertNull(safeCopy(staged, provider, backups))
        assertTrue(leftBackups().isEmpty())
    }

    // A run ended between keeping the good version and writing: the file still holds it, which reading it shows.
    @Test fun aGoodVersionTheFileStillHoldsIsNotCalledDamage() {
        File(backups.apply { mkdirs() }, "last-good.bak").writeBytes(old)
        val provider = Provider().apply { refusesWriting = true }
        assertEquals(CopyFailure.EarlierVersionKept, safeCopy(staged, provider, backups))
        assertTrue(!mayBeDamaged(backups))
    }

    // Found intact, and then damaged by this very try: what it held is still kept.
    @Test fun aGoodVersionFoundIntactIsKeptIfThisTryDamagesTheFile() {
        File(backups.apply { mkdirs() }, "last-good.bak").writeBytes(old)
        val provider = Provider().apply { breaks.add(5); breaks.add(2) }
        assertEquals(CopyFailure.FileMayBeDamaged, safeCopy(staged, provider, backups))
        assertContentEquals(old, leftBackups().single().readBytes())
    }

    // The function's own early ways out, once a good version is being kept.
    @Test fun withADamagedFileNoEarlyWayOutSaysItIsAsItWas() {
        val provider = Provider().apply { breaks.add(5); breaks.add(2) }
        assertEquals(CopyFailure.FileMayBeDamaged, safeCopy(staged, provider, backups))
        assertEquals(CopyFailure.FileMayBeDamaged, safeCopy(File(dir, "gone.docx"), provider, backups), "nothing to copy")
        provider.unreadable = true
        assertEquals(CopyFailure.FileMayBeDamaged, safeCopy(staged, provider, backups), "unreadable")
        assertContentEquals(old, leftBackups().single().readBytes())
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
}
