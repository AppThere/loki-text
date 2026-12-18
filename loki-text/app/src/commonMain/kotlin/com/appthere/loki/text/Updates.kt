package com.appthere.loki.text

import com.appthere.loki.kit.AppPlatform
import com.appthere.loki.kit.tr

private const val PROJECT_URL = "https://github.com/AppThere/loki-text"

/**
 * What Check for Updates answers on [platform], a paragraph each. The mobile apps are distributed through their
 * platform's store, which updates them. The desktop has no updater and no published releases to look for, so it says
 * that rather than seeming to check, and how a newer version gets installed.
 */
internal fun updateAdvice(platform: AppPlatform): List<String> = when (platform) {
    AppPlatform.Desktop -> listOf(
        tr("Loki Text doesn't check for updates or install them itself."),
        tr("So far no releases are published to download. To update it, get the newer source from the project page and build it again:"),
        PROJECT_URL,
    )
    AppPlatform.Android -> listOf(tr("Updates for Loki Text come through Google Play."))
    AppPlatform.Ios -> listOf(tr("Updates for Loki Text come through the App Store."))
}
