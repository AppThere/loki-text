@file:OptIn(ExperimentalForeignApi::class)

package com.appthere.loki.kit

import com.appthere.loki.kit.abi.LokiSession
import com.appthere.loki.kit.abi.loki_buffer_free
import com.appthere.loki.kit.abi.loki_call
import com.appthere.loki.kit.abi.loki_render_page
import com.appthere.loki.kit.abi.loki_render_slice
import com.appthere.loki.kit.abi.loki_session_free
import com.appthere.loki.kit.abi.loki_session_new
import com.appthere.loki.kit.abi.loki_string_free
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value

// The engine is linked into the app's framework, so the library's name is not looked up on iOS.
actual fun nativeSession(library: String): NativeSession = CinteropSession()

/** The engine linked into the app's framework, through the kit's cinterop binding of the C ABI (lokiAbi.def). */
class CinteropSession : NativeSession {
    private var handle: CPointer<LokiSession>? = loki_session_new()

    override fun callRaw(method: String, paramsJson: String?): String {
        val h = handle ?: return """{"ok":false,"error":"engine closed"}"""
        val out = loki_call(h, method, paramsJson) ?: return """{"ok":false,"error":"engine returned null"}"""
        try {
            return out.toKString()
        } finally {
            loki_string_free(out)
        }
    }

    override fun renderPage(page: Int, scale: Float): PageBitmap? =
        pixels { h, w, ht, n -> loki_render_page(h, page.toUInt(), scale, w, ht, n) }

    override fun renderStrip(page: Int, scale: Float, top: Int, rows: Int): PageBitmap? =
        if (top < 0 || rows <= 0) null
        else pixels { h, w, ht, n -> loki_render_slice(h, page.toUInt(), scale, top.toUInt(), rows.toUInt(), w, ht, n) }

    private fun pixels(
        render: (CPointer<LokiSession>, CPointer<UIntVar>, CPointer<UIntVar>, CPointer<UIntVar>) -> CPointer<UByteVar>?,
    ): PageBitmap? = memScoped {
        val h = handle ?: return null
        val w = alloc<UIntVar>()
        val ht = alloc<UIntVar>()
        val n = alloc<UIntVar>()
        val p = render(h, w.ptr, ht.ptr, n.ptr) ?: return null
        val len = w.value.toInt() * ht.value.toInt() * RGBA_BYTES
        try {
            PageBitmap(w.value.toInt(), ht.value.toInt(), n.value.toInt(), p.readBytes(len))
        } finally {
            loki_buffer_free(p, len.toULong())
        }
    }

    override fun close() {
        handle?.let { loki_session_free(it) }
        handle = null
    }
}
