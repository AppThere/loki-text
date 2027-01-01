package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.appthere.loki.text.engine.PageRect
import com.appthere.loki.text.engine.parseSelectionGeometry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

class RibbonTest {
    private fun commands(vararg c: Triple<String, String, String>) = Json.parseToJsonElement(
        c.joinToString(prefix = "[", postfix = "]") { (id, loc, params) ->
            """{"id":"$id","label":"$id","location":"$loc","shortcut":"","params":${Json.encodeToString(kotlinx.serialization.serializer<String>(), params)}}"""
        },
    )

    private fun ids(tabs: List<RibbonTab>) = tabs.flatMap { t -> t.groups.flatMap { g -> g.items.map { it.id } } }

    @Test
    fun plainCommandsBecomeButtons() {
        val tabs = parseRibbon(commands(Triple("format.bold", "Home › Font", "{}"), Triple("view.marks", "View › Show", "{\"on\"?: bool}")))
        assertEquals(listOf("format.bold", "view.marks"), ids(tabs))
    }

    @Test
    fun commandsThatNeedAValueOpenAFormInsteadOfRunning() {
        assertFalse(runsWithoutParams("{\"size\": number}"))
        assertFalse(runsWithoutParams("{\"a\": 1} | {\"b\": 2}"))
        val tabs = parseRibbon(commands(Triple("format.size", "Home › Font", "{\"size\": number}")))
        // On the ribbon, so it is reachable, and marked so a click asks for the value first.
        val item = tabs.single().groups.single().items.single()
        assertTrue(item.needsInput)
        assertEquals("format.size…", item.menuLabel)
    }

    /** These have only optional keys but still fail without input, so a click must ask first. */
    @Test
    fun commandsWithRulesInProseAlsoNeedInput() {
        val tabs = parseRibbon(commands(
            Triple("format.font", "Home › Font", "{\"name\"?: string, \"eastAsia\"?: string}"),
            Triple("references.citation", "References › Citations", "{\"tag\"?: string, \"source\"?: string}"),
            Triple("format.bold", "Home › Font", "{}"),
        ))
        val items = tabs.flatMap { t -> t.groups.flatMap { it.items } }
        assertEquals(listOf("format.font", "references.citation"), items.filter { it.needsInput }.map { it.id })
        assertEquals(listOf("format.bold"), items.filter { !it.needsInput }.map { it.id })
    }

    @Test
    fun commandsThePointerDrivesAreNotMenuEntries() {
        val tabs = parseRibbon(commands(
            Triple("table.resizeDrag", "Table Layout › Cell Size", "{\"page\": n, \"x\": pt, \"y\": pt, \"toX\": pt, \"toY\": pt}"),
            Triple("table.autoFit", "Table Layout › Cell Size", "{}"),
        ))
        assertEquals(listOf("table.autoFit"), ids(tabs))
    }

    @Test
    fun uiCommandsAreLeftOut() {
        val tabs = parseRibbon(commands(Triple("ui.find", "Home › Editing", "{}")))
        assertTrue(ids(tabs).isEmpty())
    }

    @Test
    fun contextualTabsShowOnlyWhenTheSelectionBringsThemUp() {
        val tabs = parseRibbon(commands(Triple("format.bold", "Home › Font", "{}"), Triple("table.merge", "Table Layout › Merge", "{}"), Triple("image.crop", "Picture Format › Size", "{}")))
        assertEquals(listOf("Home", "Table Layout", "Picture Format"), tabs.map { it.name })
        assertEquals(listOf("Home"), visibleTabs(tabs, CommandState.EMPTY).map { it.name })
        val inTable = parseCommandState(Json.parseToJsonElement("""{"disabled":{},"on":[],"contextual":["Table Layout","Nonsense"]}"""))
        assertEquals(listOf("Table Layout"), inTable.contextual)
        assertEquals(listOf("Home", "Table Layout"), visibleTabs(tabs, inTable).map { it.name })
    }

