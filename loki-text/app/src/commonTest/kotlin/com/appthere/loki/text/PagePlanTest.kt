package com.appthere.loki.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Which strips of which pages are drawn, for what the page areas show. */
class PagePlanTest {
    private companion object {
        /** US Letter at 1.875 pixels a point (this app's 100% zoom on a 1.25x screen). */
        val LETTER = PagePx(1148, 1485)
        const val PAD = 20
        const val GAP = 20
        const val SCREEN = 840
    }

    private val sixty = PageStrips(List(60) { LETTER }, PAD, GAP)

    /** Every row of every page that a window over [window] shows is inside one of [strips]. */
    private fun assertCovers(layout: PageStrips, strips: List<Strip>, window: PaneWindow) {
        var y = window.top
        while (y < window.top + window.height) {
            var top = PAD
            layout.pages.forEachIndexed { i, page ->
                val row = y - top
                if (row >= 0 && row < page.h) assertTrue(strips.any { it.page == i && row >= it.top && row < it.top + it.rows }, "page $i row $row")
                top += page.h + GAP
            }
            y += 10
        }
    }

    @Test fun whatIsOnScreenIsDrawnWhereverTheScrollIs() {
        val end = PAD + 60 * (LETTER.h + GAP) - SCREEN
        for (scroll in listOf(0, 700, 24 * (LETTER.h + GAP), 41 * (LETTER.h + GAP) + 900, end)) {
            val window = PaneWindow(scroll, SCREEN)
            assertCovers(sixty, sixty.stripsToDraw(listOf(window), 160L shl 20), window)
        }
        assertTrue(sixty.stripsToDraw(listOf(PaneWindow(end, SCREEN)), 160L shl 20).any { it.page == 59 }, "the last page")
    }

    private fun bytes(strips: List<Strip>, layout: PageStrips = sixty) = strips.sumOf { layout.pages[it.page].w.toLong() * it.rows * 4 }

    @Test fun theNextScreenEachWayIsDrawnAheadAfterWhatShows() {
        val window = PaneWindow(30 * (LETTER.h + GAP), SCREEN)
        val strips = sixty.stripsToDraw(listOf(window), 160L shl 20)
        assertCovers(sixty, strips, PaneWindow(window.top - SCREEN, SCREEN * 3))
        // What shows is first in the list, so it is drawn first.
        val onScreen = sixty.stripsToDraw(listOf(window), 0)
        assertEquals(onScreen, strips.take(onScreen.size))
        // Pages well away from the screen are not held.
        assertTrue(strips.all { it.page in 28..32 }, "$strips")
    }

    @Test fun aTightBudgetStillDrawsWhatShowsAndNothingMore() {
        val window = PaneWindow(30 * (LETTER.h + GAP), SCREEN)
        val onScreen = sixty.stripsToDraw(listOf(window), 0)
        assertCovers(sixty, onScreen, window)
        assertCovers(sixty, sixty.stripsToDraw(listOf(window), 1), window)
        // With room for just one strip more, only one more is drawn ahead.
        val roomy = sixty.stripsToDraw(listOf(window), bytes(onScreen) + LETTER.w * STRIP_ROWS * 4L)
        assertTrue(roomy.size <= onScreen.size + 2 && bytes(roomy) <= bytes(onScreen) + LETTER.w * STRIP_ROWS * 4L, "$roomy")
    }

    @Test fun eachPaneOfASplitViewHasWhatItShows() {
        val panes = listOf(PaneWindow(0, SCREEN / 2), PaneWindow(50 * (LETTER.h + GAP), SCREEN / 2))
        val strips = sixty.stripsToDraw(panes, 0)
        for (pane in panes) assertCovers(sixty, strips, pane)
        assertEquals(strips.size, strips.toSet().size, "each strip once")
    }

    @Test fun oneVeryTallPageIsHeldOnlyAroundTheScreen() {
        // Web Layout: the whole document is one page, far taller than one bitmap may be.
        val web = PageStrips(listOf(PagePx(570, 100_000)), PAD, GAP)
        for (scroll in listOf(0, 50_000, 100_000 + PAD - SCREEN)) {
            val window = PaneWindow(scroll, SCREEN)
            val strips = web.stripsToDraw(listOf(window), 160L shl 20)
            assertCovers(web, strips, window)
            assertTrue(strips.sumOf { it.rows } < SCREEN * 3 + STRIP_ROWS * 2, "$strips")
            assertTrue(strips.all { it.top + it.rows <= 100_000 }, "$strips")
        }
    }

    @Test fun evenWhatShowsStaysWithinTheLimit() {
        // A pinch outwards from 200% on a dense screen: letter pages at 6 pixels a point, four screens of them showing.
        val sharp = PageStrips(List(20) { PagePx(3672, 4752) }, 0, 32)
        val pinched = PaneWindow(3 * (4752 + 32), 4 * 3200)
        for (ahead in listOf(0L, PAGE_BYTES_BUDGET)) {
            val strips = sharp.stripsToDraw(listOf(pinched), ahead)
            assertTrue(bytes(strips, sharp) <= PAGE_BYTES_BUDGET, "${bytes(strips, sharp)}")
            // What is drawn is the top of what shows, where a pinch is anchored.
            assertTrue(strips.any { it.page == 3 && it.index == 0 }, "$strips")
        }
    }

    @Test fun thePagesNearAWindowAreThoseWithinAScreenOfIt() {
        val window = PaneWindow(30 * (LETTER.h + GAP), SCREEN)
        val near = PageStrips(List(60) { LETTER }, 0, GAP).pagesNear(window)
        assertTrue(30 in near && 29 in near && near.first >= 28 && near.last <= 32, "$near")
        // Every page with a strip to be drawn is one of them.
        val stack = PageStrips(List(60) { LETTER }, 0, GAP)
        for (scroll in listOf(0, 700, 41 * (LETTER.h + GAP) + 900, 60 * (LETTER.h + GAP) - SCREEN)) {
            val pane = PaneWindow(scroll, SCREEN)
            assertTrue(stack.stripsToDraw(listOf(pane), 160L shl 20).all { it.page in stack.pagesNear(pane) }, "at $scroll")
        }
        assertTrue(PageStrips(emptyList(), 0, GAP).pagesNear(window).isEmpty())
        assertTrue(stack.pagesNear(PaneWindow(Int.MAX_VALUE - 10, SCREEN)).isEmpty())
    }

    @Test fun nothingToShowIsNoStrips() {
        assertTrue(PageStrips(emptyList(), PAD, GAP).stripsToDraw(listOf(PaneWindow(0, SCREEN)), 1 shl 20).isEmpty())
        assertTrue(PageStrips(listOf(PagePx(0, 0)), PAD, GAP).stripsToDraw(listOf(PaneWindow(0, SCREEN)), 1 shl 20).isEmpty())
        // No pane has said what it shows yet, or it has no height, or it is past the end.
        assertTrue(sixty.stripsToDraw(emptyList(), 1 shl 20).isEmpty())
        assertTrue(sixty.stripsToDraw(listOf(PaneWindow(0, 0)), 0).isEmpty())
        assertTrue(sixty.stripsToDraw(listOf(PaneWindow(Int.MAX_VALUE - 10, SCREEN)), 1 shl 20).isEmpty())
    }
}
