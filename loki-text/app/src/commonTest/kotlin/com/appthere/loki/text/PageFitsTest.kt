package com.appthere.loki.text

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PageFitsTest {
    private val letter = 612f

    // A Letter page at 100% is wider than a tablet held upright, and than a phone by far.
    @Test fun aPageNeedsItsWholeWidthOnScreen() {
        assertFalse(pageFits(letter, zoom = 1f, fit = "", areaDp = 400f))
        assertFalse(pageFits(letter, zoom = 1f, fit = "", areaDp = 800f))
        assertTrue(pageFits(letter, zoom = 1f, fit = "", areaDp = 1000f))
        assertFalse(pageFits(792f, zoom = 1f, fit = "", areaDp = 1000f), "the same page turned sideways")
    }

    @Test fun zoomingOutCanMakeItFitButZoomingInDoesNotMakeItNot() {
        assertTrue(pageFits(letter, zoom = 0.75f, fit = "", areaDp = 800f))
        assertTrue(pageFits(letter, zoom = 3f, fit = "", areaDp = 1000f), "zooming in to look closely keeps the pages")
    }

    @Test fun aFittedPageFitsByDefinition() {
        for (fit in listOf("pageWidth", "onePage", "multiplePages", "textWidth")) assertTrue(pageFits(letter, zoom = 1f, fit = fit, areaDp = 300f), fit)
    }
}
