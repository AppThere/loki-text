@file:OptIn(ExperimentalForeignApi::class)

package com.appthere.loki.kit

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.F_OK
import platform.posix.access
import platform.posix.closedir
import platform.posix.fclose
import platform.posix.ferror
import platform.posix.fflush
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.getcwd
import platform.posix.mkdir
import platform.posix.opendir
import platform.posix.readdir
import platform.posix.remove
import platform.posix.rename

// The saving rules' files and streams (`LocalFiles.kt`) by POSIX calls, doing what `java.io.File` and Kotlin's file
// functions do on Android. Only what the rules use; nothing here follows a symbolic link when deleting.

/** `a//b/` as `a/b`, as `java.io.File` keeps a path. */
private fun tidied(path: String): String {
    val one = path.replace(Regex("/+"), "/")
    return if (one.length > 1) one.removeSuffix("/") else one
}

actual class LocalFile actual constructor(pathname: String) {
    private val path = tidied(pathname)

    actual constructor(parent: LocalFile, child: String) : this("${parent.path}/$child")

    actual fun getName(): String = path.substringAfterLast('/')
    actual fun getPath(): String = path

    actual fun getParentFile(): LocalFile? {
        val at = path.lastIndexOf('/')
        return when {
            at < 0 || path == "/" -> null
            at == 0 -> LocalFile("/")
            else -> LocalFile(path.substring(0, at))
        }
    }

    actual fun exists(): Boolean = access(path, F_OK) == 0
    actual fun isFile(): Boolean = exists() && !isFolder()
    actual fun delete(): Boolean = remove(path) == 0

    /** True only when this call made the folder. */
    actual fun mkdirs(): Boolean {
        if (exists()) return false
        getParentFile()?.mkdirs()
        return mkdir(path, 511.convert()) == 0
    }

    override fun equals(other: Any?): Boolean = other is LocalFile && other.path == path
    override fun hashCode(): Int = path.hashCode()
    override fun toString(): String = path
}

/** Room for the working folder's path, which getcwd fills. */
private const val CWD_BUFFER = 4096

internal actual fun LocalFile.absolute(): LocalFile {
    val path = getPath()
    if (path.startsWith("/")) return this
    val here = memScoped {
        val buffer = allocArray<ByteVar>(CWD_BUFFER)
        getcwd(buffer, CWD_BUFFER.convert())?.toKString()
    }
    return if (here == null) this else LocalFile("$here/$path")
}

internal actual fun LocalFile.isFolder(): Boolean {
    val dir = opendir(getPath()) ?: return false
    closedir(dir)
    return true
}

internal actual fun LocalFile.moveTo(dest: LocalFile): Boolean = rename(getPath(), dest.getPath()) == 0
internal actual fun LocalFile.modifiedAt(): Long = modifiedMillis(getPath())

internal actual fun LocalFile.children(): Array<LocalFile>? {
    val dir = opendir(getPath()) ?: return null
    try {
        val found = mutableListOf<LocalFile>()
        while (true) {
            val name = (readdir(dir) ?: break).pointed.d_name.toKString()
            if (name != "." && name != "..") found += LocalFile(this, name)
        }
        return found.toTypedArray()
    } finally {
        closedir(dir)
    }
}

actual abstract class ByteInput {
    actual abstract fun read(): Int

    actual open fun read(b: ByteArray, off: Int, len: Int): Int {
        var n = 0
        while (n < len) {
            val byte = read()
            if (byte < 0) break
            b[off + n++] = byte.toByte()
        }
        return if (n == 0 && len > 0) -1 else n
    }

    actual open fun close() {}
}

actual abstract class ByteOutput {
    actual abstract fun write(b: Int)
    actual open fun write(b: ByteArray, off: Int, len: Int) {
        for (i in off until off + len) write(b[i].toInt())
    }

    actual open fun flush() {}
    actual open fun close() {}
}

