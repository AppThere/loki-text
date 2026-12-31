package com.appthere.loki.kit

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** How long one frame takes while the scene runs on its own, in milliseconds. */
private const val FRAME_MS = 30L

/** `wait` with no time, and the pause after a key, click or drag for the app to settle, in milliseconds. */
private const val DEFAULT_WAIT_MS = 1500L
private const val SETTLE_MS = 400L

/** How long a click holds the button down, in milliseconds. */
private const val CLICK_HOLD_MS = 60L

/** The moves a drag makes, and the moves and the pause between them of a pen or finger stroke. */
private const val DRAG_STEPS = 10
private const val STROKE_STEPS = 20
private const val STROKE_STEP_MS = 15L

/** A stroke's pressure: light at touch-down and lift, firmer by this much through the middle. */
private const val LIGHT_PRESSURE = 0.25f
private const val PRESSURE_RISE = 0.75f

/** `pen=x0,y0,x1,y1,eraser`: the field after the two points that turns the pen over. */
private const val POINT_FIELDS = 4

/**
 * Draws an app off screen and saves PNGs into [dir], so its layout can be looked at with no
 * display, device or emulator. [script] is steps separated by `;`:
 *
 * * `size=WxH@density` (dp) starts a fresh app of that window size;
 * * `wait[=ms]` lets effects and the engine catch up (default 1500);
 * * `shot=name.png` saves what is on screen;
 * * `click=x,y` and `drag=x1,y1,x2,y2` (dp) send mouse input (the primary button);
 * * `key=Cmd+Z` presses a key, written as the engine writes a shortcut;
 * * `pen=x1,y1,x2,y2[,eraser]` draws with a pen from one point to the other, its pressure rising and
 *   falling as a real stroke's does (`eraser`: with the eraser end); `finger=x1,y1,x2,y2` drags one finger.
 *
 * It cannot type text: open a prepared document instead. It draws the common code with the desktop's
 * Skia, so it proves layout at a size, not the Android or iOS platform edge.
 */
fun runShotScript(dir: File, script: String, content: @Composable () -> Unit) {
    dir.mkdirs()
    // LOKI_SHOT_TOUCH=1 draws the phone and tablet layout (the touch top bar and menu sheet) on the desktop.
    if (System.getenv("LOKI_SHOT_TOUCH") == "1") isTouchPlatform = true
    val runner = ShotRunner(dir, content)
    try {
        for (step in script.split(';').map { it.trim() }.filter { it.isNotEmpty() }) runner.step(step)
    } finally {
        runner.close()
    }
}

/** Runs the steps of a [runShotScript] script on one scene at a time. A step that needs a scene does nothing before `size`. */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
private class ShotRunner(private val dir: File, private val content: @Composable () -> Unit) {
    private var scene: ImageComposeScene? = null
    private var density = 1f

    fun step(step: String) {
        val name = step.substringBefore('=')
        val arg = step.substringAfter('=', "")
        when (name) {
            "size" -> size(arg)
            "wait" -> pump(arg.toLongOrNull() ?: DEFAULT_WAIT_MS)
            "shot", "key", "click", "drag", "pen", "finger" -> scene?.let { sceneStep(it, name, arg) }
            else -> error("unknown step `$step`")
        }
    }

    /** A step that acts on the scene. */
    private fun sceneStep(s: ImageComposeScene, name: String, arg: String) {
        when (name) {
            "shot" -> shot(s, arg)
            // A key press and release, as an engine shortcut names it (`key=Cmd+Z`, `key=B`).
            "key" -> key(s, arg)
            "click" -> click(s, arg)
            "drag" -> drag(s, arg)
            else -> stroke(s, name == "finger", arg)
        }
    }

    fun close() {
        scene?.close()
    }

