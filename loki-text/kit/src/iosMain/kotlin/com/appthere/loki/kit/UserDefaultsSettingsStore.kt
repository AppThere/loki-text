package com.appthere.loki.kit

import platform.Foundation.NSUserDefaults

/** Settings kept in the iOS user defaults under [key] (the app's bundle id and `.settings`, say). */
class UserDefaultsSettingsStore(private val key: String) : SettingsStore {
    override fun load(): String? = NSUserDefaults.standardUserDefaults.stringForKey(key)

    override fun save(text: String) {
        NSUserDefaults.standardUserDefaults.setObject(text, forKey = key)
    }
}
