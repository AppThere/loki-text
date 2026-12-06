package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Menu

/** One entry of the File menu: the command id (which picks the icon), its label and shortcut. */
internal class FileMenuItem(val id: String, val label: String, val shortcut: String = "")

/**
 * The File menu's entries in order; a null is a divider. `file.*` and `review.*` ids are engine
 * commands (the ones that write a file ask where first; the rest report, or open their form);
 * `app.*` ids are this app's own: the theme, the all-commands list, updates, About.
 */
internal val FILE_MENU: List<FileMenuItem?> = listOf(
    FileMenuItem("file.new", "New", "Ctrl+N"),
    FileMenuItem("file.open", "Open…", "Ctrl+O"),
    FileMenuItem("app.templates", "New from Template…"),
    null,
    FileMenuItem("file.save", "Save", "Ctrl+S"),
    FileMenuItem("file.saveAs", "Save As…"),
    FileMenuItem("app.exportCopy", "Export a Copy…"),
    FileMenuItem("file.saveTemplate", "Save as Template…"),
    null,
    FileMenuItem("file.exportPdf", "Export PDF…"),
    FileMenuItem("file.exportPng", "Export Page as PNG…"),
    FileMenuItem("file.print", "Print…", "Ctrl+P"),
    null,
    FileMenuItem("file.recover", "Recover Unsaved Documents…"),
    FileMenuItem("file.info", "Info"),
    FileMenuItem("file.properties", "Properties…"),
    FileMenuItem("file.options", "Options…"),
    null,
    FileMenuItem("app.theme.system", "Theme: System"),
    FileMenuItem("app.theme.light", "Theme: Light"),
    FileMenuItem("app.theme.dark", "Theme: Dark"),
    null,
    FileMenuItem("app.language", "Interface Language…"),
    FileMenuItem("app.uiSize.small", "Interface Size: Small"),
    FileMenuItem("app.uiSize.normal", "Interface Size: Normal"),
    FileMenuItem("app.uiSize.large", "Interface Size: Large"),
    FileMenuItem("app.uiSize.larger", "Interface Size: Larger"),
    null,
    FileMenuItem("app.commands", "All Commands…"),
    FileMenuItem("app.updates", "Check for Updates…"),
    FileMenuItem("app.about", "About $APP_NAME"),
)

/** The menu button in the top panel; [onRun] gets the chosen entry's id. */
@Composable
internal fun FileMenuButton(checked: String? = null, keys: Map<String, String> = emptyMap(), onRun: (String) -> Unit) {
    val sizeChecked = "app.uiSize.${UiSize.name}"
    var open by remember { mutableStateOf(false) }
    KeytipTarget(tr("File"), { open = true }, fixed = FILE_KEYTIP, opensMenu = true) {
        IconButton(onClick = { open = true }, modifier = Modifier.size(32.dp)) {
            Icon(Lucide.Menu, contentDescription = tr("Menu"), modifier = Modifier.size(18.dp))
            KeytipDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                for (item in FILE_MENU) {
                    if (item == null) { HorizontalDivider(); continue }
                    val choose = { open = false; onRun(item.id) }
                    KeytipTarget(tr(item.label), choose, preferred = FILE_MENU_KEYTIPS[item.id], badge = Alignment.CenterEnd) {
                        DropdownMenuItem(
                            text = { Text((if (item.id == checked || item.id == sizeChecked) "✓ " else "") + tr(item.label)) },
                            leadingIcon = { if (hasRibbonIcon(item.id)) RibbonIcon(item.id) },
                            trailingIcon = (keys[item.id] ?: item.shortcut).takeIf { it.isNotEmpty() }?.let { keyText ->
                                { Text(displayShortcut(keyText), style = MaterialTheme.typography.labelSmall) }
                            },
                            onClick = choose,
                        )
                    }
                }
            }
        }
    }
}
