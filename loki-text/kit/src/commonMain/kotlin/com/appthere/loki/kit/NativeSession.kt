package com.appthere.loki.kit

/** A rendered page: straight-alpha RGBA8, `width * height * 4` bytes; [pages] is how many pages the document has. */
class PageBitmap(val width: Int, val height: Int, val pages: Int, val rgba: ByteArray)

/**
 * One session of an engine's C ABI (each app's `ffi/include/loki.h`): the JSON call, rendering, and closing.
 * One instance per open document. On the desktop and Android, [JnaSession] binds it by the library's name;
 * on iOS the app binds it with cinterop, which needs the app's own header at build time.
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
