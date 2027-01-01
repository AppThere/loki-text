package com.appthere.loki.text

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import com.appthere.loki.kit.tr
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** How long a mouse or pen rests before the tip on a tracked change shows, milliseconds. */
internal const val CHANGE_TIP_DELAY_MS = 500L

/** The hover tip on a tracked change (#106): on page [page], at [at] (page pixels), its [lines]. */
internal class ChangeTip(val page: Int, val at: Offset, val lines: List<String>)

private fun JsonElement?.str() = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

/**
 * The tip on a tracked change for a window: the one [shown], and the wait before the next. [ask] is `loki.changeAt`
 * with a page point, answered with the engine held.
 */
internal class ChangeTips(private val scope: CoroutineScope, private val ask: suspend (JsonObject) -> JsonElement?) {
    var shown by mutableStateOf<ChangeTip?>(null)
        private set
    private var wait: Job? = null

    /** The pointer moved, pressed or left: the tip goes, and so does any wait. */
    fun hide() {
        wait?.cancel()
        shown = null
    }

    /** The document or view changed: a shown tip goes; a wait goes on, and asks about what is there then. */
    fun clearShown() {
        shown = null
    }

    /** A mouse or pen came to rest at [at] (page pixels) on page [page]: after a moment, its tip, if it is on a change. */
    fun restAt(page: Int, at: Offset, pxPerPt: Float) {
        hide()
        val point = buildJsonObject { put("page", page); put("x", at.x / pxPerPt); put("y", at.y / pxPerPt) }
        wait = scope.launch {
            delay(CHANGE_TIP_DELAY_MS)
            shown = changeTipLines(ask(point))?.let { ChangeTip(page, at, it) }
        }
    }
}

/**
 * Watches a page's pointer for [tips] (#106): only watched, never taken, so taps, drags and selection are untouched.
 * Touch has no hover and asks nothing.
 */
internal fun Modifier.changeTipsOnHover(tips: ChangeTips, page: Int, pxPerPt: Float): Modifier = pointerInput(page, pxPerPt) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent()
            val c = e.changes.firstOrNull() ?: continue
            tips.hide()
            val moved = e.type == PointerEventType.Move || e.type == PointerEventType.Enter
            if (moved && c.type != PointerType.Touch && !c.pressed) tips.restAt(page, c.position, pxPerPt)
        }
    }
}

/**
 * The tip's lines from `loki.changeAt`'s answer: the change's kind in words, its author ("Author" when the file names
 * none, as the balloons do) and its time (`when`, in local time, read as the desktop reads it; else the time as written;
 * left out when there is none).
 * Null when no change is under the point.
 */
internal fun changeTipLines(answer: JsonElement?): List<String>? {
    val o = answer as? JsonObject ?: return null
    val kind = when (o["kind"].str()) {
        "inserted" -> tr("Inserted")
        "deleted" -> tr("Deleted")
        "movedTo" -> tr("Moved to")
        "movedFrom" -> tr("Moved from")
        "formatted" -> tr("Formatted")
        else -> return null
    }
    val author = o["author"].str()?.takeIf { it.isNotBlank() } ?: tr("Author")
    val time = listOf("when", "date").firstNotNullOfOrNull { k -> o[k].str()?.takeIf { it.isNotBlank() } }
    return listOfNotNull(kind, author, time)
}

/** The tip, just below and right of the pointer, in the theme's inverse colours, as a tooltip is drawn. */
@Composable
internal fun ChangeTipPopup(tip: ChangeTip) {
    // Below and right of the pointer, clear of it, so the pointer never rests on the tip itself.
    val (dx, dy) = with(LocalDensity.current) { 12.dp.roundToPx() to 20.dp.roundToPx() }
    Popup(offset = IntOffset(tip.at.x.toInt() + dx, tip.at.y.toInt() + dy)) {
        Surface(color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface, shape = MaterialTheme.shapes.small) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                for (line in tip.lines) Text(line, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
