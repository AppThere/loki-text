package com.appthere.loki.text

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.appthere.loki.kit.KeptSettings
import com.appthere.loki.kit.RecentDocument
import com.appthere.loki.kit.SettingsStore
import com.appthere.loki.kit.UI_SIZES
import com.appthere.loki.kit.parseRecents
import com.appthere.loki.kit.recentsToJson
import com.appthere.loki.kit.withRecent
import com.appthere.loki.kit.withoutRecent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Where this app's settings are kept: the platform's settings file, or the user defaults on iOS. */
expect val settingsStore: SettingsStore

/** A folder the app owns and keeps between runs (the one the settings file is in), or null when there is none yet. */
expect fun profileDir(): String?

/**
 * Where the document open at [path] really lives, when that is not a file path (Android: the content URI the user picked,
 * which [path] is a copy of); null when the path is the document.
 */
expect fun documentSource(path: String): String?

/** Whether [r] can still be opened: its file is there, or the system still lets the app read where it came from. */
expect fun recentAvailable(r: RecentDocument): Boolean

/** A path the engine can open for [r] (on Android a fresh copy of the document, so edits made elsewhere show), or null when it can't be had. */
expect fun materializeRecent(r: RecentDocument): String?

/** Milliseconds since 1970. */
expect fun nowMillis(): Long

/**
 * What the app keeps between launches: the interface theme, the screen paper colour, the recent documents, how
 * documents are shown, and the person's key changes and ribbon layout (as the engine reports them; null while they
 * have changed nothing).
 */
data class Settings(
    val theme: String = "system",
    val paperColor: String? = null,
    val recents: List<RecentDocument> = emptyList(),
    val keys: JsonArray? = null,
    val ribbon: JsonObject? = null,
    /** Interface size: how much larger the controls are drawn than the screen's own size (1 = as the system draws them). */
    val uiScale: Float = 1f,
    /** Interface language: "auto" (the system's) or a catalog's code. */
    val language: String = "auto",
    /** The view mode, zoom, ruler, panes and the like as last chosen; null while nothing was. */
    val view: KeptView? = null,
    /** The ribbon shows only its tab bar, leaving more of the screen to the page. */
    val ribbonCollapsed: Boolean = false,
) {
    /** These settings with [path] first in the recent list (once, whatever it was before). */
    fun withRecent(path: String, at: Long, uri: String? = null): Settings {
        return copy(recents = recents.withRecent(path, at, uri, MAX_RECENTS))
    }

    /** These settings without [r] in the recent list. */
    fun withoutRecent(r: RecentDocument): Settings = copy(recents = recents.withoutRecent(r))

    fun toJson(): String = buildJsonObject {
        put("theme", theme)
        paperColor?.let { put("paperColor", it) }
        put("recents", recentsToJson(recents))
        keys?.let { put("keys", it) }
        ribbon?.let { put("ribbon", it) }
        if (uiScale != 1f) put("uiScale", uiScale)
        if (language != "auto") put("language", language)
        view?.let { put("view", it.toJson()) }
        if (ribbonCollapsed) put("ribbonCollapsed", true)
    }.toString()

    companion object {
        const val MAX_RECENTS = 20

        /** Settings from [text]; anything unreadable or out of range falls back to the default, so a damaged file never stops the app. */
        fun parse(text: String?): Settings {
            val o = runCatching { Json.parseToJsonElement(text ?: return Settings()) as? JsonObject }.getOrNull() ?: return Settings()
            fun str(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            val recents = parseRecents(o["recents"], MAX_RECENTS)
            return Settings(
                theme = str("theme")?.takeIf { it in setOf("system", "light", "dark") } ?: "system",
                // The name `view.paperColor` answered with: one with no tint is nothing to keep.
                paperColor = str("paperColor")?.takeIf { paperTint(it) != null },
                recents = recents,
                keys = o["keys"] as? JsonArray,
                ribbon = o["ribbon"] as? JsonObject,
                view = KeptView.parse(o["view"]),
                ribbonCollapsed = (o["ribbonCollapsed"] as? JsonPrimitive)?.let { !it.isString && it.content == "true" } == true,
                language = str("language")?.takeIf { it.matches(Regex("auto|[a-z]{2,3}(-[a-z0-9]{2,8})?")) } ?: "auto",
                uiScale = (o["uiScale"] as? JsonPrimitive)?.content?.toFloatOrNull()?.takeIf { s -> UI_SIZES.any { it.second == s } } ?: 1f,
            )
        }
    }
}

/** The settings of this run, shared by every window: changing them writes them to [settingsStore]. */
object AppSettings : KeptSettings<Settings>(settingsStore, { Settings.parse(it) }, { it.toJson() })

/** Whether every window's ribbon is down to its tab bar, kept in the settings file. */
object RibbonCollapse {
    var collapsed by androidx.compose.runtime.mutableStateOf(AppSettings.value.ribbonCollapsed)
        private set

    fun set(on: Boolean) {
        collapsed = on
        AppSettings.update { it.copy(ribbonCollapsed = on) }
    }
}

/** The interface size every window draws at, kept in the settings file; changing it redraws them all. */
object UiSize {
    var scale by androidx.compose.runtime.mutableStateOf(AppSettings.value.uiScale)
        private set

    fun set(name: String) {
        val s = UI_SIZES.firstOrNull { it.first == name }?.second ?: return
        scale = s
        AppSettings.update { it.copy(uiScale = s) }
    }

    /** The name of the size now ("normal" when the file holds none of ours). */
    val name: String get() = UI_SIZES.firstOrNull { it.second == scale }?.first ?: "normal"
}
