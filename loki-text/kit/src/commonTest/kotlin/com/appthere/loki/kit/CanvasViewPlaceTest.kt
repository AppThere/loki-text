package com.appthere.loki.kit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals

class CanvasViewPlaceTest {
    @Test fun aPlacedViewMapsDocumentUnitsToPixelsBothWays() {
        val v = CanvasView()
        v.place(2f, Offset(10f, 20f), Size(800f, 600f))
        assertEquals(Offset(110f, 120f), v.toScreen(50.0, 50.0))
        assertEquals(50.0 to 50.0, v.toDoc(Offset(110f, 120f)))
        assertEquals(Size(800f, 600f), v.viewport)
    }

    @Test fun nonsenseIsIgnored() {
        val v = CanvasView()
        v.place(2f, Offset(10f, 20f), Size(800f, 600f))
        v.place(0f, Offset.Zero, Size.Zero)
        v.place(Float.NaN, Offset.Zero, Size.Zero)
        v.place(1f, Offset(Float.POSITIVE_INFINITY, 0f), Size.Zero)
        assertEquals(2f, v.zoom)
        assertEquals(Offset(10f, 20f), v.pan)
    }
}
