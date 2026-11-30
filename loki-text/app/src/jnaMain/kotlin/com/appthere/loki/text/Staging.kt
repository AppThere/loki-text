package com.appthere.loki.text

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** In a file's folder: which of the user's files it is. */
private const val SOURCE_FILE = "source"

/** In a file's folder: the working copies, each in a folder of its own. */
private const val WORK = "work"

/** In a file's folder: the unsent version, in a folder of its own that [CURRENT] names. */
private const val UNSENT = "unsent"
private const val CURRENT = "current"

/** In the unsent version's folder: the one that holds the document, apart from anything else kept there. */
private const val DOCUMENT = "document"

/** Beside that: the working copy the unsent version belongs to. */
private const val OWNER = ".owner"

/** Beside a working copy the engine is about to write: its name, and what it held. */
private const val WRITING = ".writing"

/** The start of the name of a file or folder in a file's folder that is only there while something is under way. */
private const val INCOMING = "incoming-"
private const val SENDING = "sending-"

/** How long the working copies of a file with nothing unsent are kept after they last changed. */
private val KEPT_FOR = TimeUnit.DAYS.toMillis(30)

/** A download or a send older than this was cut off. */
private val CUT_OFF_AFTER = TimeUnit.DAYS.toMillis(1)

/** Counts the names this run has made. */
private val made = AtomicLong()

/** How a copy to the user's file ended. [Done] also for a path that is the file itself. */
internal enum class PublishResult { Done, LinkLost, EarlierVersionKept, FileMayBeDamaged }

/**
 * The app's copies of the user's files, for a system that hands out documents and not paths. It is the one place that
 * applies the rules of `docs/saving.md`; the rule numbers here are that file's.
 *
 * Each of the user's files has a folder under [root]. A working copy, which the engine reads and writes, is made anew
 * for every opening and Save As and never written by anything else. The unsent version is a separate file taken from a
 * working copy once the engine has written it. [root] and [backups] must be storage the system doesn't clear. [legacy]
 * are folders earlier builds staged in, [keep] how many working copies of a file are kept.
 *
 * Changes to what is unsent are made one at a time, on this object: one per process.
 */
internal class Staging(private val root: File, private val legacy: List<File>, private val backups: File, private val keep: Int = 10) {
    private val lock = Any()

    private fun key(source: String): String =
        MessageDigest.getInstance("SHA-256").digest(source.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private fun folder(source: String) = File(root, key(source))
    private fun good(source: String) = File(backups, key(source))

    // Names sort in the order they were made, also within one millisecond.
    private fun fresh() = "%013d-%09d-%s".format(System.currentTimeMillis(), made.incrementAndGet(), UUID.randomUUID().toString().take(8))

    private fun named(name: String): String = if (name == WRITING) "_$name" else name

    /** The user's file's folder that [path] is a working copy in, if it is one. */
    private fun folderOf(path: String): File? {
        val work = File(path).absoluteFile.normalize().parentFile?.parentFile ?: return null
        val folder = work.parentFile ?: return null
        return folder.takeIf { work.name == WORK && folder.parentFile == root.absoluteFile.normalize() }
    }

    private fun idOf(path: String): String = File(path).parentFile.name

    /** Records which of the user's files [folder] is of. The other windows read it at any moment, so it is never part written. */
    private fun link(folder: File, source: String) {
        val file = File(folder, SOURCE_FILE)
        if (!file.isFile || file.readText() != source) replace(folder, file, source)
    }

    /** The user's file [path] is a working copy of, if that is known. */
    fun sourceOf(path: String): String? =
        runCatching { folderOf(path)?.let { File(it, SOURCE_FILE) }?.takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() } }.getOrNull()

    private fun isStaged(path: String): Boolean {
        val file = File(path).absoluteFile.normalize()
        return (listOf(root) + legacy).any { file.startsWith(it.absoluteFile.normalize()) }
    }

    private class Unsent(val folder: File, val file: File, val owner: String)

    private fun unsent(folder: File): Unsent? = runCatching {
        val at = File(folder, "$UNSENT/${File(folder, "$UNSENT/$CURRENT").readText()}")
        val file = File(at, DOCUMENT).listFiles().orEmpty().single()
        Unsent(at, file, File(at, OWNER).readText())
    }.getOrNull()

    /** Replaces [file]'s text in one step. What a run that ends part way leaves is in [folder], where nothing reads it. */
    private fun replace(folder: File, file: File, text: String) {
        val part = File(folder, "$INCOMING${fresh()}").apply { writeText(text) }
        // Java's rename may put a file where an empty folder was, which is not replacing a file.
        check(!file.isDirectory && part.renameTo(file)) { part.delete(); "couldn't replace ${file.name}" }
    }

