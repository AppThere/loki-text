package com.appthere.loki.kit

/** Where an app keeps the text of its settings between runs: a file on the desktop and Android, the user defaults on iOS. */
interface SettingsStore {
    /** The text, or null when there is none yet or it can't be read. Blocks briefly. */
    fun load(): String?

    /** Replaces the text. Failure is silent: a setting that can't be saved is only forgotten. */
    fun save(text: String)

    companion object {
        /** Keeps nothing between runs (a test, or a platform with nowhere to keep it). */
        val None: SettingsStore = object : SettingsStore {
            override fun load(): String? = null
            override fun save(text: String) {}
        }
    }
}

/**
 * An app's settings for this run, shared by every window: read from [store] when first asked for, and written back
 * whole each time [update] changes them. The app gives its own settings type, how to read it ([parse], which must take
 * any text, or null, and never throw, so that a damaged file never stops the app) and how to write it ([write]).
 */
open class KeptSettings<T : Any>(
    private val store: SettingsStore,
    private val parse: (String?) -> T,
    private val write: (T) -> String,
) {
    private var current: T? = null

    val value: T get() = current ?: parse(store.load()).also { current = it }

    fun update(change: (T) -> T) {
        val next = change(value)
        if (next == current) return
        current = next
        store.save(write(next))
    }
}

/** The interface sizes an app offers: a name and how much larger than the system's size the controls are drawn. */
val UI_SIZES: List<Pair<String, Float>> = listOf("small" to 0.85f, "normal" to 1f, "large" to 1.15f, "larger" to 1.3f)
