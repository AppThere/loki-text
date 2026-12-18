package com.appthere.loki.kit

import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NativeSessionTest {
    /** Counts calls running at once, as a native session that isn't thread-safe would suffer them. */
    private class Counting : NativeSession {
        val running = AtomicInteger()
        var most = 0
        var closed = false

        private fun <T> call(value: T): T {
            val now = running.incrementAndGet()
            synchronized(this) { most = maxOf(most, now) }
            Thread.sleep(1)
            running.decrementAndGet()
            return value
        }

        override fun callRaw(method: String, paramsJson: String?) = call("""{"ok":true}""")
        override fun renderPage(page: Int, scale: Float): PageBitmap? = call(null)
        override fun renderStrip(page: Int, scale: Float, top: Int, rows: Int): PageBitmap? = call(null)
        override fun close() { closed = true }
    }

    @Test
    fun calls_and_renders_from_two_threads_take_turns() {
        val native = Counting()
        val session = native.oneCallAtATime()
        val threads = listOf(
            thread { repeat(50) { session.callRaw("engine.commands", null) } },
            thread { repeat(50) { session.renderPage(0, 1f) } },
        )
        threads.forEach { it.join() }
        assertEquals(1, native.most)
        assertSame(session, session.oneCallAtATime(), "wrapped once")
    }

    @Test
    fun a_borrowed_engine_is_not_closed_by_its_borrower() {
        val native = Counting()
        val borrowed = native.borrowed()
        assertEquals("""{"ok":true}""", borrowed.callRaw("engine.commands", null))
        borrowed.close()
        assertFalse(native.closed)
        native.close()
        assertTrue(native.closed)
    }
}
