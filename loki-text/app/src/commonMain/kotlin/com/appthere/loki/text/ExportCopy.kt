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
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}
