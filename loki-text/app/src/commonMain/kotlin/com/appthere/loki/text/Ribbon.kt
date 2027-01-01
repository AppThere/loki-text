package com.appthere.loki.text

import com.appthere.loki.kit.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.SlidersHorizontal
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import com.composables.icons.lucide.ArrowDownRight
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.Lucide
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Commands that look parameterless to [runsWithoutParams] but fail without input: their params
 * are optional keys with a rule in prose ("give `tag` or `source`", "`path` or `text`"), or they
 * act on an id a control has to supply. They need a dialog or control, so no plain button.
 */
internal val NEEDS_INPUT = setOf(
    "format.font", "styles.addToGallery", "layout.size", "design.themeColors",
    "references.citation", "references.markCitation", "references.markEntry",
    "select.addObject", "select.objects",
    "review.compare", "review.combine", "review.resolveComment",
    "tools.updateStyles",
)

/**
 * What the engine says about its commands right now: those that can't run (with the reason) and
 * the toggles that are on (bold at the caret, the ruler showing, …). From `loki.commandState`.
 */
class CommandState(
    override val disabled: Map<String, String>,
    override val on: Set<String>,
    val layout: LayoutState = LayoutState.EMPTY,
    /** The contextual tabs the selection brings up (Table Layout, Picture Format, …), in ribbon order. */
    val contextual: List<String> = emptyList(),
    /** The table at the caret, or null outside a table. */
    val table: TableState? = null,
    /** The selected picture, or null when none is. */
    val picture: PictureState? = null,
    /** The selected picture, shape, text box or group, for the Arrange controls; null when none is. */
    val arrange: ArrangeState? = null,
    /** The paragraph style at the caret (the default one when the paragraph names none). */
    val styleParagraph: String? = null,
    /** The character style of the text at the caret, if it has one. */
    val styleCharacter: String? = null,
    /** The selected SmartArt graphic's outline, or null when none is selected. */
    val smartArt: List<SmartArtItem>? = null,
    /** Which document is open: the same through edits, another for each new or opened one. */
    val document: Long? = null,
    /** Every command that is on or off, on or not: their buttons say which. */
    override val toggles: Set<String> = emptySet(),
    /** Whether the open document contains ODF radio groups (which Word packages flatten to locked labels). */
    val hasRadioControls: Boolean = false,
    /** Does the Insert key switch overtype on and off (File › Options › Advanced)? */
    val insertKeyOvertype: Boolean = false,
) : RibbonCommandState {
    companion object {
        val EMPTY = CommandState(emptyMap(), emptySet())
    }
}

/**
 * The paragraph and page settings at the caret that the Home and Layout menus mark as current:
 * indents and spacing in points, line spacing as a multiple, and the engine's names for the
 * section's margins and columns presets and its paper. A field is null when unknown.
 */
data class LayoutState(
    val indentLeft: Float?,
    val indentRight: Float?,
    val spaceBefore: Float?,
    val spaceAfter: Float?,
    val lineSpacing: Float?,
    val landscape: Boolean?,
    val paper: String?,
    val margins: String?,
    val columns: String?,
    /** The first line's indent from the left indent (negative: hanging), in points. */
    val firstLine: Float? = null,
    /** The paragraph's tab stops, in points from the text column's left edge, as the ruler shows them. */
    val tabs: List<TabMark> = emptyList(),
    /** The level of the caret's list (from 0), where Change List Level can change it; null elsewhere. */
    val listLevel: Int? = null,
) {
    companion object {
        val EMPTY = LayoutState(null, null, null, null, null, null, null, null, null)
    }
}