private class FileInput(private val path: String) : ByteInput() {
    private var file = fopen(path, "rb") ?: error("couldn't open $path")

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and BYTE_MASK
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val got = b.usePinned { fread(it.addressOf(off), 1.convert(), len.convert(), file).toInt() }
        // A failed read must not look like the end of the file.
        check(ferror(file) == 0) { "couldn't read $path" }
        return if (got == 0) -1 else got
    }

    override fun close() {
        fclose(file)
    }
}

private class FileOutput(private val path: String) : ByteOutput() {
    private val file = fopen(path, "wb") ?: error("couldn't open $path")
    private var open = true

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len == 0) return
        val put = b.usePinned { fwrite(it.addressOf(off), 1.convert(), len.convert(), file).toInt() }
        check(put == len) { "couldn't write $path" }
    }

    override fun flush() {
        check(fflush(file) == 0) { "couldn't write $path" }
    }

    // What is still buffered is written here, and a full disk may only show now.
    override fun close() {
        if (!open) return
        open = false
        check(fclose(file) == 0) { "couldn't write $path" }
    }
}

internal actual fun LocalFile.inputStream(): ByteInput = FileInput(getPath())
internal actual fun LocalFile.outputStream(): ByteOutput = FileOutput(getPath())

internal actual fun LocalFile.normalized(): LocalFile {
    val parts = mutableListOf<String>()
    for (part in getPath().split('/')) {
        when {
            part == "." || part.isEmpty() -> {}
            part == ".." && parts.isNotEmpty() && parts.last() != ".." -> parts.removeAt(parts.lastIndex)
            else -> parts += part
        }
    }
    val root = if (getPath().startsWith("/")) "/" else ""
    return LocalFile(root + parts.joinToString("/"))
}

internal actual fun LocalFile.isIn(other: LocalFile): Boolean =
    getPath() == other.getPath() || getPath().startsWith(other.getPath().removeSuffix("/") + "/")

internal actual fun LocalFile.readText(): String {
    val bytes = mutableListOf<ByteArray>()
    inputStream().useInput { from ->
        while (true) {
            val buffer = ByteArray(COPY_BUFFER)
            val n = from.read(buffer, 0, buffer.size)
            if (n < 0) break
            bytes += buffer.copyOf(n)
        }
    }
    val all = ByteArray(bytes.sumOf { it.size })
    var at = 0
    for (part in bytes) {
        part.copyInto(all, at)
        at += part.size
    }
    return all.decodeToString()
}

internal actual fun LocalFile.readLines(): List<String> {
    val lines = readText().lines()
    return if (lines.last().isEmpty()) lines.dropLast(1) else lines
}

internal actual fun LocalFile.writeText(text: String) {
    val bytes = text.encodeToByteArray()
    outputStream().useOutput { it.write(bytes, 0, bytes.size) }
}

internal actual fun LocalFile.copyTo(target: LocalFile): LocalFile {
    check(exists()) { "no file at ${getPath()}" }
    check(!target.exists()) { "there is a file at ${target.getPath()} already" }
    if (isFolder()) {
        check(target.mkdirs()) { "couldn't make ${target.getPath()}" }
    } else {
        target.getParentFile()?.mkdirs()
        inputStream().useInput { from -> target.outputStream().useOutput { from.copyInto(it) } }
    }
    return target
}

internal actual fun LocalFile.deleteRecursively(): Boolean {
    // A file, an empty folder or a link goes at once; only a folder with something in it is walked.
    if (delete()) return true
    var all = true
    for (inside in children().orEmpty()) all = inside.deleteRecursively() && all
    return (delete() || !exists()) && all
}

internal actual fun LocalFile.walk(): Sequence<LocalFile> = sequence {
    if (isFolder()) {
        yield(this@walk)
        for (inside in children().orEmpty()) yieldAll(inside.walk())
    } else if (exists()) {
        yield(this@walk)
    }
}
