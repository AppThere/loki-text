package com.appthere.loki.text

import com.appthere.loki.kit.Chord
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.appthere.loki.kit.CommandInfo
import com.appthere.loki.kit.RibbonGroup
import com.appthere.loki.kit.RibbonItem
import com.appthere.loki.kit.RibbonTab
import com.appthere.loki.kit.parseChord
import com.appthere.loki.text.engine.Engine
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** One tab of the person's ribbon layout: a built-in tab (maybe hidden, maybe with groups of their own) or a tab they made. */
internal data class LayoutTab(val name: String, val custom: Boolean, val hidden: Boolean, val groups: List<Pair<String, List<String>>>)

/** The ribbon and Quick Access Toolbar as `tools.customizeRibbon` reports them: the tabs in order, and the toolbar's commands. */
internal data class RibbonLayout(val tabs: List<LayoutTab>, val qat: List<String>)

internal fun parseRibbonLayout(r: JsonElement?): RibbonLayout? {
    val o = r as? JsonObject ?: return null
    fun str(e: JsonElement?) = (e as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    val tabs = (o["tabs"] as? JsonArray ?: return null).mapNotNull { e ->
        val t = e as? JsonObject ?: return@mapNotNull null
        val groups = (t["groups"] as? JsonArray).orEmpty().mapNotNull { g ->
            val go = g as? JsonObject ?: return@mapNotNull null
            (str(go["name"]) ?: return@mapNotNull null) to (go["commands"] as? JsonArray).orEmpty().mapNotNull { str(it) }
        }
        LayoutTab(
            str(t["name"]) ?: return@mapNotNull null,
            (t["custom"] as? JsonPrimitive)?.booleanOrNull == true,
            (t["hidden"] as? JsonPrimitive)?.booleanOrNull == true,
            groups,
        )
    }
    return RibbonLayout(tabs, (o["qat"] as? JsonArray).orEmpty().mapNotNull { str(it) })
}

/** The layout as `tools.customizeRibbon`'s `layout` takes it back. */
internal fun RibbonLayout.toJson(): JsonObject = buildJsonObject {
    put("qat", buildJsonArray { qat.forEach { add(JsonPrimitive(it)) } })
    put("tabs", buildJsonArray {
        for (t in tabs) add(buildJsonObject {
            put("name", t.name)
            if (t.custom) put("custom", true)
            if (t.hidden) put("hidden", true)
            if (t.groups.isNotEmpty() || t.custom) put("groups", buildJsonArray {
                for ((name, ids) in t.groups) add(buildJsonObject {
                    put("name", name)
                    put("commands", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
                })
            })
        })
    })
}

/**
 * The ribbon the person laid out: [base] (the engine's tabs as this app draws them) in the layout's order, hidden
 * tabs left out, their own groups added to the end of a tab, and tabs they made. Tabs the layout doesn't name (the
 * tool tabs that appear with a table or a picture) keep their place after the rest. Commands the engine doesn't
 * have, and groups left with none, are left out.
 */
internal fun applyRibbonLayout(base: List<RibbonTab>, layout: RibbonLayout, catalog: Map<String, CommandInfo>): List<RibbonTab> {
    val byName = base.associateBy { it.name }
    fun groupsOf(t: LayoutTab) = t.groups.mapNotNull { (name, ids) ->
        val items = ids.mapNotNull { id -> catalog[id]?.let { RibbonItem(it.id, it.label, it.shortcut, it.needsInput) } }
        if (items.isEmpty()) null else RibbonGroup(name, items)
    }
    val named = layout.tabs.map { it.name }.toSet()
    val laidOut = layout.tabs.filter { !it.hidden }.mapNotNull { t ->
        val builtIn = byName[t.name]
        when {
            t.custom -> RibbonTab(t.name, groupsOf(t)).takeIf { it.groups.isNotEmpty() }
            builtIn != null -> RibbonTab(builtIn.name, builtIn.groups + groupsOf(t))
            else -> null
        }
    }
    return laidOut + base.filter { it.name !in named }
}

/**
 * The shortcuts with the person's key changes on top: each changed command keeps only the keys it has now, and a
 * key given to it is taken from whatever had it (as the engine does).
 */
internal fun applyKeyOverrides(base: Map<Chord, String>, custom: KeyCustom): Map<Chord, String> {
    val out = LinkedHashMap(base)
    val changed = custom.commands.map { it.first }.toSet()
    out.entries.removeAll { it.value in changed }
    for ((id, keys) in custom.commands) for (k in keys) parseChord(k)?.let { out[it] = id }
    return out
}

/**
 * The shortcut text each command shows now: [builtIn] (command id to the engine's `Mod+O / Mod+F12`) with the
 * person's key changes on top. A changed command shows exactly the keys it has now (none when they took them all
 * away); one they didn't change loses a key that was given to another command, as the engine does.
 */
internal fun shownShortcuts(builtIn: Map<String, String>, custom: KeyCustom): Map<String, String> {
    if (custom.commands.isEmpty()) return builtIn
    val changed = custom.commands.associate { it.first to it.second }
    val given = changed.values.flatten().mapNotNull(::parseChord).toSet()
    fun kept(text: String) = text.split(" / ").map { it.trim() }.filter { it.isNotEmpty() && parseChord(it) !in given }.joinToString(" / ")
    val out = LinkedHashMap<String, String>()
    for ((id, text) in builtIn) out[id] = changed[id]?.joinToString(" / ") ?: kept(text)
    for ((id, keys) in changed) if (id !in out) out[id] = keys.joinToString(" / ")
    return out
}

/** [catalog] with each command's shortcut as the person's key changes have it now, for menus and tooltips. */
internal fun applyKeyText(catalog: List<CommandInfo>, custom: KeyCustom): List<CommandInfo> {
    if (custom.commands.isEmpty()) return catalog
    val shown = shownShortcuts(catalog.associate { it.id to it.shortcut }, custom)
    return catalog.map { c ->
        val s = shown[c.id] ?: c.shortcut
        if (s == c.shortcut) c else CommandInfo(c.id, c.label, c.location, c.params, s, c.mutates, c.needsInput)
    }
}

/** [tabs] with each item's shortcut as the person's key changes have it now. */
internal fun applyRibbonKeyText(tabs: List<RibbonTab>, custom: KeyCustom): List<RibbonTab> {
    if (custom.commands.isEmpty()) return tabs
    val shown = shownShortcuts(tabs.flatMap { t -> t.groups.flatMap { g -> g.items } }.associate { it.id to it.shortcut }, custom)
    return tabs.map { t ->
        RibbonTab(t.name, t.groups.map { g -> RibbonGroup(g.name, g.items.map { RibbonItem(it.id, it.label, shown[it.id] ?: it.shortcut, it.needsInput) }) })
    }
}

/**
 * The `tools.customizeKeyboard` calls that make a fresh engine's keys what [custom] says, given each command's
 * built-in keys ([defaults], as `engine.commands` lists them). Keys are taken away first, so a key moving from one
 * command to another is free when it is given.
 */
internal fun keyReplay(custom: KeyCustom, defaults: Map<String, List<String>>): List<JsonObject> {
    fun same(a: String, b: String) = parseChord(a)?.let { it == parseChord(b) } ?: a.equals(b, ignoreCase = true)
    val removes = ArrayList<JsonObject>()
    val assigns = ArrayList<JsonObject>()
    for ((id, keys) in custom.commands) {
        val builtIn = defaults[id].orEmpty()
        for (k in builtIn) if (keys.none { same(it, k) }) removes += removeParams(id, k)
        for (k in keys) if (builtIn.none { same(it, k) }) assigns += assignParams(id, k)
    }
    return removes + assigns
}

/** Each command's built-in keys, from the catalog's shortcut text (`Mod+O / Mod+F12`). */
internal fun builtInKeys(catalog: Collection<CommandInfo>): Map<String, List<String>> =
    catalog.filter { it.shortcut.isNotBlank() }.associate { c -> c.id to c.shortcut.split(" / ").map { it.trim() }.filter { it.isNotEmpty() } }

/** [custom] as the settings file keeps it (the engine's `{command, keys}` list). */
internal fun KeyCustom.toJson(): JsonArray = buildJsonArray {
    for ((id, keys) in commands) add(buildJsonObject { put("command", id); put("keys", buildJsonArray { keys.forEach { add(JsonPrimitive(it)) } }) })
}

/** The last customization a window saved, for the other open windows to take up: each has an engine of its own. */
internal object CustomizationChanges {
    /** One saved change: the window that made it, told apart by identity. */
    class Change(val by: Any)

    /**
     * Held while a window changes its customization (from running the command to saving it) or takes up another's, so
     * that no window's save or take-up falls in the middle of another's change.
     */
    val lock = Mutex()

    var last by mutableStateOf<Change?>(null)
        private set

    fun announce(by: Any) { last = Change(by) }
}

/**
 * Makes this engine's ribbon, toolbar and keys what [saved] says, whatever they were: a fresh engine's at start-up, or
 * those of a window left behind by a change in another. What [saved] doesn't mention goes back to built in. [builtIn]
 * is each command's built-in keys ([builtInKeys]).
 */
internal fun Engine.applyCustomization(saved: Settings, builtIn: Map<String, List<String>>) {
    fun attempt(command: String, params: JsonObject) { runCatching { execute(command, params) } }
    val reset = buildJsonObject { put("reset", true) }
    attempt("tools.customizeRibbon", saved.ribbon?.let { buildJsonObject { put("layout", it) } } ?: reset)
    attempt("tools.customizeKeyboard", reset)
    saved.keys?.let { keys ->
        for (op in keyReplay(parseKeyCustom(JsonObject(mapOf("custom" to keys))), builtIn)) attempt("tools.customizeKeyboard", op)
    }
}