    private fun pump(ms: Long) {
        val s = scene ?: return
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            s.render(System.nanoTime())
            Thread.sleep(FRAME_MS)
        }
    }

    private fun size(arg: String) {
        scene?.close()
        val (w, h) = arg.substringBefore('@').split('x').map { it.trim().toInt() }
        density = arg.substringAfter('@', "1").toFloat()
        scene = ImageComposeScene((w * density).toInt(), (h * density).toInt(), Density(density)) { content() }
    }

    private fun shot(s: ImageComposeScene, arg: String) {
        val png = s.render(System.nanoTime()).encodeToData(EncodedImageFormat.PNG) ?: error("no image for $arg")
        File(dir, arg).writeBytes(png.bytes)
    }

    private fun key(s: ImageComposeScene, arg: String) {
        val c = parseChord(arg) ?: error("unknown key: $arg")
        for (type in listOf(androidx.compose.ui.input.key.KeyEventType.KeyDown, androidx.compose.ui.input.key.KeyEventType.KeyUp)) {
            s.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(c.key, type, isCtrlPressed = c.ctrl || c.mod && !controlApart, isMetaPressed = c.mod && controlApart, isAltPressed = c.alt, isShiftPressed = c.shift))
        }
        pump(SETTLE_MS)
    }

    private fun click(s: ImageComposeScene, arg: String) {
        val (x, y) = arg.split(',').map { it.trim().toFloat() * density }
        s.sendPointerEvent(PointerEventType.Move, Offset(x, y))
        s.sendPointerEvent(PointerEventType.Press, Offset(x, y))
        pump(CLICK_HOLD_MS)
        s.sendPointerEvent(PointerEventType.Release, Offset(x, y))
        pump(SETTLE_MS)
    }

    private fun drag(s: ImageComposeScene, arg: String) {
        val (x0, y0, x1, y1) = arg.split(',').map { it.trim().toFloat() * density }
        val held = PointerButtons(isPrimaryPressed = true)
        s.sendPointerEvent(PointerEventType.Move, Offset(x0, y0))
        s.sendPointerEvent(PointerEventType.Press, Offset(x0, y0), buttons = held)
        for (i in 1..DRAG_STEPS) {
            val f = i.toFloat() / DRAG_STEPS
            s.sendPointerEvent(PointerEventType.Move, Offset(x0 + (x1 - x0) * f, y0 + (y1 - y0) * f), buttons = held)
            pump(FRAME_MS)
        }
        s.sendPointerEvent(PointerEventType.Release, Offset(x1, y1))
        pump(SETTLE_MS)
    }

    /** A pen stroke, or one finger's drag when [finger]. */
    private fun stroke(s: ImageComposeScene, finger: Boolean, arg: String) {
        val parts = arg.split(',').map { it.trim() }
        val (x0, y0, x1, y1) = parts.take(POINT_FIELDS).map { it.toFloat() * density }
        val type = when {
            finger -> PointerType.Touch
            parts.getOrNull(POINT_FIELDS) == "eraser" -> PointerType.Eraser
            else -> PointerType.Stylus
        }
        val id = PointerId(1)
        fun at(i: Int) = (i.toFloat() / STROKE_STEPS).let { f -> Offset(x0 + (x1 - x0) * f, y0 + (y1 - y0) * f) }
        // A light touch-down, firmer through the middle, lighter again at the lift.
        fun pressure(i: Int) = LIGHT_PRESSURE + PRESSURE_RISE * kotlin.math.sin(Math.PI * i / STROKE_STEPS).toFloat()
        fun send(t: PointerEventType, i: Int, pressed: Boolean) =
            s.sendPointerEvent(t, listOf(ComposeScenePointer(id, at(i), pressed, type, pressure(i))))
        send(PointerEventType.Press, 0, true)
        for (i in 1..STROKE_STEPS) { send(PointerEventType.Move, i, true); pump(STROKE_STEP_MS) }
        send(PointerEventType.Release, STROKE_STEPS, false)
        pump(SETTLE_MS)
    }
}