    @Test
    fun commandStateReadsDisabledReasonsAndToggles() {
        val s = parseCommandState(Json.parseToJsonElement("""{"disabled":{"edit.cut":"nothing is selected"},"on":["format.bold","view.ruler"]}"""))
        assertEquals("nothing is selected", s.disabled["edit.cut"])
        assertTrue("format.bold" in s.on && "view.ruler" in s.on)
        // A malformed reply leaves every command enabled and every toggle off.
        val bad = parseCommandState(Json.parseToJsonElement("[1]"))
        assertTrue(bad.disabled.isEmpty() && bad.on.isEmpty())
    }

    @Test
    fun characterCountIncludesSpaces() {
        val c = parseCounts(Json.parseToJsonElement("""{"words":2,"pages":1,"characters":9,"charactersWithSpaces":10}""") as kotlinx.serialization.json.JsonObject)
        assertEquals(2, c.words)
        assertEquals(10, c.characters)
    }

    @Test
    fun formatStateReadsFontAndSizeAndToleratesMixedSelections() {
        val f = parseFormatState(Json.parseToJsonElement("""{"font":"Carlito","size":10.5,"color":"auto","highlight":null}"""))
        assertEquals("Carlito", f.font)
        assertEquals(10.5f, f.size)
        assertEquals(null, f.highlight)
        // A selection that mixes fonts reports null: the box is left empty.
        val mixed = parseFormatState(Json.parseToJsonElement("""{"font":null,"size":null}"""))
        assertEquals(null, mixed.font)
        assertEquals("", sizeText(mixed.size))
        assertEquals(FormatState.EMPTY, parseFormatState(Json.parseToJsonElement("[1]")).let { FormatState.EMPTY })
        assertEquals(null, parseFormatState(Json.parseToJsonElement("[1]")).font)
    }

    @Test
    fun sizesAreWrittenAndParsedLikeWord() {
        assertEquals("11", sizeText(11f))
        assertEquals("10.5", sizeText(10.5f))
        assertEquals(12f, parseFontSize(" 12 "))
        assertEquals(null, parseFontSize("0"))
        assertEquals(null, parseFontSize("99999"))
        assertEquals(null, parseFontSize("NaN"))
        assertEquals(null, parseFontSize("abc"))
    }

    @Test
    fun fontFamiliesAreSortedAndDeduplicated() {
        val l = parseFontFamilies(Json.parseToJsonElement("""{"families":["Tinos","carlito"," ","Tinos","Arimo"]}"""))
        assertEquals(listOf("Arimo", "carlito", "Tinos"), l)
        assertTrue(parseFontFamilies(Json.parseToJsonElement("{}")).isEmpty())
    }

    @Test
    fun hexColoursParseAndFormat() {
        assertEquals(Triple(255, 0, 128), parseHexColor("#FF0080"))
        assertEquals(Triple(1, 2, 3), parseHexColor(" 010203 "))
        assertEquals(null, parseHexColor("FF00"))
        assertEquals(null, parseHexColor("GG0000"))
        assertEquals("0A0B0C", hexOf(10, 11, 12))
        assertEquals("FF0000", hexOf(300, -5, 0))
    }

    @Test
    fun layoutStateComesWithTheCommandState() {
        val s = parseCommandState(Json.parseToJsonElement(
            """{"disabled":{},"on":[],"layout":{"indentLeft":36.0,"spaceAfter":8.0,"lineSpacing":1.15,"landscape":true,"paper":"A4","margins":"narrow","columns":"left","spaceBefore":null}}""",
        ))
        assertTrue(sameNumber(s.layout.indentLeft, 36f))
        assertTrue(sameNumber(s.layout.lineSpacing, 1.15f))
        assertEquals(null, s.layout.spaceBefore)
        assertEquals(true, s.layout.landscape)
        assertEquals("A4", s.layout.paper)
        assertEquals("left", s.layout.columns)
        // An older engine reply without a layout section leaves everything unknown.
        val none = parseCommandState(Json.parseToJsonElement("""{"disabled":{},"on":[]}"""))
        assertEquals(null, none.layout.landscape)
        assertTrue(!sameNumber(none.layout.indentLeft, 0f))
    }

