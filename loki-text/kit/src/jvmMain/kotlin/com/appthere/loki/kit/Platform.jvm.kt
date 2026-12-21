package com.appthere.loki.kit

actual val platformIsTouch: Boolean = false

actual val appPlatform: AppPlatform = AppPlatform.Desktop

actual val appleKeys: Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac")

actual val ctrlAltTypes: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows")
