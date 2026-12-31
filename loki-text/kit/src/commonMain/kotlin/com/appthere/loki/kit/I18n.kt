package com.appthere.loki.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp

/** The operating system's language as a BCP 47 tag (`de-DE`, `pt-BR`). */
expect fun systemLanguage(): String

/**
 * Where an app's interface translations come from. The catalogs are craft-i18n's, copied into the app's resources at
 * build time: `files/i18n/locales.txt` lists the language codes, one a line, and `files/i18n/<code>/` holds that
 * language's [catalogs]. A later catalog's rows win over an earlier one's, so the shared `common.tsv` comes first and
 * the app's own (Loki Text's `wordcraft.tsv`) after it.
 */
class TranslationSource(
    /** The catalog files read for a language, in order. */
    val catalogs: List<String>,
    /** One of the app's resource files (its `Res.readBytes`); null, or a failure, when it has none at the path. */
    val read: suspend (path: String) -> ByteArray?,
    /** Which `@plural` form each count takes in a language (the engine's `loki.pluralTable`); null without rules. */
    val pluralRule: suspend (code: String) -> PluralRule? = { null },
) {
    companion object {
        /** No catalogs: everything shows in English. */
        val English = TranslationSource(emptyList(), { null })
    }
}

/**
 * Interface languages. Strings stay English in the code and are the lookup keys; craft-i18n's catalogs map them to the
 * chosen language when the UI is drawn (the desktop front end's way). Command ids, document text and file names are never
 * translated. A string without a translation shows in English, so coverage grows an entry at a time. The app sets
 * [source] before its first [load]; the kit's own words ([kt]) go through the same table.
 */
object I18n {
    /** Where the catalogs come from; English only until the app sets it. */
    var source: TranslationSource = TranslationSource.English

    /** English → translation for the language in use; empty for English. */
    var table by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** The language's counted strings, and which of their forms each count takes. */
    internal var plurals by mutableStateOf<Map<String, List<String>>>(emptyMap())
        private set
    internal var pluralRule by mutableStateOf<PluralRule?>(null)
        private set

    /** The language in use (a catalog's code), "en" for English. */
    var current by mutableStateOf("en")
        private set

    /** Bumped whenever the table changes, for what reads labels once (the command list). */
    var version by mutableStateOf(0)
        private set

    private suspend fun readText(path: String): String? = runCatching { source.read(path)?.decodeToString() }.getOrNull()

    /** The catalogs this build has, by code (`de`, `pt-br`). */
    suspend fun available(): List<String> =
        readText("files/i18n/locales.txt").orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }

    /** Uses [choice] ("auto" for the system's language, else a code), falling back to English when there is no catalog for it. */
    suspend fun load(choice: String) {
        val have = available()
        val code = pickLanguage(if (choice == "auto") systemLanguage() else choice, have)
        if (code == null) {
            table = emptyMap(); plurals = emptyMap(); pluralRule = null; current = "en"; version++; return
        }
        val text = source.catalogs.mapNotNull { readText("files/i18n/$code/$it") }
        // The app's own rows over the shared ones.
        // Everything is read first, then the language changes at once: no count is worded by another language's rule.
        // Asked off the main thread: an app may start an engine of its own for it, outside any document's window.
        val rule = withContext(Dispatchers.Default) {
            runCatching { source.pluralRule(code) }.onFailure { println("plural rules for $code not read: ${it.message}") }.getOrNull()
        }
        table = text.fold(emptyMap()) { acc, t -> acc + parseCatalog(t) }
        plurals = text.fold(emptyMap()) { acc, t -> acc + parsePlurals(t) }
        pluralRule = rule
        current = code
        version++
    }

    /** The name a language gives itself (its catalog's `language.name`), or its code. */
    suspend fun nameOf(code: String): String =
        readText("files/i18n/$code/common.tsv")?.let { parseCatalog(it)[contextKey("@id", "language.name")] } ?: code
}

/** [en] in the interface language, or [en] itself when it has no translation. [context] tells apart two meanings of the same English. */
fun tr(en: String, context: String = ""): String = I18n.table[if (context.isEmpty()) en else contextKey(context, en)] ?: en

/** [en] in the interface language with its `{name}` placeholders filled from [values]. */
fun trf(en: String, vararg values: Pair<String, Any>): String = fill(tr(en), values)