    @Test
    fun insertGroupsWithValueCommandsHaveTheirOwnControls() {
        assertTrue(hasCustomGroup("Insert", "Tables"))
        assertTrue(hasCustomGroup("Insert", "Header & Footer"))
        assertTrue(hasCustomGroup("Insert", "Links"))
        assertTrue(!hasCustomGroup("Insert", "Pages"))
    }

    @Test
    fun dialogParamsKeepRequiredBoxesAndDropBlankOnes() {
        val link = dialogParams(InsertDialog.Link, mapOf("url" to " https://a.example ", "text" to ""))
        assertEquals("https://a.example", link?.get("url")?.toString()?.trim('"'))
        assertTrue(link != null && "text" !in link)
        assertEquals(null, dialogParams(InsertDialog.Link, mapOf("url" to "  ")))
        assertEquals(null, dialogParams(InsertDialog.TextBox, mapOf("width" to "wide")))
        assertEquals(null, dialogParams(InsertDialog.TextBox, mapOf("width" to "-4")))
        assertTrue(dialogParams(InsertDialog.TextBox, mapOf("text" to "", "width" to "200", "height" to "80")) != null)
    }

    @Test
    fun valueControlsJoinTheGenericButtonsOfTheirGroups() {
        assertTrue(hasGroupExtras("Review", "Speech"))
        assertTrue(hasGroupExtras("References", "Table of Contents"))
        assertTrue(!hasGroupExtras("Review", "Tracking"))
        // The group keeps its generic buttons: it is not a custom group. (Review › Comments was the example here until
        // its Delete became a button with a menu, #104, which made it a group this app draws itself.)
        assertTrue(!hasCustomGroup("Review", "Speech"))
        assertEquals(listOf("text"), InsertDialog.NewComment.fields.map { it.key })
        assertTrue(dialogParams(InsertDialog.NewComment, mapOf("text" to " ")) == null)
        assertTrue(READING_SPEEDS.all { it.second in 0.5..3.0 })
        assertTrue(TOC_LEVELS.all { it.second in 1..9 })
    }

    @Test
    fun textIsTheSamePhysicalSizeAtEveryScreenDensity() {
        // A 12 pt line is the same number of dp tall on a desktop (1.0) and a Pixel (2.625).
        assertEquals(pagePxPerPt(1f, 1f) * 2.625f, pagePxPerPt(1f, 2.625f), 0.001f)
        assertEquals(pagePxPerPt(2f, 1f), pagePxPerPt(1f, 1f) * 2f, 0.001f)
        // A hostile density can't make the scale zero or huge.
        assertTrue(pagePxPerPt(1f, 0f) > 0f && pagePxPerPt(1f, 1000f) <= pagePxPerPt(1f, 4f))
    }

    @Test
    fun selectionHandlesSitAtTheStartAndEndOfTheSelection() {
        assertEquals(null, selectionHandles(emptyList()))
        // One line: the start handle at its left, the end handle at its right, both under the line.
        val (a, b) = selectionHandles(listOf(PageRect(0, 10f, 20f, 30f, 12f)))!!
        assertEquals(10f, a.x); assertEquals(40f, b.x)
        assertEquals(32f, a.bottom); assertEquals(26f, a.mid)
        // Several lines, over two pages: the first box starts it, the last box ends it.
        val (s, e) = selectionHandles(listOf(PageRect(0, 50f, 700f, 400f, 12f), PageRect(1, 72f, 72f, 100f, 12f)))!!
        assertEquals(0, s.page); assertEquals(50f, s.x)
        assertEquals(1, e.page); assertEquals(172f, e.x)
        // A box with a non-finite number gives no handles rather than a bad position.
        assertEquals(null, selectionHandles(listOf(PageRect(0, Float.NaN, 0f, 1f, 1f))))
    }

