package com.appthere.loki.text

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Who comments, tracked changes and saved files are credited to, as the person set it in File › Options: null and empty
 * for what they haven't. The engine makes initials from the name when there are none.
 */
data class UserName(val name: String? = null, val initials: String = "") {
    /** This with what [command] set, which ran with [params] and answered [result] (null when it was refused). */
    internal fun after(command: String, params: JsonObject, result: JsonElement?): UserName {
        if (result !is JsonObject) return this
        fun JsonObject.text(k: String) = (get(k) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        // The name as the engine tidied it. Its initials may be ones it made from the name, so those are as they were given.
        fun answered(k: String) = result.text(k) ?: name
        return when (command) {
            "file.setAuthor" -> copy(name = answered("name"))
            "file.options" -> copy(name = if (params.text("author") != null) answered("author") else name, initials = params.text("initials")?.trim() ?: initials)
            else -> this
        }
    }

    companion object {
        /**
         * The name while none is set. Not "Author", which a file saved without personal information credits everyone with:
         * the engine would take other people's changes in it for this person's own.
         */
        const val NOT_SET = "Loki Text User"
    }
}

/** The user name every window's engine has, kept in the settings file. Changed on the UI thread, as the other settings are. */
internal object CurrentUser {
    var value by mutableStateOf(AppSettings.value.user)
        private set

    fun set(user: UserName) {
        if (user == value) return
        value = user
        AppSettings.update { it.copy(user = user) }
    }
}

/**
 * Credits what this engine writes from here on to [user]. False when the name was refused: a document whose protection
 * goes by the name lets no one change it, so the engine keeps the one it had.
 */
internal fun Engine.applyUser(user: UserName): Boolean {
    runCatching { execute("file.options", buildJsonObject { put("initials", user.initials) }) }.onFailure { println("user initials not set: ${it.message}") }
    return runCatching { execute("file.setAuthor", buildJsonObject { put("name", user.name ?: UserName.NOT_SET) }) }.isSuccess
}
