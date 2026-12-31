package com.appthere.loki.kit

import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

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
private const val KEPT_FOR = 30L * 24 * 60 * 60 * 1000

/** A download or a send older than this was cut off. */
private const val CUT_OFF_AFTER = 24L * 60 * 60 * 1000

/** Counts the names this run has made. */
@OptIn(ExperimentalAtomicApi::class)
private val made = AtomicLong(0)

/** How a copy to the user's file ended. [Done] also for a path that is the file itself. */
enum class PublishResult { Done, LinkLost, EarlierVersionKept, FileMayBeDamaged }

/** Bytes of a source's hash kept in its folder's name. */
private const val KEY_BYTES = 16

/** A folder name's parts: the time in milliseconds, a count within it, and random characters. */
private const val MILLIS_DIGITS = 13
private const val COUNT_DIGITS = 9
private const val RANDOM_CHARS = 8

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
class Staging(private val root: LocalFile, private val legacy: List<LocalFile>, private val backups: LocalFile, private val keep: Int = 10) {
    private val lock = Lock()

    private fun key(source: String): String {
        val bytes = source.encodeToByteArray()
        return Sha256().apply { update(bytes, 0, bytes.size) }.digest().copyOf(KEY_BYTES).hex()
    }

    private fun folder(source: String) = LocalFile(root, key(source))
    private fun good(source: String) = LocalFile(backups, key(source))

    // Names sort in the order they were made, also within one millisecond.
    @OptIn(ExperimentalAtomicApi::class, ExperimentalUuidApi::class)
    private fun fresh() =
        "${nowMillis().toString().padStart(MILLIS_DIGITS, '0')}-${made.incrementAndFetch().toString().padStart(COUNT_DIGITS, '0')}-" +
            Uuid.random().toString().take(RANDOM_CHARS)

    private fun named(name: String): String = if (name == WRITING) "_$name" else name

    /** The user's file's folder that [path] is a working copy in, if it is one. */
    private fun folderOf(path: String): LocalFile? {
        val work = LocalFile(path).absolute().normalized().getParentFile()?.getParentFile() ?: return null
        val folder = work.getParentFile() ?: return null
        return folder.takeIf { work.getName() == WORK && folder.getParentFile() == root.absolute().normalized() }
    }

    private fun idOf(path: String): String = LocalFile(path).copyFolder().getName()

    /**
     * The folder of a working or sending copy. Each copy has one of its own (newCopy, publish), and every path here has
     * passed folderOf, which needs it, so it is never missing; if it were, this fails with what went wrong.
     */
    private fun LocalFile.copyFolder(): LocalFile = checkNotNull(getParentFile()) { "The copy ${getPath()} has no folder" }

    /** Records which of the user's files [folder] is of. The other windows read it at any moment, so it is never part written. */
    private fun link(folder: LocalFile, source: String) {
        val file = LocalFile(folder, SOURCE_FILE)
        if (!file.isFile() || file.readText() != source) replace(folder, file, source)
    }

    /** The user's file [path] is a working copy of, if that is known. */
    fun sourceOf(path: String): String? =
        runCatching { folderOf(path)?.let { LocalFile(it, SOURCE_FILE) }?.takeIf { it.isFile() }?.readText()?.takeIf { it.isNotBlank() } }.getOrNull()

    private fun isStaged(path: String): Boolean {
        val file = LocalFile(path).absolute().normalized()
        return (listOf(root) + legacy).any { file.isIn(it.absolute().normalized()) }
    }

    private class Unsent(val folder: LocalFile, val file: LocalFile, val owner: String)

    private fun unsent(folder: LocalFile): Unsent? = runCatching {
        val at = LocalFile(folder, "$UNSENT/${LocalFile(folder, "$UNSENT/$CURRENT").readText()}")
        val file = LocalFile(at, DOCUMENT).children().orEmpty().single()
        Unsent(at, file, LocalFile(at, OWNER).readText())
    }.getOrNull()

    /** Replaces [file]'s text in one step. What a run that ends part way leaves is in [folder], where nothing reads it. */
    private fun replace(folder: LocalFile, file: LocalFile, text: String) {
        val part = LocalFile(folder, "$INCOMING${fresh()}").apply { writeText(text) }
        // Java's rename may put a file where an empty folder was, which is not replacing a file.
        check(!file.isFolder() && part.moveTo(file)) { part.delete(); "couldn't replace ${file.getName()}" }
    }

