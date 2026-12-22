package com.appthere.loki.text

import com.appthere.loki.kit.tr
import com.appthere.loki.kit.trf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/**
 * What a double-click or double-tap on an embedded object asks: open the file it holds in a system-chosen app
 * (when available on this platform and safe for this file kind) or save a copy of it.
 */
@Composable
internal fun EmbeddedFileDialog(
    file: EmbeddedFileInfo,
    onOpenWith: () -> Unit,
    onSaveAs: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Embedded file")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(trf("{name} is stored inside this document.", "name" to file.name))
                Text(
                    if (file.canOpenWith) tr("Open it in an app you choose, or save a copy of it.")
                    else tr("Save a copy of it to open it."),
                )
            }
        },
        confirmButton = {
            Row {
                if (file.canOpenWith) {
                    TextButton(onClick = onOpenWith) { Text(tr("Open With…")) }
                }
                TextButton(onClick = onSaveAs) { Text(tr("Save As…")) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}
