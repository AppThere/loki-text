package com.appthere.loki.kit

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class RecentsTest {
    @Test fun recentDocumentsNameAndFolder() {
        val r = RecentDocument("/home/k/Documents/report.docx", 0)
        assertEquals("report.docx", r.name)
        assertEquals("/home/k/Documents", r.folder)
    }

    @Test fun ages() {
        val day = 86_400_000L
        assertEquals("", ageLabel(0, day))
        assertEquals("Today", ageLabel(10 * day, 10 * day + 1000))
        assertEquals("Yesterday", ageLabel(9 * day, 10 * day))
        assertEquals("3 days ago", ageLabel(7 * day, 10 * day))
        assertEquals("2 months ago", ageLabel(0 + 1, 61 * day + 1))
    }

    @Test fun theListRoundTripsAndDropsWhatItCantRead() {
        val l = emptyList<RecentDocument>().withRecent("/a.docx", 5, max = 20).withRecent("/x.docx", 9, "content://p/1", max = 20)
        assertEquals(l, parseRecents(recentsToJson(l), 20))
        val bad = Json.parseToJsonElement("""[{"path":""},{"x":1},5,{"path":"/ok.docx","openedAt":"soon"},{"path":"/ok.docx"}]""")
        assertEquals(listOf(RecentDocument("/ok.docx", 0L)), parseRecents(bad, 20))
        assertEquals(emptyList<RecentDocument>(), parseRecents(Json.parseToJsonElement("{}"), 20))
    }

    @Test fun reopeningMovesToTheFrontAndTheListIsCapped() {
        var l = emptyList<RecentDocument>()
        for (i in 1..5) l = l.withRecent("/f$i", i.toLong(), max = 3)
        assertEquals(listOf("/f5", "/f4", "/f3"), l.map { it.path })
        assertEquals(listOf("/f4", "/f5", "/f3"), l.withRecent("/f4", 9, max = 3).map { it.path })
        assertEquals(listOf("/f5", "/f3"), l.withoutRecent(RecentDocument("/f4", 0)).map { it.path })
    }
}
