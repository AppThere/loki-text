package com.appthere.loki.kit

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.round
import kotlin.math.sin

// A box with handles to scale and turn what is selected, sized for a finger. The engine (or the
// app) does the transform; this is where the handles are, which one a press is on, and the shape
// a drag turns the box into.

/** A place to grab a box: its four corners, the middles of its four sides, and the knob that turns it. */
enum class BoxGrab { TopLeft, TopRight, BottomRight, BottomLeft, Top, Right, Bottom, Left, Rotate }

/** Keys held with a finger or pen, which have no Shift or Alt: the options bar's chips stand in (sticky until turned off). */
object TouchModifiers {
    var shift by mutableStateOf(false)
    var alt by mutableStateOf(false)
}

/** Shift and Alt chips for the options bar, on a touch screen only. */
@Composable
fun ModifierChips() {
    if (!isTouchPlatform) return
    Row {
        ToggleChip("Shift", TouchModifiers.shift) { TouchModifiers.shift = it }
        androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.padding(horizontal = 4.dp))
        ToggleChip("Alt", TouchModifiers.alt) { TouchModifiers.alt = it }
    }
}

// The corners in a box's list, clockwise from the top left.
private const val TOP_LEFT = 0
private const val TOP_RIGHT = 1
private const val BOTTOM_RIGHT = 2
private const val BOTTOM_LEFT = 3
private const val CORNERS = 4

/** The corners the turning knob tries, in order: the top right first, then the others that may have room. */
private val KNOB_CORNERS = listOf(TOP_RIGHT, TOP_LEFT, BOTTOM_RIGHT, BOTTOM_LEFT)

/** How far from a handle a press still grabs it, and how far out the turning knob sits, in screen pixels (read as the platform is now). */
private val handleReach get() = if (isTouchPlatform) 26f else 9f
private val knobDistance get() = if (isTouchPlatform) 56f else 26f

/** Half a square handle's side, in screen pixels: bigger for a finger. */
private val handleHalf get() = if (isTouchPlatform) 8f else 4.5f

/** The turning knob is a little bigger than the square handles. */
private const val KNOB_EXTRA = 1.5f

private const val OUTLINE_WIDTH = 1.5f
private const val KNOB_LINE_ALPHA = 0.6f

/** A length below which a box or a drag counts as none, so nothing divides by zero. */
private const val TINY = 1e-6f

/** How much of its reach the knob keeps clear of the canvas's edge. */
private const val KNOB_EDGE_MARGIN = 0.75f

/** A side's middle handle shows only when the side is this many reaches long on screen. */
private const val SIDE_HANDLE_MIN = 3.2f

/** The least a drag scales a box by, so it never collapses to nothing. */
private const val MIN_SCALE = 0.01f

/** Shift turns in steps of this many degrees. */
private const val SNAP_DEGREES = 15.0
private const val HALF_TURN_DEGREES = 180.0

/**
 * The handles of a box whose corners are [corners] (document space: top-left, top-right,
 * bottom-right, bottom-left of the box itself, so a turned box works). [hit] and [knob] are in
 * screen pixels.
 */
class TransformBox(val corners: List<Offset>, val hit: Float = handleReach, val knob: Float = knobDistance) {
    private val center get() = Offset(corners.map { it.x }.average().toFloat(), corners.map { it.y }.average().toFloat())

    /**
     * The corner the turning knob stands outside: the top right, or the next of the others whose
     * knob would still be on the canvas (a box that fills the view has no room outside its top right).
     */
    private fun knobCorner(view: CanvasView): Int {
        val v = view.viewport
        for (i in KNOB_CORNERS) {
            val d = corners[i] - center
            val len = hypot(d.x, d.y).takeIf { it > TINY } ?: continue
            val k = view.toScreen((corners[i].x + d.x * knob / view.zoom.coerceAtLeast(TINY) / len).toDouble(), (corners[i].y + d.y * knob / view.zoom.coerceAtLeast(TINY) / len).toDouble())
            val m = hit * KNOB_EDGE_MARGIN
            if (v.width <= 0f || (k.x in m..(v.width - m) && k.y in m..(v.height - m))) return i
        }
        return -1
    }

    /** The knob straight out from the top side's middle: where a box that fills the view has room for it. */
    private fun aboveTop(distance: Float): Offset {
        val m = mid(TOP_LEFT, TOP_RIGHT)
        val d = m - center
        val len = hypot(d.x, d.y).takeIf { it > TINY } ?: return m
        return m + d * (distance / len)
    }

