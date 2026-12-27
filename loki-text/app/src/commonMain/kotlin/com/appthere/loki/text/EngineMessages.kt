package com.appthere.loki.text

import com.appthere.loki.kit.trf

private val UNREADABLE = Regex("(.*): not a document WordCraft can open \\((.*)\\)", RegexOption.DOT_MATCHES_ALL)
private val UNREADABLE_OR_TEXT = Regex("(.*): not a document or text file WordCraft can open", RegexOption.DOT_MATCHES_ALL)

/**
 * What the engine said when a command failed, as this app says it (#144). The engine is WordCraft's and speaks for
 * WordCraft, in English, starting where it likes. The common failure, a file that can't be opened, is the app's own
 * translated sentence; any other message keeps the engine's words with this app's name for WordCraft's, and
 * starts as a sentence does.
 */
fun engineMessage(said: String, app: String = APP_NAME): String {
    UNREADABLE.matchEntire(said)?.groupValues?.let { (_, name, why) ->
        return trf("{app} can't open {name}: it isn't a document it can read ({why})", "app" to app, "name" to name, "why" to why)
    }
    UNREADABLE_OR_TEXT.matchEntire(said)?.groupValues?.let { (_, name) ->
        return trf("{app} can't open {name}: it isn't a document or a text file it can read", "app" to app, "name" to name)
    }
    return namingTheApp(said, app).replaceFirstChar { it.uppercase() }
}

/** [said] with this app's name for WordCraft's, its first letter as it was: a reason shown after a command's name. */
fun namingTheApp(said: String, app: String = APP_NAME): String = said.replace("WordCraft", app)
