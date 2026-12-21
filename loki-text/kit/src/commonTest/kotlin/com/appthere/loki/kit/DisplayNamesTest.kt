package com.appthere.loki.kit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The engine keeps the diagram tab's old key, `SmartArt Design`, so saved ribbon layouts and `ui.tab` keep working;
 * what is drawn is Diagram Design (AGENTS.md rule 22, `docs/feature-names.md`). The key is what the app compares and
 * stores, the display name is only what a person reads.
 */
class DisplayNamesTest {
    private fun command(location: String, label: String = "Change Layout") = CommandInfo("smartArt.layout", label, location, "", "", true)

    @Test fun theDiagramTabIsDrawnUnderItsOwnName() {
        assertEquals("Diagram Design", displayTab("SmartArt Design"))
        assertEquals("Home", displayTab("Home"))
        assertEquals("Table Design", displayTab("Table Design"))
    }

    @Test fun aPlaceNamesTheTabOnlyAndKeepsTheRest() {
        assertEquals("Diagram Design › Layouts", displayPlace("SmartArt Design › Layouts"))
        assertEquals("Diagram Design", displayPlace("SmartArt Design"))
        assertEquals("Home › Font", displayPlace("Home › Font"))
        // Only the first part is a tab: the same words later on, or a longer name that starts with them, are left.
        assertEquals("Review › SmartArt Design", displayPlace("Review › SmartArt Design"))
        assertEquals("SmartArt Designer › Layouts", displayPlace("SmartArt Designer › Layouts"))
    }

    @Test fun theKeyIsUntouchedSoRibbonsAndSavedLayoutsStillMatch() {
        val c = command("SmartArt Design › Layouts")
        assertEquals("SmartArt Design", c.tab)
        assertEquals("SmartArt Design › Layouts", c.location)
    }

    @Test fun searchFindsADiagramCommandByTheNameItIsShownUnder() {
        val c = command("SmartArt Design › Layouts")
        assertTrue(matchesQuery(c, "diagram design"))
        assertTrue(matchesQuery(c, "layout"))
        // Anyone who still types the old key finds it too.
        assertTrue(matchesQuery(c, "smartart"))
    }
}
