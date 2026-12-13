package com.appthere.loki.kit

actual fun systemLanguage(): String = java.util.Locale.getDefault().toLanguageTag()
