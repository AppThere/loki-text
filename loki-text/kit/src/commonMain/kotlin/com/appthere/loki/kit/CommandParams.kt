package com.appthere.loki.kit

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What a parameter takes, which picks the control the form draws for it. */
enum class FieldKind { Bool, Number, Text, Choice, Color, Path, Json }

/** A value the engine's params doc names for a field. [quoted] is a string (`"auto"`); otherwise a literal (`null`, `1.5`). */
class ParamOption(val text: String, val quoted: Boolean)

/** One parameter of a command, read from its params doc. */
class ParamField(
    val name: String,
    val optional: Boolean,
    val kind: FieldKind,
    /** The values the doc names: every value of a [FieldKind.Choice], suggestions for the other kinds. */
    val options: List<ParamOption>,
    /** What the doc says about the field, in its own words. */
    val hint: String,
    /** The doc's type for it, without its notes (`[TabStop]`, `{"field": string, …}`): a structured editor reads it. */
    val type: String = "",
)

/**
 * A command's parameters as a form. [alternatives] is set when the doc gives more than one shape
 * (`{…} | {…}`): the form shows the first, nothing is required, and the raw JSON box takes the rest.
 * [notes] is what the doc says after the parameters (what the command returns, its rules).
 */
class ParamForm(
    val fields: List<ParamField>,
    val alternatives: Boolean,
    val notes: String,
    /** Types the doc names and defines after the parameters (`where TabStop = {…}`), by name. */
    val defs: Map<String, String> = emptyMap(),
)

/** The most text a hint or a note keeps; a params doc can run to pages. */
private const val MAX_HINT = 240
private const val MAX_NOTES = 600

/** Unquoted type words that mean a number. */
private val NUMBER_WORDS = setOf(
    "pt", "n", "number", "num", "percent", "%", "deg", "int", "float", "px", "dp", "twips", "emu", "index", "f64", "f32", "u8", "u16", "u32", "u64", "i32", "i64", "usize",
    "seconds", "ms", "samples", "ticks", "frames", "ppi", "dpi",
)

/** Field names that hold a file or folder path. */
private fun isPathName(name: String) = name == "path" || name == "dir" || name.endsWith("Path") || name.endsWith("Folder")

/** The index after the bracket that closes the one at [open], or -1; strings are skipped. */
internal fun matchingClose(s: String, open: Int): Int {
    var depth = 0
    var inString = false
    var i = open
    while (i < s.length) {
        val c = s[i]
        if (inString) {
            if (c == '\\') i++ else if (c == '"') inString = false
        } else when (c) {
            '"' -> inString = true
            '{', '[', '(' -> depth++
            '}', ']', ')' -> { depth--; if (depth == 0) return i }
        }
        i++
    }
    return -1
}

/** [s] cut at each [sep] that is outside brackets and strings. */
internal fun splitTopLevel(s: String, sep: Char): List<String> {
    val out = ArrayList<String>()
    var depth = 0
    var inString = false
    var start = 0
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (inString) {
            if (c == '\\') i++ else if (c == '"') inString = false
        } else when (c) {
            '"' -> inString = true
            '{', '[', '(' -> depth++
            '}', ']', ')' -> if (depth > 0) depth--
            sep -> if (depth == 0) { out += s.substring(start, i); start = i + 1 }
        }
        i++
    }
    out += s.substring(start.coerceAtMost(s.length))
    return out
}

/** [s] without its top-level parentheticals, and what they said. */
private fun withoutParentheticals(s: String): Pair<String, String> {
    val core = StringBuilder()
    val said = ArrayList<String>()
    var i = 0
    var inString = false
    while (i < s.length) {
        val c = s[i]
        if (inString) {
            core.append(c)
            if (c == '"') inString = false
        } else if (c == '"') {
            inString = true
            core.append(c)
        } else if (c == '(') {
            val close = matchingClose(s, i)
            if (close < 0) { said += s.substring(i + 1); break }
            said += s.substring(i + 1, close)
            i = close
        } else core.append(c)
        i++
    }
    return core.toString() to said.joinToString("; ")
}

private fun isNumberLiteral(s: String) = s.toDoubleOrNull() != null

/** A range of numbers as the docs write one: `0-8`, `4..127`, `-360..360`, `0.1–1000`. */
private val RANGE = Regex("^-?\\d+(\\.\\d+)?\\s*(-|–|\\.\\.)\\s*-?\\d+.*")

/** Does an unquoted type mean a number (`pt`, `slide pt`, `0-8`, `4..127`, `f64`, `non-negative JSON integer`)? */
private fun isNumberWord(word: String): Boolean {
    val w = word.trim()
    val lower = w.lowercase()
    return w.isNotEmpty() && (lower.split(' ', '|').any { it in NUMBER_WORDS } || RANGE.matches(w) || "integer" in lower)
}

