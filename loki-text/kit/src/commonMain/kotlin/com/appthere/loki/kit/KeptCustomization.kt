package com.appthere.loki.kit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * The person's ribbon, Quick Access Toolbar and keys, kept by the kit for an engine that has no `tools.customizeRibbon`
 * or `tools.customizeKeyboard`. It answers the same arguments those commands take, with the same answers, so
 * [RibbonDialog] and [KeyboardDialog] work unchanged: give them [customizeRibbon] and [customizeKeyboard] as their `run`.
 * The app keeps [ribbonToSave] and [keysToSave] in its settings and gives them back here at start-up.
 *
 * What the app tells it: its tabs in their built-in order ([builtInTabs]), the tool tabs a selection brings up, whose
 * names a tab of the person's can't take ([reservedTabs]), the toolbar's commands until the person changes them
 * ([defaultQat]), every command id ([known]) and each command's built-in keys ([builtInKeys], as [builtInKeys] reads them).
 * Built-in groups aren't editable: a built-in tab only gains the person's groups after its own.
 */
class KeptCustomization(
    private val builtInTabs: List<String>,
    private val reservedTabs: Set<String>,
    private val defaultQat: List<String>,
    private val known: Set<String>,
    private val builtInKeys: Map<String, List<String>>,
    savedRibbon: JsonElement? = null,
    savedKeys: JsonElement? = null,
) {
    /** The tabs once customized; null for the built-in ribbon. */
    private var tabs: List<LayoutTab>? = null
    /** The toolbar's commands; null for [defaultQat]. */
    private var qat: List<String>? = null
    /** Each command whose keys the person changed, with the keys it has now. */
    private var custom: Map<String, List<String>> = emptyMap()

    init {
        savedRibbon?.let { readLayout(it) }
        savedKeys?.let { k -> custom = parseKeyCustom(JsonObject(mapOf("custom" to k))).commands.filter { (id, _) -> id in known }.toMap() }
        tidyKeys()
    }

    /** The ribbon and toolbar as they are now, every tab listed. */
    val layout: RibbonLayout get() = RibbonLayout(currentTabs(), currentQat())

    /** The key changes as they are now. */
    val keys: KeyCustom get() = KeyCustom(custom.entries.sortedBy { it.key }.map { it.key to it.value })

    /** What to keep in the settings for the ribbon and toolbar: null when both are built in. */
    fun ribbonToSave(): JsonObject? {
        if (tabs == null && qat == null) return null
        return buildJsonObject {
            qat?.let { q -> put("qat", buildJsonArray { q.forEach { add(JsonPrimitive(it)) } }) }
            tabs?.let { t -> put("tabs", RibbonLayout(t, emptyList()).toJson()["tabs"] ?: JsonArray(emptyList())) }
        }
    }

    /** What to keep in the settings for the keys: null when none changed. */
    fun keysToSave(): JsonArray? = keys.takeIf { it.commands.isNotEmpty() }?.toJson()

    /**
     * Runs `tools.customizeRibbon`'s arguments (`layout`, `reset`, `hide`, `show`, `newTab`, `newGroup`, `add`, `remove`,
     * `rename`, `move`, `qatAdd`, `qatRemove`, `qatMove`; none just reads) and answers as the engine does: the tabs and
     * toolbar as they are now, with `tab`, `group`, `added`, `removed` or `name` where a part reports one. A part that
     * can't be done throws [IllegalArgumentException] with the reason; the parts before it stay done.
     */
    fun customizeRibbon(params: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>()
        params["layout"]?.let { tabs = null; qat = null; readLayout(it) }
        params["reset"]?.let(::resetRibbon)
        for ((key, hidden) in listOf("hide" to true, "show" to false)) str(params, key)?.let { setHidden(it, hidden) }
        (params["newTab"] as? JsonObject)?.let { out["tab"] = JsonPrimitive(newTab(it)) }
        (params["newGroup"] as? JsonObject)?.let { out["group"] = JsonPrimitive(newGroup(it)) }
        (params["add"] as? JsonObject)?.let { out["added"] = JsonPrimitive(addToGroup(it)) }
        (params["remove"] as? JsonObject)?.let(::removePart)
        (params["rename"] as? JsonObject)?.let { out["name"] = JsonPrimitive(rename(it)) }
        (params["move"] as? JsonObject)?.let(::movePart)
        str(params, "qatAdd")?.let { out["added"] = JsonPrimitive(qatAdd(it)) }
        str(params, "qatRemove")?.let { out["removed"] = JsonPrimitive(qatRemove(it)) }
        (params["qatMove"] as? JsonObject)?.let(::qatMove)
        return JsonObject(out + layout.toJson())
    }

    private fun resetRibbon(r: JsonElement) {
        val p = r as? JsonPrimitive
        val word = p?.takeIf { it.isString }?.content
        when {
            p?.booleanOrNull == true -> { tabs = null; qat = null }
            word == "ribbon" -> tabs = null
            word == "qat" -> qat = null
            else -> fail("`reset` is true, \"ribbon\" or \"qat\"")
        }
    }

    private fun setHidden(tab: String, hidden: Boolean) = edit { ts -> val i = tabIndex(ts, tab); ts[i] = ts[i].copy(hidden = hidden) }

    /** Adds a tab of the person's own; answers its name, made unique. */
    private fun newTab(x: JsonObject): String {
        val name = str(x, "name")?.let { cleanName(it) ?: fail("a tab needs a name") } ?: "New Tab"
        return edit { ts ->
            if (ts.size >= MAX_TABS) fail("too many tabs")
            val unique = unique(name) { n -> reserved(n) || ts.any { same(it.name, n) } }
            val at = str(x, "after")?.let { tabIndex(ts, it) + 1 } ?: ts.size
            ts.add(at, LayoutTab(unique, custom = true, hidden = false, groups = listOf("New Group" to emptyList())))
            unique
        }
    }

    /** Adds a group of the person's own to a tab; answers its name, made unique. */
    private fun newGroup(x: JsonObject): String {
        val tab = req(x, "tab")
        val name = str(x, "name")?.let { cleanName(it) ?: fail("a group needs a name") } ?: "New Group"
        return edit { ts ->
            val i = tabIndex(ts, tab)
            val t = ts[i]
            if (t.groups.size >= MAX_GROUPS) fail("too many groups on this tab")
            val unique = unique(name) { n -> t.groups.any { same(it.first, n) } }
            ts[i] = t.copy(groups = t.groups + (unique to emptyList()))
            unique
        }
    }

    /** Puts a command in a group of the person's own; false when it is there already. */
    private fun addToGroup(x: JsonObject): Boolean {
        val (tab, group, id) = Triple(req(x, "tab"), req(x, "group"), req(x, "command"))
        if (id !in known) fail("unknown command `$id`")
        return edit { ts ->
            val i = tabIndex(ts, tab)
            val j = groupIndex(ts[i], group)
            val ids = ts[i].groups[j].second
            if (id in ids) return@edit false
            if (ids.size >= MAX_COMMANDS) fail("too many commands in this group")
            val at = str(x, "after")?.let { a -> ids.indexOf(a).takeIf { it >= 0 }?.plus(1) } ?: ids.size
            ts[i] = ts[i].withGroup(j) { it.toMutableList().apply { add(at, id) } }
            true
        }
    }

    /** Removes a tab of the person's own, a group, or a command from a group. */
    private fun removePart(x: JsonObject) {
        val tab = req(x, "tab")
        val group = str(x, "group")
        val command = str(x, "command")
        edit { ts ->
            val i = tabIndex(ts, tab)
            if (group == null) {
                if (!ts[i].custom) fail("`$tab` is a built-in tab: hide it instead")
                ts.removeAt(i)
                return@edit
            }
            val j = groupIndex(ts[i], group)
            if (command == null) ts[i] = ts[i].copy(groups = ts[i].groups.filterIndexed { k, _ -> k != j })
            else {
                if (command !in ts[i].groups[j].second) fail("`$group` doesn't have `$command`")
                ts[i] = ts[i].withGroup(j) { it - command }
            }
        }
    }

    /** Renames a tab or a group of the person's own; answers the new name. */
    private fun rename(x: JsonObject): String {
        val tab = req(x, "tab")
        val group = str(x, "group")
        val newName = cleanName(req(x, "to")) ?: fail("the new name is empty")
        return edit { ts ->
            val i = tabIndex(ts, tab)
            ts[i] = if (group == null) renamedTab(ts, i, newName) else renamedGroup(ts[i], group, newName)
            newName
        }
    }

    private fun renamedTab(ts: List<LayoutTab>, i: Int, newName: String): LayoutTab {
        if (!ts[i].custom) fail("`${ts[i].name}` is a built-in tab and keeps its name")
        if (reserved(newName) || ts.withIndex().any { (k, t) -> k != i && same(t.name, newName) }) fail("there is already a tab named `$newName`")
        return ts[i].copy(name = newName)
    }

    private fun renamedGroup(t: LayoutTab, group: String, newName: String): LayoutTab {
        val j = groupIndex(t, group)
        if (t.groups.withIndex().any { (k, g) -> k != j && same(g.first, newName) }) fail("`${t.name}` already has a group named `$newName`")
        return t.copy(groups = t.groups.mapIndexed { k, g -> if (k == j) newName to g.second else g })
    }

    /** Moves a tab, a group or a command [by] places. */
    private fun movePart(x: JsonObject) {
        val tab = req(x, "tab")
        val group = str(x, "group")
        val command = str(x, "command")
        val by = by(x)
        edit { ts ->
            val i = tabIndex(ts, tab)
            if (group == null) { shift(ts, i, by); return@edit }
            val j = groupIndex(ts[i], group)
            if (command == null) ts[i] = ts[i].copy(groups = ts[i].groups.toMutableList().also { shift(it, j, by) })
            else {
                val k = ts[i].groups[j].second.indexOf(command).takeIf { it >= 0 } ?: fail("`$group` doesn't have `$command`")
                ts[i] = ts[i].withGroup(j) { it.toMutableList().also { c -> shift(c, k, by) } }
            }
        }
    }

    private fun qatAdd(id: String): Boolean {
        if (id !in known) fail("unknown command `$id`")
        val q = currentQat()
        if (id in q) return false
        if (q.size >= MAX_COMMANDS) fail("the Quick Access Toolbar is full")
        qat = q + id
        return true
    }

    private fun qatRemove(id: String): Boolean {
        val q = currentQat()
        if (id !in q) return false
        qat = q - id
        return true
    }

    private fun qatMove(x: JsonObject) {
        val id = req(x, "command")
        val by = by(x)
        val q = currentQat().toMutableList()
        val i = q.indexOf(id).takeIf { it >= 0 } ?: fail("`$id` isn't on the Quick Access Toolbar")
        shift(q, i, by)
        qat = q
    }

    /**
     * Runs `tools.customizeKeyboard`'s arguments (`reset`, `assign`, `remove`, `command`, `key`; none just reads) and
     * answers as the engine does: `custom`, the commands whose keys changed, with `replaced`, `removed`, `keys`,
     * `assignedTo` and `key` where a part reports one. A key given to a command is taken from whatever had it. A part
     * that can't be done throws [IllegalArgumentException]; the parts before it stay done.
     */
    fun customizeKeyboard(params: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>()
        try {
            if ((params["reset"] as? JsonPrimitive)?.booleanOrNull == true) custom = emptyMap()
            (params["assign"] as? JsonObject)?.let { out["replaced"] = assignKey(it)?.let(::JsonPrimitive) ?: JsonNull }
            (params["remove"] as? JsonObject)?.let { out["removed"] = JsonPrimitive(removeKey(it)) }
            str(params, "command")?.let { id ->
                if (id !in known) fail("unknown command `$id`")
                out["keys"] = JsonArray(keysOf(id).map { JsonPrimitive(it) })
            }
            str(params, "key")?.let { key ->
                val chord = parseChord(key) ?: fail(notAKey(key))
                out["assignedTo"] = holderOf(chord)?.let(::JsonPrimitive) ?: JsonNull
                out["key"] = JsonPrimitive(key)
            }
        } finally {
            tidyKeys()
        }
        out["custom"] = keys.toJson()
        return JsonObject(out)
    }

    // ---- the ribbon -------------------------------------------------------------------------------------------------

    private fun builtInLayout() = builtInTabs.map { LayoutTab(it, custom = false, hidden = false, groups = emptyList()) }

    private fun currentTabs(): List<LayoutTab> = tabs ?: builtInLayout()

    private fun currentQat(): List<String> = qat ?: defaultQat

    private fun builtIn(name: String) = name in builtInTabs

    private fun reserved(name: String) = (builtInTabs + reservedTabs).any { same(it, name) }

    /** Edits the tab list (customizing the built-in ribbon first), then tidies it up. */
    private fun <T> edit(change: (MutableList<LayoutTab>) -> T): T {
        val ts = currentTabs().toMutableList()
        val r = change(ts)
        tabs = normalize(ts)
        return r
    }

    /**
     * Built-in tabs once each (missing ones back after the tab before them), the person's tabs with names of their own;
     * the built-in ribbon is kept as null.
     */
    private fun normalize(list: List<LayoutTab>): List<LayoutTab>? {
        val out = ArrayList<LayoutTab>()
        for (t in list) {
            val ok = if (t.custom) !reserved(t.name) else builtIn(t.name)
            if (ok && out.none { same(it.name, t.name) }) out += t
        }
        for ((i, name) in builtInTabs.withIndex()) {
            if (out.any { !it.custom && it.name == name }) continue
            val before = builtInTabs.take(i).asReversed().firstNotNullOfOrNull { b -> out.indexOfFirst { !it.custom && it.name == b }.takeIf { it >= 0 } }
            out.add(before?.plus(1) ?: 0, LayoutTab(name, custom = false, hidden = false, groups = emptyList()))
        }
        return if (out == builtInLayout()) null else out
    }

    /** A saved layout, keeping only what is well formed and what the app's commands are. */
    private fun readLayout(e: JsonElement) {
        val o = e as? JsonObject ?: return
        (o["tabs"] as? JsonArray)?.let { arr ->
            val read = arr.take(MAX_TABS).mapNotNull { te ->
                val t = te as? JsonObject ?: return@mapNotNull null
                val name = str(t, "name")?.let(::cleanName) ?: return@mapNotNull null
                val groups = ArrayList<Pair<String, List<String>>>()
                for (ge in (t["groups"] as? JsonArray).orEmpty().take(MAX_GROUPS)) {
                    val g = readGroup(ge)
                    if (g != null && groups.none { same(it.first, g.first) }) groups += g
                }
                LayoutTab(name, (t["custom"] as? JsonPrimitive)?.booleanOrNull == true, (t["hidden"] as? JsonPrimitive)?.booleanOrNull == true, groups)
            }
            if (read.isNotEmpty()) tabs = normalize(read)
        }
        (o["qat"] as? JsonArray)?.let { q ->
            qat = q.take(MAX_COMMANDS).mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.filter { it in known }.distinct()
        }
    }

    /** A saved group: its name and the app's commands in it, or null when it has no name. */
    private fun readGroup(ge: JsonElement): Pair<String, List<String>>? {
        val g = ge as? JsonObject ?: return null
        val name = str(g, "name")?.let(::cleanName) ?: return null
        val ids = (g["commands"] as? JsonArray).orEmpty().take(MAX_COMMANDS).mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            .filter { it in known }.distinct()
        return name to ids
    }

    private fun tabIndex(ts: List<LayoutTab>, name: String) = ts.indexOfFirst { it.name == name }.takeIf { it >= 0 } ?: fail("no tab `$name`")

    private fun groupIndex(t: LayoutTab, name: String) =
        t.groups.indexOfFirst { it.first == name }.takeIf { it >= 0 } ?: fail("tab `${t.name}` has no custom group `$name`")

    private fun LayoutTab.withGroup(j: Int, change: (List<String>) -> List<String>) =
        copy(groups = groups.mapIndexed { k, g -> if (k == j) g.first to change(g.second) else g })

    // ---- the keys ---------------------------------------------------------------------------------------------------

    private fun keysOf(id: String): List<String> = custom[id] ?: builtInKeys[id].orEmpty()

    private fun setKeys(id: String, keys: List<String>) { custom = custom + (id to keys) }

    /** The command a key runs now: a changed command's keys first, then the built-in keys of commands left as they were. */
    private fun holderOf(chord: Chord): String? =
        custom.entries.firstOrNull { (_, ks) -> ks.any { parseChord(it) == chord } }?.key
            ?: builtInKeys.entries.firstOrNull { (id, ks) -> id !in custom && ks.any { parseChord(it) == chord } }?.key

    /** Keeps only the commands whose keys differ from their built-in ones. */
    private fun tidyKeys() {
        fun chords(ks: List<String>) = ks.map { parseChord(it) ?: it }.toSet()
        custom = custom.filter { (id, ks) -> chords(ks) != chords(builtInKeys[id].orEmpty()) }
    }

    /** Gives a key to a command, taking it from the one that had it; answers that one, or null. */
    private fun assignKey(x: JsonObject): String? {
        val (id, key, chord) = keyPart(x)
        if (id !in known) fail("unknown command `$id`")
        val holder = holderOf(chord)
        if (holder == id) return null
        holder?.let { h -> setKeys(h, keysOf(h).filter { parseChord(it) != chord }) }
        setKeys(id, keysOf(id) + key)
        return holder
    }

    /** Takes a key from a command; false when it didn't have it. */
    private fun removeKey(x: JsonObject): Boolean {
        val (id, _, chord) = keyPart(x)
        val had = keysOf(id)
        val kept = had.filter { parseChord(it) != chord }
        if (kept.size == had.size) return false
        setKeys(id, kept)
        return true
    }

    private fun keyPart(x: JsonObject): Triple<String, String, Chord> {
        val key = req(x, "key")
        val chord = parseChord(key) ?: fail(notAKey(key))
        return Triple(req(x, "command"), key, chord)
    }

    private fun notAKey(key: String) = "`$key` isn't a key (e.g. Mod+Shift+K, Alt+F7, F2)"

    private companion object {
        // Limits on what a (possibly hand-edited) saved layout can hold, as the engines have them.
        const val MAX_TABS = 64
        const val MAX_GROUPS = 64
        const val MAX_COMMANDS = 200
        const val MAX_NAME = 64

        /** The highest number [unique] adds to a name before giving up. */
        const val MAX_COPY_NUMBER = 1000

        fun fail(why: String): Nothing = throw IllegalArgumentException(why)

        fun str(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        fun req(o: JsonObject, k: String) = str(o, k) ?: fail("`$k` (text) is required")

        fun by(o: JsonObject) = (o["by"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull ?: fail("`by` (integer, e.g. -1 or 1) is required")

        fun same(a: String, b: String) = a.lowercase() == b.lowercase()

        /** A name the person typed: trimmed, without control characters, at most [MAX_NAME] characters. */
        fun cleanName(s: String): String? = s.trim().filter { !it.isISOControl() }.take(MAX_NAME).trim().ifEmpty { null }

        /** [base], or `base 2`, `base 3`… whichever [taken] doesn't have yet. */
        fun unique(base: String, taken: (String) -> Boolean): String =
            if (!taken(base)) base else (2 until MAX_COPY_NUMBER).map { "$base $it" }.firstOrNull { !taken(it) } ?: base

        /** Moves the item at [i] by [by] places, clamped to the list. */
        fun <T> shift(list: MutableList<T>, i: Int, by: Long) {
            val to = (i + by).coerceIn(0L, (list.size - 1).toLong().coerceAtLeast(0L)).toInt()
            list.add(to, list.removeAt(i))
        }
    }
}
