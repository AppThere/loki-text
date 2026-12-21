package com.appthere.loki.text

import com.appthere.loki.kit.*

const val APP_NAME = "AppThere Loki Text"

/** Keep in step with `versionName` in app/build.gradle.kts. */
const val APP_VERSION = "0.1.0"

/** The engine's credit line, as in the WordCraft NOTICE. */
internal const val ENGINE_CREDIT = "Copyright (c) 2026 ArtCraft Team and the WordCraft contributors."

internal const val ENGINE_URL = "https://github.com/storytold/wordcraft"

/** Material this app depends on, with the license each is used under. The engine's own bundled material is in its NOTICE. */
internal val THIRD_PARTY = listOf(
    "Apache PDFBox and Commons Logging (printing on the desktop)" to "Apache License 2.0; PDFBox includes Adobe font data under Adobe's notices",
    "Lucide icons (https://lucide.dev)" to "ISC License; some icons derive from Feather, MIT License",
    "Kotlin, kotlinx.coroutines, kotlinx.serialization, Compose Multiplatform, AndroidX" to "Apache License 2.0",
    "JNA (Java Native Access)" to "used under the Apache License 2.0 (dual-licensed with LGPL 2.1 or later)",
)

/** Loki Text's About, in the person's language. */
internal fun lokiTextAbout() = AboutInfo(
    name = APP_NAME,
    version = APP_VERSION,
    engine = trf("{app} is built on WordCraft, an open-source word processing engine.", "app" to APP_NAME),
    engineCredit = ENGINE_CREDIT,
    engineUrl = ENGINE_URL,
    license = tr("WordCraft and this app are offered under the MIT License or the Apache License, Version 2.0, at your option. The full texts are below."),
    licenseTexts = listOf("MIT License" to MIT_LICENSE_TEXT, "Apache License 2.0" to APACHE_LICENSE_TEXT),
    thirdParty = THIRD_PARTY,
    thirdPartyNote = tr("Fonts, hyphenation data and Rust libraries bundled with the WordCraft engine carry their own licenses; they are listed in the NOTICE and ATTRIBUTION.md files of the WordCraft source."),
)
