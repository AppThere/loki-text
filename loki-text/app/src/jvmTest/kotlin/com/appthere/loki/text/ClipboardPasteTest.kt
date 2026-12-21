package com.appthere.loki.text

import com.appthere.loki.kit.ClipContent
import com.appthere.loki.text.engine.Engine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Copy and paste with other programs, as far as the app's side of the system clipboard goes. */
class ClipboardPasteTest {
    private fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.contentOrNull

    private fun Engine.copyAll(): ClipContent {
        execute("select.all")
        return copied(execute("edit.copy"))!!
    }

    @Test fun whatIsCopiedCarriesItsFormatting() = Engine().use { engine ->
        engine.insertText("Loud")
        engine.execute("select.all")
        engine.execute("format.bold")
        val clip = engine.copyAll()
        assertEquals("Loud", clip.text)
        assertTrue(clip.html!!.contains("Loud") && clip.rtf!!.startsWith("{\\rtf"), "${clip.html}\n${clip.rtf}")
    }

    // The round trip a mail or a browser gives: another document gets the formatting, not just the words.
    @Test fun whatAnotherProgramOffersAsHtmlKeepsItsFormattingWhenPasted() = Engine().use { engine ->
        val clip = ClipContent("Loud", "<p><b>Loud</b></p>")
        engine.execute("edit.paste", pasteParams("edit.paste", JsonObject(emptyMap()), clip, lastCopied = null))
        val pasted = engine.copyAll()
        assertEquals("Loud", pasted.text)
        assertTrue(pasted.rtf!!.contains("\\b"), pasted.rtf!!)
    }

    @Test fun ourOwnCopyIsPastedByTheEngineWithoutGoingThroughTheClipboard() {
        val clip = ClipContent("Loud", "<p>as the system rewrote it</p>")
        assertEquals(JsonObject(emptyMap()), pasteParams("edit.paste", JsonObject(emptyMap()), clip, lastCopied = "Loud"))
    }

    @Test fun keepTextOnlyTakesTheTextAlone() {
        val clip = ClipContent("Loud", "<p><b>Loud</b></p>", "{\\rtf1 Loud}")
        val sent = pasteParams("edit.pasteText", JsonObject(emptyMap()), clip, lastCopied = null)
        assertEquals(setOf("text"), sent.keys)
    }

    @Test fun paramsGivenWithTheCommandAreNotReplaced() {
        val given = JsonObject(mapOf("text" to JsonPrimitive("typed")))
        assertEquals("typed", pasteParams("edit.pasteText", given, ClipContent("other"), null).text("text"))
        assertEquals(JsonObject(emptyMap()), pasteParams("edit.pasteMerge", JsonObject(emptyMap()), null, null))
    }
}