    @Test
    fun shapeFormatSendsTheColourWithTheOutlineWeight() {
        // shape.outline replaces the colour whenever it runs, so a weight change must carry one.
        assertEquals("000000", outlineParams("000000", 2.25f)["color"]?.toString()?.trim('"'))
        assertTrue("width" in outlineParams(null, 3f))
        assertEquals("kotlinx.serialization.json.JsonNull", fillParams(null)["color"]!!::class.qualifiedName)
        assertEquals(72f, outlineParams("000000", 500f)["width"]!!.toString().toFloat())
        assertEquals("1 pt", weightText(1f)); assertEquals("2.25 pt", weightText(2.25f))
        assertTrue(hasCustomGroup("Shape Format", "Shape Styles"))
        assertTrue(!hasCustomGroup("Shape Format", "Drawing Canvas"))
        assertEquals(SHAPE_EFFECTS.size, SHAPE_EFFECTS.map { it.first }.toSet().size)
    }

    @Test
    fun equationGalleryParsesAndSkipsWhatIsMalformed() {
        val g = parseEquationGallery(Json.parseToJsonElement(
            """{"structures":[{"id":"fraction","label":"Fraction","sections":[{"name":"F","templates":[{"id":"frac.stacked","label":"Stacked Fraction","linear":"a/b"},{"label":"no id"}]}]},{"id":"empty","label":"E","sections":[]},{"label":"no id"}],
               "symbols":[{"name":"Basic","chars":"±∞𝔸x"},{"name":"None","chars":""},{"chars":"x"}]}""",
        ))
        assertEquals(listOf("fraction"), g.structures.map { it.id })
        assertEquals(listOf("frac.stacked"), g.structures.single().templates.map { it.id })
        // The surrogate pair 𝔸 stays one symbol.
        assertEquals(listOf("±", "∞", "𝔸", "x"), g.symbols.single().chars)
        assertEquals(0, parseEquationGallery(Json.parseToJsonElement("[1,2]")).structures.size)
        assertTrue(hasCustomGroup("Equation", "Structures") && !hasCustomGroup("Equation", "Tools"))
    }

    @Test
    fun outlineChartAndSmartArtMenusSendValuesTheEngineNames() {
        assertTrue(hasGroupExtras("Outlining", "Outline Tools") && hasGroupExtras("Chart Design", "Type") && hasGroupExtras("SmartArt Design", "Layouts"))
        assertTrue(!hasCustomGroup("Chart Design", "Type"))
        // Levels 1–9 are numbers; "body" and "all" are words.
        assertEquals("3", levelParams("3")["level"].toString())
        assertEquals("\"body\"", levelParams("body")["level"].toString())
        assertEquals(10, OUTLINE_LEVELS.size); assertEquals(10, SHOW_LEVELS.size)
        assertEquals(listOf("column", "columnStacked", "bar", "barStacked", "line", "area", "pie", "doughnut", "scatter"), CHART_TYPES.map { it.second })
        assertEquals(8, SMART_ART_LAYOUTS.size); assertEquals(7, SMART_ART_COLORS.size)
        assertEquals(listOf("text"), InsertDialog.ChartTitle.fields.map { it.key })
    }

    @Test
    fun homeGroupsAreOrderedLikeTheUpstreamAppAndLaunchersOpenDialogs() {
        val names = listOf("Editing", "Styles", "Zzz", "Paragraph", "Font", "Clipboard")
        val ordered = orderGroups("Home", names.map { RibbonGroup(it, emptyList()) }).map { it.name }
        assertEquals(listOf("Clipboard", "Font", "Paragraph", "Styles", "Editing", "Zzz"), ordered)
        // Another tab keeps the engine's order.
        assertEquals(names, orderGroups("Insert", names.map { RibbonGroup(it, emptyList()) }).map { it.name })
        assertEquals("format.fontDialog", GROUP_LAUNCHERS["Home" to "Font"])
        assertEquals(null, GROUP_LAUNCHERS["Home" to "Editing"])
        assertTrue(hasCustomGroup("Home", "Editing"))
    }