    /** Where [g]'s handle is, in document space. */
    fun point(g: BoxGrab, view: CanvasView): Offset = when (g) {
        BoxGrab.TopLeft -> corners[TOP_LEFT]; BoxGrab.TopRight -> corners[TOP_RIGHT]
        BoxGrab.BottomRight -> corners[BOTTOM_RIGHT]; BoxGrab.BottomLeft -> corners[BOTTOM_LEFT]
        BoxGrab.Top -> mid(TOP_LEFT, TOP_RIGHT); BoxGrab.Right -> mid(TOP_RIGHT, BOTTOM_RIGHT)
        BoxGrab.Bottom -> mid(BOTTOM_RIGHT, BOTTOM_LEFT); BoxGrab.Left -> mid(BOTTOM_LEFT, TOP_LEFT)
        BoxGrab.Rotate -> knobCorner(view).let { if (it < 0) aboveTop(knob / view.zoom.coerceAtLeast(TINY)) else outward(it, knob / view.zoom.coerceAtLeast(TINY)) }
    }

    /**
     * Where a press must be for an engine that has its own handles (their hit sizes are for a
     * mouse): the handle itself, or for the knob a spot just outside the top-right corner, in the
     * engine's rotate zone. A press by finger is sent here, and the drag carries the finger's offset from it.
     */
    fun enginePoint(g: BoxGrab, view: CanvasView): Offset =
        if (g == BoxGrab.Rotate) knobCorner(view).let { outward(it.takeIf { c -> c >= 0 } ?: TOP_RIGHT, ENGINE_ROTATE_ZONE / view.zoom.coerceAtLeast(TINY)) } else point(g, view)

    private fun mid(a: Int, b: Int) = (corners[a] + corners[b]) / 2f

    /** The point [distance] (document units) beyond corner [i], straight away from the box's centre. */
    private fun outward(i: Int, distance: Float): Offset {
        val d = corners[i] - center
        val len = hypot(d.x, d.y).takeIf { it > TINY } ?: return corners[i]
        return corners[i] + d * (distance / len)
    }

    /**
     * What a press at [p] (document space) is on, or null. A side's middle is skipped when the
     * side is too short on screen to tell it from its corners.
     */
    fun grabAt(p: Offset, view: CanvasView): BoxGrab? {
        val screen = { g: BoxGrab -> point(g, view).let { view.toScreen(it.x.toDouble(), it.y.toDouble()) } }
        val at = view.toScreen(p.x.toDouble(), p.y.toDouble())
        val order = listOf(BoxGrab.Rotate, BoxGrab.TopLeft, BoxGrab.TopRight, BoxGrab.BottomRight, BoxGrab.BottomLeft, BoxGrab.Top, BoxGrab.Right, BoxGrab.Bottom, BoxGrab.Left)
        return order.firstOrNull { g -> screen(g).let { s -> !(hypot(s.x - at.x, s.y - at.y) > hit) } && !sideTooShort(g, view) }
    }

    private fun sideScreenLength(g: BoxGrab, view: CanvasView): Float {
        val (a, b) = when (g) {
            BoxGrab.Top -> TOP_LEFT to TOP_RIGHT; BoxGrab.Right -> TOP_RIGHT to BOTTOM_RIGHT
            BoxGrab.Bottom -> BOTTOM_RIGHT to BOTTOM_LEFT; else -> BOTTOM_LEFT to TOP_LEFT
        }
        val pa = view.toScreen(corners[a].x.toDouble(), corners[a].y.toDouble()); val pb = view.toScreen(corners[b].x.toDouble(), corners[b].y.toDouble())
        return hypot(pa.x - pb.x, pa.y - pb.y)
    }

    /** Whether [g] is drawn as a square: not the knob, nor a side's handle where the side is too short on screen. */
    private fun showsSquare(g: BoxGrab, view: CanvasView) = g != BoxGrab.Rotate && !sideTooShort(g, view)

    /** Whether [g] is a side's middle and the side is too short on screen to tell it from its corners. */
    private fun sideTooShort(g: BoxGrab, view: CanvasView) = g in EDGES && sideScreenLength(g, view) < hit * SIDE_HANDLE_MIN

