package com.appthere.loki.kit

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecoveryTest {
    @Test fun readsTheEnginesState() {
        val s = parseRecoveryState(Json.parseToJsonElement("""{"enabled":true,"busy":false,"retainedBackupCount":3,"error":null,"documents":[
            {"id":"a1","name":"Report.docx","savedAt":"2026-11-23T10:44:12Z"},{"id":"b2","name":"","savedAt":""},{"name":"no id"},3]}"""))
        assertTrue(s.enabled)
        assertFalse(s.busy)
        assertEquals(3, s.retainedBackupCount)
        assertEquals(listOf(RecoveryCopy("a1", "Report.docx", "2026-11-23T10:44:12Z"), RecoveryCopy("b2", "Untitled", "")), s.copies)
    }

    /** The local time the engine binding gives (#275), not the UTC one beside it. */
    @Test fun aCopyShowsItsLocalTime() {
        val s = parseRecoveryState(Json.parseToJsonElement("""{"enabled":true,"busy":false,"documents":[
            {"id":"a1","name":"Report.docx","savedAt":"2027-01-01T07:47:12Z","when":"2027-01-01 02:47"}]}"""))
        assertEquals("2027-01-01 02:47", savedAtLabel(s.copies.single().savedAt))
    }

    @Test fun negativeOrMissingRetainedBackupCountIsZero() {
        assertEquals(0, parseRecoveryState(Json.parseToJsonElement("""{"enabled":true,"busy":false,"retainedBackupCount":-2,"documents":[]}""")).retainedBackupCount)
        assertEquals(0, parseRecoveryState(Json.parseToJsonElement("""{"enabled":true,"busy":false,"documents":[]}""")).retainedBackupCount)
    }

    @Test fun anythingElseIsNoRecovery() {
        assertEquals(RecoveryState.NONE, parseRecoveryState(null))
        assertEquals(RecoveryState.NONE, parseRecoveryState(Json.parseToJsonElement("[1]")))
    }

    @Test fun timesAreShownToTheMinute() {
        assertEquals("2026-11-23 10:44", savedAtLabel("2026-11-23T10:44:12.5Z"))
        assertEquals("yesterday", savedAtLabel("yesterday"))
    }
}