    @Test
    fun theMiniToolbarSitsAboveTheSelectionAndFlipsBelowWhenTight() {
        val bar = Size(300f, 80f)
        fun line(top: Float, bottom: Float, left: Float) = androidx.compose.ui.geometry.Rect(left, top, left, bottom)
        fun at(top: Float, bottom: Float, left: Float, w: Float = 800f, h: Float = 600f) =
            miniToolbarOffset(line(top, bottom, left), Size(w, h), bar, 8f, 4f)!!
        // Room above: it goes above the line, centred on the start of the selection.
        val above = at(300f, 320f, 400f)
        assertEquals(300f - 8f - 80f, above.y); assertEquals(404f - 150f, above.x)
        // No room above: below the line.
        assertEquals(60f + 8f, at(40f, 60f, 400f).y)
        // Kept inside the viewport sideways.
        assertEquals(0f, at(300f, 320f, 5f).x); assertEquals(800f - 300f, at(300f, 320f, 795f).x)
        // Neither fits: pushed inside rather than off screen.
        val tight = at(30f, 50f, 100f, h = 100f)
        assertTrue(tight.y in 0f..20f)
        assertEquals(null, miniToolbarOffset(line(Float.NaN, 1f, 1f), Size(800f, 600f), bar, 8f, 4f))
        assertEquals(null, miniToolbarOffset(line(1f, 2f, 1f), Size(0f, 600f), bar, 8f, 4f))
    }

    @Test
    fun theMiniToolbarAnchorsToTheTopmostVisibleSelectionBox() {
        val view = androidx.compose.ui.geometry.Rect(0f, 0f, 400f, 600f)
        fun r(l: Float, t: Float, rr: Float, b: Float) = androidx.compose.ui.geometry.Rect(l, t, rr, b)
        // A box scrolled above the viewport is skipped; one cut by the top edge is cut down to what shows.
        val a = visibleAnchorRect(listOf(r(0f, -100f, 50f, -50f), r(0f, -10f, 50f, 20f), r(0f, 100f, 50f, 120f)), view)!!
        assertEquals(0f, a.top); assertEquals(20f, a.bottom)
        // A sliver on the edge, or nothing visible, gives no anchor.
        assertEquals(null, visibleAnchorRect(listOf(r(0f, -20f, 50f, 0.5f)), view))
        assertEquals(null, visibleAnchorRect(listOf(r(0f, 700f, 50f, 720f)), view))
        assertEquals(null, visibleAnchorRect(listOf(r(Float.NaN, 0f, 1f, 1f)), view))
        assertEquals(null, visibleAnchorRect(emptyList(), view))
    }

    private fun menuLabels(data: ContextMenuData, state: CommandState = CommandState.EMPTY) =
        contextMenuEntries(data, state).map { e ->
            when (e) {
                is MenuEntry.Header -> "# ${e.text}"; is MenuEntry.Note -> "~ ${e.text}"; MenuEntry.Divider -> "-"
                is MenuEntry.Item -> (if (e.enabled) "" else "x ") + e.label
            }
        }

    @Test
    fun theContextMenuOffersFixesFirstThenTheClipboardAndTheRest() {
        val plain = menuLabels(ContextMenuData(0, 1f, 1f, null, emptyList()))
        assertEquals(listOf("Cut", "Copy", "Paste", "Keep Text Only", "Merge Formatting", "-", "Font…", "Paragraph…", "Link…", "New Comment"), plain)
        val issue = parseIssue(Json.parseToJsonElement("""{"kind":"spelling","message":"x","suggestions":["the","then",""]}"""))
        val m = menuLabels(ContextMenuData(0, 1f, 1f, issue, listOf("big")))
        assertEquals(listOf("# Possible spelling mistake", "the", "then", "Ignore All", "Add to Dictionary", "-", "Cut"), m.take(7))
        assertTrue("# Synonyms" in m && "big" in m)
        // A grammar issue shows its own message and has no dictionary items; with no fixes it says so.
        val g = menuLabels(ContextMenuData(0, 1f, 1f, ProofIssue("grammar", "Use a comma", emptyList()), emptyList()))
        assertEquals(listOf("# Use a comma", "~ (no suggestions)", "-", "Cut"), g.take(4))
    }

