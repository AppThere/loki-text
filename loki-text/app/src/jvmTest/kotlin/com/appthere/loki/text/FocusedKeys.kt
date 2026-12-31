package com.appthere.loki.text

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performKeyInput

/**
 * Sends keys to whatever has the keyboard focus, as a keyboard does, once something has it (#225).
 *
 * A click or a key moves the focus only once the app has handled it, and on a busy runner that can come after a test's
 * own waits: keys sent before it found no focused node and failed with "Failed to inject key input". Waiting for the
 * focus itself, not for a time, removes that, and a focus that never comes fails here with a reason that says so.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.keysToFocused(timeoutMillis: Long = 20_000, keys: KeyInjectionScope.() -> Unit) {
    waitUntil("something to have the keyboard focus", timeoutMillis) { onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
    onAllNodes(isFocused()).onFirst().performKeyInput(keys)
}
