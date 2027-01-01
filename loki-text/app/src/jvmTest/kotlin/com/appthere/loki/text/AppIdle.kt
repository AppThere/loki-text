package com.appthere.loki.text

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi

/**
 * How long, on the test's clock, the engine must have had nothing to do before the app counts as done: longer than the
 * pauses the app waits before it asks the engine for something (150 ms after a resize, 600 ms after typing stops).
 */
private const val QUIET_MILLIS = 1_000L

/**
 * Waits until the app has finished what it started: no engine work under way or waiting in any window (see
 * [EngineWork]), and nothing left to compose, lay out or draw (#225).
 *
 * `waitForIdle` alone sees only the composition. A click that asks the engine for something, or a window still starting,
 * goes idle there while its engine call runs off the UI thread, and the result comes after the test's next step has
 * looked for it. Fixed sleeps covered that on a quiet machine but not a busy runner. This waits for the work itself, and
 * for the engine to stay quiet a while on the test's own clock, so an answer that starts the next call (one effect
 * feeding another, or one that waits a moment first) is waited for too. Work that never ends fails here with a reason
 * that says so.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.awaitAppIdle(timeoutMillis: Long = 30_000) {
    var quietSince = mainClock.currentTime
    waitUntil("the app's engine work to finish", timeoutMillis) {
        val now = mainClock.currentTime
        if (!EngineWork.idle) quietSince = now
        now - quietSince >= QUIET_MILLIS
    }
    waitForIdle()
}
