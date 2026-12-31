package com.appthere.loki.text

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.tr
import com.appthere.loki.kit.trf
import com.appthere.loki.kit.trn

private val PER_SHEET = listOf("1" to "1", "2" to "2", "4" to "4", "6" to "6", "9" to "9", "16" to "16", "booklet" to "Booklet", "bookletReverse" to "Booklet (reversed)")
private val PAPERS = listOf("none" to "Document size", "Letter" to "Letter", "A4" to "A4", "Legal" to "Legal")

/**
 * File › Print: a picture of the pages that will print, the options, and what the print comes to. [preview] draws
 * the page shown (counted from 0), or answers null when it can't. [onPrint] gets the options; the caller has the engine write the PDF and hands it over.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun PrintDialog(
    preview: suspend (Int) -> ImageBitmap?,
    totalPages: Int,
    currentPage: Int,
    hasSelection: Boolean,
    onPrint: (PrintOptions) -> Unit,
    onDismiss: () -> Unit,
) {
    var o by remember { mutableStateOf(PrintOptions()) }
    val printed = o.pagesPrinted(totalPages, currentPage)
    var shown by remember { mutableStateOf(0) }
    val previewPage = printed?.getOrNull(shown.coerceIn(0, maxOf((printed.size) - 1, 0)))
    // The picture goes with its page number, so a page is never shown under another's.
    val drawn by produceState<Pair<Int, ImageBitmap?>?>(null, previewPage) { value = previewPage?.let { it to preview(it - 1) } }
    val picture = drawn?.takeIf { it.first == previewPage }?.second
    val problem = when {
        printed == null -> trf("The page list isn't valid: use numbers and spans within 1–{pages}, like 1-3,5.", "pages" to totalPages)
        printed.isEmpty() -> tr("No pages match: the odd/even choice leaves nothing to print.")
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Print")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PrintPreview(previewPage, picture, shown, printed?.size) { shown = it }
                PrintPagesFields(o, hasSelection, printed == null) { o = it; shown = 0 }
                Text(tr("Pages to a sheet"), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((w, label) in PER_SHEET) FilterChip(selected = o.perSheet == w, onClick = { o = o.copy(perSheet = w) }, label = { Text(tr(label)) })
                }
                Text(tr("Paper"), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // A paper size's name is not a word: "Letter" is not the letter one writes.
                    for ((w, label) in PAPERS) FilterChip(selected = o.paper == w, onClick = { o = o.copy(paper = w) }, label = { Text(if (w == "none") tr(label) else label) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Copies"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 8.dp))
                    TextButton(onClick = { o = o.copy(copies = (o.copies - 1).coerceAtLeast(1)) }, enabled = o.copies > 1) { Text("−") }
                    Text("${o.copies}", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { o = o.copy(copies = (o.copies + 1).coerceAtMost(999)) }) { Text("+") }
                }
                val summary = printed?.takeIf { it.isNotEmpty() }?.let { p ->
                    val sheets = o.sheets(p.size)
                    printSummary(p.size, sheets, o.copies)
                }
                (problem ?: summary)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
            }
        },
        confirmButton = { TextButton(onClick = { onPrint(o) }, enabled = problem == null) { Text(tr("Print")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** Which pages print: all, the current one, the selection or a list ([listBad] when it can't be read), and odd or even ones. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PrintPagesFields(o: PrintOptions, hasSelection: Boolean, listBad: Boolean, onChange: (PrintOptions) -> Unit) {
    Text(tr("Pages"), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (r in PrintRange.entries) if (r != PrintRange.Selection || hasSelection) {
            FilterChip(selected = o.range == r, onClick = { onChange(o.copy(range = r)) }, label = { Text(tr(r.label)) })
        }
    }
    if (o.range == PrintRange.Pages) {
        OutlinedTextField(
            value = o.pages, onValueChange = { onChange(o.copy(pages = it)) }, singleLine = true,
            label = { Text(tr("Pages, like 1-3,5")) }, isError = listBad, modifier = Modifier.fillMaxWidth(),
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((w, label) in listOf("all" to "All", "odd" to "Odd pages", "even" to "Even pages")) {
            FilterChip(selected = o.parity == w, onClick = { onChange(o.copy(parity = w)) }, label = { Text(tr(label)) })
        }
    }
}

/** The preview: the page that comes first in the print, with arrows through the rest, and which of them it is. */
@Composable
private fun PrintPreview(previewPage: Int?, picture: ImageBitmap?, shown: Int, printedCount: Int?, onShown: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        val count = printedCount ?: 0
        TextButton(onClick = { onShown((shown - 1).coerceAtLeast(0)) }, enabled = shown > 0) { Text("‹") }
        Box(
            Modifier.height(220.dp).size(170.dp).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                .semantics { contentDescription = if (previewPage != null) trf("Preview of page {page}", "page" to previewPage) else tr("No preview") },
            contentAlignment = Alignment.Center,
        ) {
            if (picture != null) Image(picture, null, Modifier.fillMaxWidth(), contentScale = ContentScale.Fit)
            else Text(previewPage?.let { trf("Page {page}", "page" to it) } ?: "", color = Color.Gray)
        }
        TextButton(onClick = { onShown((shown + 1).coerceAtMost(count - 1)) }, enabled = shown < count - 1) { Text("›") }
    }
    Text(
        previewPage?.let { trf("Page {page}", "page" to it) + "  ·  " + trf("{index} of {count}", "index" to shown.coerceIn(0, (printedCount ?: 1) - 1) + 1, "count" to (printedCount ?: 0)) } ?: "",
        style = MaterialTheme.typography.labelMedium, modifier = Modifier.fillMaxWidth(),
    )
}

/** What a print comes to: "3 pages on 2 sheets", with the copies when there is more than one. */
internal fun printSummary(pages: Int, sheets: Int, copies: Int): String {
    val on = trf("{pages} on {sheets}", "pages" to trn(pages, "{n} page", "{n} pages"), "sheets" to trn(sheets, "{n} sheet", "{n} sheets"))
    return if (copies > 1) "$on ${trn(copies, "({n} copy)", "({n} copies)")}" else on
}
