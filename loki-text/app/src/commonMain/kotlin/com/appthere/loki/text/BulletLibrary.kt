package com.appthere.loki.text

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.appthere.loki.kit.MenuChoice
import com.appthere.loki.kit.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The Bullets menu's own bullets, which are always there: a glyph is the `kind` `para.bullets` takes. */
val BULLET_GLYPHS = listOf("•", "○", "▪", "◆", "➢", "✓", "–")

/** How many of the person's own bullets the library keeps; one more drops the oldest. */
internal const val MAX_OWN_BULLETS = 12

/** Whether [symbol] is one character `para.defineBullet` takes, and not one of [BULLET_GLYPHS]. */
private fun isOwnBullet(symbol: String) = firstSymbol(symbol) == symbol && !symbol[0].isISOControl() && symbol !in BULLET_GLYPHS

/** These own bullets with [symbol] first, once; unchanged when the library has it built in. */
internal fun List<String>.withBullet(symbol: String): List<String> =
    if (isOwnBullet(symbol)) (listOf(symbol) + (this - symbol)).take(MAX_OWN_BULLETS) else this

/** The own bullets in a settings file; what is no bullet, and repeats, are dropped. */
internal fun parseBullets(saved: JsonElement?): List<String> = (saved as? JsonArray).orEmpty()
    .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
    .filter { isOwnBullet(it) }.distinct().take(MAX_OWN_BULLETS)

/** The bullets made with Define New Bullet, newest first: in every window's Bullets menu, and kept in the settings file. */
object BulletLibrary {
    var own by mutableStateOf(AppSettings.value.bullets)
        private set

    fun add(symbol: String) {
        own = own.withBullet(symbol)
        AppSettings.update { it.copy(bullets = own) }
    }
}

/** The Bullets menu: the [own] bullets, the built-in ones, and what else a bulleted list can have done at [listLevel]. */
internal fun bulletChoices(own: List<String>, listLevel: Int?): List<MenuChoice> =
    listOf(MenuChoice(tr("Bullet Library"))) +
        // As the dialog does it: `para.bullets` gives only the first level the character, whatever level the caret is at.
        own.mapNotNull { s -> bulletParams(s)?.let { MenuChoice(s, "para.defineBullet", it) } } +
        BULLET_GLYPHS.map { MenuChoice(it, "para.bullets", buildJsonObject { put("kind", it) }) } +
        MenuChoice(tr("None"), "para.bullets", buildJsonObject { put("off", true) }) +
        listLevelChoice(listLevel) +
        MenuChoice(tr("Define New Bullet…"), "para.defineBullet")
