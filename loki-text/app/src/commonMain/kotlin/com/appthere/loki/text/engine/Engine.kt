package com.appthere.loki.text.engine

import com.appthere.loki.kit.EngineClient
import com.appthere.loki.kit.EngineTransport
import com.appthere.loki.text.PluralRule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/** A rendered page: straight-alpha RGBA8, `width * height * 4` bytes. */
class PageBitmap(val width: Int, val height: Int, val pages: Int, val rgba: ByteArray)

/** Platform binding to the Rust `loki-ffi` C ABI. One instance per open document. */
expect class NativeEngine() : AutoCloseable {
    /** Raw `loki_call`: returns the `{"ok":…}` JSON text. */
    fun callRaw(method: String, paramsJson: String?): String
    /** Raw `loki_render_page`; null when the page does not exist. */

    fun renderPage(page: Int, scale: Float): PageBitmap?
    /** Raw `loki_render_slice`: rows `top until top + rows` of that page, clipped to its end; null when there are none. */
    fun renderStrip(page: Int, scale: Float, top: Int, rows: Int): PageBitmap?
    override fun close()
}

/**
 * A page's size in points, the colour its paper is drawn, as `RRGGBB`, and whether the app's screen paper tint goes
 * over it.
 */
class PageSize(val width: Float, val height: Float, val paper: String? = null, val takesScreenTint: Boolean = true)

