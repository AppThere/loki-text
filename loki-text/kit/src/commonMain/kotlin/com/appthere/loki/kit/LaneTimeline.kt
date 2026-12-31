package com.appthere.loki.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import kotlin.math.floor

// Lanes of clips against a time ruler: a video editor's timeline, an animation's layers, a
// sound editor's tracks. The app turns its engine's state into lanes (seconds), this draws them
// and says what was tapped; the engine stays the one that edits.

/** One block on a lane: [start]..[end] in seconds. */
class TimelineClip(val id: Long, val start: Double, val end: Double, val label: String, val selected: Boolean = false, val dim: Boolean = false, val color: Color? = null)

/** A row of the timeline. */
class TimelineLane(val id: Long, val label: String, val clips: List<TimelineClip>, val selected: Boolean = false, val dim: Boolean = false, val color: Color? = null)

/** A named point on the ruler. */
class TimelineMark(val at: Double, val label: String)

private const val SECONDS_PER_MINUTE = 60

/** Below this many seconds, the seconds take a leading zero. */
private const val TEN_SECONDS = 10

/** Seconds as m:ss, or with tenths below a second's spacing. */
fun rulerLabel(seconds: Double, fine: Boolean): String {
    val s = seconds.coerceAtLeast(0.0)
    val m = (s / SECONDS_PER_MINUTE).toInt(); val rest = s - m * SECONDS_PER_MINUTE
    return if (fine) "$m:" + (if (rest < TEN_SECONDS) "0" else "") + fixed(rest, 1) else "$m:" + rest.toInt().toString().padStart(2, '0')
}

/** What a drag on a clip does: move the whole clip, or move its end (making it longer or shorter). */
enum class ClipDrag { Move, ResizeEnd }

/** The clip at time [at] in [lane] and what a press there would drag: its end if [at] is within [edge] of it, else the clip's body. */
fun hitClip(lane: TimelineLane, at: Double, edge: Double): Pair<TimelineClip, ClipDrag>? {
    // The nearest end first, so a clip that ends where the next begins can still be grabbed by its end.
    lane.clips.firstOrNull { kotlin.math.abs(at - it.end) <= edge && at >= it.start }?.let { return it to ClipDrag.ResizeEnd }
    return lane.clips.firstOrNull { at >= it.start && at < it.end }?.let { it to ClipDrag.Move }
}

/** [delta] moved to a multiple of [snap] (0: not at all). */
fun snapDelta(delta: Double, snap: Double): Double = if (snap > 0.0 && delta.isFinite()) kotlin.math.round(delta / snap) * snap else delta

/**
 * The timeline. A drag or the wheel scrolls it in time, two fingers or Ctrl and the wheel zoom it,
 * a tap on the ruler calls [onSeek] with that time, a tap in a lane calls [onTap] with the time, the lane
 * and the clip under the finger (null for none). [total] is the length that fits at the start.
 *
 * With [onDragClip], a drag that starts on a clip moves it, or its end if it starts at the end, instead of
 * scrolling: the clip follows the finger (to a multiple of [snap]) and [onDragClip] hears the whole
 * change once, when it is let go, with `done` true.
 */
