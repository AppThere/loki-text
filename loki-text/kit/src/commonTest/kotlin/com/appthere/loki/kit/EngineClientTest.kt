package com.appthere.loki.kit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** What the engine's refusals look like to a front end: its words, and when the C ABI gives one, a code to act on. */
class EngineClientTest {
    private fun client(reply: String) = EngineClient(object : EngineTransport {
        override fun callRaw(method: String, paramsJson: String?) = reply
        override fun close() {}
    })

    @Test fun aRefusalWithACodeKeepsItBesideTheWords() {
        val e = assertFailsWith<EngineException> {
            client("""{"ok":false,"error":"this document is protected with a password","code":"passwordRequired"}""").execute("file.open")
        }
        assertEquals("passwordRequired", e.code)
        assertEquals("this document is protected with a password", e.message)
    }

    @Test fun aRefusalWithoutOneHasNone() {
        val e = assertFailsWith<EngineException> { client("""{"ok":false,"error":"no such file"}""").execute("file.open") }
        assertNull(e.code)
        assertEquals("no such file", e.message)
        // A reply that can't be read is not a refusal with a code either.
        assertNull(assertFailsWith<EngineException> { client("not json").execute("file.open") }.code)
    }
}
