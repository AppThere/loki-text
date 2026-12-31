package com.appthere.loki.text

import com.appthere.loki.kit.TranslationSource
import com.appthere.loki.text.engine.Engine
import com.appthere.loki.text.engine.pluralRule
import com.appthere.loki.text.res.Res

/**
 * Loki Text's interface catalogs for the kit's translation system: craft-i18n's shared rows and WordCraft's own, copied
 * into the resources at build time (`copyI18n` in build.gradle.kts). Plural rules are asked of an engine of its own,
 * since the language is loaded outside any document's window.
 */
internal val LokiTextTranslations = TranslationSource(
    catalogs = listOf("common.tsv", "wordcraft.tsv"),
    read = { path -> Res.readBytes(path) },
    pluralRule = { code -> Engine().use { it.pluralRule(code) } },
)