@Composable
fun LaneTimeline(
    lanes: List<TimelineLane>,
    total: Double,
    playhead: Double,
    modifier: Modifier = Modifier,
    marks: List<TimelineMark> = emptyList(),
    laneHeight: Dp = 44.dp,
    onSeek: (Double) -> Unit = {},
    onTap: (TimelineLane, TimelineClip?, Double) -> Unit = { _, _, _ -> },
    onDragClip: ((TimelineLane, TimelineClip, ClipDrag, Double, Boolean) -> Unit)? = null,
    /** What a dragged clip's change is rounded to, in the timeline's unit (an animation's whole frames: 1). */
    snap: Double = 0.0,
    /** The ruler's spacings to choose from, smallest first, in the timeline's unit (seconds by default; an animation's frames). */
    steps: DoubleArray = SECOND_STEPS,
    /** What the ruler writes at a time; `fine` is true where the spacing is under one unit. */
    ruler: (Double, Boolean) -> String = ::rulerLabel,
) {
    val seek = rememberUpdatedState(onSeek)
    val tap = rememberUpdatedState(onTap)
    val dragClip = rememberUpdatedState(onDragClip)
    // A clip being dragged: which, what the drag does, and by how much so far.
    var preview by remember { mutableStateOf<ClipPreview?>(null) }
    val laneList = rememberUpdatedState(lanes)
    val view = remember { TimelineView() }
    val measurer = rememberTextMeasurer()
    val cs = MaterialTheme.colorScheme
    val text = TextStyle(color = cs.onSurface, fontSize = TextUnit(11f, TextUnitType.Sp))
    val maxPerPx = (total.coerceAtLeast(1.0) / 40.0).toFloat().coerceAtLeast(0.01f)
    val input = TimelineInput(view, laneHeight, laneList, snap) { preview = it }
    Box(modifier.background(cs.background)) {
        TimelineLanes(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { with(input) { zoomGestures(maxPerPx) } }
                .pointerInput(Unit) { with(input) { wheelGestures(maxPerPx) } }
                .pointerInput(Unit) { with(input) { tapGestures(seek, tap) } }
                // Innermost, so it sees a press first: one that lands on a clip is a drag of it, and is not the scroll below.
                .pointerInput(Unit) { with(input) { clipDragGestures(dragClip) } },
            lanes, total, view, preview, laneHeight, snap, measurer, text,
        )
        TimelineRuler(view, playhead, marks, steps, ruler, measurer, text)
    }
}

/** A clip being dragged: its lane's and its own id, what the drag does, and by how much so far. */
private class ClipPreview(val lane: Long, val clip: Long, val kind: ClipDrag, val delta: Double)

/** Where the timeline is scrolled and zoomed: the time at its left edge, and how much time a pixel spans (0 until it is first drawn). */
private class TimelineView {
    var perPx by mutableFloatStateOf(0f)
    var scroll by mutableFloatStateOf(0f)

    /** Zooms to [next] units a pixel about the point [x] pixels in, keeping that point's time where it is, then pans by [pan] pixels. */
    fun zoomAbout(x: Float, next: Float, pan: Float = 0f) {
        val at = scroll + x * perPx
        perPx = next
        scroll = (at - x * perPx - pan * perPx).coerceAtLeast(0f)
    }
}

/** The finest zoom: this much of the timeline's unit a pixel. */
private const val MIN_PER_PX = 0.0005f

/** How much one wheel step zooms. */
private const val WHEEL_ZOOM = 1.15f

/** How many pixels one wheel step scrolls. */
private const val WHEEL_SCROLL_PX = 30

/** How near a clip's end a press must be to resize it rather than move it. */
private val CLIP_EDGE = 8.dp