fun parseLayoutState(e: JsonElement?): LayoutState {
    val o = e as? JsonObject ?: return LayoutState.EMPTY
    fun f(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.floatOrNull
    fun t(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    return LayoutState(
        f("indentLeft"), f("indentRight"), f("spaceBefore"), f("spaceAfter"), f("lineSpacing"),
        (o["landscape"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull, t("paper"), t("margins"), t("columns"),
        firstLine = f("firstLine")?.takeIf { it.isFinite() },
        tabs = parseTabMarks(o["tabs"]),
        listLevel = t("listLevel")?.toIntOrNull(),
    )
}

/** How far apart two numbers may be and still count as the same after the engine's rounding. */
private const val ROUNDING_SLACK = 0.01f

/** Is [value] (in points or a multiple) the one the engine reports, give or take rounding? */
fun sameNumber(a: Float?, b: Float): Boolean = a != null && abs(a - b) < ROUNDING_SLACK

fun parseCommandState(state: JsonElement): CommandState {
    val o = state as? JsonObject ?: return CommandState.EMPTY
    val disabled = (o["disabled"] as? JsonObject).orEmpty().mapNotNull { (id, why) -> why.jsonPrimitive.contentOrNull?.let { id to engineReason(it) } }.toMap()
    val on = (o["on"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull }.toSet()
    val contextual = (o["contextual"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull }.filter { it in CONTEXTUAL_ORDER }
    return CommandState(disabled, on, parseLayoutState(o["layout"]), contextual, parseTableState(o["table"]), parsePictureState(o["picture"]), parseArrangeState(o["arrange"]),
        styleParagraph = ((o["styleAt"] as? JsonObject)?.get("paragraph") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull,
        styleCharacter = ((o["styleAt"] as? JsonObject)?.get("character") as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull,
        smartArt = parseSmartArt(o["smartArt"]),
        document = (o["document"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toLongOrNull(),
        toggles = (o["toggles"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull }.toSet(),
        hasRadioControls = (o["hasRadioControls"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull == true,
        insertKeyOvertype = (o["insertKeyOvertype"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull == true,
    )
}

/** A cell's sides, in the order its margins are given: top, left, bottom, right. */
private const val CELL_SIDES = 4

/** A new table's cell margins, in points: none above and below, 0.075 inch at the sides. */
private val DEFAULT_CELL_MARGINS = listOf(0f, 5.4f, 0f, 5.4f)

/**
 * The table at the caret, as the Table Design and Table Layout tabs show it: its style, the Table
 * Style Options (`table.look` keys), the caret row's set height in points (null when its text sets
 * it) and whether it is exact, the caret column's width in points, the cell alignment as
 * `table.cellAlign` names it, and the document's table styles as (id, name).
 */
data class TableState(
    val style: String?,
    val look: Map<String, Boolean>,
    val rowHeight: Float?,
    val exact: Boolean,
    val columnWidth: Float?,
    val cellAlign: String?,
    val styles: List<Pair<String, String>>,
    /** Columns in the table's grid. */
    val columns: Int = 0,
    /** `left`, `center` or `right`. */
    val align: String = "left",
    /** Preferred table width in points; null is automatic. */
    val width: Float? = null,
    val indent: Float? = null,
    /** Can the caret row break across pages? */
    val allowBreak: Boolean = true,
    /** Preferred width of the caret cell in points; null is automatic. */
    val cellWidth: Float? = null,
    /** `top`, `center` or `bottom`. */
    val valign: String = "top",
    /** Default cell margins in points: top, left, bottom, right. */
    val cellMargins: List<Float> = DEFAULT_CELL_MARGINS,
    val altTitle: String = "",
    val altText: String = "",
)

fun parseTableState(e: JsonElement?): TableState? {
    val o = e as? JsonObject ?: return null
    fun p(k: String) = o[k] as? kotlinx.serialization.json.JsonPrimitive
    val look = (o["look"] as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull?.let { k to it } }.toMap()
    val styles = (o["styles"] as? JsonArray).orEmpty().mapNotNull { st ->
        val so = st as? JsonObject ?: return@mapNotNull null
        val id = (so["id"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        id to ((so["name"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull ?: id)
    }
    return TableState(
        style = p("style")?.contentOrNull,
        look = look,
        rowHeight = p("rowHeight")?.floatOrNull?.takeIf { it.isFinite() },
        exact = p("exact")?.booleanOrNull == true,
        columnWidth = p("columnWidth")?.floatOrNull?.takeIf { it.isFinite() },
        cellAlign = p("cellAlign")?.contentOrNull,
        styles = styles,
        columns = p("columns")?.intOrNull?.coerceAtLeast(0) ?: 0,
        align = p("align")?.contentOrNull ?: "left",
        width = p("width")?.floatOrNull?.takeIf { it.isFinite() },
        indent = p("indent")?.floatOrNull?.takeIf { it.isFinite() },
        allowBreak = p("allowBreak")?.booleanOrNull != false,
        cellWidth = p("cellWidth")?.floatOrNull?.takeIf { it.isFinite() },
        valign = p("valign")?.contentOrNull ?: "top",
        cellMargins = (o["cellMargins"] as? JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.floatOrNull?.takeIf { f -> f.isFinite() } }
            ?.takeIf { it.size == CELL_SIDES } ?: DEFAULT_CELL_MARGINS,
        altTitle = p("altTitle")?.contentOrNull.orEmpty(),
        altText = p("altText")?.contentOrNull.orEmpty(),
    )
}

/** The main tabs, in ribbon order. */
internal val TAB_ORDER = listOf("Home", "Insert", "Draw", "Design", "Layout", "References", "Mailings", "Review", "View", "Developer", "Citations")

/**
 * Tabs that only make sense with something selected. [parseRibbon] builds them like any other tab;
 * [visibleTabs] shows the ones the engine says the selection brings up (`CommandState.contextual`).
 */
internal val CONTEXTUAL_ORDER = listOf(
    "Table Design", "Table Layout", "Picture Format", "Shape Format", "SmartArt Design", "Chart Design", "Equation", "Outlining", "Header & Footer",
)

/** [tabs] with the contextual tabs the selection doesn't bring up left out. */
fun visibleTabs(tabs: List<RibbonTab>, state: CommandState): List<RibbonTab> =
    tabs.filter { it.name !in CONTEXTUAL_ORDER || it.name in state.contextual }

/**
 * The Home tab's groups in the order people expect (the engine lists them by first command):
 * the clipboard, then text, then paragraphs, styles, and editing last. Groups it does not name keep
 * their place after these.
 */
internal val HOME_GROUP_ORDER = listOf("Clipboard", "Font", "Paragraph", "Styles", "Editing")

/** [groups] of [tab] in the order that tab's layout wants; the sort is stable, so other tabs are unchanged. */
internal fun orderGroups(tab: String, groups: List<RibbonGroup>): List<RibbonGroup> {
    if (tab != "Home") return groups
    return groups.sortedBy { g -> HOME_GROUP_ORDER.indexOf(g.name).let { if (it < 0) HOME_GROUP_ORDER.size else it } }
}

/**
 * The small corner control of a group that opens its dialog or pane, as (tab, group) to command. The
 * app handles each command by opening its own dialog.
 */
internal val GROUP_LAUNCHERS = mapOf(
    ("Home" to "Font") to "format.fontDialog",
    ("Home" to "Paragraph") to "para.dialog",
    ("Home" to "Styles") to "styles.manage",
    ("Layout" to "Page Setup") to "layout.pageSetup",
    ("Layout" to "Paragraph") to "para.dialog",
)

/**
 * Loki Text's ribbon from `engine.commands`: the kit's ribbon (every listed command of each tab),
 * with the groups the app adds and Home's groups in the order people expect.
 */
fun parseRibbon(commands: JsonElement): List<RibbonTab> =
    parseRibbon(commands, LOKI_PROFILE, ::hasCustomGroup).map { t ->
        // Item labels in the interface language; tab and group names stay English (the app goes by them) and are translated where drawn.
        val groups = t.groups.map { g -> RibbonGroup(g.name, g.items.map { RibbonItem(it.id, tr(it.label), it.shortcut, it.needsInput) }) }
        RibbonTab(t.name, orderGroups(t.name, withAppGroups(t.name, groups)))
    }

/** What the Styles gallery needs to draw one style's preview (from `styles.manage`). */
data class StylePreview(
    val id: String,
    val name: String,
    val sizePt: Float?,
    val colorHex: String?,
    val bold: Boolean,
    val italic: Boolean,
    val smallCaps: Boolean,
)

/**
 * The gallery style to mark for the caret: its character style when the gallery has it (a
 * character style in the text wins, as in Word), else its paragraph style; null when neither is in
 * the gallery.
 */
internal fun currentStyle(styles: List<StylePreview>, state: CommandState): String? =
    listOfNotNull(state.styleCharacter, state.styleParagraph).firstOrNull { id -> styles.any { it.id == id } }

/** The styles shown in the gallery, in the engine's recommended order. */
fun parseStyles(manage: JsonElement): List<StylePreview> = (manage as? JsonArray).orEmpty().mapNotNull { e ->
    val o = e as? JsonObject ?: return@mapNotNull null
    if (o["inGallery"]?.jsonPrimitive?.booleanOrNull != true || o["hidden"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null
    val f = o["format"] as? JsonObject ?: JsonObject(emptyMap())
    StylePreview(
        id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
        name = o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
        sizePt = f["size"]?.jsonPrimitive?.floatOrNull,
        colorHex = f["color"]?.jsonPrimitive?.contentOrNull,
        bold = f["bold"]?.jsonPrimitive?.booleanOrNull == true,
        italic = f["italic"]?.jsonPrimitive?.booleanOrNull == true,
        smallCaps = f["smallCaps"]?.jsonPrimitive?.booleanOrNull == true,
    )
}

/** `RRGGBB`: six hexadecimal digits, read as an opaque colour. */
private const val HEX_DIGITS = 6
private const val HEX = 16
private const val OPAQUE = 0xFF000000.toInt()

/** `RRGGBB` as a colour, or null when it isn't one. */
private fun hexColor(hex: String?): Color? = hex?.takeIf { it.length == HEX_DIGITS }?.toIntOrNull(HEX)?.let { Color(OPAQUE or it) }

/** One style, drawn the way it looks, with its name; click applies it. */
@Composable
private fun StyleChip(style: StylePreview, current: Boolean = false, onClick: () -> Unit) {
    val surface = MaterialTheme.colorScheme.surfaceContainerLowest
    // A dark style colour would vanish on a dark theme; use the theme's text colour there.
    val color = hexColor(style.colorHex)?.takeIf { abs(it.luminance() - surface.luminance()) > 0.3f } ?: MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(4.dp),
        // The style at the caret is outlined in the accent colour, as Word marks it.
        border = if (current) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = surface,
        modifier = Modifier.padding(end = 4.dp, bottom = 4.dp).width(76.dp),
    ) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(30.dp), contentAlignment = Alignment.Center) {
                Text(
                    "AaBb",
                    color = color,
                    // Document points on a ribbon-sized preview: keep the relative sizes, bounded.
                    fontSize = ((style.sizePt ?: 11f) * 1.1f).coerceIn(12f, 22f).sp,
                    fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (style.italic) FontStyle.Italic else FontStyle.Normal,
                    letterSpacing = if (style.smallCaps) 1.sp else 0.sp,
                    maxLines = 1,
                )
            }
            Text(style.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Loki Text's ribbon: the kit's [Ribbon] with the contextual tabs the selection brings up, the groups this app draws
 * itself (font boxes, colours, tables, pictures, equations), the Styles gallery, and the Header & Footer tab brought
 * up on entering a header or footer, as Word does.
 */
@Composable
fun LokiRibbon(
    tabs: List<RibbonTab>,
    styles: List<StylePreview>,
    onApplyStyle: (String) -> Unit,
    onRun: (String) -> Unit,
    state: CommandState = CommandState.EMPTY,
    sizeClass: SizeClass = SizeClass.Expanded,
    /** Quick-access buttons; the full ribbon leaves them to the caller, the smaller ones put them in their row. */
    leading: @Composable () -> Unit = {},
    /** The formatting at the selection, shown in the font and size boxes. */
    format: FormatState = FormatState.EMPTY,
    /** Font families for the font box. */
    fonts: List<String> = emptyList(),
    /** Runs a command with parameters (a font name, a colour). */
    onRunWith: (String, JsonObject) -> Unit = { _, _ -> },
    /** The page tool that is on (Draw Table, Eraser), and how to switch it. */
    tableTool: String? = null,
    onTableTool: (String?) -> Unit = {},
    /** The structures and symbols the Equation tab offers. */
    equation: EquationGallery = EquationGallery.EMPTY,
    /** Only the tab bar shows. */
    collapsed: Boolean = false,
    /** Collapses or expands the ribbon, from its button or by choosing a tab; null where it can't be collapsed. */
    onCollapse: ((Boolean) -> Unit)? = null,
    /** Active sticky text-highlighter colour name (null when off). */
    highlighterColor: String? = null,
    /** Clicking the Text Highlight Color face toggles sticky mode or applies to the selection. */
    onHighlightFace: ((String?) -> Unit)? = null,
    /** Picking a colour from the Text Highlight Color palette. */
    onHighlightPick: ((String?) -> Unit)? = null,
) {
    val shown = remember(tabs, state.contextual) { visibleTabs(tabs, state) }
    if (shown.isEmpty()) return
    val previews = rememberPreviewFonts()
    val env = remember(tabs, state, format, fonts, previews, onRun, onRunWith, tableTool, onTableTool, equation, highlighterColor, onHighlightFace, onHighlightPick) {
        RibbonEnv(
            tabs.flatMap { t -> t.groups.flatMap { it.items } }.associateBy { it.id },
            state, format, fonts, previews, onRun, onRunWith, tableTool, onTableTool, equation,
            highlighterColor = highlighterColor, onHighlightFace = onHighlightFace, onHighlightPick = onHighlightPick,
        )
    }
    val parts = remember(env) { TextRibbonParts(env) }
    val gallery = if (styles.isEmpty()) null else RibbonGallery(
        "Home", "Styles", styles.map { it.id to it.name }, currentStyle(styles, state), onApplyStyle,
    ) { i, current, onClick -> StyleChip(styles[i], current, onClick) }
    Ribbon(
        shown, state, onRun, parts, sizeClass, leading, gallery, BarBlue,
        // Entering a header or footer brings up its tab, as Word does; the other contextual tabs wait to be chosen.
        bringUp = "Header & Footer".takeIf { it in state.contextual },
        collapsed = collapsed, onCollapse = onCollapse,
    )
}

/** What Loki Text draws itself on the kit's ribbon. */
private class TextRibbonParts(private val env: RibbonEnv) : RibbonParts {
    override fun hasIcon(id: String) = hasRibbonIcon(id)

    override fun drawsGroup(tab: String, group: String) = hasCustomGroup(tab, group)

    @Composable
    override fun Group(tab: String, group: RibbonGroup) = CustomGroup(tab, group.name, env, group.items)

    override fun hasExtras(tab: String, group: String) = hasGroupExtras(tab, group)

    @Composable
    override fun Extras(tab: String, group: String) = GroupExtras(tab, group, env)

    override fun launcher(tab: String, group: String) = GROUP_LAUNCHERS[tab to group]

    override fun panelOnly(tab: String) = narrowPanelOnly(tab)

    /** The Font group's boxes lead Home's row on a tablet; on a phone its panel and the floating toolbar have them. */
    @Composable
    override fun NarrowLead(tab: String, sizeClass: SizeClass) {
        if (tab != "Home" || sizeClass == SizeClass.Compact) return
        RibbonRule()
        // Font and size, as on the full ribbon.
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            DropdownField(env.format.font.orEmpty(), 130.dp, env.fonts, "Font", env.previews) { f -> env.onRunWith("format.font", buildJsonObject { put("name", f) }) }
            Spacer(Modifier.width(4.dp))
            SizeField(env.format.size) { sz -> env.onRunWith("format.size", buildJsonObject { put("size", sz) }) }
        }
    }
}

/** A saveable file carried inside a selected embedded object (picture). */
data class EmbeddedFileInfo(
    val name: String,
    val part: String,
    val openable: Boolean,
    val canOpenWith: Boolean,
)

/**
 * The selected picture, as Picture Format shows it: display size in points, crop as fractions of
 * the source (left, top, right, bottom), and its alt text, title and decorative mark.
 */
class PictureState(
    val width: Float?,
    val height: Float?,
    val crop: List<Float>,
    val alt: String,
    val title: String,
    val decorative: Boolean,
    /** The embedded file carried by this picture, or null for ordinary pictures and non-saveable objects. */
    val embeddedFile: EmbeddedFileInfo? = null,
)

fun parseEmbeddedFileInfo(e: JsonElement?): EmbeddedFileInfo? {
    val o = e as? JsonObject ?: return null
    val name = (o["name"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return null
    val part = (o["part"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull.orEmpty()
    val openable = (o["openable"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull == true
    val canOpenWith = (o["canOpenWith"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull == true
    return EmbeddedFileInfo(name, part, openable, canOpenWith)
}

fun parsePictureState(e: JsonElement?): PictureState? {
    val o = e as? JsonObject ?: return null
    fun p(k: String) = o[k] as? kotlinx.serialization.json.JsonPrimitive
    val crop = (o["crop"] as? JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.floatOrNull?.takeIf { f -> f.isFinite() } }
    return PictureState(
        width = p("width")?.floatOrNull?.takeIf { it.isFinite() && it > 0f },
        height = p("height")?.floatOrNull?.takeIf { it.isFinite() && it > 0f },
        crop = crop?.takeIf { it.size == CROP_SIDES } ?: listOf(0f, 0f, 0f, 0f),
        alt = p("alt")?.contentOrNull.orEmpty(),
        title = p("title")?.contentOrNull.orEmpty(),
        decorative = p("decorative")?.booleanOrNull == true,
        embeddedFile = parseEmbeddedFileInfo(o["embeddedFile"]),
    )
}

/**
 * Groups the app adds to a tab the engine lists elsewhere, as (tab, group, the group it goes
 * before): Picture Format gets Layout's Arrange controls, as Word shows them there too.
 */
internal val APP_GROUPS = listOf(Triple("Picture Format", "Arrange", "Size"), Triple("Shape Format", "Arrange", "Accessibility"))

/** [groups] of [tab] with its [APP_GROUPS] added (empty: the app draws them), each before its neighbour or last. */
internal fun withAppGroups(tab: String, groups: List<RibbonGroup>): List<RibbonGroup> {
    var out = groups
    for ((t, name, before) in APP_GROUPS) {
        if (t != tab || out.any { it.name == name }) continue
        val at = out.indexOfFirst { it.name == before }.takeIf { it >= 0 } ?: out.size
        out = out.take(at) + RibbonGroup(name, emptyList()) + out.drop(at)
    }
    return out
}

/** The selected object's wrapping (as `arrange.wrap` names it) and whether it moves with its paragraph. */
class ArrangeState(val wrap: String?, val moveWithText: Boolean)

fun parseArrangeState(e: JsonElement?): ArrangeState? {
    val o = e as? JsonObject ?: return null
    return ArrangeState(
        wrap = (o["wrap"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull,
        moveWithText = (o["moveWithText"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull == true,
    )
}
