@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.appthere.loki.text

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.tr
import com.appthere.loki.kit.trf
import com.appthere.loki.kit.rgbaToImageBitmap
import com.appthere.loki.text.engine.Engine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** A template a new document can start from: one the engine carries, or a `.dotx`/`.dotm` file. */
internal sealed interface TemplateChoice {
    val label: String

    /** A built-in template, by the id `file.new` takes. */
    data class Builtin(val id: String, override val label: String) : TemplateChoice

    /** A template file: a personal one from the templates folder, or one the user browsed to. [modified] is when it last changed, as the engine's listing says it (blank when it doesn't). */
    data class File(val path: String, override val label: String, val category: String = "", val modified: String = "") : TemplateChoice
}

/** The built-in templates in the gallery's order (the same list, labels and ids as the desktop front end's). */
internal val BUILTIN_TEMPLATES: List<TemplateChoice.Builtin> = listOf(
    TemplateChoice.Builtin("blank", "Blank document"),
    TemplateChoice.Builtin("sample", "Studio handbook (sample)"),
    TemplateChoice.Builtin("letter", "Letter"),
    TemplateChoice.Builtin("resume", "Résumé"),
    TemplateChoice.Builtin("report", "Report"),
)

/** The `file.new` / `file.newFromTemplate` call that makes a document from [t]. */
internal fun TemplateChoice.command(): Pair<String, JsonObject> = when (this) {
    is TemplateChoice.Builtin -> "file.new" to buildJsonObject { put("template", id) }
    is TemplateChoice.File -> "file.newFromTemplate" to buildJsonObject { put("path", path); put("replaceBlank", true) }
}

/**
 * A window opened for a template is told so by its "path": this prefix and then a built-in template's id,
 * or `file:` and a template file's path. (A window takes a path to open; this is how it is asked for a template instead.)
 */
internal const val TEMPLATE_REQUEST = "template:"

internal fun TemplateChoice.asRequest(): String = TEMPLATE_REQUEST + when (this) {
    is TemplateChoice.Builtin -> id
    is TemplateChoice.File -> "file:$path"
}

