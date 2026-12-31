package com.appthere.loki.kit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.roundToLong

/**
 * Where a setting command's form finds the values to start with: [reader] is a command that only reports (never
 * the setter itself, which would change the document), [fields] maps each form field to a dotted path in what the
 * reader returns, [valueMap] turns a reported value into the one the field takes (`landscape: true` into `landscape`),
 * and [scale] multiplies a reported number (a zoom of 1.5 into 150 %). [opensForm]: the command's button opens its
 * form even though every parameter is optional; otherwise the defaults are only there for when the form is opened
 * (the all-commands list's options, a result's Change…), and the button runs the command as before.
 */
class DefaultsSource(
    val reader: String,
    val fields: Map<String, String>,
    val valueMap: Map<String, Map<String, String>> = emptyMap(),
    val scale: Map<String, Double> = emptyMap(),
    val opensForm: Boolean = true,
)

/** [path] ("columns.count") followed through [root]'s objects; null when any step is missing. */
fun pointer(root: JsonElement?, path: String): JsonElement? =
    path.split('.').fold(root) { node, key -> (node as? JsonObject)?.get(key) }

/** A reported value as the text a form field holds: whole numbers without a point, others to two places; null for nothing to show. */
fun fieldText(v: JsonElement?): String? = when (v) {
    null, JsonNull -> null
    is JsonPrimitive -> when {
        v.isString -> v.content
        v.booleanOrNull != null -> v.content
        else -> v.doubleOrNull?.let(::twoPlaces) ?: v.content
    }
    is JsonObject, is JsonArray -> v.toString()
}

private const val HUNDREDTHS = 100.0

/** [d] to two places, without a point when that makes it whole. */
private fun twoPlaces(d: Double): String {
    val r = (d * HUNDREDTHS).roundToLong() / HUNDREDTHS
    return if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()
}

/** The form fields' starting values from what [source]'s reader returned ([reported]). Fields the reader has no value for are left out. */
fun formDefaults(source: DefaultsSource, reported: JsonElement?): Map<String, String> = buildMap {
    for ((field, path) in source.fields) {
        val found = pointer(reported, path)
        val factor = source.scale[field]
        val text = (if (factor != null) (found as? JsonPrimitive)?.doubleOrNull?.let { fieldText(JsonPrimitive(it * factor)) } else fieldText(found)) ?: continue
        put(field, source.valueMap[field]?.get(text) ?: text)
    }
}