/** Unquoted words that name a kind of value rather than a value: `id|name` is "an id or a name", not a choice of two. */
private val TYPE_WORDS = NUMBER_WORDS + setOf(
    "bool", "boolean", "string", "str", "text", "name", "id", "ids", "hex", "color", "colour", "path", "paths", "file", "url", "key", "value",
    "any", "object", "array", "list", "json", "base64", "tag", "title", "label", "cell", "range", "sheet", "handle", "handles", "date", "time", "position",
)

/** A value written bare in a doc (`left`, `F10`, `4:3`, `moveAndSize`): one word, nothing that reads as prose or a nested shape. */
private val BARE_VALUE = Regex("^[A-Za-z0-9_][A-Za-z0-9_:+#./-]{0,39}$")

private fun isEllipsis(s: String) = s == "…" || s == "..." || s == ".."

/**
 * The field for [name] with the doc's [typeText] (everything after the colon). The Craft engines
 * write these three ways, all read here: `"key"?: "a|b"` (WordCraft), `key?: a|b` (most of the
 * others) and `"key":"a|b"?` or `"key":f64=5` (optional and default after the type).
 */
private fun classify(name: String, optionalKey: Boolean, typeText: String): ParamField {
    val (withDefault, said) = withoutParentheticals(typeText)
    var optional = optionalKey
    // `type=default`: what the engine uses when the key is left out, so the key can be.
    val byDefault = splitTopLevel(withDefault, '=')
    var core = byDefault.first().trim()
    val default = byDefault.drop(1).joinToString("=").trim()
    // `type?`: optional, marked after the type.
    if (core.endsWith("?") && core.length > 1) { optional = true; core = core.dropLast(1).trim() }
    if (default.isNotEmpty()) optional = true
    val alts = splitTopLevel(core, '|').map { it.trim().removeSuffix("?").trim() }.filter { it.isNotEmpty() }
    val options = ArrayList<ParamOption>()
    val words = ArrayList<String>()
    var open = false
    for (a in alts) {
        if (a.length >= 2 && a.startsWith("\"") && a.endsWith("\"")) {
            // One string can list its values: "left|center|right".
            a.substring(1, a.length - 1).split('|').map { it.trim() }.filter { it.isNotEmpty() }.forEach { options += ParamOption(it, true) }
        } else if (a == "null" || a == "true" || a == "false" || isNumberLiteral(a)) {
            options += ParamOption(a, false)
        } else if (isEllipsis(a)) {
            open = true
        } else words += a
    }
    // Values written bare (`left|center|right`): a choice, each sent as a string. Kinds of value (`id|name`) are not,
    // though a word that can be either (`list`) is a value when the words beside it are.
    fun bare(w: String) = BARE_VALUE.matches(w) && !RANGE.matches(w) && (w.firstOrNull()?.isUpperCase() != true || w.length <= MAX_ABBREVIATION && w.all { c -> c.isUpperCase() || c.isDigit() })
    val values = words.count { bare(it) && it.lowercase() !in TYPE_WORDS }
    if (words.isNotEmpty() && words.all(::bare) && words.size + options.size >= 2 && (values == words.size || values >= 2)) {
        words.forEach { options += ParamOption(it, true) }
        words.clear()
    }
    open = open || options.any { it.text.endsWith("…") || it.text.endsWith("...") }
    val named = options.filter { !(it.quoted && (it.text == "RRGGBB" || it.text.endsWith("…") || it.text.endsWith("..."))) }
    val first = words.firstOrNull().orEmpty()
    // One literal alone is an example or the default (`size?: 48`, `"format": "M/d/yyyy"`), not a choice of one.
    val isColor = options.any { it.quoted && it.text == "RRGGBB" }
    val example = if (!isColor && words.isEmpty() && named.size == 1 && !open && named[0].text !in setOf("null", "true", "false")) named[0] else null
    val kind = when {
        isColor -> FieldKind.Color
        first == "bool" || first == "boolean" || (words.isEmpty() && options.isNotEmpty() && options.all { !it.quoted && (it.text == "true" || it.text == "false") }) -> FieldKind.Bool
        isPathName(name) && (first.isEmpty() || first.startsWith("str")) && options.isEmpty() -> FieldKind.Path
        example != null -> if (example.quoted) FieldKind.Text else FieldKind.Number
        words.isEmpty() && named.isNotEmpty() && !open -> FieldKind.Choice
        first.startsWith("[") || first.startsWith("{") || (first.firstOrNull()?.isUpperCase() == true && first.length > 1) || first == "pos" -> FieldKind.Json
        isNumberWord(first) -> FieldKind.Number
        else -> FieldKind.Text
    }
    val hint = listOf(
        said.trim(),
        if (example != null) "for example ${example.text}" else "",
        if (default.isNotEmpty()) "default $default" else "",
    ).filter { it.isNotEmpty() }.joinToString("; ").take(MAX_HINT)
    return ParamField(name, optional, kind, if (kind == FieldKind.Bool || example != null) emptyList() else named, hint, core)
}

