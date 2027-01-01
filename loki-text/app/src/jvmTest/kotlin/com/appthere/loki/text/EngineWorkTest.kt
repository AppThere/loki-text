package com.appthere.loki.text

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The count the interface tests wait on (#225): busy while a call runs or waits, idle once every call is done. */
class EngineWorkTest {
    @Test fun aCallThatWaitsCountsUntilItRunsOrIsCancelled() = runBlocking {
        val work = WorkCount()
        val lock = work.lock()
        lock.lock()
        assertFalse(work.idle, "a call holds the lock")
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) { lock.withLock { } }
        val cancelled = launch(start = CoroutineStart.UNDISPATCHED) { lock.withLock { } }
        cancelled.cancel()
        cancelled.join()
        lock.unlock()
        waiting.join()
        assertTrue(work.idle, "the call that ran and the one cancelled while waiting both stopped counting")
    }
}
