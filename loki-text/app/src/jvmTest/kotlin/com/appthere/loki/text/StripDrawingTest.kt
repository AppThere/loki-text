package com.appthere.loki.text

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.appthere.loki.text.engine.Engine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

/** [drawStripsInView] with the real engine: which strips join a picture of the pages already published. */
class StripDrawingTest {
    /** Three letter pages, 612 by 792 pixels at one pixel a point. */
    private fun threePages(test: suspend CoroutineScope.(Engine) -> Unit) = runBlocking<Unit> {
        val engine = Engine()
        try {
            for (n in 1..3) {
                engine.insertText("Sheet $n")
                if (n < 3) engine.execute("text.pageBreak")
            }
            test(engine)
        } finally {
            engine.close()
        }
    }

    /** A window a few rows tall, 1,700 rows down: in the third page when pages touch. */
    private val farDown = PaneWindow(1700, 10)

    /** The first picture: only the top of the first page is drawn. */
    private fun Engine.topOfFirstPage() = drawPages(1f, listOf(PaneWindow(0, 10)), 0, 1)

    /** Waits until [condition] holds, for at most [millis]; whether it did. */
    private suspend fun waitFor(millis: Long = 10_000, condition: () -> Boolean) =
        withTimeoutOrNull(millis) { while (!condition()) delay(10); true } ?: false

    @Test fun aNewPictureWaitsOnlyForWhatShows() = threePages { engine ->
        // A screen showing the first page and the top of the second: the third is drawn ahead, afterwards.
        val screen = PaneWindow(0, 1000)
        var pages = engine.drawPages(1f, listOf(screen), 0, 1)
        assertEquals(setOf(0, 1), pages.strips.keys.map { it.page }.toSet())
        val job = launch { drawStripsInView(engine, Mutex(), ShownPages({ pages }, { pages = it }, { listOf(screen) }, { 0 }), StripNews({}, {})) }
        assertTrue(waitFor { pages.strips.keys.any { it.page == 2 } }, "${pages.strips.keys}")
        job.cancel()
    }

    @Test fun scrollingDrawsTheStripsNowInView() = threePages { engine ->
        var pages = engine.topOfFirstPage()
        val job = launch { drawStripsInView(engine, Mutex(), ShownPages({ pages }, { pages = it }, { listOf(farDown) }, { 0 }), StripNews({}, {})) }
        assertTrue(waitFor { pages.strips.keys.any { it.page == 2 } }, "${pages.strips.keys}")
        job.cancel()
    }

    @Test fun anEditNotYetPublishedAddsNothingToTheOldPages() = threePages { engine ->
        var pages = engine.topOfFirstPage()
        engine.insertText(" and more")
        var redraws = 0
        val job = launch { drawStripsInView(engine, Mutex(), ShownPages({ pages }, { pages = it }, { listOf(farDown) }, { 0 }), StripNews({ redraws++ }, {})) }
        assertTrue(waitFor { redraws > 0 }, "a new picture is asked for")
        assertTrue(pages.strips.keys.none { it.page == 2 }, "${pages.strips.keys}")
        job.cancel()
    }

    @Test fun aStripThatCannotBeDrawnIsReportedOnce() = threePages { engine ->
        // A picture with a page the engine doesn't have, so that page's strip can't be drawn.
        val real = engine.topOfFirstPage()
        var pages = DrawnPages(real.sizes + real.sizes.last(), real.strips, real.scale, real.generation, real.layoutId, real.firstPt)
        var window by mutableStateOf(PaneWindow(3 * 792 + 10, 10))
        var failures = 0
        val job = launch { drawStripsInView(engine, Mutex(), ShownPages({ pages }, { pages = it }, { listOf(window) }, { 0 }), StripNews({}, { failures++ })) }
        assertTrue(waitFor { failures > 0 }, "the failure is reported")
        // Scrolling within the same strip doesn't try it again.
        window = PaneWindow(window.top + 20, 10)
        Snapshot.sendApplyNotifications()
        delay(500)
        assertEquals(1, failures)
        job.cancel()
    }

    @Test fun aNewPageGapIsPlannedWith() = threePages { engine ->
        var pages = engine.topOfFirstPage()
        var gap by mutableStateOf(0)
        val job = launch { drawStripsInView(engine, Mutex(), ShownPages({ pages }, { pages = it }, { listOf(farDown) }, { gap }), StripNews({}, {})) }
        assertTrue(waitFor { pages.strips.keys.any { it.page == 2 } }, "${pages.strips.keys}")
        // Wider gaps push the third page below the window, which now shows the second.
        gap = 900
        Snapshot.sendApplyNotifications()
        assertTrue(waitFor { pages.strips.keys.map { it.page }.toSet() == setOf(1) }, "${pages.strips.keys}")
        assertEquals(1, pages.generation)
        job.cancel()
    }
}
