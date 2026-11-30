package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp

/**
 * A window whose title bar the app draws: with a JetBrains Runtime custom title bar (the operating system keeps dragging,
 * resizing and snapping) or, where the runtime has none, an undecorated window whose frame the app draws (see [drag]).
 * The app puts its own controls in the bar.
 */
class TitleBarConfig(
    val height: Dp,
    /** Room the system keeps at the left (macOS traffic lights). */
    val leftInset: Dp,
    /** Room the system keeps at the right (Windows caption buttons). */
    val rightInset: Dp,
    /** Called for each pointer event over the bar: true on a control (clicks go to it), false elsewhere (the system drags the window). */
    val onControl: (Boolean) -> Unit,
    /** Minimize, maximize and close drawn by the app, where the system does not draw them (Linux); null otherwise. */
    val windowButtons: (@Composable () -> Unit)?,
    /** Moves the window when the bar is dragged, where the app draws the whole frame (no system bar to do it); empty where the system drags. */
    val drag: Modifier = Modifier,
)

/** Whether the pointer is on one of the title bar's controls, kept by [titleBarControl] for [titleBarArea]. */
class TitleBarHits {
    internal var overControl = false
}

/** Marks an interactive part of the title bar: while the pointer is on it, the bar does not start a window drag. */
fun Modifier.titleBarControl(hits: TitleBarHits): Modifier = pointerInput(hits) {
    awaitPointerEventScope {
        while (true) {
            when (awaitPointerEvent().type) {
                PointerEventType.Enter, PointerEventType.Move, PointerEventType.Press -> hits.overControl = true
                PointerEventType.Exit -> hits.overControl = false
            }
        }
    }
}

/**
 * The whole title bar. The JetBrains Runtime treats a window with mouse listeners (every Compose
 * window) as client area unless told otherwise for each mouse event, so every event over the bar is
 * reported: a control, or the bar itself, which the system drags. The Main pass reaches the
 * controls first, so [hits] is current when this runs.
 */
fun Modifier.titleBarArea(config: TitleBarConfig, hits: TitleBarHits): Modifier = pointerInput(config, hits) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Main)
            config.onControl(hits.overControl)
        }
    }
}

/**
 * The numbers of untitled documents, across every window while the app runs, so two windows' new documents are told
 * apart. Taken on the main thread only, which every window's app runs on.
 */
internal object UntitledNumbers {
    private var last = 0
    fun next(): Int = ++last
}

/**
 * Untitled document [n]'s name in the interface language: the translation of `Document1`, which the WordCraft catalogs
 * already have, with [n] in place of its number.
 */
internal fun untitledName(n: Int): String {
    val one = tr("Document1")
    return one.removeSuffix("1").takeIf { it != one }?.let { "$it$n" } ?: if (n == 1) one else "$one ($n)"
}

/**
 * The text in the title bar: the document's file name, or for a document with no file its [untitled] number (Document1,
 * Document2…; Untitled when it has none), a mark when it has unsaved changes, and the app.
 */
internal fun windowTitle(path: String?, unsaved: Boolean, untitled: Int? = null): String {
    val name = path?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() }
        ?: untitled?.let(::untitledName) ?: tr("Untitled")
    return (if (unsaved) "● " else "") + "$name — $APP_NAME"
}
