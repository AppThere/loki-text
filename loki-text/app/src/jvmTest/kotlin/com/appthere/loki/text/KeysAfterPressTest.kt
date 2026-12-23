package com.appthere.loki.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield

/** Keys pressed right after a click act where the click put the caret, in the order they were typed (#202). */
class KeysAfterPressTest {
    @Test fun keysWaitForThePressesBeforeThemAndKeepTheirOrder() = runBlocking {
        val pointer = PagePointer()
        val done = mutableListOf<String>()
        val gestureAnswer = CompletableDeferred<Unit>()
        val tapAnswer = CompletableDeferred<Unit>()
        fun key(name: String) = launch { pointer.awaitPresses(); done += name }

        pointer.finishes(launch { gestureAnswer.await(); done += "gesture" })
        pointer.finishes(launch { tapAnswer.await(); done += "tap" })
        key("a")
        yield()
        // The second key comes as the gesture ends, before the first has seen that: it has less to wait for, and still
        // comes second.
        gestureAnswer.complete(Unit)
        key("b")
        repeat(5) { yield() }
        assertEquals(listOf("gesture"), done)
        tapAnswer.complete(Unit)
        coroutineContext[Job]!!.children.forEach { it.join() }
        assertEquals(listOf("gesture", "tap", "a", "b"), done)
    }
}
