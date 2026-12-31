package com.appthere.loki.text

import androidx.compose.runtime.Stable

/** Another open window of the app, as Switch Windows and View Side by Side list it. */
data class OpenWindow(val id: Int, val title: String)

/** The app's other windows, as View › Window lists, arranges and scrolls them beside this one. */
@Stable
interface OtherWindows {
    /** The app's other open windows. */
    fun others(): List<OpenWindow>

    /** Brings window [id] to the front. */
    fun focus(id: Int)

    /** Tiles every window on the screen; returns why it can't, or null when done. */
    fun arrangeAll(): String?

    /** Puts this window and window [other] side by side ([on]), or ends it; returns why it can't, or null when done. */
    fun sideBySide(other: Int, on: Boolean): String?

    /** Scrolls the window side by side with this one with it, while Synchronous Scrolling is on. */
    fun setSyncScroll(on: Boolean)

    /** This window scrolled to [fraction] of its length; the host passes it to the window beside it when scrolling is synchronous. */
    fun scrolled(fraction: Float)

    /** Where the window beside this one asks it to scroll (a fraction of its length), or null; changes as that window scrolls. */
    val followScroll: Float?
}

/**
 * What the platform does with the app's windows, for View › Window and full screen. The desktop has several windows
 * it can move; Android has one window per document task, which the system places; [arrangeAll] and [sideBySide] say
 * why they can't when the platform doesn't let the app place windows.
 */
@Stable
interface WindowHost : OtherWindows {
    /**
     * The app draws [dark] or light under the system's bars, so a system that puts its clock and buttons over the app
     * (Android) can draw them to be read against it. A desktop window has bars of its own.
     */
    fun setDark(dark: Boolean) {}

    /** The window now holds the document at [path] (null: one with no file), to come back to if the app is ended. */
    fun setDocument(path: String?) {}

    /**
     * Closing the window now would ask first ([asks]: unsaved work, or a save on its way). A system whose Back closes
     * windows (Android) then passes Back to the app as a close request, and leaves it alone otherwise.
     */
    fun setCloseAsks(asks: Boolean) {}

    /**
     * What to call as the window loses the foreground, after which a system (Android) may end the app without warning:
     * [copy] keeps unsaved work for recovery, and returns at once. Null once the app has gone.
     */
    fun whenLeaving(copy: (() -> Unit)?) {}

    /** Puts this window in or out of full screen. */
    fun setFullScreen(on: Boolean)

    /** Brings this window to the front, as Zotero asks when it has finished with its own. */
    fun toFront() {}

    /** This window's title, as the others list it. */
    fun setTitle(title: String)
}

/** The `view.switchWindows`-like list: this window first, then the others, for the Switch Windows menu. */
internal fun windowChoices(thisTitle: String, others: List<OpenWindow>): List<Pair<Int?, String>> =
    listOf<Pair<Int?, String>>(null to thisTitle) + others.map { it.id to it.title }

/** A scroll fraction from a position in a length, kept within 0..1 (0 for nothing to scroll). */
internal fun scrollFraction(value: Int, max: Int): Float = if (max <= 0) 0f else (value.toFloat() / max).coerceIn(0f, 1f)

/**
 * The document a window starts with: the one its saved state names ([restored], empty for none) over the one it was
 * first opened with ([opened]), which it may have left since.
 */
internal fun restoredDocument(restored: String?, opened: String?): String? = if (restored != null) restored.ifEmpty { null } else opened
