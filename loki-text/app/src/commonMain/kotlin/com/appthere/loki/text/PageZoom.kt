package com.appthere.loki.text

import androidx.compose.foundation.layout.size
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.*

/** Low enough that One Page fits a whole sheet on a phone. */
internal const val MIN_ZOOM = 0.25f
internal const val MAX_ZOOM = 2f

/** Zoom as a percentage: 1 is 100%. */
internal const val PERCENT = 100f

/** The screen densities the page area allows for, so a misreported one can't make the pages tiny or huge. */
internal const val MIN_DENSITY = 0.5f
internal const val MAX_DENSITY = 4f

/** The zoom percentages the engine takes. */
internal const val MIN_ENGINE_ZOOM = 10
internal const val MAX_ENGINE_ZOOM = 500

/** The room left beside a page that is fitted to the page area, in the screen's dp. */
internal const val FIT_GUTTER_DP = 32f

/** A pinch zooms in steps of 5%: twenty to each 100%. */
private const val PINCH_STEPS = 20f

/** The zoom percentages the page area draws on a screen of [density]: what the Zoom dialog takes. */
internal fun zoomRange(density: Float): IntRange = (MIN_ZOOM * PERCENT).roundToInt()..(maxZoomFor(density) * PERCENT).toInt()

/** Said in the status bar when the pages, or part of one, are blank because they couldn't be drawn. */
internal const val PAGES_NOT_SHOWN = "The pages could not be shown"

/** The space between two pages in the page area. */
internal val PAGE_GAP = 16.dp

/** Pixels per point of the print preview's picture, which is small on screen. */
internal const val PREVIEW_SCALE = 0.75f

/** Pixels per point the pages are rendered at; the displayed factor can be smaller. */
internal const val PAGE_SCALE = 1.5f

/**
 * Does a page [pageWidthPt] wide show whole in a page area [areaDp] wide? Its width at the person's zoom, but never
 * more than at 100%: zooming in to look closely doesn't make a screen too narrow. A fit shrinks or grows the page to
 * the area, so it always shows.
 */
internal fun pageFits(pageWidthPt: Float, zoom: Float, fit: String, areaDp: Float): Boolean =
    fit.isNotEmpty() || pageWidthPt * PAGE_SCALE * zoom.coerceAtMost(1f) <= areaDp

/**
 * Pixels per point to render at. A point is [PAGE_SCALE] *density-independent* pixels at 100%
 * zoom, so text is the same physical size on a phone (density 2.6) as on a desktop (density 1).
 */
internal fun pagePxPerPt(zoom: Float, density: Float): Float = (PAGE_SCALE * zoom * density.coerceIn(MIN_DENSITY, MAX_DENSITY)).coerceAtMost(MAX_PAGE_PX_PER_PT)

/**
 * The highest zoom that still renders within the engine's pixel limit at this screen [density]
 * (a dense phone screen reaches it sooner than a desktop), between 1 and [MAX_ZOOM].
 */
internal fun maxZoomFor(density: Float): Float =
    (MAX_PAGE_PX_PER_PT / (PAGE_SCALE * density.coerceIn(MIN_DENSITY, MAX_DENSITY))).coerceIn(1f, MAX_ZOOM)

/**
 * The zoom after a pinch that scaled the view by [pinch]: in steps of 5%, within the limits. A pinch
 * that is not a usable number leaves [zoom] as it was.
 */
internal fun settleZoom(zoom: Float, pinch: Float, maxZoom: Float): Float {
    val z = zoom * pinch
    if (!z.isFinite() || z <= 0f) return zoom
    return ((z * PINCH_STEPS).roundToInt() / PINCH_STEPS).coerceIn(MIN_ZOOM, maxZoom.coerceAtLeast(MIN_ZOOM))
}

/** The most pixels per point the engine renders (`loki_render_page` clamps to the same). */
private const val MAX_PAGE_PX_PER_PT = 6f
