package com.appthere.loki.text

import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** The user's file as something that can only be read and written over, as a document provider gives it. */
internal interface CopyTarget {
    /** What the file holds now, or null when it can't be read. */
    fun read(): InputStream?

    /** A stream that replaces the file's contents (which may be gone as soon as it opens), or null when it can't be written. */
    fun overwrite(): OutputStream?
}

/** Why a copy to the user's file failed, by what that leaves there. */
internal enum class CopyFailure { EarlierVersionKept, FileMayBeDamaged }

/**
 * Copies [source] over [target], and answers null only once the target reads back as [source]. A provider can't
 * replace a file in one step, so what it held is first set aside in [backups]; after a failure it is put back, and
 * when even that fails the backup stays there.
 */
internal fun safeCopy(source: File, target: CopyTarget, backups: File): CopyFailure? {
    if (!source.isFile) return CopyFailure.EarlierVersionKept
    var backup: File? = null
    val earlier = runCatching { target.read() }.getOrNull()
    if (earlier != null) {
        val aside = runCatching {
            backups.mkdirs()
            File.createTempFile("earlier-", ".bak", backups).also { file -> earlier.use { i -> file.outputStream().use { i.copyTo(it) } } }
        }.getOrNull()
        // Better not to save than to write over a file whose contents couldn't be kept.
        backup = aside ?: return CopyFailure.EarlierVersionKept
    }
    val wrote = write(source, target)
    if (wrote == Wrote.All && holds(target, source)) {
        backup?.delete()
        return null
    }
    if (wrote == Wrote.Nothing) {
        // It never opened for writing, so the file is as it was.
        backup?.delete()
        return CopyFailure.EarlierVersionKept
    }
    val kept = backup ?: return CopyFailure.FileMayBeDamaged
    // Left alone when the failure didn't reach it; else put back.
    if (holds(target, kept) || (write(kept, target) == Wrote.All && holds(target, kept))) {
        kept.delete()
        return CopyFailure.EarlierVersionKept
    }
    return CopyFailure.FileMayBeDamaged
}

/** How far a write got: the target never opened, it broke after opening, or everything was handed over. */
private enum class Wrote { Nothing, Part, All }

private fun write(from: File, target: CopyTarget): Wrote {
    val out = runCatching { target.overwrite() }.getOrNull() ?: return Wrote.Nothing
    // Closing is part of writing: a provider may only report a failure then.
    return if (runCatching { out.use { o -> from.inputStream().use { it.copyTo(o) }; o.flush() } }.isSuccess) Wrote.All else Wrote.Part
}

private fun holds(target: CopyTarget, file: File): Boolean = runCatching {
    val there = target.read() ?: return false
    there.use { a -> file.inputStream().use { b -> sameBytes(a, b) } }
}.getOrDefault(false)

private fun sameBytes(a: InputStream, b: InputStream): Boolean {
    val one = ByteArray(1 shl 16)
    val two = ByteArray(1 shl 16)
    // A stream may give less than asked for: each side is filled before the two are compared.
    fun fill(from: InputStream, into: ByteArray): Int {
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

/** The file, beside a staged copy, that says which of the user's files it is a copy of. */
private const val SOURCE_FILE = ".loki-source"

/** Keeps, on disk, that [staged] is a copy of [source]; false when that couldn't be written. */
internal fun rememberSource(staged: File, source: String): Boolean = runCatching { File(staged.parentFile, SOURCE_FILE).writeText(source) }.isSuccess

/** The user's file [path] is a staged copy of, if that is known. */
internal fun sourceOf(path: String): String? =
    runCatching { File(File(path).parentFile, SOURCE_FILE).takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() } }.getOrNull()

/** Is [path] a staged copy, under one of [roots], rather than a file that is the user's or the app's own? */
internal fun isStaged(path: String, roots: List<File>): Boolean {
    val file = File(path).absoluteFile.normalize()
    return roots.any { file.startsWith(it.absoluteFile.normalize()) }
}

/** May a staged copy be called [name], or would that be the link's own file? */
internal fun stagedName(name: String): String = if (name == SOURCE_FILE || name == UNPUBLISHED_FILE) "_$name" else name

/** The mark beside a staged copy that holds something the user's file may not. */
private const val UNPUBLISHED_FILE = ".loki-unpublished"

private fun mark(path: String) = File(File(path).parentFile, UNPUBLISHED_FILE)

/** Does the staged copy at [path] hold what never got to the user's file? */
internal fun isUnpublished(path: String): Boolean = mark(path).isFile

/** The staged copy at [path] is the user's file again, as when it has just been copied from it. */
internal fun clearUnpublished(path: String) { mark(path).delete() }

/** [safeCopy] of a staged copy, marked from before the copy starts until it has worked, so a later run knows. */
internal fun publishStaged(staged: File, target: CopyTarget, backups: File): CopyFailure? {
    runCatching { mark(staged.path).writeText(staged.name) }
    return safeCopy(staged, target, backups).also { if (it == null) clearUnpublished(staged.path) }
}
