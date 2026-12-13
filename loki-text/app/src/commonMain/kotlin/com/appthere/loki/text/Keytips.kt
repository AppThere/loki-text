package com.appthere.loki.text

import com.appthere.loki.kit.KeytipState

/**
 * The tabs' letters, as the desktop front end gives them (Word for Windows' after Alt): Home H, Insert N, Draw D,
 * Design G, Layout P, References S, Mailings M, Review R, View W, Help Y; the table tabs JT and JL; Citations C
 * (the desktop gives it none). Other tool tabs take J and a digit.
 */
internal val TAB_KEYTIPS = mapOf(
    "Home" to "H", "Insert" to "N", "Draw" to "D", "Design" to "G", "Layout" to "P", "References" to "S",
    "Mailings" to "M", "Review" to "R", "View" to "W", "Help" to "Y", "Developer" to "L", "Citations" to "C",
    "Table Design" to "JT", "Table Layout" to "JL",
)

/** The Search box's keytip beside the tab letters (Word's Alt, Q). */
internal const val SEARCH_KEYTIP = "Q"

/** The File menu button's keytip beside the tab letters (Word's Alt, F). */
internal const val FILE_KEYTIP = "F"

/** The File menu's entries with the desktop Backstage's letters (`crates/ui-egui/src/backstage.rs`); the rest are given their own. */
internal val FILE_MENU_KEYTIPS = mapOf(
    "file.new" to "N", "file.open" to "O", "file.info" to "I", "file.save" to "S", "file.saveAs" to "A",
    "file.print" to "P", "file.exportPdf" to "E", "file.options" to "T",
)

/**
 * The hidden legacy menu sequences (Word 2003's menu keys, which Word for Windows still takes after Alt), as the
 * desktop front end lists them (`crates/ui-egui/src/keytips.rs`): the letters after Alt, and the command each runs.
 * They have no badges. They start only on letters no tab keytip or Search uses, and none is the start of another.
 */
internal val LEGACY_KEYTIPS = mapOf(
    "VU" to "view.fullScreenView", "VP" to "view.printLayout", "VW" to "view.webLayout", "VO" to "view.outline",
    "VN" to "view.draft", "VD" to "view.navigationPane", "VL" to "view.ruler", "VZ" to "view.zoom",
    "EL" to "select.all", "EF" to "edit.find", "EE" to "edit.findReplace", "EG" to "edit.goto",
    "IS" to "insert.symbol", "IPF" to "insert.picture",
    "OF" to "format.fontDialog", "OP" to "para.dialog",
    "TW" to "review.wordCount", "AIT" to "insert.table",
)

/** The window's keytips with Loki Text's letters: Word's tab letters, Search's and the legacy menu sequences. */
internal fun keytipState(): KeytipState = KeytipState().apply {
    tabLetters = TAB_KEYTIPS
    legacy = LEGACY_KEYTIPS
    searchKeytip = SEARCH_KEYTIP
}
