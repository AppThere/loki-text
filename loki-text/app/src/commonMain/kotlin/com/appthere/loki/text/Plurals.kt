package com.appthere.loki.text

/**
 * Which form of an `@plural` row a count takes in the language in use: [table] is `loki.pluralTable`'s, the form of
 * each count from 0 to 199. The rules for whole numbers go by the last two digits from there on.
 */
internal class PluralRule(private val table: IntArray) {
    fun form(n: Long): Int? {
        val i = if (n < table.size) n else 100 + n % 100
        return table.getOrNull(i.toInt())
    }
}

/** A catalog's `@plural` rows: the English `one|other` → the translation's forms, in the language's own order. */
internal fun parsePlurals(text: String): Map<String, List<String>> =
    catalogRows(text).filter { it.context == "@plural" }.associate { it.english to it.translation.split('|') }

/**
 * [n] things in words: the form [rules] picks from the row for [one] and [other] (the English forms, with `{n}` for
 * the count), or the English one when there is no row, no rule or no such form. [values] fill other placeholders.
 */
internal fun plural(rows: Map<String, List<String>>, rules: PluralRule?, n: Long, one: String, other: String, vararg values: Pair<String, Any>): String {
    val translated = rules?.form(n)?.let { rows["$one|$other"]?.getOrNull(it) }
    return fill(translated ?: if (n == 1L) one else other, arrayOf("n" to n, *values))
}

/** [plural] in the interface language. */
fun trn(n: Int, one: String, other: String, vararg values: Pair<String, Any>): String =
    plural(I18n.plurals, I18n.pluralRule, n.toLong(), one, other, *values)
