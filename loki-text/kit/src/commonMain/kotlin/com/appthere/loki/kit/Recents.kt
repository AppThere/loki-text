package com.appthere.loki.kit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** A document that was opened lately: where it is and when it was last opened. */
data class RecentDocument(val path: String, val openedAt: Long, val uri: String? = null) {
    /** What identifies the document: where it came from when that is not a file path, else the path. */
    val key: String get() = uri ?: path

    /** The file's name, as the start screen lists it. */
    val name: String get() = path.substringAfterLast('/').substringAfterLast('\\').ifBlank { path }
    /** The folder it is in, for telling apart two files of the same name. */
    val folder: String get() = if (uri != null) "" else path.lastIndexOfAny(charArrayOf('/', '\\')).let { if (it < 0) "" else path.substring(0, it) }
}

/** This list with [path] first (once, whatever it was before), at most [max] long. */
fun List<RecentDocument>.withRecent(path: String, at: Long, uri: String? = null, max: Int): List<RecentDocument> {
    val r = RecentDocument(path, at, uri)
    return (listOf(r) + filter { it.key != r.key }).take(max)
}

/** This list without [r]. */
fun List<RecentDocument>.withoutRecent(r: RecentDocument): List<RecentDocument> = filter { it.key != r.key }

/** The list as the settings file keeps it. */
fun recentsToJson(recents: List<RecentDocument>): JsonArray = buildJsonArray {
    for (r in recents) add(buildJsonObject { put("path", r.path); put("openedAt", r.openedAt); r.uri?.let { put("uri", it) } })
}

/** The list from the settings file; entries that can't be read are dropped, then repeats, then all past [max]. */
fun parseRecents(e: JsonElement?, max: Int): List<RecentDocument> =
    (e as? JsonArray).orEmpty().mapNotNull { item ->
        val r = item as? JsonObject ?: return@mapNotNull null
        val path = (r["path"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        RecentDocument(
            path, r["openedAt"]?.jsonPrimitive?.longOrNull ?: 0L,
            (r["uri"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() },
        )
    }.distinctBy { it.key }.take(max)

private const val MILLIS_PER_DAY = 86_400_000L

/** Months and years as the start screen counts them: 30 and 365 days. */
private const val DAYS_PER_MONTH = 30
private const val DAYS_PER_YEAR = 365

/** A recent document's age as the start screen words it: "Today", "Yesterday", "3 days ago", or "" when it has no date. */
fun ageLabel(openedAt: Long, now: Long): String {
    if (openedAt <= 0L) return ""
    val days = ((now - openedAt) / MILLIS_PER_DAY).toInt()
    return when {
        days < 1 -> tr("Today")
        days == 1 -> tr("Yesterday")
        // craft-i18n words these for its other apps in the same English, so a catalog row copied for this one fits.
        days < DAYS_PER_MONTH -> trn(days, "{n} day ago", "{n} days ago")
        days < DAYS_PER_YEAR -> trn(days / DAYS_PER_MONTH, "{n} month ago", "{n} months ago")
        else -> trn(days / DAYS_PER_YEAR, "{n} year ago", "{n} years ago")
    }
}