/** A box in points from a page's top-left. */
class PageRect(val page: Int, val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * The selected picture, shape or text box: its frame in page points before rotation, the turn about its
 * centre in degrees (clockwise), whether it floats (an inline one is placed by the text) and its [kind].
 */
class ObjectFrame(
    val page: Int, val x: Float, val y: Float, val w: Float, val h: Float, val rotation: Float, val floating: Boolean, val kind: String,
    /** A connector's start and end in page points (a connector is dragged by its ends, not framed); null for anything else. */
    val ends: List<Pair<Float, Float>>? = null,
)

/** What is under a page point (`loki.hit`): positions are the engine's own JSON, handed back to commands as they are. */
class PointerHit(val pos: JsonElement?, val line: JsonElement?, val bar: JsonElement?, val textBox: JsonElement?)

/** What a press at a page point grabs in a table (`loki.tableSpot`): [kind] is resize, handle, insertRow, insertColumn, column, row or cell. */
class TableSpot(val kind: String?, val movable: Boolean)

/** Where to draw the caret and selection; see `selection_geometry` in `ffi/src/lib.rs`. [obj] is set when the selection is one object, [hf] ("header" or "footer") when the caret is in one. */
class SelectionGeometry(val caret: PageRect?, val rects: List<PageRect>, val obj: ObjectFrame? = null, val hf: String? = null)

/** Parses `loki.selection`; boxes that are not usable numbers are left out. */
fun parseSelectionGeometry(r: JsonObject): SelectionGeometry {
    fun box(o: JsonObject, w: String, h: String) = PageRect(
        o["page"]?.jsonPrimitive?.intOrNull ?: 0,
        o["x"]?.jsonPrimitive?.floatOrNull ?: 0f,
        o[if (w == "width") "top" else "y"]?.jsonPrimitive?.floatOrNull ?: 0f,
        o[w]?.jsonPrimitive?.floatOrNull ?: 0f,
        o[h]?.jsonPrimitive?.floatOrNull ?: 0f,
    )
    val caret = (r["caret"] as? JsonObject)?.let { box(it, "width", "height") }
    val rects = (r["rects"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let { o -> box(o, "w", "h") } } ?: emptyList()
    val obj = (r["object"] as? JsonObject)?.let { o ->
        fun f(k: String) = o[k]?.jsonPrimitive?.floatOrNull?.takeIf { it.isFinite() }
        val (x, y, w, h) = listOf(f("x"), f("y"), f("w"), f("h"))
        if (x == null || y == null || w == null || h == null || w <= 0f || h <= 0f) null
        else ObjectFrame(
            o["page"]?.jsonPrimitive?.intOrNull ?: 0, x, y, w, h, f("rotation") ?: 0f,
            o["floating"]?.jsonPrimitive?.booleanOrNull ?: false, o["kind"]?.jsonPrimitive?.contentOrNull ?: "object",
            ((o["ends"] as? JsonArray)?.mapNotNull { e ->
                val eo = e as? JsonObject
                val ex = eo?.get("x")?.jsonPrimitive?.floatOrNull?.takeIf { it.isFinite() }
                val ey = eo?.get("y")?.jsonPrimitive?.floatOrNull?.takeIf { it.isFinite() }
                if (ex != null && ey != null) ex to ey else null
            })?.takeIf { it.size == 2 },
        )
    }
    val hf = r["hf"]?.jsonPrimitive?.contentOrNull?.takeIf { it == "header" || it == "footer" }
    return SelectionGeometry(caret, rects, obj, hf)
}

/** The engine's refusal, as the shared kit raises it. */
typealias EngineException = com.appthere.loki.kit.EngineException

/** [NativeEngine] as the kit's transport: the one JSON call, and closing the session. */
private class NativeTransport(val native: NativeEngine) : EngineTransport {
    override fun callRaw(method: String, paramsJson: String?): String = native.callRaw(method, paramsJson)
    override fun close() = native.close()
}

/**
 * The editing session. Everything the UI does is a WordCraft command (`format.bold`,
 * `text.insert`, …), so the UI stays thin: `execute` by id, [inspect] to read state, [renderPage]
 * to draw. The calls every Craft front end makes are the kit's [EngineClient]; this adds what a
 * document's pages need. Calls block; run them off the UI thread.
 */
class Engine(private val native: NativeEngine = NativeEngine()) : EngineClient(NativeTransport(native)) {
    fun insertText(text: String) = execute("text.insert", buildJsonObject { put("text", text) })
    fun inspect(): JsonElement = call("document.inspect")

    /**
     * The styles list (`styles.manage`), read for the app's own use. The engine also queues a request for a
     * front end to open its Manage Styles dialog; this app opens that dialog itself, so the request is dropped.
     * Left queued, the next edit would collect it and the dialog would pop up after a keystroke.
     */
    fun styleList(sort: String): JsonElement = try {
        execute("styles.manage", buildJsonObject { put("sort", sort) })
    } finally {
        uiRequests()
    }
    /** Which `@plural` form each count takes in [lang] (a catalog's code), or null for a language without rules. */
    internal fun pluralRule(lang: String): PluralRule? {
        val table = call("loki.pluralTable", buildJsonObject { put("lang", lang) }) as? JsonArray ?: return null
        return PluralRule(table.map { it.jsonPrimitive.int }.toIntArray())
    }

    /** The window size in points, for the reflowing views (Web Layout, Read Mode). */
    fun setViewport(widthPt: Float, heightPt: Float) {
        call("loki.viewport", buildJsonObject { put("width", widthPt); put("height", heightPt) })
    }

    /** Caret and selection boxes, or empty geometry when the reply is malformed. */
    fun selection(): SelectionGeometry = parseSelectionGeometry(call("loki.selection").jsonObject)

    /** The text position, line, selection-bar line and text box at a page point (points from the page's top-left). */
    fun hit(page: Int, x: Float, y: Float): PointerHit {
        val r = call("loki.hit", buildJsonObject { put("page", page); put("x", x); put("y", y) }) as? JsonObject
        fun pos(k: String) = r?.get(k)?.takeIf { it is JsonObject }
        return PointerHit(pos("pos"), pos("line"), pos("bar"), pos("textBox"))
    }

    /** What a press at a page point grabs in a table of the caret's story; [reach] is how near a border counts, in points. */
    fun tableSpot(page: Int, x: Float, y: Float, reach: Float): TableSpot {
        val r = call("loki.tableSpot", buildJsonObject { put("page", page); put("x", x); put("y", y); put("reach", reach) }) as? JsonObject
        return TableSpot(r?.get("kind")?.jsonPrimitive?.contentOrNull, r?.get("movable")?.jsonPrimitive?.booleanOrNull ?: false)
    }

    fun renderPage(page: Int, scale: Float): PageBitmap? = native.renderPage(page, scale)

    /** Every page's size, without drawing any (`loki.pages`). A reflowing view is one page as long as the document. */
    fun pageSizes(): List<PageSize> = (call("loki.pages") as? JsonArray).orEmpty().mapNotNull { page ->
        val o = page as? JsonObject ?: return@mapNotNull null
        fun side(k: String) = o[k]?.jsonPrimitive?.floatOrNull?.takeIf { it.isFinite() && it >= 0f }
        PageSize(
            side("w") ?: return@mapNotNull null, side("h") ?: return@mapNotNull null, o["paper"]?.jsonPrimitive?.contentOrNull,
            o["screenTint"]?.jsonPrimitive?.booleanOrNull ?: true,
        )
    }

    /** A number for the layout as it is now (`loki.layoutId`): the same one means strips drawn now join those drawn before. */
    fun layoutId(): Long = call("loki.layoutId").jsonPrimitive.long

    fun renderStrip(page: Int, scale: Float, top: Int, rows: Int): PageBitmap? = native.renderStrip(page, scale, top, rows)
}
