package com.appthere.loki.kit

import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

actual val platformIsTouch: Boolean = true

actual val appPlatform: AppPlatform = AppPlatform.Ios
actual fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * MILLIS_PER_SECOND).toLong()

actual val appleKeys: Boolean = true

actual val ctrlAltTypes: Boolean = false
