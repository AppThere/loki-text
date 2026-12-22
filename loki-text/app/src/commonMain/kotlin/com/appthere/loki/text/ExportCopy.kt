package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** A format File › Export a Copy writes: its name as the person knows it, and the file's extension. */
internal class CopyFormat(val label: String, val extension: String)

/** The formats Export a Copy offers. The engine picks the format from the extension. */
internal val COPY_FORMATS = listOf(
    CopyFormat("Word document", ".docx"),
    CopyFormat("OpenDocument text", ".odt"),
    CopyFormat("Rich Text Format", ".rtf"),
)

/**
 * The name to suggest for a copy of the document at [docPath] in the format with [extension]: the document's name in
 * that format, with "(copy)" when that would be the document's own file name, which the save flow refuses for a copy.
 */
internal fun copyName(docPath: String?, extension: String): String {
    val own = docPath?.substringAfterLast('/')?.substringAfterLast('\\')
    val stem = own?.substringBeforeLast('.') ?: tr("Document")
    return if (own.equals(stem + extension, ignoreCase = true)) trf("{name} (copy)", "name" to stem) + extension else stem + extension
}

/** Whether [extension] (with or without a leading dot) is a Word OOXML package where radio controls must be flattened. */
internal fun isWordPackageExtension(extension: String): Boolean =
    extension.trimStart('.').lowercase() in setOf("docx", "docm", "dotx", "dotm")

/** Export a Copy's first question: which format. The place is asked next, with the platform's own picker. */
@Composable
internal fun ExportCopyDialog(onPick: (CopyFormat) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Export a Copy")) },
        text = {
            Column {
                Text(tr("Write a copy in another format. This document keeps its own file."))
                for (f in COPY_FORMATS) TextButton(onClick = { onPick(f) }) { Text(tr(f.label) + " (" + f.extension + ")") }
            }
        },
        // The formats are the choices; the one button only closes.
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** Confirms flattening ODF radio groups to locked labels when exporting a Word copy. */
@Composable
internal fun RadioExportConfirmDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Export radio choices")) },
        text = {
            Column {
                Text(tr("Radio choices will become locked labels in the Word copy."))
                Text(tr("Save as ODT to keep the radio groups editable."))
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(tr("Export copy")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}
