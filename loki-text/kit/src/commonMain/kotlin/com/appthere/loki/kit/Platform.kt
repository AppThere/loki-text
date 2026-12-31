package com.appthere.loki.kit

internal const val MILLIS_PER_SECOND = 1000

/** Milliseconds since 1970. */
expect fun nowMillis(): Long

/** True on Android and iOS, false on the desktop. */
expect val platformIsTouch: Boolean

/**
 * True when the window is used with fingers and a pen (Android, iOS): the art workspace then shows
 * a compact top bar and a menu sheet instead of the desktop's text menu bar, and bigger targets.
 * The platform's answer; the screenshot harness may set it to draw the touch layout on a desktop.
 */
var isTouchPlatform: Boolean = platformIsTouch

/**
 * An Apple keyboard (a Mac, or an iPad with one): Option with a letter, digit or symbol types a character, and Control
 * is a key of its own beside Command. Elsewhere Ctrl is the command key and Alt on its own types
 * nothing (for Ctrl with Alt see [ctrlAltTypes]).
 */
expect val appleKeys: Boolean

/** Does AltGr arrive as Ctrl+Alt, so that a press with both may be typing a character? It does on Windows. */
expect val ctrlAltTypes: Boolean
