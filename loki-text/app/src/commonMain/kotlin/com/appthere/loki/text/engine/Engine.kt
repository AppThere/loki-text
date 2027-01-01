package com.appthere.loki.text.engine

import com.appthere.loki.kit.EngineClient
import com.appthere.loki.kit.NativeSession
import com.appthere.loki.kit.PluralRule
import com.appthere.loki.text.engineMessage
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

/** A rendered page: the kit's, straight-alpha RGBA8. */
typealias PageBitmap = com.appthere.loki.kit.PageBitmap

/** A new session of the Rust `loki-ffi` C ABI, through the kit's binding for this platform. One per open document. */
internal fun nativeSession(): NativeSession = com.appthere.loki.kit.nativeSession("loki_ffi")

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
    val box: PageRect, val rotation: Float, val floating: Boolean, val kind: String,
    /** A connector's start and end in page points (a connector is dragged by its ends, not framed); null for anything else. */
    val ends: List<Pair<Float, Float>>? = null,
    /** Whether where it sits allows a new place: a table cell doesn't. [takesPlace] is the whole answer. */
    val movable: Boolean = true,
    /** A chart or SmartArt: it takes a new size, never a new place. */
    val sizeOnly: Boolean = false,
) {
    val page get() = box.page
    val x get() = box.x
    val y get() = box.y
    val w get() = box.w
    val h get() = box.h
    /** Whether a command may give it a place on the page; the engine refuses one for any other object. */
    val takesPlace get() = floating && movable && !sizeOnly
}

/** What is under a page point (`loki.hit`): positions are the engine's own JSON, handed back to commands as they are. */
class PointerHit(val pos: JsonElement?, val line: JsonElement?, val bar: JsonElement?, val textBox: JsonElement?)

/** What a press at a page point grabs in a table (`loki.tableSpot`): [kind] is resize, handle, insertRow, insertColumn, column, row or cell. */
class TableSpot(val kind: String?, val movable: Boolean)

/** Where to draw the caret and selection; see `selection_geometry` in `ffi/src/lib.rs`. [obj] is set when the selection is one object, [hf] ("header" or "footer") when the caret is in one; [collapsed] when it holds no text: a caret, or an empty cell that is selected. */
class SelectionGeometry(val caret: PageRect?, val rects: List<PageRect>, val obj: ObjectFrame? = null, val hf: String? = null, val collapsed: Boolean = false) {
    /** Whether there is text or an object in the selection for a command to work on; an empty cell is shaded but holds none. */
    val hasContent: Boolean get() = rects.isNotEmpty() && !collapsed
}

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
    val obj = (r["object"] as? JsonObject)?.let(::parseObjectFrame)
    val hf = r["hf"]?.jsonPrimitive?.contentOrNull?.takeIf { it == "header" || it == "footer" }
    return SelectionGeometry(caret, rects, obj, hf, r["collapsed"]?.jsonPrimitive?.contentOrNull == "true")
}

/** A finite number at [k], or null. */
private fun JsonObject.finite(k: String) = this[k]?.jsonPrimitive?.floatOrNull?.takeIf { it.isFinite() }

/** The selected object's frame; null when its box isn't usable numbers with a size. */
private fun parseObjectFrame(o: JsonObject): ObjectFrame? {
    val x = o.finite("x") ?: return null
    val y = o.finite("y") ?: return null
    val w = o.finite("w")?.takeIf { it > 0f } ?: return null
    val h = o.finite("h")?.takeIf { it > 0f } ?: return null
    return ObjectFrame(
        PageRect(o["page"]?.jsonPrimitive?.intOrNull ?: 0, x, y, w, h), o.finite("rotation") ?: 0f,
        o["floating"]?.jsonPrimitive?.booleanOrNull ?: false, o["kind"]?.jsonPrimitive?.contentOrNull ?: "object",
        (o["ends"] as? JsonArray)?.mapNotNull { e -> (e as? JsonObject)?.let { eo -> eo.finite("x")?.let { ex -> eo.finite("y")?.let { ex to it } } } }
            ?.takeIf { it.size == 2 },
        movable = o["movable"]?.jsonPrimitive?.booleanOrNull ?: true, sizeOnly = o["sizeOnly"]?.jsonPrimitive?.booleanOrNull ?: false,
    )
}

/** The engine's refusal, as the shared kit raises it. */
typealias EngineException = com.appthere.loki.kit.EngineException

/**
 * The editing session. Everything the UI does is a WordCraft command (`format.bold`,
 * `text.insert`, …), so the UI stays thin: `execute` by id, [inspect] to read state, [renderPage]
 * to draw. The calls every Craft front end makes are the kit's [EngineClient]; this adds what a
 * document's pages need. Calls block; run them off the UI thread.
 */
class Engine(private val native: NativeSession = nativeSession()) : EngineClient(native) {
    override fun explain(message: String) = engineMessage(message)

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
    /** Caret and selection boxes, or empty geometry when the reply is malformed. */
    fun selection(): SelectionGeometry = parseSelectionGeometry(call("loki.selection").jsonObject)

    /** The text position, line, selection-bar line and text box at a page point (points from the page's top-left). */
    fun hit(page: Int, x: Float, y: Float): PointerHit {
        val r = call("loki.hit", buildJsonObject { put("page", page); put("x", x); put("y", y) }) as? JsonObject
        fun pos(k: String) = r?.get(k)?.takeIf { it is JsonObject }
        return PointerHit(pos("pos"), pos("line"), pos("bar"), pos("textBox"))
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

// Questions about the document that need only the engine's calls, kept beside the class so it stays to what drawing
// the pages needs.

/**
 * Where the hyperlink at a page point leads (`loki.linkAt`): [kind] is bookmark (in this document) or url (a web or
 * email address), [to] says which; or invalid or refused, for a link that isn't followed.
 */
internal class LinkTarget(val kind: String, val to: String)

/** The hyperlink at a page point (points from the page's top-left), or null. */
internal fun Engine.linkAt(page: Int, x: Float, y: Float): LinkTarget? {
    val r = call("loki.linkAt", buildJsonObject { put("page", page); put("x", x); put("y", y) }) as? JsonObject
    return r?.get("kind")?.jsonPrimitive?.contentOrNull?.let { LinkTarget(it, r["to"]?.jsonPrimitive?.contentOrNull.orEmpty()) }
}

/** Which `@plural` form each count takes in [lang] (a catalog's code), or null for a language without rules. */
internal fun Engine.pluralRule(lang: String): PluralRule? {
    val table = call("loki.pluralTable", buildJsonObject { put("lang", lang) }) as? JsonArray ?: return null
    return PluralRule(table.map { it.jsonPrimitive.int }.toIntArray())
}

/** The window size in points, for the reflowing views (Web Layout, Read Mode). */
fun Engine.setViewport(widthPt: Float, heightPt: Float) {
    call("loki.viewport", buildJsonObject { put("width", widthPt); put("height", heightPt) })
}

/** What a press at a page point grabs in a table of the caret's story; [reach] is how near a border counts, in points. */
fun Engine.tableSpot(page: Int, x: Float, y: Float, reach: Float): TableSpot {
    val r = call("loki.tableSpot", buildJsonObject { put("page", page); put("x", x); put("y", y); put("reach", reach) }) as? JsonObject
    return TableSpot(r?.get("kind")?.jsonPrimitive?.contentOrNull, r?.get("movable")?.jsonPrimitive?.booleanOrNull ?: false)
}