    @Test
    fun theContextMenuGreysWhatCannotRunAndAddsTableCommandsInATable() {
        val state = CommandState(mapOf("edit.paste" to "nothing to paste"), emptySet(), contextual = listOf("Table Design", "Table Layout"))
        val m = menuLabels(ContextMenuData(0, 1f, 1f, null, emptyList()), state)
        assertTrue("x Paste" in m && "Cut" in m)
        assertTrue(m.containsAll(listOf("Insert Row Above", "Delete Table", "Merge Cells")))
        assertTrue("Insert Row Above" !in menuLabels(ContextMenuData(0, 1f, 1f, null, emptyList())))
    }

    @Test
    fun theContextMenuParsesTheEnginesRepliesWithoutTrustingThem() {
        assertEquals(null, parseIssue(null)); assertEquals(null, parseIssue(Json.parseToJsonElement("null"))); assertEquals(null, parseIssue(Json.parseToJsonElement("[1]")))
        val many = (1..50).joinToString(",") { "\"w$it\"" }
        assertEquals(8, parseIssue(Json.parseToJsonElement("""{"kind":"spelling","suggestions":[$many]}"""))!!.suggestions.size)
        assertEquals(listOf("big", "large"), parseSynonyms(Json.parseToJsonElement("""{"synonyms":["big","","large"]}""")))
        assertEquals(emptyList(), parseSynonyms(Json.parseToJsonElement("""{"synonyms":7}""")))
    }

    @Test
    fun aPressInsideTheSelectionIsFoundByPageAndPosition() {
        val rects = listOf(PageRect(0, 10f, 20f, 30f, 12f), PageRect(1, 50f, 50f, 40f, 12f))
        assertTrue(pointInSelection(rects, 0, 15f, 25f))
        assertTrue(!pointInSelection(rects, 0, 15f, 40f))
        // The same point on another page is not inside the first page's box.
        assertTrue(!pointInSelection(rects, 1, 15f, 25f) && pointInSelection(rects, 1, 60f, 55f))
    }

    private fun near(a: Float, b: Float, msg: String = "") = assertTrue(kotlin.math.abs(a - b) < 0.01f, "$msg expected $b but was $a")

    @Test
    fun resizingKeepsTheFarSideWhereItWas() {
        val f = FrameRect(100f, 100f, 200f, 100f, 0f)
        // Right edge out by 50: wider, same left edge.
        val r = resizeFrame(f, FrameHandle.Right, 50f, 0f, false)
        near(r.w, 250f); near(r.x, 100f); near(r.h, 100f)
        // Left edge in by 30 (dragged right by 30 is +30 along the left side's outward... here -30 moves it out):
        val l = resizeFrame(f, FrameHandle.Left, -30f, 0f, false)
        near(l.w, 230f); near(l.x, 70f)
        // Bottom edge down by 20.
        val b = resizeFrame(f, FrameHandle.Bottom, 0f, 20f, false)
        near(b.h, 120f); near(b.y, 100f)
        // A corner that keeps proportions follows the larger change: 300 x 150, top-left unmoved.
        val c = resizeFrame(f, FrameHandle.BottomRight, 100f, 10f, true)
        near(c.w, 300f); near(c.h, 150f); near(c.x, 100f); near(c.y, 100f)
        // The same drag without the lock only changes what was dragged.
        val free = resizeFrame(f, FrameHandle.BottomRight, 100f, 10f, false)
        near(free.w, 300f); near(free.h, 110f)
        // Never below the minimum, and the far (left) edge stays put.
        val tiny = resizeFrame(f, FrameHandle.Right, -500f, 0f, false)
        near(tiny.w, 4f); near(tiny.x, 100f)
        // Not a usable drag: unchanged.
        assertEquals(f, resizeFrame(f, FrameHandle.Right, Float.NaN, 0f, false))
    }

