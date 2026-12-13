package com.appthere.loki.text

import com.appthere.loki.kit.FileSettingsStore
import com.appthere.loki.kit.SettingsStore
import java.io.File

private fun settingsFile(): File? = activityFilesDir()?.let { File(it, "settings.json") }

actual fun profileDir(): String? = activityFilesDir()?.path

actual val settingsStore: SettingsStore = FileSettingsStore(::settingsFile)

actual fun nowMillis(): Long = System.currentTimeMillis()
