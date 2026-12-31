package com.appthere.loki.kit

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.util.concurrent.ConcurrentHashMap

// Each function mirrors its C declaration in ffi/include/loki.h, which iOS binds as well, so the rendering calls keep
// the C parameter lists, out-pointers and all.
@Suppress("LongParameterList")
private interface LokiAbi : Library {
    fun loki_session_new(): Pointer?
    fun loki_session_free(s: Pointer?)
    fun loki_call(s: Pointer?, method: String, paramsJson: String?): Pointer?
    fun loki_string_free(p: Pointer?)
    fun loki_render_page(s: Pointer?, page: Int, scale: Float, width: IntByReference, height: IntByReference, pages: IntByReference): Pointer?
    fun loki_render_slice(s: Pointer?, page: Int, scale: Float, top: Int, rows: Int, width: IntByReference, height: IntByReference, pages: IntByReference): Pointer?
    fun loki_buffer_free(p: Pointer?, len: Long)
}

/** Each engine library, loaded once. */
private val libraries = ConcurrentHashMap<String, LokiAbi>()

private fun load(library: String, pathProperty: String): LokiAbi = libraries.getOrPut(library) {
    // Desktop: -D<pathProperty>=<dir with the library>. Android: the .so is in jniLibs, found by name.
    System.getProperty(pathProperty)?.let { System.setProperty("jna.library.path", it) }
    Native.load(library, LokiAbi::class.java)
}

/**
 * A session of the engine in [library] (`loki_ffi` finds `libloki_ffi.so`, `.dylib` or `loki_ffi.dll`), through JNA,
 * on the desktop and Android. The system property [pathProperty] may name the folder the library is in.
 */
class JnaSession(library: String, pathProperty: String = "loki.lib") : NativeSession {
    private val lib = load(library, pathProperty)
    private var handle: Pointer? = lib.loki_session_new()
    // Calls share the session; closing it waits for them, so a call running on another thread never uses a freed one.
    private val lock = java.util.concurrent.locks.ReentrantReadWriteLock()

    override fun callRaw(method: String, paramsJson: String?): String = lock.readLock().withLockDo {
        val h = handle ?: return@withLockDo """{"ok":false,"error":"engine closed"}"""
        val out = lib.loki_call(h, method, paramsJson) ?: return@withLockDo """{"ok":false,"error":"engine returned null"}"""
        try {
            out.getString(0, "UTF-8")
        } finally {
            lib.loki_string_free(out)
        }
    }

    override fun renderPage(page: Int, scale: Float): PageBitmap? = pixels { h, w, ht, n -> lib.loki_render_page(h, page, scale, w, ht, n) }

    override fun renderStrip(page: Int, scale: Float, top: Int, rows: Int): PageBitmap? =
        if (top < 0 || rows <= 0) null else pixels { h, w, ht, n -> lib.loki_render_slice(h, page, scale, top, rows, w, ht, n) }

    private fun pixels(render: (Pointer, IntByReference, IntByReference, IntByReference) -> Pointer?): PageBitmap? = lock.readLock().withLockDo {
        val h = handle ?: return@withLockDo null
        val w = IntByReference()
        val ht = IntByReference()
        val n = IntByReference()
        val p = render(h, w, ht, n) ?: return@withLockDo null
        val len = w.value.toLong() * ht.value * RGBA_BYTES
        try {
            PageBitmap(w.value, ht.value, n.value, p.getByteArray(0, len.toInt()))
        } finally {
            lib.loki_buffer_free(p, len)
        }
    }

    override fun close() = lock.writeLock().withLockDo {
        val h = handle ?: return@withLockDo
        handle = null
        lib.loki_session_free(h)
    }
}

private inline fun <T> java.util.concurrent.locks.Lock.withLockDo(block: () -> T): T {
    lock()
    try {
        return block()
    } finally {
        unlock()
    }
}

actual fun nativeSession(library: String): NativeSession = JnaSession(library)
