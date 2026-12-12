@file:OptIn(ExperimentalForeignApi::class)

package com.appthere.loki.text

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.timeIntervalSince1970
import com.appthere.loki.kit.ensureDir

private const val KEY = "com.appthere.loki.text.settings"

/** Application Support, created on first use: iOS doesn't make it until an app asks. */
actual fun profileDir(): String? {
    val dir = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String ?: return null
    return dir.takeIf { ensureDir(it) }
}

actual fun loadSettingsText(): String? = NSUserDefaults.standardUserDefaults.stringForKey(KEY)

actual fun saveSettingsText(text: String) {
    NSUserDefaults.standardUserDefaults.setObject(text, forKey = KEY)
}

actual fun recentAvailable(r: RecentDocument): Boolean =
    r.uri?.let(::sourceAvailable) ?: NSFileManager.defaultManager.fileExistsAtPath(r.path)

/** A document picked from outside the app that can't be read gets no older copy in its place. */
actual fun materializeRecent(r: RecentDocument): String? {
    val source = r.uri ?: return r.path.takeIf { NSFileManager.defaultManager.fileExistsAtPath(it) }
    return openCopy(source)
}

actual fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
