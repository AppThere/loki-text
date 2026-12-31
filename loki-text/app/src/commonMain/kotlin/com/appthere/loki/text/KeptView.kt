package com.appthere.loki.text

import com.appthere.loki.text.engine.Engine

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.put

private val MODE_COMMANDS = mapOf("print" to "view.printLayout", "web" to "view.webLayout", "draft" to "view.draft", "outline" to "view.outline")
private val FITS = setOf("", "pageWidth", "onePage", "multiplePages", "textWidth")

/** The zooms the engine takes: 10% to 500%. */
private const val ENGINE_MIN_ZOOM = 0.1f
private const val ENGINE_MAX_ZOOM = 5f

/**
 * How the person has the document shown, as it is kept between launches: the view mode, the zoom (a percentage, or a
 * fit), the ruler, gridlines, dark pages and the open panes. The defaults are a fresh engine's. Not kept: Focus, the
 * full screen views, Split and the Draw tab's tool, which belong to what is being done at the time.
 */
data class KeptView(
    /** `print`, `web`, `draft` or `outline`. */
    val mode: String = "print",
    val readMode: Boolean = false,
    /** 1 is 100%. */
    val zoom: Float = 1f,
    /** `pageWidth`, `onePage`, `multiplePages`, `textWidth`, or empty when the zoom is a percentage. */
    val fit: String = "",
    val ruler: Boolean = true,
    val gridlines: Boolean = false,
    val darkPages: Boolean = false,
    val navPane: Boolean = false,
    /** The open task panes, those the engine flags and those this app remembers itself. */
    val panes: Set<PaneKind> = emptySet(),
) {
    /** These settings with what differs between [before] and [now] taken from [now]; everything else stays. */
    fun changed(before: KeptView, now: KeptView): KeptView {
        fun <T> pick(kept: T, was: T, shown: T) = if (shown != was) shown else kept
        // A view mode and a zoom are each one choice, so their two values go together.
        val view = pick(mode to readMode, before.mode to before.readMode, now.mode to now.readMode)
        val size = pick(zoom to fit, before.zoom to before.fit, now.zoom to now.fit)
        return KeptView(
            view.first, view.second, size.first, size.second,
            pick(ruler, before.ruler, now.ruler),
            pick(gridlines, before.gridlines, now.gridlines),
            pick(darkPages, before.darkPages, now.darkPages),
            pick(navPane, before.navPane, now.navPane),
            panes + (now.panes - before.panes) - (before.panes - now.panes),
        )
    }

    /** The commands that bring a fresh engine to this view. The panes without an engine flag are the app's to open. */
    fun restoreSteps(): List<Pair<String, JsonObject>> = buildList {
        fun value(v: JsonPrimitive) = JsonObject(mapOf("value" to v))
        fun flag(command: String, on: Boolean, fresh: Boolean = false) {
            if (on != fresh) add(command to value(JsonPrimitive(on)))
        }
        val modeCommand = if (readMode) "view.readMode" else MODE_COMMANDS[mode].takeIf { mode != "print" }
        modeCommand?.let { add(it to JsonObject(emptyMap())) }
        if (fit.isNotEmpty()) add("view.zoom" to value(JsonPrimitive(fit)))
        else if (zoom != 1f) add("view.zoom" to value(JsonPrimitive(zoom * PERCENT)))
        flag("view.ruler", ruler, fresh = true)
        flag("view.gridlines", gridlines)
        flag("view.darkMode", darkPages)
        flag("view.navigationPane", navPane)
        for (pane in panes) if (pane.flag != null) flag(pane.toggle, true)
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("mode", mode); put("readMode", readMode); put("zoom", zoom); put("fit", fit)
        put("ruler", ruler); put("gridlines", gridlines); put("darkPages", darkPages); put("navPane", navPane)
        put("panes", buildJsonArray { for (p in PaneKind.entries) if (p in panes) add(JsonPrimitive(p.name)) })
    }

    companion object {
        /** What the window shows: the engine's view and the panes the app remembers itself. */
        fun of(view: ViewState, localPanes: Set<PaneKind>) = KeptView(
            view.mode, view.readMode, view.zoom, view.fit, view.ruler, view.gridlines, view.darkPages, view.navPane,
            view.panes.toSet() + localPanes,
        )

        /** The view in [e]; a value that can't be used is a fresh engine's. */
        fun parse(e: JsonElement?): KeptView? {
            val o = e as? JsonObject ?: return null
            val fresh = KeptView()
            fun text(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            fun flag(k: String, otherwise: Boolean) = (o[k] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: otherwise
            val panes = (o["panes"] as? JsonArray).orEmpty().mapNotNull { n ->
                PaneKind.entries.firstOrNull { it.name == (n as? JsonPrimitive)?.contentOrNull }
            }
            return KeptView(
                mode = text("mode")?.takeIf { it in MODE_COMMANDS } ?: fresh.mode,
                readMode = flag("readMode", false),
                // The engine takes 10% to 500%.
                zoom = (o["zoom"] as? JsonPrimitive)?.floatOrNull?.takeIf { it in ENGINE_MIN_ZOOM..ENGINE_MAX_ZOOM } ?: fresh.zoom,
                fit = text("fit")?.takeIf { it in FITS } ?: fresh.fit,
                ruler = flag("ruler", fresh.ruler),
                gridlines = flag("gridlines", false),
                darkPages = flag("darkPages", false),
                navPane = flag("navPane", false),
                panes = panes.toSet(),
            )
        }
    }
}

/**
 * Decides what of a window's view to keep. Only what changes in this window is kept, so a window that started before
 * another saved doesn't put its older view back. What changes along with the document's path is the document's doing
 * (it brings its own zoom), not a choice, and neither is a view mode the window changes by itself ([windowSets]).
 * [keep] changes the saved view.
 */
internal class ViewKeeper(private val keep: ((KeptView) -> KeptView) -> Unit) {
    private var seen: Pair<KeptView, String?>? = null
    private var windowMode: Pair<String, Boolean>? = null
    private var started: Set<PaneKind>? = null

    /** The window is about to switch to [mode] by itself, as a phone-width one does to Web Layout. */
    fun windowSets(mode: String) { windowMode = mode to false }

    /**
     * Start-up has put [panes] back, and may still have a document to open before the first [saw]: a pane opened or closed
     * until then is a choice too. Only panes: the rest of the first view may be the document's own.
     */
    fun startsWith(panes: Set<PaneKind>) { started = panes }

    /** The window now shows [view], with the document at [path]. */
    fun saw(view: KeptView, path: String?) {
        val before = seen ?: started?.let { view.copy(panes = it) to path }
        seen = view to path
        var was = before?.first
        if (was != null && (view.mode != was.mode || view.readMode != was.readMode)) {
            // The first change of view mode settles it: the window's own, or the person got there first.
            if (windowMode == view.mode to view.readMode) was = was.copy(mode = view.mode, readMode = view.readMode)
            windowMode = null
        }
        if (was == null || before?.second != path || was == view) return
        val from = was
        keep { it.changed(from, view) }
    }

    /** The app's own panes changed: [view] with them, and the document the window already had. Nothing before [saw]. */
    fun panesChanged(view: KeptView) {
        val before = seen ?: return
        saw(view, before.second)
    }
}

/** Brings this engine, a fresh one, to [view]. A step that can't run leaves the rest to run. */
internal fun Engine.applyView(view: KeptView) {
    for ((command, params) in view.restoreSteps()) runCatching { execute(command, params) }.onFailure { println("$command not restored: ${it.message}") }
    // None of these is the person asking the window for anything.
    runCatching { uiRequests() }
}
