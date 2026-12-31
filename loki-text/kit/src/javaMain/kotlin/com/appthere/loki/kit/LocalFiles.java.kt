package com.appthere.loki.kit

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import kotlin.io.copyTo as kotlinCopyTo
import kotlin.io.deleteRecursively as kotlinDeleteRecursively
import kotlin.io.inputStream as kotlinInputStream
import kotlin.io.normalize as kotlinNormalize
import kotlin.io.outputStream as kotlinOutputStream
import kotlin.io.readLines as kotlinReadLines
import kotlin.io.readText as kotlinReadText
import kotlin.io.startsWith as kotlinStartsWith
import kotlin.io.walk as kotlinWalk
import kotlin.io.writeText as kotlinWriteText

// On Android and the desktop the saving rules' files and streams are Java's own, and each function below is the Kotlin
// standard library's, so moving the rules to shared code changed nothing they do here.

actual typealias LocalFile = File
actual typealias ByteInput = InputStream
actual typealias ByteOutput = OutputStream

internal actual fun LocalFile.absolute(): LocalFile = absoluteFile
internal actual fun LocalFile.isFolder(): Boolean = isDirectory
internal actual fun LocalFile.moveTo(dest: LocalFile): Boolean = renameTo(dest)
internal actual fun LocalFile.modifiedAt(): Long = lastModified()
internal actual fun LocalFile.children(): Array<LocalFile>? = listFiles()
internal actual fun LocalFile.normalized(): LocalFile = kotlinNormalize()
internal actual fun LocalFile.isIn(other: LocalFile): Boolean = kotlinStartsWith(other)
internal actual fun LocalFile.readText(): String = kotlinReadText()
internal actual fun LocalFile.readLines(): List<String> = kotlinReadLines()
internal actual fun LocalFile.writeText(text: String) = kotlinWriteText(text)
internal actual fun LocalFile.copyTo(target: LocalFile): LocalFile = kotlinCopyTo(target)
internal actual fun LocalFile.deleteRecursively(): Boolean = kotlinDeleteRecursively()
internal actual fun LocalFile.walk(): Sequence<LocalFile> = kotlinWalk()
internal actual fun LocalFile.inputStream(): ByteInput = kotlinInputStream()
internal actual fun LocalFile.outputStream(): ByteOutput = kotlinOutputStream()

internal actual class Sha256 actual constructor() {
    private val digest = MessageDigest.getInstance("SHA-256")
    actual fun update(bytes: ByteArray, off: Int, len: Int) = digest.update(bytes, off, len)
    actual fun digest(): ByteArray = digest.digest()
}

actual class Lock actual constructor() {
    private val inner = ReentrantLock()
    actual fun acquire() = inner.lock()
    actual fun release() = inner.unlock()
}
