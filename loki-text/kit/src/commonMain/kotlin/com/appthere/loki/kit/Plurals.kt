package com.appthere.loki.kit

/** From 100 on, a count's form goes by its last two digits: the table's second hundred. */
private const val LAST_TWO_DIGITS = 100

/**
 * Which form of an `@plural` row a count takes in the language in use: [table] is `loki.pluralTable`'s, the form of
 * each count from 0 to 199. The rules for whole numbers go by the last two digits from there on.
 */
class PluralRule(private val table: IntArray) {
    fun form(n: Long): Int? {
        val i = if (n < table.size) n else LAST_TWO_DIGITS + n % LAST_TWO_DIGITS
        return table.getOrNull(i.toInt())
    }
}

/** A catalog's `@plural` rows: the English `one|other` → the translation's forms, in the language's own order. */
internal fun parsePlurals(text: String): Map<String, List<String>> =
    catalogRows(text).filter { it.context == "@plural" }.associate { it.english to it.translation.split('|') }

/** A language's plural forms: its catalog's `@plural` [rows] and the [rule] that picks a form for a count. */
class PluralTable(val rows: Map<String, List<String>>, val rule: PluralRule?)

/**
 * [n] things in words: the form [table]'s rule picks from its row for [one] and [other] (the English forms, with `{n}`
 * for the count), or the English one when there is no row, no rule or no such form. [values] fill other placeholders.
 */
fun plural(table: PluralTable, n: Long, one: String, other: String, vararg values: Pair<String, Any>): String {
    val translated = table.rule?.form(n)?.let { table.rows["$one|$other"]?.getOrNull(it) }
    return fill(translated ?: if (n == 1L) one else other, arrayOf("n" to n, *values))
}

/** [plural] in the interface language. */
fun trn(n: Int, one: String, other: String, vararg values: Pair<String, Any>): String =
    plural(PluralTable(I18n.plurals, I18n.pluralRule), n.toLong(), one, other, *values)