    @Test
    fun aTurnedFrameIsResizedAlongItsOwnAxes() {
        // Turned a quarter turn clockwise: its right side now faces down the page.
        val f = FrameRect(100f, 100f, 200f, 100f, 90f)
        val at = handlePoint(f, FrameHandle.Right)
        near(at.x, 200f); near(at.y, 250f)
        // Dragging that side 40 points further down widens the frame by 40 along its own x axis.
        val r = resizeFrame(f, FrameHandle.Right, 0f, 40f, false)
        near(r.w, 240f); near(r.h, 100f)
        // Its far side (the frame's left, the page's top) has not moved: at page (200, 50) before and after.
        val before = handlePoint(f, FrameHandle.Left); val after = handlePoint(r, FrameHandle.Left)
        near(before.x, after.x, "far x"); near(before.y, after.y, "far y")
        near(after.y, 50f)
    }

    @Test
    fun theRotationHandleTurnsTheFrameTowardsThePointer() {
        val f = FrameRect(100f, 100f, 200f, 100f, 0f)
        near(rotateHandlePoint(f, 20f).y, 80f); near(rotateHandlePoint(f, 20f).x, 200f)
        near(rotationFor(f, 200f, 50f), 0f)       // straight above
        near(rotationFor(f, 300f, 150f), 90f)     // to the right
        near(rotationFor(f, 200f, 250f), 180f)    // below
        near(rotationFor(f, 100f, 150f), 270f)    // to the left
        // Close to a multiple of 15 degrees it snaps; further away it does not.
        val near92 = rotationFor(f, 200f + 100f * kotlin.math.sin(92f * 0.0174533f), 150f - 100f * kotlin.math.cos(92f * 0.0174533f))
        near(near92, 90f)
        val at100 = rotationFor(f, 200f + 100f * kotlin.math.sin(100f * 0.0174533f), 150f - 100f * kotlin.math.cos(100f * 0.0174533f))
        near(at100, 100f)
        near(rotationFor(f, Float.NaN, 0f), 0f)
    }