/** Upper-case words this short or shorter, like `RGB`, are values written bare, not kinds of value. */
private const val MAX_ABBREVIATION = 4

/** A key as the docs write one: `"name"` or `name`, then `?` when optional, then `: type` when the doc gives one. */
private val KEY = Regex("^\\s*(?:\"([^\"]+)\"|([A-Za-z_][\\w.-]*))\\s*(\\?)?\\s*(?::\\s*(.*))?$", RegexOption.DOT_MATCHES_ALL)
private val KEY_GROUP = Regex("^\\s*((?:\"\\w+\"\\s*\\|\\s*)+\"\\w+\")\\s*(\\?)?\\s*:\\s*(.*)$", RegexOption.DOT_MATCHES_ALL)
/** `ids?|id?` or `expr? | value?: number`: one of several bare keys. */
private val BARE_KEY_GROUP = Regex("^\\s*([A-Za-z_]\\w*\\??(?:\\s*\\|\\s*[A-Za-z_]\\w*\\??)+)\\s*(?::\\s*(.*))?$", RegexOption.DOT_MATCHES_ALL)
private val NEXT_KEY = Regex("^\\s*\"(\\w+)\"\\s*(\\?)?\\s*:(.*)$", RegexOption.DOT_MATCHES_ALL)

/**
 * Reads a command's params doc into a form: `{"size": pt, "name"?: string} (notes)`,
 * `{align: left|center|right, id?}` or `{"on":bool?,"seconds":f64=5}`, as the Craft engines write
 * them. The docs are prose written for people, so anything this can't read becomes a text field or
 * is left to the form's raw JSON box; it never fails.
 */
fun parseParamForm(doc: String): ParamForm {
    val p = doc.trim()
    if (!p.startsWith("{")) return ParamForm(emptyList(), false, p.take(MAX_NOTES))
    val close = matchingClose(p, 0)
    if (close < 0) return ParamForm(emptyList(), false, p.take(MAX_NOTES))
    val body = p.substring(1, close)
    val rest = p.substring(close + 1).trim()
    var alternatives = Regex("^\\|\\s*\\{").containsMatchIn(rest)
    val fields = ArrayList<ParamField>()
    for (segment in splitTopLevel(body, ',')) {
        if (segment.isBlank()) continue
        val group = KEY_GROUP.find(segment)
        if (group != null) {
            // "a"|"b"|"c"?: bool — several keys of one type.
            val (keys, _, groupType) = group.destructured
            val names = Regex("\"(\\w+)\"").findAll(keys).map { it.groupValues[1] }.toList()
            for (n in names) fields += classify(n, true, groupType)
            continue
        }
        val bareGroup = BARE_KEY_GROUP.find(segment)
        if (bareGroup != null) {
            // ids?|id? — one of several keys; none is required on its own.
            for (n in bareGroup.groupValues[1].split('|').map { it.trim().removeSuffix("?") }) if (fields.none { it.name == n }) fields += classify(n, true, bareGroup.groupValues[2])
            continue
        }
        val m = KEY.find(segment) ?: continue
        val (quoted, bare, mark, valueType) = m.destructured
        val name = quoted.ifEmpty { bare }
        var type = valueType
        var optional = mark == "?"
        // `"delta": pt | "percent": number` — one of several keys; none is required on its own.
        val more = ArrayList<Pair<String, String>>()
        // Only at the top level: `{"top"|"right": {…}}` inside a value is that value's own shape.
        val parts = splitTopLevel(type, '|')
        val firstKey = parts.indexOfFirst { NEXT_KEY.matches(it) }
        if (firstKey > 0) {
            optional = true
            type = parts.take(firstKey).joinToString("|")
            var at = firstKey
            while (at < parts.size) {
                val m2 = NEXT_KEY.find(parts[at]) ?: break
                var end = at + 1
                while (end < parts.size && !NEXT_KEY.matches(parts[end])) end++
                val (nextName, _, nextType) = m2.destructured
                more += nextName to (listOf(nextType) + parts.subList(at + 1, end)).joinToString("|")
                at = end
            }
        }
        if (fields.none { it.name == name }) fields += classify(name, optional, type)
        for ((n, t) in more) if (fields.none { it.name == n }) fields += classify(n, true, t)
    }
    // "(exactly one)" after keys that are each optional: none is required alone. Prose after `{}` is not about keys.
    if (fields.isNotEmpty() && (rest.contains("exactly one") || rest.startsWith("(one of"))) alternatives = alternatives || fields.all { it.optional }
    return ParamForm(fields, alternatives, rest.take(MAX_NOTES), typeDefs(rest))
}

