package com.appthere.loki.text

import kotlinx.coroutines.sync.Mutex
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.decrementAndFetch
import kotlin.concurrent.atomics.incrementAndFetch

/**
 * Whether any window has engine work under way or waiting its turn.
 *
 * Every engine call a window makes takes its engine lock, runs off the UI thread and hands its answer back to the UI,
 * which then shows it. A window's lock comes from [lock], which counts each call from the moment it asks for the lock
 * until it gives it back. The lock is given back on the UI thread, which puts the answer in the window's state in the
 * same step, so once [idle] is true everything the engine answered is there to be drawn. The interface tests wait on
 * this (#225): a click that starts engine work shows its result only when that work is done, later than the
 * composition itself goes idle.
 */
internal object EngineWork {
    private val count = WorkCount()

    /** True when no window is running an engine call or waiting for its lock to run one. */
    val idle: Boolean get() = count.idle

    /** A window's engine lock, which counts the calls behind it. */
    fun lock(): Mutex = count.lock()
}

/** A count of calls that hold or wait for locks made by [lock]. */
@OptIn(ExperimentalAtomicApi::class)
internal class WorkCount {
    private val inFlight = AtomicInt(0)

    /** True when no call is running under one of this count's locks or waiting for one. */
    val idle: Boolean get() = inFlight.load() == 0

    /** A lock that counts the calls behind it. */
    fun lock(): Mutex = CountedMutex(Mutex())

    private inner class CountedMutex(private val inner: Mutex) : Mutex by inner {
        override suspend fun lock(owner: Any?) {
            inFlight.incrementAndFetch()
            var locked = false
            try {
                inner.lock(owner)
                locked = true
            } finally {
                // Cancelled while waiting: the call never ran, so it no longer counts.
                if (!locked) inFlight.decrementAndFetch()
            }
        }

        override fun tryLock(owner: Any?): Boolean = inner.tryLock(owner).also { if (it) inFlight.incrementAndFetch() }

        override fun unlock(owner: Any?) {
            inner.unlock(owner)
            inFlight.decrementAndFetch()
        }
    }
}