    /** The box and its handles, in screen space. */
    fun DrawScope.draw(view: CanvasView, accent: Color, active: BoxGrab? = null) {
        val s = corners.map { view.toScreen(it.x.toDouble(), it.y.toDouble()) }
        for (i in 0 until CORNERS) drawLine(accent, s[i], s[(i + 1) % CORNERS], strokeWidth = OUTLINE_WIDTH)
        val half = handleHalf
        for (g in BoxGrab.entries) if (showsSquare(g, view)) {
            val c = point(g, view).let { view.toScreen(it.x.toDouble(), it.y.toDouble()) }
            drawRect(if (g == active) accent else Color.White, c - Offset(half, half), Size(half * 2, half * 2))
            drawRect(accent, c - Offset(half, half), Size(half * 2, half * 2), style = Stroke(OUTLINE_WIDTH))
        }
        val k = point(BoxGrab.Rotate, view).let { view.toScreen(it.x.toDouble(), it.y.toDouble()) }
        drawLine(accent.copy(alpha = KNOB_LINE_ALPHA), knobCorner(view).let { if (it < 0) (s[TOP_LEFT] + s[TOP_RIGHT]) / 2f else s[it] }, k, strokeWidth = 1f)
        drawCircle(if (active == BoxGrab.Rotate) accent else Color.White, half + KNOB_EXTRA, k)
        drawCircle(accent, half + KNOB_EXTRA, k, style = Stroke(OUTLINE_WIDTH))
    }

    companion object {
        /** Screen pixels outside a corner where VectorCraft turns the selection (its zone runs from 5 to 18). */
        const val ENGINE_ROTATE_ZONE = 11f
        val EDGES = setOf(BoxGrab.Top, BoxGrab.Right, BoxGrab.Bottom, BoxGrab.Left)

        /**
         * The corners of an axis-aligned box (top-left, top-right, bottom-right, bottom-left) after
         * dragging handle [g] to [now]: the opposite handle stays put, or the centre with
         * [fromCenter] (Alt); [keepAspect] (Shift) scales both ways together. Never degenerate.
         */
        fun scaled(c: List<Offset>, g: BoxGrab, now: Offset, keepAspect: Boolean, fromCenter: Boolean): List<Offset> {
            val ax = when (g) { BoxGrab.TopLeft, BoxGrab.BottomLeft, BoxGrab.Left -> -1; BoxGrab.TopRight, BoxGrab.BottomRight, BoxGrab.Right -> 1; else -> 0 }
            val ay = when (g) { BoxGrab.TopLeft, BoxGrab.TopRight, BoxGrab.Top -> -1; BoxGrab.BottomLeft, BoxGrab.BottomRight, BoxGrab.Bottom -> 1; else -> 0 }
            val (ox, sx0) = fixedAndReach(ax, c[TOP_LEFT].x, c[BOTTOM_RIGHT].x, fromCenter)
            val (oy, sy0) = fixedAndReach(ay, c[TOP_LEFT].y, c[BOTTOM_RIGHT].y, fromCenter)
            var kx = axisScale(ax, sx0, now.x - ox)
            var ky = axisScale(ay, sy0, now.y - oy)
            if (keepAspect) {
                val k = when { ax == 0 -> ky; ay == 0 -> kx; abs(kx) >= abs(ky) -> kx; else -> ky }
                kx = k; ky = k
            }
            return c.map { p -> Offset(ox + (p.x - ox) * kx, oy + (p.y - oy) * ky) }
        }

        /**
         * Along one axis from [lo] to [hi], for a handle on side [dir] (-1, 1, or 0 for neither): the fixed point (the
         * opposite side, or the centre with [fromCenter] or for neither) and the handle's start less it.
         */
        private fun fixedAndReach(dir: Int, lo: Float, hi: Float, fromCenter: Boolean): Pair<Float, Float> {
            val mid = (lo + hi) / 2
            val fixed = if (fromCenter || dir == 0) mid else if (dir < 0) hi else lo
            val handle = if (dir < 0) lo else if (dir > 0) hi else mid
            return fixed to handle - fixed
        }

        /** The scale along an axis whose handle moved from [startD] to [nowD] from the fixed point; 1 when it has none. */
        private fun axisScale(dir: Int, startD: Float, nowD: Float): Float {
            if (dir == 0 || abs(startD) < TINY) return 1f
            val k = nowD / startD
            val side = if (k < 0) -1f else 1f
            return if (abs(k) < MIN_SCALE) MIN_SCALE * side else k
        }

        /** [c] turned about its centre by the angle from [start] to [now] as seen from there; [snap] (Shift) rounds it to 15°. */
        fun rotated(c: List<Offset>, start: Offset, now: Offset, snap: Boolean): List<Offset> {
            val cx = c.map { it.x }.average().toFloat(); val cy = c.map { it.y }.average().toFloat()
            var a = atan2(now.y - cy, now.x - cx) - atan2(start.y - cy, start.x - cx)
            if (snap) { val step = (SNAP_DEGREES * PI / HALF_TURN_DEGREES).toFloat(); a = round(a / step) * step }
            val co = cos(a); val si = sin(a)
            return c.map { Offset(cx + (it.x - cx) * co - (it.y - cy) * si, cy + (it.x - cx) * si + (it.y - cy) * co) }
        }
    }
}
