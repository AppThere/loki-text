package com.appthere.loki.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The kinds of platform an app runs on, which are updated in different ways. */
enum class AppPlatform { Desktop, Android, Ios }

/** The platform this build runs on. */
expect val appPlatform: AppPlatform

/**
 * Check for Updates: the installed version ([name] and [version]) and how this platform is updated, a paragraph each
 * of [advice] (the app's own words, since they name where it is published). The text can be selected and copied.
 */
@Composable
fun UpdatesDialog(name: String, version: String, advice: List<String>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text(tr("Close")) } },
        title = { Text(tr("Updates")) },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$name $version")
                    for (paragraph in advice) Text(paragraph)
                }
            }
        },
    )
}
