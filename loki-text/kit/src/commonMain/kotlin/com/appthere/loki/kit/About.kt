package com.appthere.loki.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What an app's About shows. The app gives the sentences already in the person's language (through `tr`), since they
 * name the app and its engine.
 */
data class AboutInfo(
    val name: String,
    val version: String,
    /** One sentence saying what the app is built on ("… is built on WordCraft, an open-source word processing engine."). */
    val engine: String,
    /** The engine's credit line, as in its NOTICE. */
    val engineCredit: String,
    val engineUrl: String,
    /** How the app and its engine are licensed, in a sentence; [licenseTexts] follow it. */
    val license: String,
    /** The full license texts, by name, one tab each. */
    val licenseTexts: List<Pair<String, String>>,
    /** What the app depends on, with the license each is used under. */
    val thirdParty: List<Pair<String, String>>,
    /** What else carries its own license, and where that is listed. */
    val thirdPartyNote: String? = null,
)

/** An app's name and version, who made its engine, how it is licensed with the full texts, and what it depends on. */
@Composable
fun AboutDialog(info: AboutInfo, onDismiss: () -> Unit) {
    var tab by remember { mutableStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Close")) } },
        title = {
            Column {
                Text(info.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(trf("Version {version}", "version" to info.version), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.outline)
            }
        },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Heading(tr("Editing engine"))
                        Text(info.engine, style = MaterialTheme.typography.bodyMedium)
                        Text(info.engineCredit, style = MaterialTheme.typography.bodySmall)
                        Text(info.engineUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)

                        Heading(tr("License"))
                        Text(info.license, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    info.licenseTexts.forEachIndexed { i, (label, _) -> FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(label) }) }
                }
                SelectionContainer {
                    Text(info.licenseTexts.getOrNull(tab)?.second.orEmpty(), fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 14.sp, modifier = Modifier.fillMaxWidth())
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Heading(tr("Third-party software"))
                        for ((name, license) in info.thirdParty) {
                            Column {
                                Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(license, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        info.thirdPartyNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        },
    )
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