    @Test
    fun movingAndTheCommandsThatApplyAChange() {
        val frame = com.appthere.loki.text.engine.ObjectFrame(com.appthere.loki.text.engine.PageRect(2, 100f, 100f, 200f, 100f), 0f, true, "shape")
        val moved = moveFrame(frame.rect(), 10f, -5f)
        near(moved.x, 110f); near(moved.y, 95f)
        // A move sends only the place; a resize adds the sizes that changed.
        val move = moveParams(frame, moved)
        assertTrue("x" in move && "y" in move && "width" !in move && "height" !in move)
        assertEquals("2", move["page"].toString())
        val resize = resizeCommand(frame, resizeFrame(frame.rect(), FrameHandle.Right, 50f, 0f, false))!!.second
        assertTrue("x" in resize && "width" in resize && "height" !in resize)
        // An object in the text has no place of its own: a place sent with its new size would make it float (#49).
        val inText = com.appthere.loki.text.engine.ObjectFrame(com.appthere.loki.text.engine.PageRect(2, 100f, 100f, 200f, 100f), 0f, false, "shape")
        val grown = resizeCommand(inText, resizeFrame(inText.rect(), FrameHandle.Left, -50f, 0f, false))!!.second
        assertTrue("width" in grown && "x" !in grown && "y" !in grown && "page" !in grown)
        // A floating object in a table cell can't be moved, so the engine would refuse a place; a chart takes only a size (#277).
        val box = com.appthere.loki.text.engine.PageRect(2, 100f, 100f, 200f, 100f)
        val inCell = com.appthere.loki.text.engine.ObjectFrame(box, 0f, true, "shape", movable = false)
        val (cellCommand, cellParams) = resizeCommand(inCell, resizeFrame(inCell.rect(), FrameHandle.Left, -50f, 0f, false))!!
        assertEquals("arrange.bounds", cellCommand)
        assertEquals(setOf("width"), cellParams.keys)
        val chart = com.appthere.loki.text.engine.ObjectFrame(box, 0f, true, "object", sizeOnly = true)
        val (chartCommand, chartParams) = resizeCommand(chart, resizeFrame(chart.rect(), FrameHandle.Left, -50f, 0f, false))!!
        assertEquals("picture.size", chartCommand)
        assertEquals(setOf("width", "lockAspect"), chartParams.keys)
        // Dragged along its own edge, a side handle changes nothing.
        assertEquals(null, resizeCommand(chart, resizeFrame(chart.rect(), FrameHandle.Left, 0f, 30f, false)))
        // The bridge's own words for the two: the Format Shape pane offers a place only where one is taken.
        fun told(more: String) = parseSelectionGeometry(
            Json.parseToJsonElement("""{"object":{"page":0,"x":1,"y":1,"w":9,"h":9,"floating":true,$more}}""") as kotlinx.serialization.json.JsonObject,
        ).obj!!.takesPlace
        assertTrue(told(""""movable":true,"sizeOnly":false"""))
        assertTrue(!told(""""movable":false,"sizeOnly":false""") && !told(""""movable":true,"sizeOnly":true"""))
    }

    @Test
    fun aDoubleTapIsTwoCloseTapsInQuickSuccession() {
        val a = Offset(100f, 100f)
        assertTrue(isDoubleTap(200, a, Offset(110f, 95f), 40f))
        // Too slow, too far on either axis, or a clock that went backwards: not a double tap.
        assertTrue(!isDoubleTap(400, a, a, 40f))
        assertTrue(!isDoubleTap(100, a, Offset(160f, 100f), 40f))
        assertTrue(!isDoubleTap(100, a, Offset(100f, 160f), 40f))
        assertTrue(!isDoubleTap(-5, a, a, 40f))
    }

    @Test
    fun theSelectionReplyTellsWhichStoryTheCaretIsIn() {
        fun hf(json: String) = parseSelectionGeometry(Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonObject).hf
        assertEquals("header", hf("""{"caret":null,"rects":[],"hf":"header"}"""))
        assertEquals("footer", hf("""{"hf":"footer"}"""))
        assertEquals(null, hf("""{"hf":null}"""))
        assertEquals(null, hf("""{"hf":"sidebar"}"""))
        assertEquals(null, hf("""{}"""))
        // The tab shows only while the engine says a header or footer is being edited.
        assertTrue("Header & Footer" in CONTEXTUAL_ORDER)
        val state = parseCommandState(Json.parseToJsonElement("""{"disabled":{},"on":[],"contextual":["Header & Footer"]}"""))
        assertEquals(listOf("Header & Footer"), state.contextual)
    }

    @Test
    fun pinchZoomSettlesInSmallStepsWithinTheLimits() {
        assertEquals(1.5f, settleZoom(1f, 1.52f, 2f), 0.0001f)
        assertEquals(2f, settleZoom(1.5f, 3f, 2f))
        assertEquals(0.25f, settleZoom(1f, 0.1f, 2f))
        // Not a usable pinch: the zoom stays.
        assertEquals(1.25f, settleZoom(1.25f, Float.NaN, 2f))
        assertEquals(1.25f, settleZoom(1.25f, 0f, 2f))
        // A dense phone reaches the render limit before the desktop's 200%; a desktop does not.
        assertTrue(maxZoomFor(2.625f) in 1f..1.6f)
        assertEquals(2f, maxZoomFor(1f))
        assertTrue(maxZoomFor(0f) >= 1f && maxZoomFor(100f) >= 1f)
    }
}
