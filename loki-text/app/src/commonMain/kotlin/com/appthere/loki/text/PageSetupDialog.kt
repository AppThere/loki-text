package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.roundToInt

/** Points in an inch, and centimetres in an inch. */
internal const val POINTS_PER_INCH = 72f
private const val CM_PER_INCH = 2.54f

/** A measurement unit for the dialog's lengths; the engine always works in points. */
internal enum class LengthUnit(val label: String, val pt: Float) {
    Inches("in", POINTS_PER_INCH), Centimetres("cm", POINTS_PER_INCH / CM_PER_INCH), Points("pt", 1f)
}

/** A new document's page: US Letter, 8.5 by 11 inches, with inch margins, in points. */
internal const val LETTER_WIDTH = 612f
private const val LETTER_HEIGHT = 792f
internal const val DEFAULT_MARGIN = POINTS_PER_INCH

/** How near a size must be to a standard one to take its name, in points. */
private const val PAPER_MATCH = 0.5f

/** The smallest change in a length that counts, in points. */
internal const val LENGTH_CHANGE = 0.01f

/** The longest length the dialog takes, in its unit. */
private const val MAX_LENGTH = 100_000f

/** Lengths are typed with at most two decimals. */
private const val HUNDREDTHS = 100

/** Standard paper sizes, portrait, in points (the engine's own table). */
internal val PAPER_SIZES = listOf(
    Triple("Letter", 612f, 792f), Triple("Legal", 612f, 1008f), Triple("Executive", 522f, 756f),
    Triple("A3", 841.89f, 1190.55f), Triple("A4", 595.28f, 841.89f), Triple("A5", 419.53f, 595.28f),
    Triple("B4 (JIS)", 728.5f, 1031.8f), Triple("B5 (JIS)", 515.9f, 728.5f), Triple("Tabloid", 792f, 1224f),
    Triple("Statement", 396f, 612f), Triple("Envelope #10", 297f, 684f), Triple("Envelope DL", 311.8f, 623.6f),
)

/** The standard size these dimensions match in either orientation (within half a point), or null for a custom one. */
internal fun paperName(w: Float, h: Float): String? = PAPER_SIZES.firstOrNull { (_, pw, ph) ->
    (abs(pw - w) < PAPER_MATCH && abs(ph - h) < PAPER_MATCH) || (abs(pw - h) < PAPER_MATCH && abs(ph - w) < PAPER_MATCH)
}?.first

internal val VERTICAL_ALIGNS = listOf("top" to "Top", "center" to "Center", "justify" to "Justified", "bottom" to "Bottom")

/** The section as the dialog shows it: lengths in points, so conversion to the shown unit stays in one place. */
internal data class PageForm(
    val width: Float = LETTER_WIDTH,
    val height: Float = LETTER_HEIGHT,
    val landscape: Boolean = false,
    val top: Float = DEFAULT_MARGIN,
    val bottom: Float = DEFAULT_MARGIN,
    val left: Float = DEFAULT_MARGIN,
    val right: Float = DEFAULT_MARGIN,
    val gutter: Float = 0f,
    val valign: String = "top",
)

private fun JsonObject.pt(key: String, fallback: Float) = (this[key] as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() } ?: fallback

/** From `layout.section`. */
internal fun pageFormFrom(section: JsonObject): PageForm = PageForm(
    width = section.pt("pageW", LETTER_WIDTH),
    height = section.pt("pageH", LETTER_HEIGHT),
    landscape = (section["landscape"] as? JsonPrimitive)?.booleanOrNull == true,
    top = section.pt("marginTop", DEFAULT_MARGIN),
    bottom = section.pt("marginBottom", DEFAULT_MARGIN),
    left = section.pt("marginLeft", DEFAULT_MARGIN),
    right = section.pt("marginRight", DEFAULT_MARGIN),
    gutter = section.pt("gutter", 0f),
    valign = (section["valign"] as? JsonPrimitive)?.contentOrNull ?: "top",
)

/** A length in [unit] as it is typed: at most two decimals, no trailing zeros. */
internal fun lengthText(pt: Float, unit: LengthUnit): String {
    val v = (pt / unit.pt * HUNDREDTHS).roundToInt() / HUNDREDTHS.toFloat()
    return if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()
}

/** The page's sides (width, height) for [landscape]: the wide side is its width in landscape. */
internal fun turn(landscape: Boolean, w: Float, h: Float) = if (landscape) maxOf(w, h) to minOf(w, h) else minOf(w, h) to maxOf(w, h)

/** The form with the page turned to [landscape], margins and all, as Word's dialog and the engine's
 *  `layout.orientation` turn them: a quarter turn, with an exact (negative) top or bottom becoming a plain margin of
 *  its size on the side it goes to. Mirrors `SectionProps::set_landscape` (`crates/doc/src/section.rs`), which
 *  `layout.pageLayout` applies to the margins it is not sent: change the two together. */
internal fun PageForm.turned(landscape: Boolean): PageForm {
    if (landscape == this.landscape) return this
    val (t, b) = abs(top) to abs(bottom)
    val (w, h) = turn(landscape, width, height)
    return if (landscape) copy(landscape = true, width = w, height = h, top = left, bottom = right, left = b, right = t)
    else copy(landscape = false, width = w, height = h, left = t, right = b, bottom = left, top = right)
}

/** Points from text typed in [unit]; null when it isn't a finite, non-negative number. */
internal fun parseLength(text: String, unit: LengthUnit): Float? =
    text.trim().toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f && it <= MAX_LENGTH }?.times(unit.pt)