/**
 * Tabs whose key, as `engine.commands` and `CommandState.contextual` give it, is not the name shown. The engine keeps the
 * diagram tab's old key so saved ribbon layouts and `ui.tab` keep working, and its feature is called Diagram, not
 * Microsoft's SmartArt (`docs/feature-names.md`). Compare and store the key; draw [displayTab].
 */
private val TAB_DISPLAY_NAMES = mapOf("SmartArt Design" to "Diagram Design")

/** The name to draw for the tab [key]: the key itself unless it has a display name. */
fun displayTab(key: String): String = TAB_DISPLAY_NAMES[key] ?: key

/** A command's [location] (`Tab › Group`) with its tab named for display; the key stays in [CommandInfo.location]. */
fun displayPlace(location: String): String {
    val tab = location.substringBefore(" › ")
    val shown = displayTab(tab)
    return if (shown == tab) location else shown + location.removePrefix(tab)
}

/** [text] with each `{name}` placeholder replaced by its value. */
internal fun fill(text: String, values: Array<out Pair<String, Any>>): String =
    values.fold(text) { acc, (k, v) -> acc.replace("{$k}", v.toString()) }

internal fun contextKey(context: String, en: String) = "$context\u0000$en"

/** One row of a catalog, its escapes read. */
internal data class CatalogRow(val context: String, val english: String, val translation: String)

/** A catalog row's columns: context, English and translation. */
private const val CATALOG_COLUMNS = 3

/**
 * A craft-i18n catalog's rows: lines of context, English and translation, separated by tabs (`\n`, `\t` and `\\`
 * escaped), with `#` comments, blank lines and rows with an empty column skipped.
 */
internal fun catalogRows(text: String): List<CatalogRow> = text.lineSequence().mapNotNull { line ->
    if (line.isBlank() || line.startsWith("#")) return@mapNotNull null
    val cols = line.split('\t')
    if (cols.size < CATALOG_COLUMNS) return@mapNotNull null
    val (context, english, translation) = cols
    CatalogRow(context, unescape(english), unescape(translation)).takeIf { it.english.isNotEmpty() && it.translation.isNotEmpty() }
}.toList()

/** The catalog's plain and context rows, for [tr]; the counted ones are [parsePlurals]'. */
internal fun parseCatalog(text: String): Map<String, String> =
    catalogRows(text).filter { it.context != "@plural" }.associate { (if (it.context.isEmpty()) it.english else contextKey(it.context, it.english)) to it.translation }

private fun unescape(s: String): String {
    if ('\\' !in s) return s
    val b = StringBuilder()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '\\' && i + 1 < s.length) {
            when (s[i + 1]) { 'n' -> b.append('\n'); 't' -> b.append('\t'); '\\' -> b.append('\\'); else -> { b.append(c); i--} }
            i += 2
        } else { b.append(c); i++ }
    }
    return b.toString()
}

/** The catalog for [tag] among [have]: the whole tag (`pt-br`), else its language (`pt`); null for English or none. */
internal fun pickLanguage(tag: String, have: List<String>): String? {
    val t = tag.lowercase().replace('_', '-')
    if (t == "en" || t.startsWith("en-")) return null
    return have.firstOrNull { it == t } ?: have.firstOrNull { it == t.substringBefore('-') }
}

/**
 * File › Interface Language: the system's language, or one of the catalogs this build has, each by its own name.
 * [current] is the saved choice ("auto" or a code); the app keeps what [onPick] gets and passes it to [I18n.load].
 */
@androidx.compose.runtime.Composable
fun LanguageDialog(current: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var langs by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<List<Pair<String, String>>?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) { langs = I18n.available().map { it to I18n.nameOf(it) }.sortedBy { it.second.lowercase() } }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { androidx.compose.material3.Text(kt("Interface language")) },
        text = {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.androidx_verticalScroll()) {
                val choices = listOf("auto" to kt("Same as the system"), "en" to "English") + langs.orEmpty()
                for ((code, name) in choices) {
                    val here = current == code
                    androidx.compose.material3.TextButton(onClick = { onPick(code) }) {
                        androidx.compose.material3.Text((if (here) "✓ " else "") + name)
                    }
                }
                if (langs?.isEmpty() == true) androidx.compose.material3.Text(kt("This build has English only."))
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { androidx.compose.material3.Text(kt("Close")) } },
    )
}

@androidx.compose.runtime.Composable
private fun androidx.compose.ui.Modifier.androidx_verticalScroll(): androidx.compose.ui.Modifier =
    this.then(androidx.compose.ui.Modifier.heightIn(max = 480.dp)).verticalScroll(androidx.compose.foundation.rememberScrollState())
