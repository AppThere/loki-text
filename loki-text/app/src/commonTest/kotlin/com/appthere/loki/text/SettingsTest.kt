package com.appthere.loki.text

import com.appthere.loki.kit.RecentDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SettingsTest {
    @Test fun settingsRoundTrip() {
        val s = Settings("dark", "cream", user = UserName("Ada Lovelace", "AL")).withRecent("/a/b.docx", 5L).withRecent("/c/d.odt", 9L)
        assertEquals(s, Settings.parse(s.toJson()))
    }

    /** `view.paperColor` answers with a name, and that is what is saved: it must still be there at the next launch. */
    @Test fun theScreenPaperColourIsKeptForTheNextLaunch() {
        for (name in listOf("green", "cream", "gray")) {
            assertEquals(name, Settings.parse(Settings(paperColor = name).toJson()).paperColor)
        }
        // `document` is no tint at all, and so is a name this version doesn't know: nothing is kept.
        for (name in listOf("document", "FFF2CC")) assertNull(Settings.parse(Settings(paperColor = name).toJson()).paperColor, name)
    }

    @Test fun damagedOrMissingFileGivesDefaults() {
        assertEquals(Settings(), Settings.parse(null))
        assertEquals(Settings(), Settings.parse("{not json"))
        assertEquals(Settings(), Settings.parse("[1,2]"))
    }

    @Test fun badValuesAreDropped() {
        val s = Settings.parse("""{"theme":"purple","paperColor":"red","recents":[{"path":""},{"x":1},5,{"path":"/ok.docx","openedAt":"soon"}]}""")
        assertEquals("system", s.theme)
        assertNull(s.paperColor)
        assertEquals(listOf(RecentDocument("/ok.docx", 0L)), s.recents)
    }

    @Test fun reopeningMovesADocumentToTheFrontOnce() {
        val s = Settings().withRecent("/a", 1).withRecent("/b", 2).withRecent("/a", 3)
        assertEquals(listOf("/a", "/b"), s.recents.map { it.path })
        assertEquals(3L, s.recents.first().openedAt)
    }

    @Test fun theListIsCapped() {
        var s = Settings()
        for (i in 1..Settings.MAX_RECENTS + 5) s = s.withRecent("/f$i", i.toLong())
        assertEquals(Settings.MAX_RECENTS, s.recents.size)
        assertEquals("/f${Settings.MAX_RECENTS + 5}", s.recents.first().path)
    }

    @Test fun forgettingRemovesOnlyThatDocument() {
        val s = Settings().withRecent("/a", 1).withRecent("/b", 2).withoutRecent(RecentDocument("/a", 1))
        assertEquals(listOf("/b"), s.recents.map { it.path })
    }

    @Test fun aDocumentFromAnotherPlaceIsKeyedByWhereItCameFrom() {
        // Two staged copies of different documents never share a recent entry, and one document reopened (staged elsewhere) does not duplicate.
        val s = Settings().withRecent("/cache/a/x.docx", 1, "content://p/1").withRecent("/cache/b/x.docx", 2, "content://p/2")
            .withRecent("/cache/c/x.docx", 3, "content://p/1")
        assertEquals(listOf("/cache/c/x.docx", "/cache/b/x.docx"), s.recents.map { it.path })
        assertEquals(s, Settings.parse(s.toJson()))
        assertEquals("", s.recents.first().folder)
    }
}
