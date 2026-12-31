package com.appthere.loki.text

import com.appthere.loki.kit.tr
import com.appthere.loki.kit.trf

private val UNREADABLE = Regex("(.*): not a document WordCraft can open \\((.*)\\)", RegexOption.DOT_MATCHES_ALL)
private val UNREADABLE_OR_TEXT = Regex(
    "(.*): (not a document or text file WordCraft can open|unsupported format `.*` \\(not a document or text file\\)|not a file|could not be read as a file)",
    RegexOption.DOT_MATCHES_ALL,
)
private val TOO_LARGE = Regex("(.*): file is larger than 2 GB", RegexOption.DOT_MATCHES_ALL)

// The engine's PASSWORD_REQUIRED and WRONG_PASSWORD, which some readers put their format's name before.
private val NEEDS_PASSWORD = Regex("(\\w+: )?this document is protected with a password")
private val WRONG_PASSWORD = Regex("(\\w+: )?the password is incorrect")

/** What the engine puts before the reason when it is asked for a command that is off: that it is, and mostly the command's id. */
private val OFF = Regex("^not available: ([a-z]\\w*(\\.\\w+)+: )?")

/** A file the system refused, by the system's own number for why. The full path before it tells it from a sentence. */
private val REFUSED_BY_SYSTEM = Regex("((?:/|\\\\\\\\|[A-Za-z]:[\\\\/]).*): [^\\n]* \\(os error (\\d+)\\)")

// A folder that refuses a safe save: the system's words, what that means, and how to save anyway.
private const val SAVE_REFUSED = ".* \\(os error \\d+\\)\\. "
private val NO_TEMPORARY_FILE = Regex("$SAVE_REFUSED.*doesn't let WordCraft create the temporary file.*")
private val NO_NEW_FILE = Regex("$SAVE_REFUSED.*WordCraft can't create files in this folder.*")
private val MAC_KEEPS_OUT = Regex("${SAVE_REFUSED}macOS may be blocking WordCraft from this folder.*")

/**
 * What the engine said when a command failed, as this app says it (#144). The engine is WordCraft's and speaks for
 * WordCraft, in English, starting where it likes. The common failures, a file that can't be opened or saved or that
 * needs a password, are the app's own translated sentences; any other message is an [engineReason], and starts as a
 * sentence does.
 */
fun engineMessage(said: String, app: String = APP_NAME): String =
    openFailure(said, app)
        ?: saveFailure(said, app)
        ?: REFUSED_BY_SYSTEM.matchEntire(said)?.groupValues?.let { (_, path, number) -> refusedBySystem(path, number.toInt(), app) }
        ?: engineReason(said.replaceFirst(OFF, ""), app).replaceFirstChar { it.uppercase() }

/** The app's own sentence for a document that can't be opened, or that needs a password; null for any other message. */
private fun openFailure(said: String, app: String): String? {
    val unreadable = UNREADABLE.matchEntire(said)?.groupValues
    val unreadableOrText = UNREADABLE_OR_TEXT.matchEntire(said)?.groupValues
    val tooLarge = TOO_LARGE.matchEntire(said)?.groupValues
    return when {
        unreadable != null -> trf("{app} can't open {name}: it isn't a document it can read ({why})", "app" to app, "name" to fileName(unreadable[1]), "why" to unreadable[2])
        unreadableOrText != null -> trf("{app} can't open {name}: it isn't a document or a text file it can read", "app" to app, "name" to fileName(unreadableOrText[1]))
        tooLarge != null -> trf("{app} can't open {name}: it is larger than 2 GB", "app" to app, "name" to fileName(tooLarge[1]))
        NEEDS_PASSWORD.matches(said) -> tr("A password is required to open this document.")
        WRONG_PASSWORD.matches(said) -> wrongPasswordMessage()
        MAC_KEEPS_OUT.matches(said) -> trf("macOS may be keeping {app} out of this folder. Allow it in System Settings › Privacy & Security › Files and Folders, or save somewhere else.", "app" to app)
        else -> null
    }
}

/** The app's own sentences for a folder that refused a save, with what to do instead; null for any other message. */
private fun saveFailure(said: String, app: String): String? {
    val refused = when {
        NO_TEMPORARY_FILE.matches(said) -> tr("This folder doesn't allow the temporary file a safe save needs, so the file already there was left unchanged.")
        NO_NEW_FILE.matches(said) -> trf("{app} can't create files in this folder.", "app" to app)
        else -> null
    } ?: return null
    val instead = if ("System Settings" in said) trf("Use Save As to save the document in another folder, or allow {app} to use this folder in System Settings › Privacy & Security › Files and Folders, then save again.", "app" to app)
        else tr("Use Save As to save the document in another folder, or get write access to this folder, then save again.")
    return "$refused $instead"
}

private fun fileName(path: String) = path.substringAfterLast('/').substringAfterLast('\\')

/** The error numbers systems give for a missing file or folder, a refusal, a full disk and a file in use. */
private val WINDOWS_GONE = setOf(2, 3)
private val WINDOWS_FORBIDDEN = setOf(5)
private val WINDOWS_FULL = setOf(112)
private val WINDOWS_IN_USE = setOf(32, 33)
private val POSIX_GONE = setOf(2)
private val POSIX_FORBIDDEN = setOf(1, 13)
private val POSIX_FULL = setOf(28)

/** The common reasons a system refuses the file at the full [path]; null for the rest. Windows numbers them its own way. */
private fun refusedBySystem(path: String, number: Int, app: String): String? {
    val windows = !path.startsWith("/")
    val (gone, forbidden, full) = if (windows) Triple(WINDOWS_GONE, WINDOWS_FORBIDDEN, WINDOWS_FULL) else Triple(POSIX_GONE, POSIX_FORBIDDEN, POSIX_FULL)
    val name = fileName(path)
    return when {
        number in gone -> trf("{app} can't find {name}. It may have been moved, renamed or deleted.", "app" to app, "name" to name)
        number in forbidden -> trf("{app} isn't allowed to use {name}. Check the permissions of the file and its folder.", "app" to app, "name" to name)
        number in full -> trf("There isn't enough free space to save {name}.", "name" to name)
        windows && number in WINDOWS_IN_USE -> trf("{name} is in use by another program. Close it there, then try again.", "name" to name)
        else -> null
    }
}

/**
 * [said] in the interface language, with this app's name for WordCraft's and its first letter as it was: why a command
 * is off, shown after its name. The engine's English is the catalogs' key, so it is looked up before the name changes.
 */
fun engineReason(said: String, app: String = APP_NAME): String = tr(said).replace("WordCraft", app)
