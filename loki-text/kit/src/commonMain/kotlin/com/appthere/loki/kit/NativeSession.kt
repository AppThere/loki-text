package com.appthere.loki.kit

/** A rendered page: straight-alpha RGBA8, `width * height * 4` bytes; [pages] is how many pages the document has. */
class PageBitmap(val width: Int, val height: Int, val pages: Int, val rgba: ByteArray)

/**
 * One session of an engine's C ABI (each app's `ffi/include/loki.h`): the JSON call, rendering, and closing.
 * One instance per open document; [nativeSession] makes one on every platform.
 */
interface NativeSession : EngineTransport {
    /** `loki_render_page`; null when the page does not exist or the session is closed. */
    fun renderPage(page: Int, scale: Float): PageBitmap?

    /**
     * `loki_render_slice`: rows `top until top + rows` of that page, clipped to its end; null when there are none.
     * Only for an engine whose library has that function (a page view drawn in strips).
     */
    fun renderStrip(page: Int, scale: Float, top: Int, rows: Int): PageBitmap?
}

/**
 * A new session of the engine in [library] (`"loki_ffi"`), on this platform: through JNA by the library's name on the
 * desktop and Android ([JnaSession]; `-Dloki.lib=<dir>` names the desktop's folder), and through the kit's cinterop
 * binding on iOS, where the app's framework links the library itself (`linkerOpts("-l<name>")`), so the name is not
 * looked up there.
 */
expect fun nativeSession(library: String): NativeSession

/**
 * This session, one call at a time. The native session is not thread-safe, and [JnaSession] only keeps a call from
 * meeting `close`; an app whose commands and whose surface's renders reach the session from different threads, with no
 * lock of its own around both, uses this.
 */
fun NativeSession.oneCallAtATime(): NativeSession = this as? OneCallAtATime ?: OneCallAtATime(this)

private class OneCallAtATime(private val native: NativeSession) : NativeSession {
    private val lock = Lock()

    override fun callRaw(method: String, paramsJson: String?): String = lock.held { native.callRaw(method, paramsJson) }

    override fun renderPage(page: Int, scale: Float): PageBitmap? = lock.held { native.renderPage(page, scale) }

    override fun renderStrip(page: Int, scale: Float, top: Int, rows: Int): PageBitmap? = lock.held { native.renderStrip(page, scale, top, rows) }

    override fun close() = lock.held { native.close() }
}

/**
 * This engine for a user that must not close it when it is done with it, as an app drawn again at each size by a
 * screenshot harness: calls go through, and `close` does nothing.
 */
fun EngineTransport.borrowed(): EngineTransport {
    val owner = this
    return object : EngineTransport {
        override fun callRaw(method: String, paramsJson: String?): String = owner.callRaw(method, paramsJson)

        // Borrowed: the owner closes it.
        override fun close() = Unit
    }
}
