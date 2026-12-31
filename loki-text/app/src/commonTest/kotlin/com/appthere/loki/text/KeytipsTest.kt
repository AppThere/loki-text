package com.appthere.loki.text

import com.appthere.loki.kit.KeytipPhase
import com.appthere.loki.kit.KeytipControl
import com.appthere.loki.kit.KeytipState
import com.appthere.loki.kit.codeOf
import com.appthere.loki.kit.assignKeytips
import com.appthere.loki.kit.tabKeytips
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KeytipsTest {
    @Test fun controlsTakeALetterOfTheirOwnName() {
        val codes = assignKeytips(listOf("Paste", "Cut", "Copy", "Bold", "Italic", "Underline"))
        assertEquals(listOf("P", "C", "O", "B", "I", "U"), codes)
    }

    @Test fun keytipsAreUniqueAndNoneStartsAnother() {
        val labels = List(60) { "Control ${it % 7}" } + listOf("Bold", "Book", "Bullets")
        val codes = assignKeytips(labels)
        val given = codes.filter { it.isNotEmpty() }
        assertEquals(given.size, given.toSet().size, "unique")
        for (a in given) for (b in given) if (a != b) assertTrue(!b.startsWith(a), "$a starts $b")
        // More controls than letters: the rest get two-letter keytips, then none.
        assertTrue(given.any { it.length == 2 })
    }

    @Test fun yAndZOnlyBeginTwoLetterKeytips() {
        assertTrue(assignKeytips(listOf("Zoom", "Yes")).none { it == "Z" || it == "Y" })
    }

    @Test fun tabsHaveTheDesktopsLettersAndToolTabsJAndADigit() {
        val t = tabKeytips(listOf("Home", "Insert", "Table Layout", "Picture Format", "SmartArt Design"), TAB_KEYTIPS)
        assertEquals("H", t["Home"]); assertEquals("N", t["Insert"]); assertEquals("JL", t["Table Layout"])
        assertEquals(setOf("J1", "J2"), setOf(t["Picture Format"], t["SmartArt Design"]))
    }

    @Test fun toolbarNumbersAreReachedBesideTheTabLettersAndControlsWithTheirTab() {
        val k = keytipState()
        var ran = ""
        k.controls += KeytipControl("Save", fixed = "1") { ran = "save" }
        k.controls += KeytipControl("Bold") { ran = "bold" }
        assertEquals(null, k.codeOf(k.controls[0]))
        k.tabs = listOf("Home")
        k.openTab = {}
        k.showTabs()
        assertEquals("1", k.codeOf(k.controls[0]))
        assertEquals(null, k.codeOf(k.controls[1]))
        k.type('1'); assertEquals("save", ran); assertEquals(KeytipPhase.Off, k.phase)
        k.showTabs(); k.type('H'); assertEquals(KeytipPhase.Controls, k.phase)
        assertEquals("B", k.codeOf(k.controls[1]))
        k.type('B'); assertEquals("bold", ran)
    }

    @Test fun aGreyedOutControlKeepsItsLetterAndDoesNothing() {
        val k = keytipState()
        var ran = false
        val cut = KeytipControl("Cut") { ran = true }.also { it.enabled = false }
        k.controls += cut
        k.controls += KeytipControl("Copy") {}
        k.tabs = listOf("Home"); k.showTabs(); k.type('H')
        assertEquals("C", k.codeOf(cut))
        k.type('C'); assertTrue(!ran); assertEquals(KeytipPhase.Off, k.phase)
    }

    private fun tabsShowing(): KeytipState = keytipState().also { it.tabs = listOf("Home", "Insert", "View", "Table Design"); it.showTabs() }

    @Test fun legacyMenuKeysRunTheirCommandAfterTheLastLetter() {
        val k = tabsShowing()
        val ran = ArrayList<String>()
        k.onCommand = { ran += it }
        k.type('V')
        assertEquals(KeytipPhase.Tabs, k.phase)
        assertEquals("V", k.typed)
        assertTrue(ran.isEmpty())
        k.type('P')
        assertEquals(listOf("view.printLayout"), ran)
        assertEquals(KeytipPhase.Off, k.phase)
        // A sequence that is the start of a longer one waits for it.
        k.showTabs(); k.type('I'); k.type('P'); assertEquals("IP", k.typed); assertTrue(ran.size == 1)
        k.type('F'); assertEquals("insert.picture", ran.last())
    }

    @Test fun aLegacyLetterThatMatchesNothingEndsKeytips() {
        val k = tabsShowing()
        k.onCommand = { error("nothing should run") }
        k.type('V'); k.type('X')
        assertEquals(KeytipPhase.Off, k.phase)
    }

    @Test fun legacySequencesNeverStartWithATabLetterOrSearch() {
        val starts = LEGACY_KEYTIPS.keys.map { it.first().toString() }.toSet()
        val tabLetters = TAB_KEYTIPS.values.map { it.first().toString() }.toSet() + SEARCH_KEYTIP + FILE_KEYTIP
        assertTrue(starts.intersect(tabLetters).isEmpty(), "shared: ${starts.intersect(tabLetters)}")
        // And none is the start of another, so a complete one runs at once.
        for (a in LEGACY_KEYTIPS.keys) for (b in LEGACY_KEYTIPS.keys) if (a != b) assertTrue(!b.startsWith(a), "$a starts $b")
    }

    @Test fun noLegacySequencesWhereTheyAreOff() {
        val k = tabsShowing()
        k.legacy = emptyMap()
        k.onCommand = { error("nothing should run") }
        k.type('V')
        assertEquals(KeytipPhase.Off, k.phase)
    }

    @Test fun searchHasItsOwnLetterBesideTheTabs() {
        val k = tabsShowing()
        var searched = 0
        k.onSearch = { searched++ }
        k.type('Q')
        assertEquals(1, searched)
        assertEquals(KeytipPhase.Off, k.phase)
    }

    @Test fun preferredLettersAreKeptAndNoOtherControlTakesThem() {
        val codes = assignKeytips(listOf("Share", "Save", "Save As"), listOf(null, "S", "A"))
        assertEquals("S", codes[1]); assertEquals("A", codes[2])
        assertEquals("H", codes[0])
    }

    /** H, then M: a control on the Home tab that opens a menu. */
    private fun menuOpened(closed: () -> Unit = {}): Pair<KeytipState, KeytipState> {
        val k = tabsShowing()
        var layer: KeytipState? = null
        k.controls += KeytipControl("More", opensMenu = true) { layer = k.takeMenu(closed) }
        k.type('H'); k.type('M')
        return k to checkNotNull(layer)
    }

    @Test fun aMenuOpenedByKeytipShowsItsOwnLetters() {
        val (k, menu) = menuOpened()
        assertEquals(KeytipPhase.Off, k.phase)
        var ran = false
        val row = KeytipControl("Paste") { ran = true }
        menu.controls += row
        assertEquals("P", menu.codeOf(row))
        menu.type('P')
        assertTrue(ran)
    }

    @Test fun aMenuThatStaysOpenKeepsItsKeytips() {
        val (_, menu) = menuOpened()
        var picked = 0
        menu.controls += KeytipControl("Dotted") { picked++ }
        menu.controls += KeytipControl("Cut") { error("greyed out") }.also { it.enabled = false }
        // A choice that leaves the menu open, a greyed-out row, and a letter nothing has.
        for (ch in "DCQD") menu.type(ch)
        assertEquals(2, picked)
        assertEquals(KeytipPhase.Controls, menu.phase)
        assertEquals("", menu.typed)
    }

    @Test fun leavingKeytipsInAMenuClosesTheMenusItCameFrom() {
        val closed = ArrayList<String>()
        val (_, outer) = menuOpened { closed += "outer" }
        var inner: KeytipState? = null
        outer.controls += KeytipControl("Colors", opensMenu = true) { inner = outer.takeMenu { closed += "inner" } }
        outer.type('C')
        checkNotNull(inner).leave()
        assertEquals(listOf("inner", "outer"), closed)
    }

    @Test fun aLongMenuGivesEveryRowAKeytip() {
        val codes = assignKeytips(List(130) { "∑" })
        assertTrue(codes.none { it.isEmpty() })
        assertEquals(codes.size, codes.toSet().size)
        for (a in codes) for (b in codes) if (a != b) assertTrue(!b.startsWith(a), "$a starts $b")
    }

    @Test fun backingOutOfAMenuClosesItAndReturnsToWhereItWasOpened() {
        var closed = 0
        val (k, menu) = menuOpened { closed++ }
        menu.back()
        assertEquals(1, closed)
        assertEquals(KeytipPhase.Controls, k.phase)
    }

    @Test fun pageKeysScrollAMenusLongListAndKeepItsKeytips() {
        val (_, menu) = menuOpened()
        val scrolled = ArrayList<Int>()
        assertTrue(!menu.page(1), "nothing to scroll")
        menu.onPage = { scrolled += it }
        assertTrue(menu.page(1)); assertTrue(menu.page(-1))
        assertEquals(listOf(1, -1), scrolled)
        assertEquals(KeytipPhase.Controls, menu.phase)
    }

    @Test fun altShowsTheLettersOfAMenuOpenedWithThePointerAndThenClosesIt() {
        var closed = 0
        val menu = KeytipState.forPointerMenu { closed++ }
        assertEquals(KeytipPhase.Off, menu.phase)
        menu.toggle()
        assertEquals(KeytipPhase.Controls, menu.phase)
        menu.toggle()
        assertEquals(1, closed)
    }

    @Test fun aMenuOpenedWithThePointerGetsNoKeytips() {
        val k = tabsShowing()
        assertEquals(null, k.takeMenu {})
        // Nor does one opened after a keytip that opens none.
        k.controls += KeytipControl("Bold") {}
        k.type('H'); k.type('B')
        assertEquals(null, k.takeMenu {})
    }
}
