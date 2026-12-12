package com.appthere.loki.kit

import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

actual val platformIsTouch: Boolean = true

actual fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
