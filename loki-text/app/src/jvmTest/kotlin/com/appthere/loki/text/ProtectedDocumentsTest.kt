package com.appthere.loki.text

import com.appthere.loki.text.engine.Engine
import com.appthere.loki.text.engine.EngineException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Opening a document that has a password, against the real engine: the app is told to ask (#130), asked again for a
 * wrong one, and the right one opens it. The file is one the engine wrote itself, saved with a password.
 */
class ProtectedDocumentsTest {
    private val file = File.createTempFile("loki-protected-", ".docx").apply { delete(); deleteOnExit() }

    private fun withProtectedFile(check: (Engine) -> Unit) {
        Engine().use { writer ->
            writer.insertText("Words worth keeping.")
            writer.execute("file.saveAs", buildJsonObject { put("path", file.path); put("password", "open sesame") })
        }
        Engine().use(check)
    }

    private fun Engine.refusal(password: String?) = assertFailsWith<EngineException> { openFile(file.path, AppFiles, password) }

    @Test fun aProtectedDocumentWithNoPasswordAsksForOne() = withProtectedFile { engine ->
        val ask = assertNotNull(passwordAskAfter(engine.refusal(null), file.path))
        assertEquals(false, ask.wrong)
        assertEquals(file.path, ask.path)
        assertEquals(file.name, ask.name)
    }

    @Test fun aWrongPasswordAsksAgainAndSaysSo() = withProtectedFile { engine ->
        assertEquals(true, assertNotNull(passwordAskAfter(engine.refusal("open sesame!"), file.path)).wrong)
    }

    @Test fun theRightPasswordOpensIt() = withProtectedFile { engine ->
        engine.openFile(file.path, AppFiles, "open sesame")
        assertTrue(engine.call("document.inspect").toString().contains("Words worth keeping."))
    }

    @Test fun anyOtherRefusalAsksForNothing() = Engine().use { engine ->
        val missing = File(file.parentFile, "loki-no-such-file.docx")
        val refused = assertFailsWith<EngineException> { engine.openFile(missing.path, AppFiles) }
        assertNull(refused.code)
        assertNull(passwordAskAfter(refused, missing.path))
    }
}
