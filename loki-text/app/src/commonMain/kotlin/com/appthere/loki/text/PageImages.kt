package com.appthere.loki.text

import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.ImageBitmap
import com.appthere.loki.text.engine.Engine
import com.appthere.loki.text.engine.PageSize
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.appthere.loki.kit.rgbaToImageBitmap

/** The most memory the strips drawn ahead of the scroll may bring the bitmaps to (RGBA, 4 bytes a pixel). */
internal const val PAGE_BYTES_BUDGET = 160L * 1024 * 1024

/** What is assumed to show before a page area has said: a tall screen's worth. */
private const val FIRST_SCREEN_ROWS = 2400

/**
 * The document's pages as the page areas show them: every page's size, and the strips drawn so far, all at
 * [scale] pixels a point. [generation] moves with each picture published, and [layoutId] is the engine's layout it shows:
 * strips are only added while the engine still has that one. [firstPt] is the first page's size in points.
 */
internal class DrawnPages(
    val sizes: List<PagePx>, val strips: Map<Strip, ImageBitmap>, val scale: Float, val generation: Int,
    val layoutId: Long, val firstPt: PageSize?,
) {
    fun with(strips: Map<Strip, ImageBitmap>) = DrawnPages(sizes, strips, scale, generation, layoutId, firstPt)

    companion object { val NONE = DrawnPages(emptyList(), emptyMap(), 1f, 0, 0, null) }
}

/** The strips to have drawn for [panes]; the pages are [gap] pixels apart, and a pane's window counts from the first page's top. */
private fun wantedStrips(sizes: List<PagePx>, panes: Collection<PaneWindow>, gap: Int, budget: Long = PAGE_BYTES_BUDGET): List<Strip> =
    PageStrips(sizes, 0, gap).stripsToDraw(panes.toList(), budget)

private fun Engine.drawStrip(strip: Strip, scale: Float): ImageBitmap? =
    renderStrip(strip.page, scale, strip.top, strip.rows)?.let { rgbaToImageBitmap(it.width, it.height, it.rgba) }

/**
 * The layout as it is now, with the strips [panes] show already drawn: no more, so typing isn't kept waiting for what is
 * off screen ([drawStripsInView] draws ahead afterwards). Call with the engine held, off the UI thread.
 */
internal fun Engine.drawPages(scale: Float, panes: List<PaneWindow>, gap: Int, generation: Int): DrawnPages {
    // Rounded in Float, as the engine does, so a placeholder is exactly the size of its strips.
    val points = pageSizes()
    val sizes = points.map { PagePx(ceil(it.width * scale).toInt(), ceil(it.height * scale).toInt()) }
    val wanted = wantedStrips(sizes, panes.ifEmpty { listOf(PaneWindow(0, FIRST_SCREEN_ROWS)) }, gap, budget = 0)
    val strips = wanted.mapNotNull { s -> drawStrip(s, scale)?.let { s to it } }.toMap()
    return DrawnPages(sizes, strips, scale, generation, layoutId(), points.firstOrNull())
}

/** The picture of the pages as it is now ([pages]), how to [publish] a new one, and what the [panes] show of it [gap] pixels apart. */
internal class ShownPages(
    val pages: () -> DrawnPages,
    val publish: (DrawnPages) -> Unit,
    val panes: () -> List<PaneWindow>,
    val gap: () -> Int,
)

/** What drawing strips tells the app. */
internal class StripNews(
    /** The engine has laid the document out again since the pages were published: a new picture is needed. */
    val outdated: () -> Unit,
    /** A strip couldn't be drawn, so part of a page is blank; the argument says why, when the engine did. */
    val drawFailed: (Throwable?) -> Unit,
)

/**
 * Keeps what the panes show drawn as they scroll, until cancelled. One strip at a time, looking again after each, so a
 * scroll under way never throws drawing away, and an edit waits for one strip at most.
 */
internal suspend fun drawStripsInView(engine: Engine, engineLock: Mutex, shown: ShownPages, news: StripNews) {
    val drawer = StripDrawer(engine, engineLock, shown, news)
    snapshotFlow { Triple(shown.pages().generation, shown.panes(), shown.gap()) }.conflate().collect {
        while (drawer.drawNext()) continue
    }
}