    private fun hash(file: File): String {
        if (!file.isFile) return "none"
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { i ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = i.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Keeps a set-aside copy of [version], an unsent version of [folder]'s file that something newer replaces. In a folder
     * of its own, so its name is the file's and no longer.
     */
    private fun setAside(folder: File, version: Unsent) {
        version.file.copyTo(File(backups, "set-aside/${folder.name}/${fresh()}/${version.file.name}"))
    }

    private fun forget(folder: File, version: Unsent) {
        File(folder, "$UNSENT/$CURRENT").delete()
        version.folder.deleteRecursively()
    }

    /**
     * Makes a copy of [file] the unsent version, belonging to the working copy [owner]; false when it can't be kept,
     * with any earlier unsent version still the one. Another copy's version is set aside (rule 1).
     */
    private fun keep(folder: File, file: File, owner: String): Boolean {
        if (!file.isFile) return false
        val before = unsent(folder)
        val generation = fresh()
        val at = File(folder, "$UNSENT/$generation")
        return runCatching {
            at.mkdirs()
            file.copyTo(File(at, "$DOCUMENT/${file.name}"))
            File(at, OWNER).writeText(owner)
            if (before != null && before.owner != owner) setAside(folder, before)
            replace(folder, File(folder, "$UNSENT/$CURRENT"), generation)
        }.onSuccess { before?.folder?.deleteRecursively() }.onFailure {
            // Not the one: what it holds is in the working copy still, so it needn't take up room that is short.
            at.deleteRecursively()
        }.isSuccess
    }

    /** [keep]s what the engine wrote in the working copy [working], which ends the record of that write. */
    private fun take(folder: File, working: File): Boolean =
        keep(folder, working, working.parentFile.name).also { if (it) File(working.parentFile, WRITING).delete() }

    /** Takes up the writes a run ended without sending: those the engine did make (rule 3). Leaves [except]'s alone. */
    private fun takeUpWrites(folder: File, except: String? = null) {
        val copies = File(folder, WORK).listFiles().orEmpty().sortedBy { it.name }
        for (copy in copies) {
            if (copy.name == except) continue
            val record = runCatching { File(copy, WRITING).takeIf { it.isFile }?.readLines() }.getOrNull() ?: continue
            val file = File(copy, record.getOrNull(0) ?: continue)
            // Unchanged, it was never written, or is being written now: the record stays.
            if (file.isFile && hash(file) != record.getOrNull(1)) take(folder, file)
        }
    }

    private fun newCopy(folder: File, name: String): File {
        val at = File(folder, "$WORK/${fresh()}")
        check(at.mkdirs()) { "couldn't make a working copy" }
        return File(at, named(name))
    }

    /** Lets the oldest working copies go: not [latest], one that owns the unsent version, or one with a write under way. */
    private fun prune(folder: File, latest: File) {
        val owner = unsent(folder)?.owner
        val spare = File(folder, WORK).listFiles().orEmpty()
            .filter { it.name != owner && it != latest.parentFile && !File(it, WRITING).exists() }
            .sortedByDescending { it.name }
        spare.drop((keep - 1).coerceAtLeast(0)).forEach { it.deleteRecursively() }
    }

    /** The unsent version as a new working copy, which then owns it; null when there is none. */
    private fun openUnsent(folder: File): File? {
        val there = unsent(folder) ?: return null
        val copy = newCopy(folder, there.file.name)
        there.file.copyTo(copy)
        replace(folder, File(there.folder, OWNER), copy.parentFile.name)
        prune(folder, copy)
        return copy
    }

    /**
     * A new working copy to open [source] from (rule 2): of its unsent version when there is one, else of the file as
     * [read] gives it. Null when that can't be had. Nothing waits on the reading.
     */
    fun open(source: String, name: String, read: () -> InputStream?): File? = runCatching {
        val folder = folder(source)
        synchronized(lock) {
            folder.mkdirs()
            link(folder, source)
            takeUpWrites(folder)
            openUnsent(folder)?.let { return it }
        }
        val incoming = File(folder, "$INCOMING${fresh()}")
        try {
            val there = read() ?: return null
            there.use { i -> incoming.outputStream().use { i.copyTo(it) } }
            synchronized(lock) {
                // A save elsewhere may have left an unsent version while this was on its way.
                openUnsent(folder) ?: newCopy(folder, name).also {
                    check(incoming.renameTo(it))
                    prune(folder, it)
                }
            }
        } finally {
            incoming.delete()
        }
    }.getOrNull()

    /** A new working copy for the engine to write what will be sent to [source], chosen with Save As; null when it can't be had. */
    fun forSave(source: String, name: String): File? = runCatching {
        synchronized(lock) {
            val folder = folder(source)
            folder.mkdirs()
            link(folder, source)
            newCopy(folder, name).also { prune(folder, it) }
        }
    }.getOrNull()

    /** Does the working copy at [path] own a version that may not be in the user's file? */
    fun isUnsent(path: String): Boolean = synchronized(lock) {
        folderOf(path)?.let { unsent(it) }?.owner == idOf(path)
    }

    /**
     * Records that the engine is about to write the working copy at [path] (rule 3). Answers how to take that back, for a
     * write that never happened, or null when it can't be recorded. Other paths need no record.
     */
    fun prepare(path: String): (() -> Unit)? = synchronized(lock) {
        val folder = folderOf(path) ?: return {}
        runCatching {
            takeUpWrites(folder, except = idOf(path))
            val working = File(path)
            // A window may hold a copy that has since been let go: it is made again, for the engine to write.
            check(working.parentFile.isDirectory || working.parentFile.mkdirs())
            val record = File(working.parentFile, WRITING)
            val before = record.takeIf { it.isFile }?.readText()
            replace(folder, record, "${working.name}\n${hash(working)}")
            val undo: () -> Unit = { synchronized(lock) { if (before == null) record.delete() else replace(folder, record, before) } }
            undo
        }.getOrNull()
    }

    /** The person gave up what the working copy at [path] holds (rule 7). */
    fun discard(path: String): Unit = synchronized(lock) {
        val folder = folderOf(path) ?: return
        unsent(folder)?.takeIf { it.owner == idOf(path) }?.let { forget(folder, it) }
        File(File(path).parentFile, WRITING).delete()
        File(path).delete()
    }

    /** Is there a version of [source] that may not be in it? It can be opened without reaching the file. */
    fun hasUnsent(source: String): Boolean = unsent(folder(source)) != null

    /**
     * Lets go of documents the app has no more use for, as of [now]: what cut off downloads and sends left, and the working copies
     * of a file with nothing unsent that haven't changed for [KEPT_FOR]. Which file each folder is of stays, so that a
     * window or a recent entry still finds it. What is unsent stays, and so does everything in [backups].
     */
    fun tidy(now: Long) {
        for (folder in root.listFiles().orEmpty()) synchronized(lock) {
            runCatching {
                folder.listFiles().orEmpty()
                    .filter { (it.name.startsWith(INCOMING) || it.name.startsWith(SENDING)) && it.lastModified() < now - CUT_OFF_AFTER }
                    .forEach { it.deleteRecursively() }
                takeUpWrites(folder)
                // Named but unreadable counts as there, with every version beside it.
                if (File(folder, "$UNSENT/$CURRENT").exists()) {
                    val current = unsent(folder)?.folder ?: return@runCatching
                    // Left by a keep that a run ended part way; one that failed cleans up after itself.
                    File(folder, UNSENT).listFiles().orEmpty()
                        .filter { it.isDirectory && it != current && it.lastModified() < now - CUT_OFF_AFTER }
                        .forEach { it.deleteRecursively() }
                    return@runCatching
                }
                val work = File(folder, WORK)
                if (work.walk().all { it.lastModified() < now - KEPT_FOR }) {
                    work.deleteRecursively()
                    File(folder, UNSENT).deleteRecursively()
                }
            }
        }
    }

    /** What one send works from: a file of its own, and the unsent version there was as it began. */
    private class Send(val file: File, val version: File?)

    /**
     * Sends what the engine wrote at [path] to the user's file, which [target] gives for its link (rules 4 to 6). A
     * [document] is the unsent version until it has got there; anything else is an export, which is not kept if it doesn't.
     */
    fun publish(path: String, document: Boolean = true, target: (String) -> CopyTarget): PublishResult {
        val source = sourceOf(path) ?: return if (isStaged(path)) PublishResult.LinkLost else PublishResult.Done
        val folder = folder(source)
        val working = File(path)
        val own = File(folder, "$SENDING${fresh()}/${working.name}")
        try {
            val send = synchronized(lock) {
                // What a run left unsent is older than this, and must not come back over it later (exports have no record).
                takeUpWrites(folder, except = idOf(path))
                if (document && !take(folder, working)) null
                // A file of this send's own: whatever happens to the others meanwhile, it stays.
                else runCatching { Send(working.copyTo(own), unsent(folder)?.file) }.getOrNull()
            }
            // While a good version is kept, no failure says the file is as it was (rule 6).
            val untouched = if (mayBeDamaged(good(source))) PublishResult.FileMayBeDamaged else PublishResult.EarlierVersionKept
            if (send == null) return untouched
            val failure = safeCopy(send.file, target(source), good(source))
            synchronized(lock) {
                val now = unsent(folder)
                if (failure == null) {
                    // Gone to the file, the version there was is done with; after an export it is set aside first, and
                    // stays unsent if that can't be done. Either way the export got there.
                    if (now != null && now.file == send.version && (document || runCatching { setAside(folder, now) }.isSuccess)) {
                        forget(folder, now)
                    }
                } else if (document && now == null) {
                    // Given up from another opening while on its way: it never got there, so it is kept after all.
                    keep(folder, send.file, idOf(path))
                }
            }
            return when (failure) {
                null -> PublishResult.Done
                CopyFailure.EarlierVersionKept -> PublishResult.EarlierVersionKept
                CopyFailure.FileMayBeDamaged -> PublishResult.FileMayBeDamaged
            }
        } finally {
            own.parentFile.deleteRecursively()
        }
    }
}
