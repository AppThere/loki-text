package com.appthere.loki.kit

// What a LocalFile is and holds, beside the file's own functions in LocalFiles.kt.

/** [this] from the root, as `File.getAbsoluteFile`. */
internal expect fun LocalFile.absolute(): LocalFile

/** Is [this] a folder? As `File.isDirectory`. */
internal expect fun LocalFile.isFolder(): Boolean

/** Moves [this] to [dest], as `File.renameTo`: false when it couldn't. */
internal expect fun LocalFile.moveTo(dest: LocalFile): Boolean

/** When [this] last changed, in milliseconds since 1970, as `File.lastModified`. */
internal expect fun LocalFile.modifiedAt(): Long

/** What the folder holds, or null when [this] isn't one, as `File.listFiles`. */
internal expect fun LocalFile.children(): Array<LocalFile>?