/** Draws the strips the panes show, one at a time, for [drawStripsInView]. */
private class StripDrawer(
    private val engine: Engine,
    private val engineLock: Mutex,
    private val shown: ShownPages,
    private val news: StripNews,
) {
    // A strip the engine can't draw is left blank, not asked for again until there is a new picture of the pages.
    private val failed = HashSet<Strip>()
    private var failedIn = shown.pages().generation

    /** Draws the next strip the panes want; false when there is nothing to draw now, or the pages changed under it. */
    suspend fun drawNext(): Boolean {
        val now = shown.pages()
        if (now.generation != failedIn) { failed.clear(); failedIn = now.generation }
        val next = nextWanted(now) ?: return false
        val drawn = draw(now, next)
        val after = shown.pages()
        return after.generation == now.generation && keep(after, next, drawn)
    }

    /** Lets go of strips the panes no longer show; the first one they want that isn't drawn yet. */
    private fun nextWanted(now: DrawnPages): Strip? {
        val windows = shown.panes()
        if (windows.isEmpty()) return null
        val wanted = wantedStrips(now.sizes, windows, shown.gap())
        val keep = wanted.toHashSet()
        if (now.strips.keys.any { it !in keep }) shown.publish(now.with(now.strips.filterKeys { it in keep }))
        return wanted.firstOrNull { it !in shown.pages().strips && it !in failed }
    }

    private suspend fun draw(now: DrawnPages, next: Strip): DrawnStrip {
        var stale = false
        var failure: Throwable? = null
        val bitmap = engineLock.withLock {
            // A new picture may have been published while waiting for the engine.
            if (shown.pages().generation != now.generation) null
            else withContext(Dispatchers.Default) {
                runCatching {
                    // An edit not yet published has already laid the document out again: its rows are not these pages'.
                    if (engine.layoutId() != now.layoutId) { stale = true; null } else engine.drawStrip(next, now.scale)
                }.getOrElse { failure = it; null }
            }
        }
        return DrawnStrip(bitmap, stale, failure)
    }

    /** Publishes [drawn] on [after], or notes that it failed; false when the pages are out of date. */
    private fun keep(after: DrawnPages, next: Strip, drawn: DrawnStrip): Boolean {
        // Usually a redraw is already on its way; asking covers a change that nothing else announced.
        if (drawn.stale) { news.outdated(); return false }
        val bitmap = drawn.bitmap
        if (bitmap == null) {
            failed.add(next)
            news.drawFailed(drawn.failure)
        } else shown.publish(after.with(after.strips + (next to bitmap)))
        return true
    }
}

/** What drawing one strip gave: its picture, or why there is none. */
private class DrawnStrip(val bitmap: ImageBitmap?, val stale: Boolean, val failure: Throwable?)

/**
 * One page's place in the page area: [size] pixels, with the [strips] drawn so far at their rows. The size is reported
 * by the layout rather than set with a size modifier: a reflowing view's one page can be taller than Compose can say
 * in `Constraints` (262,143 pixels), and asking for it that way throws.
 */
@Composable
internal fun PagePlace(size: PagePx, strips: List<Pair<Strip, ImageBitmap>>, number: Int, filter: ColorFilter?, modifier: Modifier) {
    val density = LocalDensity.current
    Layout(
        content = {
            for ((strip, image) in strips) key(strip.index) {
                Image(
                    image, contentDescription = null, colorFilter = filter,
                    modifier = Modifier.layoutId(strip.top)
                        .size(with(density) { image.width.toDp() }, with(density) { image.height.toDp() })
                        .testTag("page-strip:$number:${strip.index}"),
                )
            }
        },
        modifier = modifier,
    ) { measurables, _ ->
        val placed = measurables.map { (it.layoutId as Int) to it.measure(Constraints()) }
        layout(size.w, size.h) { for ((top, strip) in placed) strip.place(0, top) }
    }
}
