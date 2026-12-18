package com.appthere.loki.kit

/**
 * What an app does with the person's files, by the platform's means, for the save flow ([saveToUsersFile]) and the
 * start screen. On the desktop a picker gives a real path, so a save is done once the engine has written it: these
 * defaults. On Android and iOS the engine works on copies in the app's storage, and a save is sent on to the person's
 * file ([Staging]). [usersFiles] gives the platform's; a test can give its own.
 */
interface UsersFiles {
    /**
     * Asks for a file: one to read, or (with [save]) a place to write, offering [suggestedName]. Null when cancelled;
     * [failed] says why a picked file couldn't be used. Blocks until the picker closes: call it off the UI thread.
     */
    fun pick(save: Boolean, suggestedName: String = "", failed: (String) -> Unit): String?

    /**
     * Marks the app's copy at [path] as not yet in the person's file, before the engine writes it; answers how to take
     * that back, or null when it can't be marked (nothing is then written).
     */
    fun prepare(path: String): (() -> Unit)? = {}

    /** Gets what the engine wrote at [path] to the person's file; null when it did, or what to tell them. */
    fun publish(path: String, document: Boolean): String? = null

    /** Is [path] a copy whose latest version never reached the person's file? It opens as unsaved. */
    fun isUnsent(path: String): Boolean = false

    /** Gives up the unsent version at [path]: the person chose not to keep it. */
    fun discard(path: String) {}

    /** Where the document open at [path] really lives when that is not a path (a picked document's URI), for the recent list. */
    fun source(path: String): String? = null

    /** What [path] is sent to: saves to one destination take turns. */
    fun destination(path: String): String = source(path) ?: path

    /** A path the engine can open for the document now at [path] (a fresh copy of the person's file), or null. Blocks. */
    fun currentCopy(path: String): String? = path

    /** Can [r] still be opened: its file is there, or the system still lets the app read where it came from? */
    fun available(r: RecentDocument): Boolean = false

    /** A path the engine can open for [r] (on Android and iOS a fresh copy of the document), or null when it can't be had. Blocks. */
    fun reopen(r: RecentDocument): String? = null
}

/** No files at all: an app on its recorded command list, with no engine. */
object NoFiles : UsersFiles {
    override fun pick(save: Boolean, suggestedName: String, failed: (String) -> Unit): String? = null
}

/**
 * What the platform's [UsersFiles] needs to know of the app: its [id] (reverse-DNS, as `com.appthere.loki.text`; iOS
 * keeps the picked documents' bookmarks under it), the name a new file is offered ([defaultName], whose extension is
 * the app's own format), the name a picked file gets when its provider gives none ([unnamed]), the media type of each
 * kind of file it writes by extension ([mimeTypes]: Android's picker types a new file by it), and the messages that
 * name the app: [linkLost] (the app no longer knows which file a copy belongs to) and [accessLost] (the system no
 * longer lets it change the file).
 */
class FilesConfig(
    val id: String,
    val defaultName: String,
    val mimeTypes: Map<String, String>,
    val linkLost: () -> String,
    val accessLost: () -> String,
    val unnamed: String = defaultName,
) {
    /** The extension of the app's own format, from [defaultName]. */
    val ownExtension: String get() = defaultName.substringAfterLast('.', "")

    /** The media type of a file named [name], from its extension; the app's own format when it has none the app writes. */
    fun mimeFor(name: String): String =
        mimeTypes[name.substringAfterLast('.', "").lowercase()] ?: mimeTypes[ownExtension.lowercase()] ?: "application/octet-stream"
}

/**
 * The person's files on this platform: the desktop's file dialog, Android's Storage Access Framework (through
 * [HostActivity], which the app attaches) or iOS's document picker, the last two with the app's copies in [Staging].
 * Make one for the app and keep it: it holds what was picked in this run.
 */
expect fun usersFiles(config: FilesConfig): UsersFiles

/** File names from a picker are the person's; keeps only what is safe as a single path segment, or [fallback]. */
fun safeName(name: String?, fallback: String): String =
    name.orEmpty().substringAfterLast('/').replace(Regex("[^\\w. -]"), "_").trim().ifEmpty { fallback }
