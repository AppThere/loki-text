package com.appthere.loki.text

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `AGENTS.md` rule 22: a feature name on screen must not be another company's product name. The engine calls the
 * features Diagram and Decorative Text; SmartArt and WordArt are Microsoft's. This reads the string literals in the
 * app's and the kit's sources and fails for either word in one, as the desktop front end's `display_names.rs` does for
 * its own. It can't follow a string through a variable: the names the engine sends are mapped where they are drawn
 * (`displayTab`, `displayPlace`), and `DisplayNamesTest` in the kit checks that.
 */
class DisplayNamesGuardTest {
    private val banned = listOf("SmartArt", "WordArt")

    /**
     * Names that stay in the sources because they are not shown:
     * - `SmartArt Design` is the stable key of the diagram tab, which saved layouts and `ui.tab` use;
     *   the tab is drawn as Diagram Design.
     * - `SmartArt Styles` and `WordArt Styles` are the old group names the app still matches, which are out of date
     *   with the engine's (#134). Remove them here when that is fixed.
     */
    private val identifiers = setOf("SmartArt Design", "SmartArt Styles", "WordArt Styles")

    private val literal = Regex(""""((?:[^"\\]|\\.)*)"""")

    /** A literal that is drawn: what `tr`, `Text` or a `label(id, fallback)` is given, or a `label =`, `title =` or `contentDescription =`. */
    private val drawn = Regex("""(?:\b(?:tr|trf|trn|Text)\(\s*|\blabel\("[^"]*",\s*|\b(?:contentDescription|title|label) = )"((?:[^"\\]|\\.)*)"""")

    private fun isWord(c: Char) = c.isLetterOrDigit() || c == '_'

    /** Do [banned] words appear in [text]? A drawn literal gets no allowance; any other may be one of [identifiers]. */
    private fun bannedIn(text: String, isDrawn: Boolean = false): Boolean = (isDrawn || text !in identifiers) && banned.any { b ->
        Regex(Regex.escape(b)).findAll(text).any { m ->
            !text.getOrNull(m.range.first - 1).let { it != null && isWord(it) } &&
                !text.getOrNull(m.range.last + 1).let { it != null && isWord(it) }
        }
    }

    private fun violations(source: String): List<String> = source.lines().withIndex().flatMap { (i, line) ->
        if (line.trim().let { it.startsWith("*") || it.startsWith("//") || it.startsWith("/*") }) emptyList()
        else (literal.findAll(line).map { it.groupValues[1] }.filter { bannedIn(it) } +
            drawn.findAll(line).map { it.groupValues[1] }.filter { bannedIn(it, isDrawn = true) }).distinct().map { "${i + 1}: $it" }.toList()
    }

    @Test fun theGuardSeesTheWordsAndOnlyInLiterals() {
        assertTrue(violations("""Text(tr("Select a SmartArt graphic"))""").isNotEmpty())
        assertTrue(violations("""label("x", "WordArt Styles and more")""").isNotEmpty())
        assertTrue(violations("""val t = "SmartArt""" + "\"").isNotEmpty())
        // A name the code matches on is allowed, but not once it is what is drawn.
        assertTrue(violations("""IconMenuButton("x", env.label("wordArt.style", "WordArt Styles"), a)""").isNotEmpty())
        assertTrue(violations("""Text(tr("SmartArt Design"))""").isNotEmpty())
        // The stable key, the identifiers, a longer word and the code's own names are not shown text.
        assertTrue(violations("""val k = "SmartArt Design"; match("SmartArt Styles", "WordArt Styles")""").isEmpty())
        assertTrue(violations("""class SmartArtItem; val x = parseSmartArt(o); run("smartArt.items"); put("wordArt.style", s)""").isEmpty())
        assertTrue(violations("""val s = "SmartArtItem"; val w = "MySmartArt2"""").isEmpty())
        assertTrue(violations("// Text(\"SmartArt\")\n * \"WordArt\"").isEmpty())
    }

    @Test fun theAppAndTheKitNameNoOtherCompanysFeatures() {
        val roots = listOf("src/commonMain/kotlin", "../kit/src/commonMain/kotlin").map(::File)
        assertTrue(roots.all { it.isDirectory }, "the sources to read were not found from ${File(".").absoluteFile}")
        val found = roots.flatMap { root ->
            root.walk().filter { it.extension == "kt" }.sortedBy { it.path }
                .flatMap { f -> violations(f.readText()).map { "${f.name}:$it" } }.toList()
        }
        assertEquals(emptyList(), found, "name these features Diagram, Diagram Design or Decorative Text (docs/feature-names.md)")
    }
}
