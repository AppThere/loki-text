package com.appthere.loki.text

/**
 * A file or folder in the app's own storage, as the saving rules (`Staging.kt`, `SafeCopy.kt`, `docs/saving.md`) use
 * it: only what they use. On the JVM (Android and the desktop) it is `java.io.File` itself; iOS has its own.
 */
internal expect class LocalFile(pathname: String) {
    constructor(parent: LocalFile, child: String)

    fun getName(): String
    fun getPath(): String
    fun getParentFile(): LocalFile?
    fun getAbsoluteFile(): LocalFile
    fun isFile(): Boolean
    fun isDirectory(): Boolean
    fun exists(): Boolean
    fun delete(): Boolean
    fun mkdirs(): Boolean
    fun renameTo(dest: LocalFile): Boolean
    fun lastModified(): Long
    fun listFiles(): Array<LocalFile>?
}

/** Bytes read from a file or a document provider: `java.io.InputStream` on the JVM. */
internal expect abstract class ByteInput {
    abstract fun read(): Int
    open fun read(b: ByteArray, off: Int, len: Int): Int
    open fun close()
}

/** Bytes written to a file or a document provider: `java.io.OutputStream` on the JVM. */
internal expect abstract class ByteOutput {
    abstract fun write(b: Int)
    open fun write(b: ByteArray, off: Int, len: Int)
    open fun flush()
    open fun close()
}

/** [this] with `.`, `..` and repeated separators taken out, as Kotlin's `File.normalize`. */
internal expect fun LocalFile.normalized(): LocalFile

/** Is [other] [this] or a folder it is in, compared path part by path part, as Kotlin's `File.startsWith`. */
internal expect fun LocalFile.isIn(other: LocalFile): Boolean

internal expect fun LocalFile.readText(): String
internal expect fun LocalFile.readLines(): List<String>
internal expect fun LocalFile.writeText(text: String)

/** Copies the file to [target], making its folders; fails when [target] is there already, as Kotlin's `File.copyTo`. */
internal expect fun LocalFile.copyTo(target: LocalFile): LocalFile
internal expect fun LocalFile.deleteRecursively(): Boolean

/** The file or folder and everything under it, as Kotlin's `File.walk`. */
internal expect fun LocalFile.walk(): Sequence<LocalFile>

internal expect fun LocalFile.inputStream(): ByteInput
internal expect fun LocalFile.outputStream(): ByteOutput

/** SHA-256, fed in parts. */
internal expect class Sha256() {
    fun update(bytes: ByteArray, off: Int, len: Int)
    fun digest(): ByteArray
}

/** A lock one thread holds at a time, which the thread holding it may take again. */
internal expect class Lock() {
    fun lock()
    fun unlock()
}

internal inline fun <T> Lock.held(block: () -> T): T {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}

/**
 * Closes [this] after [block], as Kotlin's `use` does: a failure to close is thrown when [block] worked, and set beside
 * [block]'s own failure when it didn't. Closing is part of writing: a provider may only report a failure then.
 */
internal inline fun <T> ByteInput.useInput(block: (ByteInput) -> T): T = closing({ close() }) { block(this) }
internal inline fun <T> ByteOutput.useOutput(block: (ByteOutput) -> T): T = closing({ close() }) { block(this) }

@PublishedApi
internal inline fun <T> closing(close: () -> Unit, block: () -> T): T {
    val result = try {
        block()
    } catch (e: Throwable) {
        try { close() } catch (c: Throwable) { e.addSuppressed(c) }
        throw e
    }
    close()
    return result
}

/** Copies all of [this] to [out]. */
internal fun ByteInput.copyInto(out: ByteOutput) {
    val buffer = ByteArray(1 shl 16)
    while (true) {
        val n = read(buffer, 0, buffer.size)
        if (n < 0) return
        out.write(buffer, 0, n)
    }
}

/** Lower-case hexadecimal, two digits a byte. */
internal fun ByteArray.hex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