/** The timeline's pointer handling: zooming, scrolling, seeking, tapping lanes and dragging clips. */
private class TimelineInput(
    val view: TimelineView,
    val laneHeight: Dp,
    val lanes: State<List<TimelineLane>>,
    val snap: Double,
    val onPreview: (ClipPreview?) -> Unit,
) {
    /** Pinching zooms about the pinch, and a two-finger pan scrolls. */
    suspend fun PointerInputScope.zoomGestures(maxPerPx: Float) {
        detectTransformGestures { centroid, pan, zoom, _ ->
            if (view.perPx <= 0f) return@detectTransformGestures
            view.zoomAbout(centroid.x, (view.perPx / zoom).coerceIn(MIN_PER_PX, maxPerPx), pan.x)
        }
    }

    /** The wheel scrolls, or with Ctrl zooms about the pointer. */
    suspend fun PointerInputScope.wheelGestures(maxPerPx: Float) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                val c = e.changes.firstOrNull() ?: continue
                if (e.type == PointerEventType.Scroll && view.perPx > 0f) {
                    val d = c.scrollDelta
                    if (e.keyboardModifiers.isCtrlPressed) {
                        view.zoomAbout(c.position.x, (view.perPx * (if (d.y > 0) WHEEL_ZOOM else 1 / WHEEL_ZOOM)).coerceIn(MIN_PER_PX, maxPerPx))
                    } else view.scroll = (view.scroll + (d.x + d.y) * WHEEL_SCROLL_PX * view.perPx).coerceAtLeast(0f)
                    c.consume()
                }
            }
        }
    }

    /** A tap on the ruler seeks there; one on a lane passes the lane, the clip under it if any, and the time. */
    suspend fun PointerInputScope.tapGestures(seek: State<(Double) -> Unit>, tap: State<(TimelineLane, TimelineClip?, Double) -> Unit>) {
        detectTapGestures { p ->
            val rulerH = RULER.toPx(); val laneH = laneHeight.toPx()
            val at = (view.scroll + p.x * view.perPx).toDouble().coerceAtLeast(0.0)
            if (p.y < rulerH) { seek.value(at); return@detectTapGestures }
            val lane = lanes.value.getOrNull(((p.y - rulerH) / laneH).toInt()) ?: return@detectTapGestures
            tap.value(lane, lane.clips.firstOrNull { at >= it.start && at < it.end }, at)
        }
    }

    /** A press on a clip drags it: its body moves it, its end resizes it; the change is passed on when it is let go. */
    suspend fun PointerInputScope.clipDragGestures(dragClip: State<((TimelineLane, TimelineClip, ClipDrag, Double, Boolean) -> Unit)?>) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val dragger = dragClip.value ?: return@awaitEachGesture
            val rulerH = RULER.toPx(); val laneH = laneHeight.toPx()
            if (down.position.y < rulerH || view.perPx <= 0f) return@awaitEachGesture
            val lane = lanes.value.getOrNull(((down.position.y - rulerH) / laneH).toInt()) ?: return@awaitEachGesture
            val at = (view.scroll + down.position.x * view.perPx).toDouble()
            val (clip, kind) = hitClip(lane, at, edge = (CLIP_EDGE.toPx() * view.perPx).toDouble()) ?: return@awaitEachGesture
            var moved = false
            var delta = 0.0
            var pressed = true
            while (pressed) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                delta = snapDelta(((ch.position.x - down.position.x) * view.perPx).toDouble(), snap)
                if (!moved && (ch.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                if (moved) { onPreview(ClipPreview(lane.id, clip.id, kind, delta)); ch.consume() }
                pressed = ch.pressed
            }
            onPreview(null)
            if (moved && delta != 0.0) dragger(lane, clip, kind, delta, true)
        }
    }
}

/** Writes [s] at [at], cut off at [width] and the bottom; nothing when there's no room. */
private fun DrawScope.timelineLabel(measurer: TextMeasurer, s: String, at: Offset, style: TextStyle, width: Float = size.width - at.x) {
    if (at.x < 0f || at.y < 0f || minOf(width, size.height - at.y) < LABEL_MIN_PX) return
    drawText(measurer, s, at, style, maxLines = 1, overflow = TextOverflow.Clip, size = Size(width, minOf(LABEL_HEIGHT.toPx(), size.height - at.y)))
}

/** Less room than this, in pixels, and a label isn't drawn. */
private const val LABEL_MIN_PX = 4f

/** The most height a label takes. */
private val LABEL_HEIGHT = 20.dp

