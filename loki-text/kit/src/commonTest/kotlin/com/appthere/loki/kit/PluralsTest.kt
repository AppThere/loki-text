package com.appthere.loki.kit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PluralsTest {
    private val catalog = "@plural\t{n} day ago|{n} days ago\tone {n}|few {n}|many {n}\n" +
        "@plural\t{n} file in {folder}|{n} files in {folder}\t{folder}: {n} A|{folder}: {n} B|{folder}: {n} C\n" +
        "\tBold\tFett\n"

    // A table as `loki.pluralTable` gives it for three forms, with Russian's pattern.
    private val rule = PluralRule(IntArray(200) { n -> if (n % 10 == 1 && n % 100 != 11) 0 else if (n % 10 in 2..4 && n % 100 !in 12..14) 1 else 2 })

    private fun said(n: Long, rows: Map<String, List<String>> = parsePlurals(catalog), by: PluralRule? = rule) =
        plural(PluralTable(rows, by), n, "{n} day ago", "{n} days ago")

    @Test fun pluralRowsAreReadApartFromTheOtherRows() {
        assertEquals(listOf("one {n}", "few {n}", "many {n}"), parsePlurals(catalog)["{n} day ago|{n} days ago"])
        assertNull(parsePlurals(catalog)["Bold"])
        assertNull(parseCatalog(catalog)["{n} day ago|{n} days ago"])
    }

    @Test fun aCountTakesItsLanguagesForm() {
        assertEquals("one 1", said(1))
        assertEquals("few 3", said(3))
        assertEquals("many 5", said(5))
        assertEquals("one 21", said(21))
        // Past the table, by the last two digits.
        assertEquals("one 1021", said(1021))
        assertEquals("many 1011", said(1011))
    }

    @Test fun withoutARowOrARuleItIsEnglish() {
        assertEquals("1 day ago", said(1, rows = emptyMap()))
        assertEquals("0 days ago", said(0, rows = emptyMap()))
        assertEquals("21 days ago", said(21, by = null))
        // A row with too few forms for the language is no translation for the counts it can't word.
        assertEquals("5 days ago", said(5, rows = mapOf("{n} day ago|{n} days ago" to listOf("one {n}"))))
    }

    @Test fun theOtherPlaceholdersAreFilledToo() {
        assertEquals("Docs: 2 B", plural(PluralTable(parsePlurals(catalog), rule), 2, "{n} file in {folder}", "{n} files in {folder}", "folder" to "Docs"))
    }
}
