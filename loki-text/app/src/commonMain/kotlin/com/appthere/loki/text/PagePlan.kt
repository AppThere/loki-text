package com.appthere.loki.text

/** A page's size in rendered pixels. */
internal data class PagePx(val w: Int, val h: Int)

/** Rows `top until top + rows` of page [page], its strip number [index]: what is drawn, and kept, as one bitmap. */
internal data class Strip(val page: Int, val index: Int, val top: Int, val rows: Int)

/** What a page area shows of the scrolled pages, in pixels: [height] rows from [top]. */
internal data class PaneWindow(val top: Int, val height: Int)

/** The most rows one strip has. A letter page at 100% zoom is two strips; Web Layout's one tall page is many. */
internal const val STRIP_ROWS = 1024

/** A rendered pixel takes four bytes: red, green, blue and alpha. */
private const val BYTES_PER_PIXEL = 4

/** [pages] stacked in the page area ([padTop] above the first, [gap] between two), each cut into strips. */
internal class PageStrips(val pages: List<PagePx>, padTop: Int, gap: Int) {
    /**
     * The strips to have drawn while the page areas show [panes], in the order to draw them: what shows, then up to a
     * screen either side of each pane, nearest first, while the bitmaps stay within [budgetBytes]. What shows is drawn
     * even past that budget, but never past [PAGE_BYTES_BUDGET]: a pinch outwards shows several screens at once.
     */
    fun stripsToDraw(panes: List<PaneWindow>, budgetBytes: Long): List<Strip> {
        val chosen = LinkedHashSet<Strip>()
        var bytes = 0L
        // Filtered as it goes, so a strip two panes share is taken once.
        for (strip in panes.flatMap { stripsIn(it.top.toLong(), it.top.toLong() + it.height) }.asSequence().filter { it !in chosen }) {
            if (bytes + bytesOf(strip) > PAGE_BYTES_BUDGET) break
            bytes += bytesOf(strip)
            chosen.add(strip)
        }
        val ahead = panes.flatMap { pane ->
            val top = pane.top.toLong()
            val bottom = top + pane.height
            stripsIn(top - pane.height, top).map { it to top - bottomOf(it) } +
                stripsIn(bottom, bottom + pane.height).map { it to topOf(it) - bottom }
        }
        for (strip in ahead.sortedBy { it.second }.asSequence().map { it.first }.filter { it !in chosen }) {
            if (bytes + bytesOf(strip) > budgetBytes) break
            bytes += bytesOf(strip)
            chosen.add(strip)
        }
        return chosen.toList()
    }

    /**
     * The pages within a screen of what [window] shows: every page with a strip to draw for it. Only these need what
     * a page on screen has (touch, drawing over it); the others just keep their place.
     */
    fun pagesNear(window: PaneWindow): IntRange {
        val found = stripsIn(window.top.toLong() - window.height, window.top.toLong() + 2L * window.height)
        return if (found.isEmpty()) IntRange.EMPTY else found.first().page..found.last().page
    }

    /** Where each page starts in the stack. */
    private val pageTops: LongArray = LongArray(pages.size).also { tops ->
        var y = padTop.toLong()
        for ((i, page) in pages.withIndex()) {
            tops[i] = y
            y += page.h.toLong() + gap
        }
    }

    private fun topOf(strip: Strip) = pageTops[strip.page] + strip.top

    private fun bottomOf(strip: Strip) = topOf(strip) + strip.rows

    private fun bytesOf(strip: Strip) = pages[strip.page].w.toLong() * strip.rows * BYTES_PER_PIXEL

    /** The strips with a row in `from until to` of the stack. */
    private fun stripsIn(from: Long, to: Long): List<Strip> {
        val found = mutableListOf<Strip>()
        for ((i, page) in pages.withIndex()) {
            if (pageTops[i] >= to) break
            val first = (from - pageTops[i]).coerceAtLeast(0)
            val last = minOf(to - pageTops[i], page.h.toLong())
            if (first < last) {
                for (k in (first / STRIP_ROWS).toInt()..((last - 1) / STRIP_ROWS).toInt()) {
                    found.add(Strip(i, k, k * STRIP_ROWS, minOf(STRIP_ROWS, page.h - k * STRIP_ROWS)))
                }
            }
        }
        return found
    }
}