/** The lanes, striped, with their clips (a dragged one where the drag puts it) and names. */
@Composable
private fun TimelineLanes(
    modifier: Modifier,
    lanes: List<TimelineLane>,
    total: Double,
    view: TimelineView,
    preview: ClipPreview?,
    laneHeight: Dp,
    snap: Double,
    measurer: TextMeasurer,
    text: TextStyle,
) {
    val cs = MaterialTheme.colorScheme
    val base = Color(0xFF3E7BD4)
    Canvas(modifier) {
        if (view.perPx <= 0f) view.perPx = (total.coerceAtLeast(1.0) / size.width.coerceAtLeast(1f)).toFloat()
        val rulerH = RULER.toPx(); val laneH = laneHeight.toPx()
        fun x(t: Double) = ((t - view.scroll) / view.perPx).toFloat()
        lanes.forEachIndexed { i, lane ->
            val top = rulerH + i * laneH
            drawRect(if (i % 2 == 0) cs.surface else cs.surfaceVariant.copy(alpha = 0.5f), Offset(0f, top), Size(size.width, laneH))
            if (lane.selected) drawRect(base.copy(alpha = 0.12f), Offset(0f, top), Size(size.width, laneH))
            drawLine(cs.outlineVariant, Offset(0f, top + laneH), Offset(size.width, top + laneH))
            for (c in lane.clips) {
                val pv = preview?.takeIf { it.lane == lane.id && it.clip == c.id }
                val x0 = x(if (pv?.kind == ClipDrag.Move) c.start + pv.delta else c.start)
                val x1 = x(when (pv?.kind) { ClipDrag.Move -> c.end + pv.delta; ClipDrag.ResizeEnd -> maxOf(c.end + pv.delta, c.start + maxOf(snap, 0.0001)); null -> c.end })
                if (x1 < 0 || x0 > size.width) continue
                val w = (x1 - x0).coerceAtLeast(2f)
                val colour = c.color ?: lane.color ?: base
                drawRoundRect(if (c.dim || lane.dim) colour.copy(alpha = 0.35f) else colour, Offset(x0, top + 3.dp.toPx()), Size(w, laneH - 6.dp.toPx()), CornerRadius(3.dp.toPx()))
                drawRoundRect(if (c.selected) Color.White else Color.Black.copy(alpha = 0.4f), Offset(x0, top + 3.dp.toPx()), Size(w, laneH - 6.dp.toPx()), CornerRadius(3.dp.toPx()), style = Stroke(if (c.selected) 2.5f else 1f))
                timelineLabel(measurer, c.label, Offset(maxOf(x0, 0f) + 5.dp.toPx(), top + 6.dp.toPx()), text.copy(color = Color.White), minOf(x1 - maxOf(x0, 0f) - 8.dp.toPx(), size.width - maxOf(x0, 0f) - 5.dp.toPx()))
            }
            timelineLabel(measurer, lane.label, Offset(4.dp.toPx(), top + laneH - 16.dp.toPx()), text.copy(color = cs.onSurfaceVariant), 120.dp.toPx())
        }
    }
}

/** The ruler along the top with its times, the [marks] down the lanes, and the playhead. */
@Composable
private fun TimelineRuler(
    view: TimelineView,
    playhead: Double,
    marks: List<TimelineMark>,
    steps: DoubleArray,
    ruler: (Double, Boolean) -> String,
    measurer: TextMeasurer,
    text: TextStyle,
) {
    val cs = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxSize()) {
        // The lanes set the zoom on their first drawing.
        val perPx = view.perPx.takeIf { it > 0f } ?: return@Canvas
        val scroll = view.scroll
        val rulerH = RULER.toPx()
        fun x(t: Double) = ((t - scroll) / perPx).toFloat()
        drawRect(cs.surfaceVariant, Offset.Zero, Size(size.width, rulerH))
        val step = steps.firstOrNull { it / perPx >= 70 } ?: steps.last()
        var s = floor(scroll / step) * step
        while ((s - scroll) / perPx < size.width) {
            val px = ((s - scroll) / perPx).toFloat()
            drawLine(cs.outline, Offset(px, rulerH - 8.dp.toPx()), Offset(px, rulerH))
            timelineLabel(measurer, ruler(s, step < 1.0), Offset(px + 3.dp.toPx(), 2.dp.toPx()), text.copy(color = cs.onSurfaceVariant))
            s += step
        }
        for (m in marks) {
            val px = x(m.at)
            drawLine(Color(0xFFE5A100), Offset(px, rulerH - 10.dp.toPx()), Offset(px, size.height), strokeWidth = 1f)
            timelineLabel(measurer, m.label, Offset(px + 3.dp.toPx(), rulerH - 16.dp.toPx()), text.copy(color = Color(0xFFE5A100)))
        }
        val ph = x(playhead)
        drawLine(Color(0xFFE5484D), Offset(ph, 0f), Offset(ph, size.height), strokeWidth = 2f)
    }
}

/** The ruler's spacings for a timeline in seconds. */
val SECOND_STEPS: DoubleArray = doubleArrayOf(0.1, 0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0, 1800.0)

private val RULER = 28.dp