/** The `layout.pageLayout` params for what changed; null when nothing did. A turned page's margins are measured
 *  against the start turned the same way, as the engine turns the margins it is not sent; an exact (negative) margin
 *  shown at its own size has not changed. */
internal fun pageChanges(start: PageForm, now: PageForm): JsonObject? {
    val base = start.turned(now.landscape)
    val o = buildJsonObject {
        if (abs(start.width - now.width) >= LENGTH_CHANGE || abs(start.height - now.height) >= LENGTH_CHANGE) { put("width", now.width); put("height", now.height) }
        if (start.landscape != now.landscape) put("landscape", now.landscape)
        fun m(key: String, a: Float, b: Float) { if (abs(a - b) >= LENGTH_CHANGE && abs(abs(a) - b) >= LENGTH_CHANGE) put(key, b) }
        m("top", base.top, now.top); m("bottom", base.bottom, now.bottom)
        m("left", base.left, now.left); m("right", base.right, now.right); m("gutter", start.gutter, now.gutter)
        if (start.valign != now.valign) put("valign", now.valign)
    }
    return o.takeIf { it.isNotEmpty() }
}

/** Page Setup: paper size, orientation, margins and vertical alignment, in inches, centimetres or points. */
@Composable
internal fun PageSetupDialog(start: PageForm, onApply: (JsonObject) -> Unit, onDismiss: () -> Unit) {
    var unit by remember { mutableStateOf(LengthUnit.Inches) }
    var form by remember { mutableStateOf(start) }
    // The fields hold text so a half-typed number is not rewritten under the cursor.
    var texts by remember { mutableStateOf(mapOf<String, String>()) }
    fun shown(key: String, pt: Float) = texts[key] ?: lengthText(pt, unit)
    fun edit(key: String, text: String, set: (PageForm, Float) -> PageForm) {
        texts = texts + (key to text)
        parseLength(text, unit)?.let { form = set(form, it) }
    }
    fun bad(key: String) = texts[key]?.let { parseLength(it, unit) == null } == true
    val name = paperName(form.width, form.height)
    // An exact (negative) top or bottom takes its size.
    val room = form.left + form.right + form.gutter <= form.width - 36f && abs(form.top) + abs(form.bottom) <= form.height - 36f
    val invalid = listOf("w", "h", "t", "b", "l", "r", "g").any { bad(it) } || !room

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Page Setup")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (u in LengthUnit.entries) FilterChip(unit == u, { unit = u; texts = emptyMap() }, label = { Text(tr(u.label)) })
                }
                Text(tr("Paper"), style = MaterialTheme.typography.labelLarge)
                // A wrapping set of chips for the named sizes.
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (row in PAPER_SIZES.chunked(4)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((n, w, h) in row) FilterChip(name == n, {
                            val (pw, ph) = turn(form.landscape, w, h)
                            form = form.copy(width = pw, height = ph); texts = emptyMap()
                        }, label = { Text(n) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(shown("w", form.width), { edit("w", it) { f, v -> f.copy(width = v) } }, label = { Text(trf("Width ({unit})", "unit" to tr(unit.label))) }, singleLine = true, isError = bad("w"), modifier = Modifier.weight(1f))
                    OutlinedTextField(shown("h", form.height), { edit("h", it) { f, v -> f.copy(height = v) } }, label = { Text(trf("Height ({unit})", "unit" to tr(unit.label))) }, singleLine = true, isError = bad("h"), modifier = Modifier.weight(1f))
                }
                Text(tr("Orientation"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((land, label) in listOf(false to "Portrait", true to "Landscape")) FilterChip(form.landscape == land, {
                        if (form.landscape != land) { form = form.turned(land); texts = emptyMap() }
                    }, label = { Text(tr(label)) })
                }
                Text(trf("Margins ({unit})", "unit" to tr(unit.label)), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(shown("t", form.top), { edit("t", it) { f, v -> f.copy(top = v) } }, label = { Text(tr("Top")) }, singleLine = true, isError = bad("t"), modifier = Modifier.weight(1f))
                    OutlinedTextField(shown("b", form.bottom), { edit("b", it) { f, v -> f.copy(bottom = v) } }, label = { Text(tr("Bottom")) }, singleLine = true, isError = bad("b"), modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(shown("l", form.left), { edit("l", it) { f, v -> f.copy(left = v) } }, label = { Text(tr("Left")) }, singleLine = true, isError = bad("l"), modifier = Modifier.weight(1f))
                    OutlinedTextField(shown("r", form.right), { edit("r", it) { f, v -> f.copy(right = v) } }, label = { Text(tr("Right")) }, singleLine = true, isError = bad("r"), modifier = Modifier.weight(1f))
                    OutlinedTextField(shown("g", form.gutter), { edit("g", it) { f, v -> f.copy(gutter = v) } }, label = { Text(tr("Gutter")) }, singleLine = true, isError = bad("g"), modifier = Modifier.weight(1f))
                }
                if (!room) Text(tr("The margins leave no room for text on this page."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                Text(tr("Vertical alignment"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((id, label) in VERTICAL_ALIGNS) FilterChip(form.valign == id, { form = form.copy(valign = id) }, label = { Text(tr(label)) })
                }
            }
        },
        confirmButton = { TextButton(enabled = !invalid, onClick = { onApply(pageChanges(start, form) ?: JsonObject(emptyMap())) }) { Text(tr("OK")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}
