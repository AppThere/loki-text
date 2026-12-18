package com.appthere.loki.text

import com.appthere.loki.kit.SettingsStore
import com.appthere.loki.kit.UserDefaultsSettingsStore
import com.appthere.loki.kit.applicationSupportDir

private const val KEY = "com.appthere.loki.text.settings"

/** Application Support, created on first use: iOS doesn't make it until an app asks. */
actual fun profileDir(): String? = applicationSupportDir()

actual val settingsStore: SettingsStore = UserDefaultsSettingsStore(KEY)