    private fun hash(file: LocalFile): String {
        if (!file.isFile()) return "none"
        val digest = Sha256()
        file.inputStream().useInput { i ->
            val buffer = ByteArray(COPY_BUFFER)
            while (true) {
                val n = i.read(buffer, 0, buffer.size)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().hex()
    }

    /**
     * Keeps a set-aside copy of [version], an unsent version of [folder]'s file that something newer replaces. In a folder
     * of its own, so its name is the file's and no longer.
     */
    private fun setAside(folder: LocalFile, version: Unsent) {
        version.file.copyTo(LocalFile(backups, "set-aside/${folder.getName()}/${fresh()}/${version.file.getName()}"))
    }

    private fun forget(folder: LocalFile, version: Unsent) {
        LocalFile(folder, "$UNSENT/$CURRENT").delete()
        version.folder.deleteRecursively()
    }

    /**
     * Makes a copy of [file] the unsent version, belonging to the working copy [owner]; false when it can't be kept,
     * with any earlier unsent version still the one. Another copy's version is set aside (rule 1).
     */
    private fun keep(folder: LocalFile, file: LocalFile, owner: String): Boolean {
        if (!file.isFile()) return false
        val before = unsent(folder)
        val generation = fresh()
        val at = LocalFile(folder, "$UNSENT/$generation")
        return runCatching {
            at.mkdirs()
            file.copyTo(LocalFile(at, "$DOCUMENT/${file.getName()}"))
            LocalFile(at, OWNER).writeText(owner)
            if (before != null && before.owner != owner) setAside(folder, before)
            replace(folder, LocalFile(folder, "$UNSENT/$CURRENT"), generation)
        }.onSuccess { before?.folder?.deleteRecursively() }.onFailure {
            // Not the one: what it holds is in the working copy still, so it needn't take up room that is short.
            at.deleteRecursively()
        }.isSuccess
    }

    /** [keep]s what the engine wrote in the working copy [working], which ends the record of that write. */
    private fun take(folder: LocalFile, working: LocalFile): Boolean =
        keep(folder, working, working.copyFolder().getName()).also { if (it) LocalFile(working.copyFolder(), WRITING).delete() }

    /** Takes up the writes a run ended without sending: those the engine did make (rule 3). Leaves [except]'s alone. */
    private fun takeUpWrites(folder: LocalFile, except: String? = null) {
        val copies = LocalFile(folder, WORK).children().orEmpty().sortedBy { it.getName() }
        for (copy in copies) if (copy.getName() != except) takeUpWrite(folder, copy)
    }

    /** Takes up the write recorded in the working copy [copy], if the engine made it. */
    private fun takeUpWrite(folder: LocalFile, copy: LocalFile) {
        val record = runCatching { LocalFile(copy, WRITING).takeIf { it.isFile() }?.readLines() }.getOrNull() ?: return
        val file = LocalFile(copy, record.getOrNull(0) ?: return)
        // Unchanged, it was never written, or is being written now: the record stays.
        if (file.isFile() && hash(file) != record.getOrNull(1)) take(folder, file)
    }

    private fun newCopy(folder: LocalFile, name: String): LocalFile {
        val at = LocalFile(folder, "$WORK/${fresh()}")
        check(at.mkdirs()) { "couldn't make a working copy" }
        return LocalFile(at, named(name))
    }

    /** Lets the oldest working copies go: not [latest], one that owns the unsent version, or one with a write under way. */
    private fun prune(folder: LocalFile, latest: LocalFile) {
        val owner = unsent(folder)?.owner
        val spare = LocalFile(folder, WORK).children().orEmpty()
            .filter { it.getName() != owner && it != latest.getParentFile() && !LocalFile(it, WRITING).exists() }
            .sortedByDescending { it.getName() }
        spare.drop((keep - 1).coerceAtLeast(0)).forEach { it.deleteRecursively() }
    }

    /** The unsent version as a new working copy, which then owns it; null when there is none. */
    private fun openUnsent(folder: LocalFile): LocalFile? {
        val there = unsent(folder) ?: return null
        val copy = newCopy(folder, there.file.getName())
        there.file.copyTo(copy)
        replace(folder, LocalFile(there.folder, OWNER), copy.copyFolder().getName())
        prune(folder, copy)
        return copy
    }

    /**
     * A new working copy to open [source] from (rule 2): of its unsent version when there is one, else of the file as
     * [read] gives it. Null when that can't be had. Nothing waits on the reading.
     */
    fun open(source: String, name: String, read: () -> ByteInput?): LocalFile? = runCatching {
        val folder = folder(source)
        lock.held {
            folder.mkdirs()
            link(folder, source)
            takeUpWrites(folder)
            openUnsent(folder)?.let { return it }
        }
        val incoming = LocalFile(folder, "$INCOMING${fresh()}")
        try {
            val there = read() ?: return null
            there.useInput { i -> incoming.outputStream().useOutput { i.copyInto(it) } }
            lock.held {
                // A save elsewhere may have left an unsent version while this was on its way.
                openUnsent(folder) ?: newCopy(folder, name).also {
                    check(incoming.moveTo(it))
                    prune(folder, it)
                }
            }
        } finally {
            incoming.delete()
        }
    }.getOrNull()

    /** A new working copy for the engine to write what will be sent to [source], chosen with Save As; null when it can't be had. */
    fun forSave(source: String, name: String): LocalFile? = runCatching {
        lock.held {
            val folder = folder(source)
            folder.mkdirs()
            link(folder, source)
            newCopy(folder, name).also { prune(folder, it) }
        }
    }.getOrNull()

    /** Does the working copy at [path] own a version that may not be in the user's file? */
    fun isUnsent(path: String): Boolean = lock.held {
        folderOf(path)?.let { unsent(it) }?.owner == idOf(path)
    }

    /**
     * Records that the engine is about to write the working copy at [path] (rule 3). Answers how to take that back, for a
     * write that never happened, or null when it can't be recorded. Other paths need no record.
     */
    fun prepare(path: String): (() -> Unit)? = lock.held {
        val folder = folderOf(path) ?: return {}
        runCatching {
            takeUpWrites(folder, except = idOf(path))
            val working = LocalFile(path)
            // A window may hold a copy that has since been let go: it is made again, for the engine to write.
            check(working.copyFolder().isFolder() || working.copyFolder().mkdirs())
            val record = LocalFile(working.copyFolder(), WRITING)
            val before = record.takeIf { it.isFile() }?.readText()
            replace(folder, record, "${working.getName()}\n${hash(working)}")
            val undo: () -> Unit = { lock.held { if (before == null) record.delete() else replace(folder, record, before) } }
            undo
        }.getOrNull()
    }

    /** The person gave up what the working copy at [path] holds (rule 7). */
    fun discard(path: String): Unit = lock.held {
        val folder = folderOf(path) ?: return
        unsent(folder)?.takeIf { it.owner == idOf(path) }?.let { forget(folder, it) }
        LocalFile(LocalFile(path).copyFolder(), WRITING).delete()
        LocalFile(path).delete()
    }

    /** Is there a version of [source] that may not be in it? It can be opened without reaching the file. */
    fun hasUnsent(source: String): Boolean = unsent(folder(source)) != null

    /**
     * Lets go of documents the app has no more use for, as of [now]: what cut off downloads and sends left, and the working copies
     * of a file with nothing unsent that haven't changed for [KEPT_FOR]. Which file each folder is of stays, so that a
     * window or a recent entry still finds it. What is unsent stays, and so does everything in [backups].
     */
    fun tidy(now: Long) {
        for (folder in root.children().orEmpty()) lock.held {
            runCatching {
                folder.children().orEmpty()
                    .filter { (it.getName().startsWith(INCOMING) || it.getName().startsWith(SENDING)) && it.modifiedAt() < now - CUT_OFF_AFTER }
                    .forEach { it.deleteRecursively() }
                takeUpWrites(folder)
                // Named but unreadable counts as there, with every version beside it.
                if (LocalFile(folder, "$UNSENT/$CURRENT").exists()) {
                    val current = unsent(folder)?.folder ?: return@runCatching
                    // Left by a keep that a run ended part way; one that failed cleans up after itself.
                    LocalFile(folder, UNSENT).children().orEmpty()
                        .filter { it.isFolder() && it != current && it.modifiedAt() < now - CUT_OFF_AFTER }
                        .forEach { it.deleteRecursively() }
                    return@runCatching
                }
                val work = LocalFile(folder, WORK)
                if (work.walk().all { it.modifiedAt() < now - KEPT_FOR }) {
                    work.deleteRecursively()
                    LocalFile(folder, UNSENT).deleteRecursively()
                }
            }
        }
    }

    /** What one send works from: a file of its own, and the unsent version there was as it began. */
    private class Send(val file: LocalFile, val version: LocalFile?)

    /**
     * After [send] got to the file: the unsent version there was is done with. After an export it is set aside first, and
     * stays unsent if that can't be done. Either way the export got there.
     */
    private fun sent(folder: LocalFile, send: Send, document: Boolean) {
        val now = unsent(folder) ?: return
        if (now.file != send.version) return
        if (document || runCatching { setAside(folder, now) }.isSuccess) forget(folder, now)
    }

    /**
     * Sends what the engine wrote at [path] to the user's file, which [target] gives for its link (rules 4 to 6). A
     * [document] is the unsent version until it has got there; anything else is an export, which is not kept if it doesn't.
     */
    fun publish(path: String, document: Boolean = true, target: (String) -> CopyTarget): PublishResult {
        val source = sourceOf(path) ?: return if (isStaged(path)) PublishResult.LinkLost else PublishResult.Done
        val folder = folder(source)
        val working = LocalFile(path)
        val own = LocalFile(folder, "$SENDING${fresh()}/${working.getName()}")
        try {
            val send = lock.held {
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
            lock.held {
                if (failure == null) sent(folder, send, document)
                // Given up from another opening while on its way: it never got there, so it is kept after all.
                else if (document && unsent(folder) == null) keep(folder, send.file, idOf(path))
            }
            return when (failure) {
                null -> PublishResult.Done
                CopyFailure.EarlierVersionKept -> PublishResult.EarlierVersionKept
                CopyFailure.FileMayBeDamaged -> PublishResult.FileMayBeDamaged
            }
        } finally {
            own.copyFolder().deleteRecursively()
        }
    }
}
