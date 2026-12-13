package com.appthere.loki.text

import com.appthere.loki.kit.FileSettingsStore
import com.appthere.loki.kit.RecentDocument
import com.appthere.loki.kit.SettingsStore
import com.appthere.loki.kit.desktopConfigDir
import java.io.File

/** `settings.json` in the desktop's config folder for `loki-text` (see [desktopConfigDir]). */
private fun settingsFile(): File = File(desktopConfigDir("loki-text"), "settings.json")

actual fun profileDir(): String? = settingsFile().parentFile?.path

actual val settingsStore: SettingsStore = FileSettingsStore(::settingsFile)

actual fun documentSource(path: String): String? = null

actual fun recentAvailable(r: RecentDocument): Boolean = File(r.path).isFile

actual fun materializeRecent(r: RecentDocument): String? = r.path.takeIf { File(it).isFile }

actual fun nowMillis(): Long = System.currentTimeMillis()