/** The template a window's start request names, or null when [request] is an ordinary path (or nothing). */
internal fun templateOfRequest(request: String?): TemplateChoice? {
    val rest = request?.takeIf { it.startsWith(TEMPLATE_REQUEST) }?.removePrefix(TEMPLATE_REQUEST) ?: return null
    if (rest.startsWith("file:")) {
        val path = rest.removePrefix("file:")
        return TemplateChoice.File(path, path.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.'))
    }
    return BUILTIN_TEMPLATES.firstOrNull { it.id == rest }
}

/** The personal templates `file.listTemplates` reports, in its order (by category, then name); entries without a path are left out. */
internal fun parsePersonalTemplates(result: JsonElement?): List<TemplateChoice.File> =
    ((result as? JsonObject)?.get("templates") as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        fun str(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
        val path = str("path") ?: return@mapNotNull null
        TemplateChoice.File(path, str("title") ?: str("label") ?: path.substringAfterLast('/'), str("category").orEmpty(), str("modified").orEmpty())
    }

/** The templates whose label or category contains [query], ignoring case; all of them for a blank query. */
internal fun <T : TemplateChoice> filterTemplates(all: List<T>, query: String): List<T> {
    val q = query.trim().lowercase()
    // A built-in template is found by the name it is shown under, too.
    fun TemplateChoice.names() = if (this is TemplateChoice.Builtin) listOf(label, tr(label)) else listOf(label)
    return if (q.isEmpty()) all else all.filter { t -> t.names().any { it.lowercase().contains(q) } || ((t as? TemplateChoice.File)?.category?.lowercase()?.contains(q) == true) }
}

/** First-page pictures of the built-in templates, drawn once per run in a session of their own so no open document is touched. */
internal object TemplateThumbnails {
    private val pictures = HashMap<String, ImageBitmap>()
    private val lock = Mutex()

    /** The picture of each built-in template that could be drawn; templates that fail are simply missing. */
    suspend fun load(): Map<String, ImageBitmap> = withContext(Dispatchers.Default) {
        if (pictures.size >= BUILTIN_TEMPLATES.size) return@withContext pictures.toMap()
        runCatching {
            val engine = Engine()
            try {
                installDocumentFonts(engine, lock, force = true)
                for (t in BUILTIN_TEMPLATES) {
                    if (t.id in pictures) continue
                    runCatching {
                        engine.execute("file.new", buildJsonObject { put("template", t.id) })
                        engine.renderPage(0, THUMBNAIL_SCALE)?.let { pictures[t.id] = rgbaToImageBitmap(it.width, it.height, it.rgba) }
                    }.onFailure { println("template ${t.id} not drawn: ${it.message}") }
                }
            } finally {
                engine.close()
            }
        }.onFailure { println("template thumbnails not drawn: ${it.message}") }
        pictures.toMap()
    }
}

/**
 * First-page pictures of the personal templates, drawn as the built-in ones are. Each is kept until its file
 * changes or it leaves the list.
 */
internal object PersonalTemplatePictures {
    /** The most templates drawn, to bound the time and memory a large folder takes; the rest keep a blank sheet. */
    private const val MAX_PICTURES = 100

    private class Picture(val modified: String, val image: ImageBitmap)

    private val drawn = HashMap<String, Picture>()
    private val lock = Mutex()

    /**
     * The picture of each of [templates] that could be drawn, by path; a template that can't be read is simply
     * missing, and tried again next time. [onPictures] is told what there is so far, as each one is drawn.
     */
    suspend fun load(templates: List<TemplateChoice.File>, onPictures: (Map<String, ImageBitmap>) -> Unit = {}): Map<String, ImageBitmap> =
        withContext(Dispatchers.Default) {
            lock.withLock {
                val wanted = templates.take(MAX_PICTURES)
                val modifiedByPath = wanted.associate { it.path to it.modified }
                // A file with no time of change can't be known to be the same, so it is drawn again.
                drawn.entries.retainAll { (path, picture) -> picture.modified.isNotEmpty() && modifiedByPath[path] == picture.modified }
                fun pictures() = drawn.mapValues { it.value.image }
                onPictures(pictures())
                val missing = wanted.filter { it.path !in drawn }
                if (missing.isNotEmpty()) {
                    runCatching { Engine() }.onFailure { println("template pictures not drawn: ${it.message}") }.getOrNull()?.use { engine ->
                        installDocumentFonts(engine, Mutex(), force = true)
                        for (t in missing) {
                            ensureActive()
                            runCatching {
                                val (id, params) = t.command()
                                engine.execute(id, params)
                                try {
                                    engine.renderPage(0, THUMBNAIL_SCALE)?.let {
                                        drawn[t.path] = Picture(t.modified, rgbaToImageBitmap(it.width, it.height, it.rgba))
                                    }
                                } finally {
                                    // The session holds one template at a time.
                                    engine.execute("file.closeDocument", buildJsonObject { put("force", true) })
                                }
                            }.onFailure { println("template ${t.path} not drawn: ${it.message}") }
                            onPictures(pictures())
                        }
                    }
                }
                pictures()
            }
        }
}

/** Pixels per point of a template's picture. */
private const val THUMBNAIL_SCALE = 0.4f

/** The test tag of the picture on the card of the personal template at [path]. */
internal fun templatePictureTag(path: String): String = "template-picture:$path"

/**
 * The templates to start a document from: the built-in ones and the user's personal templates (by
 * category), each with a picture of its first page, and a way to browse to any other template file. Used on the start
 * screen (inline) and from File › New from Template (in a dialog).
 */
@Composable
internal fun TemplateGallery(
    personal: List<TemplateChoice.File>,
    onChoose: (TemplateChoice) -> Unit,
    onBrowse: () -> Unit,
    modifier: Modifier = Modifier,
    /** The built-in templates to show; the start screen shows a few and leaves the rest to the full gallery. */
    limit: Int = BUILTIN_TEMPLATES.size,
    onMore: (() -> Unit)? = null,
    query: String = "",
) {
    var thumbs by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    // The first launch draws these while the main session installs the document fonts; a template that missed is tried again.
    LaunchedEffect(Unit) {
        repeat(4) {
            thumbs = TemplateThumbnails.load()
            if (thumbs.size >= BUILTIN_TEMPLATES.size) return@LaunchedEffect
            kotlinx.coroutines.delay(1500)
        }
    }
    val builtin = filterTemplates(BUILTIN_TEMPLATES, query).take(limit)
    val mine = filterTemplates(personal, query)
    // The start screen shows only a few built-ins, and no personal templates.
    val showPersonal = limit >= BUILTIN_TEMPLATES.size
    var personalThumbs by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    // Drawn from the whole list, so that searching doesn't let pictures go.
    LaunchedEffect(personal, showPersonal) {
        if (showPersonal && personal.isNotEmpty()) PersonalTemplatePictures.load(personal) { personalThumbs = it }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (t in builtin) TemplateCard(tr(t.label), thumbs[t.id]) { onChoose(t) }
        }
        if (builtin.isEmpty() && mine.isEmpty()) {
            Text(trf("No templates match “{query}”.", "query" to query.trim()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBrowse) { Text(tr("Browse for a template…")) }
            if (onMore != null) TextButton(onClick = onMore) { Text(tr("More templates")) }
        }
        if (mine.isNotEmpty() && showPersonal) {
            Text(tr("Personal"), style = MaterialTheme.typography.titleSmall)
            for ((category, group) in mine.groupBy { it.category }) {
                if (category.isNotEmpty()) Text(category, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (t in group) TemplateCard(t.label, personalThumbs[t.path], Modifier.testTag(templatePictureTag(t.path))) { onChoose(t) }
                }
            }
        }
    }
}

/** One template: its first page (or a blank sheet while it is drawn, or when it can't be), and its name. */
@Composable
private fun TemplateCard(label: String, picture: ImageBitmap?, pictureModifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        Modifier.width(120.dp).clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(4.dp)
            .semantics { contentDescription = trf("New document from the {name} template", "name" to label) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(17f / 22f).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            if (picture != null) Image(picture, contentDescription = null, contentScale = ContentScale.Fit, modifier = pictureModifier.fillMaxWidth())
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** File › New from Template: the whole gallery with a search box, over the document. */
@Composable
internal fun TemplateGalleryDialog(
    personal: List<TemplateChoice.File>,
    onChoose: (TemplateChoice) -> Unit,
    onBrowse: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("New from template")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                androidx.compose.material3.OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, label = { Text(tr("Search templates")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                TemplateGallery(personal, onChoose, onBrowse, query = query)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}
