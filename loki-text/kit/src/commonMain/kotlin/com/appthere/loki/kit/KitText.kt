package com.appthere.loki.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * How the kit's own words (OK, Cancel, Close, field labels) reach the interface language: by default through [I18n], the
 * same table as the app's own strings ([tr]). The kit has no catalogs of its own; English is the key, and a word no
 * catalog has shows as it is.
 */
object KitText {
    var translate: (String) -> String by mutableStateOf({ s: String -> tr(s) })
}

/** [en] in the interface language the app chose. */
fun kt(en: String): String = KitText.translate(en)
