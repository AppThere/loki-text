package com.appthere.loki.text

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

/** The kinds of platform the app runs on, which are updated in different ways. */
internal enum class AppPlatform { Desktop, Android, Ios }

/** The platform this build runs on. */
internal expect val appPlatform: AppPlatform

private const val PROJECT_URL = "https://github.com/AppThere/loki-text"

/**
 * What Check for Updates answers on [platform], a paragraph each. The app has no updater and no published releases to
 * look for, so it says that rather than seeming to check, and how a newer version gets installed.
 */
internal fun updateAdvice(platform: AppPlatform): List<String> {
    val noUpdater = tr("Loki Text doesn't check for updates or install them itself.")
    return listOf(noUpdater) + when (platform) {
        AppPlatform.Desktop -> listOf(
            tr("So far no releases are published to download. To update it, get the newer source from the project page and build it again:"),
            PROJECT_URL,
        )
        AppPlatform.Android -> listOf(
            tr("If you installed it from a store, updates come from that store. If you installed an APK file, install the newer APK over this one."),
            tr("If Android won't install it over this one, save any unsaved documents before you uninstall it: uninstalling removes the app's settings and unsaved documents."),
        )
        AppPlatform.Ios -> listOf(
            tr("If you installed it from the App Store or TestFlight, updates come from there. If you built it with Xcode, build and run the newer version."),
        )
    }
}

/** Check for Updates: the installed version and how this platform is updated. The text can be selected and copied. */
@Composable
internal fun UpdatesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text(tr("Close")) } },
        title = { Text(tr("Updates")) },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$APP_NAME $APP_VERSION")
                    for (paragraph in updateAdvice(appPlatform)) Text(paragraph)
                }
            }
        },
    )
}
