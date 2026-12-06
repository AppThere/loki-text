package com.appthere.loki.text

import com.appthere.loki.kit.*

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PageSetupDialogTest {
    private val letter = pageFormFrom(Json.parseToJsonElement("""{"pageW":612,"pageH":792,"landscape":false,"marginTop":72,"marginBottom":72,"marginLeft":72,"marginRight":72,"gutter":0,"valign":"top"}""") as JsonObject)

    @Test
    fun readsTheSection() {
        assertEquals(612f, letter.width)
        assertEquals("top", letter.valign)
        assertEquals("Letter", paperName(letter.width, letter.height))
        assertEquals("A4", paperName(841.89f, 595.28f))
        assertNull(paperName(500f, 500f))
    }

    @Test
    fun unitsRoundTrip() {
        assertEquals("1", lengthText(72f, LengthUnit.Inches))
        assertEquals("2.54", lengthText(72f, LengthUnit.Centimetres))
        assertEquals(72f, parseLength("1", LengthUnit.Inches))
        assertEquals(36f, parseLength(" 0.5 ", LengthUnit.Inches))
        for (bad in listOf("", "abc", "-1", "NaN", "inf", "1e99")) assertNull(parseLength(bad, LengthUnit.Inches), bad)
    }

    @Test
    fun nothingChangedSendsNothing() = assertNull(pageChanges(letter, letter.copy()))

    @Test
    fun onlyChangedFieldsAreSent() {
        val c = pageChanges(letter, letter.copy(left = 54f, valign = "center", landscape = true, width = 792f, height = 612f))!!
        assertEquals(setOf("width", "height", "landscape", "left", "valign"), c.keys)
        assertEquals(792f, c["width"]!!.jsonPrimitive.float)
        assertTrue(c["landscape"]!!.jsonPrimitive.boolean)
        assertEquals("center", c["valign"]!!.jsonPrimitive.content)
    }

    /** Turning the page turns the margins with it, as Word's dialog and the engine do (#99): an exact (negative) top
     *  or bottom becomes a plain margin of its size on the side it goes to. */
    @Test
    fun turningThePageTurnsTheMargins() {
        val start = letter.copy(top = -60f, bottom = 72f, left = 54f, right = 90f)
        val land = start.turned(true)
        assertEquals(Triple(true, 792f, 612f), Triple(land.landscape, land.width, land.height))
        assertEquals(listOf(54f, 90f, 72f, 60f), listOf(land.top, land.bottom, land.left, land.right))
        // Turned back, every margin is where it started; the exact top is now a plain one.
        assertEquals(start.copy(top = 60f), land.turned(false))
    }

    /** After a turn, what the dialog shows is what lands: a margin typed back to its unturned value is still sent,
     *  and one left as turned is not (the engine turns it the same way). Turning there and back keeps an exact margin. */
    @Test
    fun aTurnedFormSendsWhatItShows() {
        val start = letter.copy(top = -60f, left = 54f)
        val land = start.turned(true)
        val typed = pageChanges(start, land.copy(top = 72f))!!
        assertEquals(72f, typed["top"]!!.jsonPrimitive.float, "typed back to the unturned top, still sent")
        assertEquals(setOf("width", "height", "landscape", "top"), typed.keys, "the margins left as turned are not sent")
        assertNull(pageChanges(start, land.turned(false)), "turned there and back: nothing changed, the exact top stays")
    }
}
