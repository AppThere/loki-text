package com.appthere.loki.text

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Beside a staged copy: which of the user's files it is a copy of. */
private const val SOURCE_FILE = ".loki-source"

/** Beside a staged copy that may hold what the user's file doesn't: the copy's name. */
private const val UNPUBLISHED_FILE = ".loki-unpublished"

/** A download on its way in, so that a broken one leaves the copy it would replace. */
private const val INCOMING_FILE = ".loki-incoming"

/** How a copy to the user's file ended. [Done] also for a path that is the file itself. */
internal enum class PublishResult { Done, LinkLost, EarlierVersionKept, FileMayBeDamaged }

/**
 * The app's own copies of the user's files, for a system that hands out documents and not paths: the engine reads and
 * writes the copy, which is then copied back. Each of the user's files has one folder under [root], shared by Open and
 * Save As, with the link back kept beside the copy; [root] and [backups] must be storage the system doesn't clear.
 * A copy that may not have reached its file is marked, and nothing here replaces it until it has, or is given up.
 * [legacy] are folders earlier builds staged in.
 */
internal class Staging(private val root: File, private val legacy: List<File>, private val backups: File) {
    private fun key(source: String): String =
        MessageDigest.getInstance("SHA-256").digest(source.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private fun named(name: String): String = if (name in setOf(SOURCE_FILE, UNPUBLISHED_FILE, INCOMING_FILE)) "_$name" else name

    private fun beside(path: String, name: String) = File(File(path).parentFile, name)

    /** The copy in [folder] that hasn't reached the user's file, if there is one. */
    private fun unsent(folder: File): File? =
        File(folder, UNPUBLISHED_FILE).takeIf { it.isFile }?.let { File(folder, it.readText()) }?.takeIf { it.isFile }

    /**
     * A path to open [source] from: the copy that never reached it, if there is one, else a fresh one made from what
     * [read] gives. Null when that can't be had, with any earlier copy left as it was.
     */
    @Synchronized
    fun open(source: String, name: String, read: () -> InputStream?): File? = runCatching {
        val folder = File(root, key(source))
        unsent(folder)?.let { return it }
        folder.mkdirs()
        val incoming = File(folder, INCOMING_FILE)
        try {
            val there = read() ?: return null
            there.use { i -> incoming.outputStream().use { i.copyTo(it) } }
            val file = File(folder, named(name))
            if (!incoming.renameTo(file)) return null
            // A fresh copy of the user's file: nothing in it is missing from there.
            File(folder, UNPUBLISHED_FILE).delete()
            File(folder, SOURCE_FILE).writeText(source)
            file
        } finally {
            incoming.delete()
        }
    }.getOrNull()

    /**
     * The path for the engine to write what will be copied to [source], chosen with Save As. A version that never
     * reached it is first set aside, where no later save clears it away. Null when that, or the link, can't be kept.
     */
    @Synchronized
    fun forSave(source: String, name: String): File? = runCatching {
        val folder = File(root, key(source))
        unsent(folder)?.let { old ->
            old.copyTo(File(backups, "set-aside/${key(source)}-${System.currentTimeMillis()}-${old.name}"))
            File(folder, UNPUBLISHED_FILE).delete()
        }
        folder.mkdirs()
        File(folder, SOURCE_FILE).writeText(source)
        File(folder, named(name))
    }.getOrNull()

    /** The user's file [path] is a staged copy of, if that is known. */
    fun sourceOf(path: String): String? =
        runCatching { beside(path, SOURCE_FILE).takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() } }.getOrNull()

    private fun isStaged(path: String): Boolean {
        val file = File(path).absoluteFile.normalize()
        return (listOf(root) + legacy).any { file.startsWith(it.absoluteFile.normalize()) }
    }

    fun isUnsent(path: String): Boolean = isStaged(path) && beside(path, UNPUBLISHED_FILE).isFile

    private fun mark(path: String): Boolean = runCatching { beside(path, UNPUBLISHED_FILE).writeText(File(path).name) }.isSuccess

    /**
     * Marks the copy at [path], about to be written, as not in the user's file. Answers how to take that back, for a
     * write that never happened, or null when the mark can't be made. Other paths need none.
     */
    @Synchronized
    fun prepare(path: String): (() -> Unit)? {
        if (!isStaged(path)) return {}
        val marked = isUnsent(path)
        if (!mark(path)) return null
        return { if (!marked) beside(path, UNPUBLISHED_FILE).delete() }
    }

    /** The person gave up what the copy at [path] holds: the next opening fetches their file again. */
    fun discard(path: String) {
        if (isStaged(path)) beside(path, UNPUBLISHED_FILE).delete()
    }

    /** Copies the staged copy at [path] to the user's file, which [target] gives for its link. */
    fun publish(path: String, target: (String) -> CopyTarget): PublishResult {
        val source = sourceOf(path) ?: return if (isStaged(path)) PublishResult.LinkLost else PublishResult.Done
        if (!mark(path)) return PublishResult.EarlierVersionKept
        return when (safeCopy(File(path), target(source), File(backups, key(source)))) {
            null -> PublishResult.Done.also { beside(path, UNPUBLISHED_FILE).delete() }
            CopyFailure.EarlierVersionKept -> PublishResult.EarlierVersionKept
            CopyFailure.FileMayBeDamaged -> PublishResult.FileMayBeDamaged
        }
    }
}
