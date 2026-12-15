package com.appthere.loki.kit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RibbonTest {
    @Test
    fun theTabStripIsShorterWithAMouseThanWithAFinger() {
        assertEquals(TAB_HEIGHT_POINTER, tabStripHeight(SizeClass.Expanded))
        assertEquals(TAB_HEIGHT_TOUCH, tabStripHeight(SizeClass.Medium))
        assertEquals(TAB_HEIGHT_TOUCH, tabStripHeight(SizeClass.Compact))
        // Never below the WCAG 2.2 floor of 24, and the touch height is not the smaller one.
        assertTrue(TAB_HEIGHT_POINTER.value >= 24f && TAB_HEIGHT_TOUCH > TAB_HEIGHT_POINTER)
    }
}
