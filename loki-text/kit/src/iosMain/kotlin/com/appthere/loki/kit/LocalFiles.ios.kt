@file:OptIn(ExperimentalForeignApi::class)

package com.appthere.loki.kit

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA256_CTX
import platform.CoreCrypto.CC_SHA256_Final
import platform.CoreCrypto.CC_SHA256_Init
import platform.CoreCrypto.CC_SHA256_Update
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSRecursiveLock
import platform.Foundation.timeIntervalSince1970

// The parts of `LocalFiles.kt` that need Apple's libraries; the files themselves are in `PosixFiles.kt`.

/** When the file or folder at [path] last changed; 0 when that can't be told, as `java.io.File` answers. */
internal fun modifiedMillis(path: String): Long {
    val date = NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)?.get(NSFileModificationDate) as? NSDate
    return date?.let { (it.timeIntervalSince1970 * MILLIS_PER_SECOND).toLong() } ?: 0L
}

private const val SHA256_BYTES = 32

/** Used once: [digest] ends it. */
internal actual class Sha256 actual constructor() {
    private val context = nativeHeap.alloc<CC_SHA256_CTX>().also { CC_SHA256_Init(it.ptr) }

    actual fun update(bytes: ByteArray, off: Int, len: Int) {
        if (len == 0) return
        bytes.usePinned { CC_SHA256_Update(context.ptr, it.addressOf(off), len.convert()) }
    }

    actual fun digest(): ByteArray {
        val out = ByteArray(SHA256_BYTES)
        out.usePinned { CC_SHA256_Final(it.addressOf(0).reinterpret(), context.ptr) }
        nativeHeap.free(context.rawPtr)
        return out
    }
}

actual class Lock actual constructor() {
    private val inner = NSRecursiveLock()
    actual fun acquire() = inner.lock()
    actual fun release() = inner.unlock()
}
