package com.appthere.loki.text

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * English written straight into a control never reaches the catalogs. This reads the app's sources for the places that
 * put a literal on screen and fails for words there outside [tr], [trf] or [trn]. It can't follow a string through a
 * variable or a list: those are translated where they are drawn.
 */
class UntranslatedTextGuardTest {
    /** A string literal's inside: escapes, `${…}` (with its own quotes) and the rest. */
    private val body = """(?:[^"\\$]|\\.|\$\{(?:[^{}"]|"[^"]*"|\{[^{}]*\})*\}|\$)*"""

    /** `Text("…")`, the same behind an `if`, and the named arguments that are shown. */
    private val shown = listOf(
        Regex("""(?<![A-Za-z0-9_.])Text\(\s*"($body)""""),
        Regex("""(?<![A-Za-z0-9_.])Text\(if \([^"]*(?:"[^"]*"[^"]*)?\)\) "($body)""""),
        Regex("""\b(?:contentDescription|label|title|placeholder) = "($body)""""),
    )

    /** Not words to translate: units, sample lettering, another program's name. */
    private val asWritten = setOf("Zotero", "pt", "in", "cm", "mm", "px", "RRGGBB", "Aa", "AaBb", "AaBbCc", "AaBbYyZz")

    private fun words(literal: String): Boolean {
        // What is left once the values put into it are taken out.
        val own = literal.replace(Regex("""\$\{(?:[^{}"]|"[^"]*"|\{[^{}]*\})*\}|\$\w+"""), "").trim()
        return own !in asWritten && own.split(Regex("""[^A-Za-z]+""")).any { it.length > 1 && it !in asWritten }
    }

    private fun violations(source: String): List<String> = source.lines().withIndex().flatMap { (i, line) ->
        if (line.trim().let { it.startsWith("*") || it.startsWith("//") || it.startsWith("/*") }) emptyList()
        else shown.flatMap { p -> p.findAll(line).map { it.groupValues[1] }.filter(::words).map { "${i + 1}: $it" }.toList() }
    }

    @Test fun theGuardSeesLiteralsAndOnlyThose() {
        assertTrue(violations("""Text("Save changes?")""").isNotEmpty())
        assertTrue(violations("""Text("Page ${'$'}n of many")""").isNotEmpty())
        assertTrue(violations("""Icon(x, contentDescription = "Close")""").isNotEmpty())
        assertTrue(violations("""Text(tr("Save")); Text("${'$'}w pt"); Text("✓"); Text(name); put("label", "x")""").isEmpty())
    }

    @Test fun theAppsScreensHaveNoLiteralEnglish() {
        val root = File("src/commonMain/kotlin/com/appthere/loki/text")
        val found = root.walk().filter { it.extension == "kt" }.sortedBy { it.name }
            .flatMap { f -> violations(f.readText()).map { "${f.name}:$it" } }.toList()
        assertTrue(found.isEmpty(), "write these with tr, trf or trn:\n${found.joinToString("\n")}")
    }
}
