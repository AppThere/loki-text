package com.appthere.loki.text

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/** Called from the Xcode host app (`iosApp/`): the whole app, opening on the start screen. */
fun MainViewController(): UIViewController = ComposeUIViewController { App(startScreen = true) }

actual fun previewFontFamily(identity: String, bytes: ByteArray): androidx.compose.ui.text.font.FontFamily? =
    runCatching { androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.platform.Font(identity, bytes)) }.getOrNull()
