package com.appthere.loki.kit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path

/**
 * SVG path data (absolute M, L, H, V, C, S, Q, T and Z, as an engine writes it) as a Compose
 * [Path], each point mapped through [map] (document to screen). Anything it does not read ends the
 * path there: an engine's answer is never trusted to be well formed. At most [maxPoints] points.
 */
fun svgPath(d: String, map: (Double, Double) -> Offset, maxPoints: Int = 200_000): Path {
    val tokens = Regex("[MLHVCSQTZmlhvcsqtz]|-?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?").findAll(d).map { it.value }.toList()
    return SvgPathReader(tokens, map, maxPoints).read()
}

/** Reads [tokens] of SVG path data into a [Path], one segment at a time; see [svgPath]. */
private class SvgPathReader(private val tokens: List<String>, private val map: (Double, Double) -> Offset, private val maxPoints: Int) {
    private val out = Path()
    private var i = 0
    private var cmd = 'M'
    private var cx = 0.0
    private var cy = 0.0
    private var sx = 0.0
    private var sy = 0.0
    private var lastCtl: Pair<Double, Double>? = null
    private var points = 0

    fun read(): Path {
        while (i < tokens.size && points < maxPoints) {
            val t = tokens[i]
            if (t.length == 1 && t[0].isLetter()) command(t[0]) else if (!segment()) break
        }
        return out
    }

    private fun num(): Double? = tokens.getOrNull(i)?.toDoubleOrNull()?.takeIf { it.isFinite() }?.also { i++ }

    private fun pt(x: Double, y: Double): Offset { points++; return map(x, y) }

    private fun command(c: Char) {
        cmd = c; i++
        if (c == 'Z' || c == 'z') { out.close(); cx = sx; cy = sy; lastCtl = null }
    }

    /** One segment of the current command; false where the path ends there. */
    private fun segment(): Boolean = when (cmd) {
        'M' -> move()
        'L' -> line()
        'H' -> horizontal()
        'V' -> vertical()
        'C' -> cubic()
        'S' -> smoothCubic()
        'Q' -> quadratic()
        'T' -> smoothQuadratic()
        else -> false // relative commands and arcs: engines write absolute paths; stop rather than guess
    }

    private fun move(): Boolean {
        val x = num() ?: return false; val y = num() ?: return false
        val p = pt(x, y); out.moveTo(p.x, p.y); cx = x; cy = y; sx = x; sy = y; cmd = 'L'; lastCtl = null
        return true
    }

    private fun line(): Boolean {
        val x = num() ?: return false; val y = num() ?: return false
        val p = pt(x, y); out.lineTo(p.x, p.y); cx = x; cy = y; lastCtl = null
        return true
    }

    private fun horizontal(): Boolean {
        val x = num() ?: return false
        val p = pt(x, cy); out.lineTo(p.x, p.y); cx = x; lastCtl = null
        return true
    }

    private fun vertical(): Boolean {
        val y = num() ?: return false
        val p = pt(cx, y); out.lineTo(p.x, p.y); cy = y; lastCtl = null
        return true
    }

    private fun cubic(): Boolean {
        val x1 = num() ?: return false; val y1 = num() ?: return false
        return cubicTo(x1, y1)
    }

    private fun smoothCubic(): Boolean {
        val (x1, y1) = reflected()
        return cubicTo(x1, y1)
    }

    /** A cubic from the first control point ([x1], [y1]), reading the second and the end. */
    private fun cubicTo(x1: Double, y1: Double): Boolean {
        val x2 = num() ?: return false; val y2 = num() ?: return false; val x = num() ?: return false; val y = num() ?: return false
        val a = pt(x1, y1); val b = pt(x2, y2); val c = pt(x, y); out.cubicTo(a.x, a.y, b.x, b.y, c.x, c.y); cx = x; cy = y; lastCtl = x2 to y2
        return true
    }

    private fun quadratic(): Boolean {
        val x1 = num() ?: return false; val y1 = num() ?: return false
        return quadraticTo(x1, y1)
    }

    private fun smoothQuadratic(): Boolean {
        val (x1, y1) = reflected()
        return quadraticTo(x1, y1)
    }

    /** A quadratic through the control point ([x1], [y1]), reading the end. */
    private fun quadraticTo(x1: Double, y1: Double): Boolean {
        val x = num() ?: return false; val y = num() ?: return false
        val a = pt(x1, y1); val c = pt(x, y); out.quadraticTo(a.x, a.y, c.x, c.y); cx = x; cy = y; lastCtl = x1 to y1
        return true
    }

    /** The last control point mirrored about the current point, or the current point after anything else. */
    private fun reflected(): Pair<Double, Double> = lastCtl?.let { (lx, ly) -> 2 * cx - lx to 2 * cy - ly } ?: (cx to cy)
}