/** `Name = {…}` definitions in the prose after a params doc (`where TabStop = {"pos": pt, …}`). */
internal fun typeDefs(text: String): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    for (m in Regex("\\b([A-Z][A-Za-z0-9]*)\\s*=\\s*\\{").findAll(text)) {
        val open = m.range.last
        val close = matchingClose(text, open)
        if (close > open) out.getOrPut(m.groupValues[1]) { text.substring(open, close + 1) }
    }
    return out
}

/** `spaceBefore` as a person reads it: "Space before". */
fun fieldLabel(name: String): String {
    val spaced = name.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2").replace('_', ' ').lowercase()
    return spaced.replaceFirstChar { it.uppercase() }
}

private val lenientJson = Json { isLenient = true }

/**
 * What the form sends for [field] holding [raw]: null to leave the key out (a blank field). Throws
 * [IllegalArgumentException] with a message for the person when [raw] is not a usable value.
 */
fun fieldValue(field: ParamField, raw: String): JsonElement? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    field.options.firstOrNull { it.text == text }?.let { return optionValue(it) }
    val label = fieldLabel(field.name)
    return when (field.kind) {
        FieldKind.Bool -> when (text.lowercase()) {
            "true", "yes", "on" -> JsonPrimitive(true)
            "false", "no", "off" -> JsonPrimitive(false)
            else -> throw IllegalArgumentException("$label: choose yes or no")
        }
        FieldKind.Number -> requireNotNull(numberValue(text)) { "$label: needs a number" }
        FieldKind.Color -> {
            val hex = text.removePrefix("#").uppercase()
            require(hex.length == HEX_DIGITS && hex.all { it in "0123456789ABCDEF" }) { "$label: needs a colour like 1F4E79" }
            JsonPrimitive(hex)
        }
        // A field that also takes a list or an object (a colour as "#C00000" or {theme, tint}, a paper as A4) gets a bare
        // word too: as text, since read leniently it would go out unquoted, which isn't JSON. Something that starts as
        // JSON has to be JSON.
        FieldKind.Json -> if (text.first() in "[{\"") {
            try {
                lenientJson.parseToJsonElement(text)
            } catch (_: Exception) {
                throw IllegalArgumentException("$label: needs JSON, such as [1, 2] or {\"key\": 1}")
            }
        } else {
            numberValue(text) ?: when (text) {
                "true", "false" -> JsonPrimitive(text == "true")
                "null" -> JsonNull
                else -> JsonPrimitive(text)
            }
        }
        FieldKind.Text, FieldKind.Choice, FieldKind.Path -> JsonPrimitive(text)
    }
}

/** What a choice the doc lists sends: quoted text as text, and `null`, `true`, `false` and numbers as themselves. */
private fun optionValue(o: ParamOption): JsonElement = when {
    o.quoted -> JsonPrimitive(o.text)
    o.text == "null" -> JsonNull
    o.text == "true" || o.text == "false" -> JsonPrimitive(o.text == "true")
    else -> numberValue(o.text) ?: JsonPrimitive(o.text)
}

/** [text] as a JSON number (whole when it is), or null when it isn't a finite number. */
private fun numberValue(text: String): JsonPrimitive? {
    val t = text.trim().replace(',', '.')
    t.toLongOrNull()?.let { return JsonPrimitive(it) }
    val d = t.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
    return JsonPrimitive(d)
}

/**
 * The params the form sends: each filled field under its name. A required field left blank is an
 * error unless the doc offers [ParamForm.alternatives]. [rawJson], when not blank, is sent instead
 * of the fields (the escape hatch for a shape the form can't draw).
 */
fun buildParams(form: ParamForm, values: Map<String, String>, rawJson: String = ""): Result<JsonObject> = runCatching {
    if (rawJson.isNotBlank()) {
        val parsed = try { lenientJson.parseToJsonElement(rawJson.trim()) } catch (_: Exception) { null }
        return@runCatching parsed as? JsonObject ?: throw IllegalArgumentException("The JSON box needs an object, such as {\"key\": 1}")
    }
    val out = LinkedHashMap<String, JsonElement>()
    for (f in form.fields) {
        val v = fieldValue(f, values[f.name].orEmpty())
        if (v == null) {
            require(f.optional || form.alternatives) { "${fieldLabel(f.name)} is needed" }
            continue
        }
        out[f.name] = v
    }
    JsonObject(out)
}
