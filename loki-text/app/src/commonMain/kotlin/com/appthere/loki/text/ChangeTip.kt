package com.appthere.loki.text

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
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
 * The tip's lines from `loki.changeAt`'s answer: the change's kind in words, its author ("Author" when the file names
 * none, as the balloons do) and its time (UTC where the file gives it, else as written; left out when there is none).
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
    val time = (o["dateUtc"].str() ?: o["date"].str()).orEmpty().takeIf { it.isNotBlank() }?.let(::commentDate)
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
