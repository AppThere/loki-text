package com.appthere.loki.kit

/** The user's file as something that can only be read and written over, as a document provider gives it. */
interface CopyTarget {
    /** What the file holds now, or null when it can't be read. */
    fun read(): ByteInput?

    /** A stream that replaces the file's contents (which may be gone as soon as it opens), or null when it can't be written. */
    fun overwrite(): ByteOutput?
}

/** Why a copy to the user's file failed, by what that leaves there. */
internal enum class CopyFailure { EarlierVersionKept, FileMayBeDamaged }

/** In a file's backup folder: its contents as they were before the first save that didn't work. */
private const val LAST_GOOD = "last-good.bak"

/** Is [backups] keeping a good version, because the file it is of may be damaged? */
internal fun mayBeDamaged(backups: LocalFile): Boolean = LocalFile(backups, LAST_GOOD).isFile()

/**
 * Copies [source] over [target], and answers null only once the target reads back as [source]. A provider can't
 * replace a file in one step, so what it holds is first set aside in [backups], a folder of this file's own, and put
 * back after a failure; a file that can't be set aside isn't written over. When it can't be put back, or the app is
 * ended part way, that earlier version stays there until a save works: later tries never replace it, and never claim
 * the file is as it was.
 */
internal fun safeCopy(source: LocalFile, target: CopyTarget, backups: LocalFile): CopyFailure? {
    val good = LocalFile(backups, LAST_GOOD)
    // The file may already be damaged: what it holds now is only what this try has to put back, and no way out of here
    // may then say the file is as it was, unless it is read and found to hold the good version.
    var damagedBefore = mayBeDamaged(backups)
    val nothingWritten = if (damagedBefore) CopyFailure.FileMayBeDamaged else CopyFailure.EarlierVersionKept
    var aside = LocalFile(backups, if (damagedBefore) "attempt.bak" else "$LAST_GOOD.part")
    if (!source.isFile() || !setAside(target, aside)) return nothingWritten
    // It does where a try ended before it had written anything. Then this one starts as if none had.
    if (damagedBefore && same(aside, good)) {
        aside.delete()
        aside = good
        damagedBefore = false
    }
    // Named as the good version only once all of it is here.
    val before = if (damagedBefore || aside == good) aside else good.takeIf { aside.moveTo(it) }
    if (before == null) {
        // A copy of the person's file, of no use now.
        aside.delete()
        return nothingWritten
    }
    return writeOver(source, target, backups, before, damagedBefore)
}

/**
 * The rest of [safeCopy], once what [target] held is set aside as [before]: writes [source] over it, and puts [before]
 * back when that fails.
 */
private fun writeOver(source: LocalFile, target: CopyTarget, backups: LocalFile, before: LocalFile, damagedBefore: Boolean): CopyFailure? {
    if (write(source, target) == Wrote.All && holds(target, source)) {
        backups.deleteRecursively()
        return null
    }
    // Left alone when the failure didn't reach it; else put back.
    val restored = holds(target, before) || (write(before, target) == Wrote.All && holds(target, before))
    if (restored || damagedBefore) before.delete()
    return if (restored && !damagedBefore) CopyFailure.EarlierVersionKept else CopyFailure.FileMayBeDamaged
}

private fun setAside(target: CopyTarget, to: LocalFile): Boolean = runCatching {
    to.getParentFile()?.mkdirs()
    val there = target.read() ?: return false
    there.useInput { i -> to.outputStream().useOutput { i.copyInto(it) } }
}.onFailure { to.delete() }.isSuccess

/** How far a write got: the target never opened, it broke after opening, or everything was handed over. */
private enum class Wrote { Nothing, Part, All }

private fun write(from: LocalFile, target: CopyTarget): Wrote {
    val out = runCatching { target.overwrite() }.getOrNull() ?: return Wrote.Nothing
    // Closing is part of writing: a provider may only report a failure then.
    return if (runCatching { out.useOutput { o -> from.inputStream().useInput { it.copyInto(o) }; o.flush() } }.isSuccess) Wrote.All else Wrote.Part
}

private fun same(one: LocalFile, two: LocalFile): Boolean = runCatching {
    one.inputStream().useInput { a -> two.inputStream().useInput { b -> sameBytes(a, b) } }
}.getOrDefault(false)

private fun holds(target: CopyTarget, file: LocalFile): Boolean = runCatching {
    val there = target.read() ?: return false
    there.useInput { a -> file.inputStream().useInput { b -> sameBytes(a, b) } }
}.getOrDefault(false)

private fun sameBytes(a: ByteInput, b: ByteInput): Boolean {
    val one = ByteArray(COPY_BUFFER)
    val two = ByteArray(COPY_BUFFER)
    // A stream may give less than asked for: each side is filled before the two are compared.
    fun fill(from: ByteInput, into: ByteArray): Int {
        var n = 0
        while (n < into.size) {
            val got = from.read(into, n, into.size - n)
            if (got < 0) break
            n += got
        }
        return n
    }
    while (true) {
        val n = fill(a, one)
        if (n != fill(b, two)) return false
        for (i in 0 until n) if (one[i] != two[i]) return false
        if (n < one.size) return true
    }
}
