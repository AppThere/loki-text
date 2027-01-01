package com.appthere.loki.text

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChangeTipTest {
    private fun lines(json: String) = changeTipLines(Json.parseToJsonElement(json))

    /** The hover tip on a tracked change (#106): what kind, who, and when, a line each. */
    @Test
    fun theTipNamesKindAuthorAndTime() {
        val tip = lines("""{"kind":"inserted","author":"Ada","date":"2026-11-20T14:05:00Z","dateUtc":"2026-11-20T14:05:00Z","when":"2026-11-20 09:05"}""")!!
        assertEquals(3, tip.size)
        assertTrue(tip[0].isNotBlank() && tip[0] != "inserted", "the kind in words: ${tip[0]}")
        assertEquals("Ada", tip[1])
        // The local time (#234), not the UTC one.
        assertEquals("2026-11-20 09:05", tip[2])
        // Every kind has its own words.
        val kinds = listOf("inserted", "deleted", "movedTo", "movedFrom", "formatted").map { lines("""{"kind":"$it","author":"A","date":""}""")!![0] }
        assertEquals(kinds.size, kinds.toSet().size, "$kinds")
    }

    /** As the balloons do: an unnamed author reads as Author, and a missing time is left out. Nothing under the point: no tip. */
    @Test
    fun aTipWithoutAuthorOrTime() {
        val tip = lines("""{"kind":"deleted","author":" ","date":""}""")!!
        assertEquals(2, tip.size)
        assertTrue(tip[1].isNotBlank(), tip.toString())
        assertNull(lines("""{"kind":null}"""))
    }
}
