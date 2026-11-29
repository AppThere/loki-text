package com.appthere.loki.text

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ZoteroTest {
    private fun poll(json: String) = parseZoteroPoll(Json.parseToJsonElement(json))

    @Test fun readsAQuestionWhileACommandRuns() {
        val p = poll("""{"activate":true,"busy":"refresh","changed":true,"ended":null,"question":{"buttons":3,"text":"Keep going?"}}""")
        assertTrue(p.busy && p.changed && p.activate)
        assertEquals("Keep going?", p.question?.text)
        assertNull(p.ended)
    }

    @Test fun eachKindOfQuestionAnswersWithZoterosNumbers() {
        // Zotero's kinds: OK, OK/Cancel, Yes/No, Yes/No/Cancel.
        assertEquals(listOf("OK" to 1), ZoteroQuestion("?", 0).choices)
        assertEquals(listOf("OK" to 1, "Cancel" to 0), ZoteroQuestion("?", 1).choices)
        assertEquals(listOf("Yes" to 1, "No" to 0), ZoteroQuestion("?", 2).choices)
        assertEquals(listOf("Yes" to 2, "No" to 1, "Cancel" to 0), ZoteroQuestion("?", 3).choices)
    }

    @Test fun howACommandEndedIsSaidAndAFailureIsNeverDone() {
        fun said(ended: String) = poll("""{"busy":null,"changed":false,"question":null,"ended":$ended}""").ended!!
        val done = said("""{"command":"refresh","completed":true,"calls":3,"errors":[]}""")
        val cancelled = said("""{"command":"refresh","completed":false,"calls":3,"errors":[]}""")
        assertTrue(!done.failed && !cancelled.failed)
        assertNotEquals(done.message, cancelled.message)
        val refused = said("""{"command":"refresh","completed":true,"calls":3,"errors":["no field with id 9"]}""")
        assertTrue(refused.failed && "no field with id 9" in refused.message)
        val closed = said("""{"command":"refresh","error":"Zotero isn't running (start Zotero and try again)"}""")
        assertTrue(closed.failed && "isn't running" in closed.message)
    }

    @Test fun aReplyThatCannotBeReadEndsTheWait() {
        assertTrue(!parseZoteroPoll(null).busy)
    }
}
