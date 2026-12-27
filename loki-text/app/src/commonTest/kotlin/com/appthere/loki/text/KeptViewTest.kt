package com.appthere.loki.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeptViewTest {
    private val chosen = KeptView(
        mode = "web", readMode = false, zoom = 1.5f, fit = "", ruler = false, gridlines = true, darkPages = true,
        navPane = true, panes = setOf(PaneKind.Styles, PaneKind.Reviewing),
    )

    @Test fun theViewComesBackFromTheSettingsFile() {
        assertEquals(chosen, Settings.parse(Settings(view = chosen).toJson()).view)
        assertEquals(KeptView(fit = "pageWidth"), Settings.parse(Settings(view = KeptView(fit = "pageWidth")).toJson()).view)
        assertNull(Settings.parse(Settings().toJson()).view, "nothing chosen, nothing kept")
    }

    // A damaged or newer file never stops the app: what can't be used is the engine's own.
    @Test fun unusableValuesFallBack() {
        val v = Settings.parse("""{"view":{"mode":"sideways","zoom":-3,"fit":"huge","ruler":"yes","panes":["Styles","Nonsense",7]}}""").view!!
        assertEquals(KeptView(panes = setOf(PaneKind.Styles)), v)
        assertNull(Settings.parse("""{"view":[1]}""").view)
        assertEquals(KeptView(), Settings.parse("""{"view":{"zoom":1e9}}""").view)
    }

    private fun keeper(saved: KeptView = KeptView()): Pair<ViewKeeper, () -> KeptView> {
        var kept = saved
        return ViewKeeper { change -> kept = change(kept) } to { kept }
    }

    @Test fun onlyWhatChangesInThisWindowIsKept() {
        val (window, kept) = keeper(KeptView(zoom = 2f))
        // This window still shows the old zoom: another window saved 200% after it started.
        window.saw(KeptView(), null)
        window.saw(KeptView(ruler = false), null)
        assertEquals(KeptView(zoom = 2f, ruler = false), kept())
        window.saw(KeptView(ruler = false, panes = setOf(PaneKind.Comments)), null)
        assertEquals(setOf(PaneKind.Comments), kept().panes)
    }

    @Test fun aPaneClosedHereLeavesTheOtherWindowsPanes() {
        val (window, kept) = keeper(KeptView(panes = setOf(PaneKind.Styles)))
        window.saw(KeptView(panes = setOf(PaneKind.Comments)), null)
        window.saw(KeptView(), null)
        assertEquals(setOf(PaneKind.Styles), kept().panes)
    }

    // Start-up goes on for a while after the panes are back: until the document is open, nothing is kept yet.
    @Test fun aPaneClosedBeforeTheFirstPictureIsKeptClosed() {
        val (window, kept) = keeper(KeptView(panes = setOf(PaneKind.Styles, PaneKind.Reviewing)))
        window.startsWith(setOf(PaneKind.Styles, PaneKind.Reviewing))
        window.saw(KeptView(zoom = 2f, panes = setOf(PaneKind.Styles)), "/docs/zoomed.docx")
        assertEquals(KeptView(panes = setOf(PaneKind.Styles)), kept(), "the pane is closed, and the document's zoom stays its own")
    }

    // A document brings its own zoom: opening it isn't the person choosing one.
    @Test fun whatOpeningADocumentChangesIsNotKept() {
        val (window, kept) = keeper()
        window.saw(KeptView(), null)
        window.saw(KeptView(zoom = 2f), "/docs/zoomed.docx")
        assertEquals(KeptView(), kept())
        window.saw(KeptView(zoom = 2f, gridlines = true), "/docs/zoomed.docx")
        assertEquals(KeptView(gridlines = true), kept(), "the document's zoom stays its own")
        window.saw(KeptView(zoom = 1.2f, gridlines = true), "/docs/zoomed.docx")
        assertEquals(1.2f, kept().zoom)
    }

    @Test fun aViewModeTheWindowSetsItselfIsNotKeptButTheNextChoiceIs() {
        val (window, kept) = keeper()
        window.saw(KeptView(), null)
        window.windowSets("web")
        window.saw(KeptView(mode = "web", gridlines = true), null)
        assertEquals(KeptView(gridlines = true), kept(), "the rest of the picture is still the person's")
        window.saw(KeptView(mode = "draft", gridlines = true), null)
        assertEquals("draft", kept().mode)
        window.saw(KeptView(mode = "web", gridlines = true), null)
        assertEquals("web", kept().mode, "choosing Web Layout later is a choice")
    }
}
