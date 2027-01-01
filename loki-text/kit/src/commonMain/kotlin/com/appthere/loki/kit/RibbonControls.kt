package com.appthere.loki.kit

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import kotlinx.serialization.json.JsonObject
import androidx.compose.material3.TextButton
import androidx.compose.material3.Slider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Lucide

private val CONTROL_HEIGHT = 28.dp
private val CONTROL_SHAPE = RoundedCornerShape(4.dp)

/**
 * Draws a command's icon at a size: the app sets it, because which icon a command has is the app's
 * choice. Without it a [RibbonButton] shows its caption alone, and an icon-only one its frame.
 */
val LocalCommandIcon = staticCompositionLocalOf<@Composable (id: String, size: Dp) -> Unit> { { _, _ -> } }

/** The chevron that opens a box's or a split button's list. */
@Composable
private fun DropdownChevron(size: Dp) = Icon(Lucide.ChevronDown, contentDescription = null, modifier = Modifier.size(size))

/** A size as it is written in the box: `11`, `10.5`. */
fun sizeText(size: Float?): String = when {
    size == null || !size.isFinite() -> ""
    size == size.toInt().toFloat() -> size.toInt().toString()
    else -> size.toString()
}

/** The point sizes in the Font Size menu; the engine's own list (`format.growFont` steps through it). */
val FONT_SIZES = listOf(8, 9, 10, 11, 12, 14, 16, 18, 20, 22, 24, 26, 28, 36, 48, 72)

/** The largest font size a person can type, in points, as in Word. */
private const val MAX_FONT_SIZE = 1638f

/** What a typed size may be: Word allows 1 to 1638 pt. Anything else is ignored. */
fun parseFontSize(text: String): Float? = text.trim().toFloatOrNull()?.takeIf { it.isFinite() && it in 1f..MAX_FONT_SIZE }

/** A colour choice: the [name] it is announced by, the [param] the command takes, and how it looks. */
class Swatch(val name: String, val param: String, val color: Color)

/** `RRGGBB` or `#RRGGBB` as its three channels, or null when it isn't six hex digits. */
fun parseHexColor(text: String): Triple<Int, Int, Int>? {
    val h = text.trim().removePrefix("#")
    if (h.length != HEX_DIGITS || !h.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
    val v = h.toInt(HEX)
    return Triple(v shr RED_SHIFT and CHANNEL_MASK, v shr GREEN_SHIFT and CHANNEL_MASK, v and CHANNEL_MASK)
}

/** Three channels (clamped to 0..255) as `RRGGBB`. */
fun hexOf(r: Int, g: Int, b: Int): String =
    listOf(r, g, b).joinToString("") { it.coerceIn(0, CHANNEL_MASK).toString(HEX).padStart(2, '0') }.uppercase()

/** How a [RibbonButton] is laid out. */
enum class ButtonSize {
    /** An icon over a one- or two-line caption; the ribbon's large button. */
    Big,
    /** An icon beside its caption. */
    Labeled,
    /** An icon alone; the caption is in the tooltip. */
    Icon,
}

/**
 * A ribbon button: the command's icon, large with a small caption under it ([ButtonSize.Big]),
 * small with the caption beside it ([ButtonSize.Labeled]) or alone ([ButtonSize.Icon]). The tooltip
 * names the command and its shortcut, and says why the button is off when it is.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RibbonButton(
    iconId: String,
    label: String,
    size: ButtonSize,
    shortcut: String = "",
    disabledReason: String? = null,
    checked: Boolean = false,
    /** Is it a toggle? Then it says whether it is on or off. */
    toggleable: Boolean = false,
    /** Whether pressing it opens a menu, which keytips then go on into. */
    opensMenu: Boolean = false,
    /**
     * The name drawn on a large or labelled button, when [label] is too long for it: a shorter name that [label] starts
     * with, so what is read out begins with what is seen. [label] is still its name, in the tooltip and to a screen reader.
     */
    caption: String = label,
    onClick: () -> Unit,
) {
    val tip = if (shortcut.isEmpty()) label else "$label  (${displayShortcut(shortcut)})"
    val bg = if (checked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val keytip = rememberKeytip(label, disabledReason == null, onClick, opensMenu = opensMenu)
    Box {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(if (disabledReason == null) tip else "$tip — $disabledReason") } },
        state = rememberTooltipState(),
    ) {
        // Material pads a clickable Surface out to a 48 dp touch target; the ribbon's own sizes apply here.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Surface(onClick = onClick, enabled = disabledReason == null, shape = CONTROL_SHAPE, color = bg,
            modifier = Modifier.alpha(if (disabledReason == null) 1f else 0.45f).semantics {
                // An icon alone says nothing, and the tooltip that does isn't part of the button.
                // A shorter caption than the name (or none) isn't the button's whole name: say it, as a screen reader
                // reads a name in place of the text drawn.
                if (size == ButtonSize.Icon || caption != label) contentDescription = label
                if (toggleable) toggleableState = ToggleableState(checked)
            },
        ) {
            when (size) {
                ButtonSize.Big -> Column(
                    Modifier.widthIn(min = 52.dp, max = 72.dp).padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LocalCommandIcon.current(iconId, 28.dp)
                    Text(
                        caption,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                ButtonSize.Labeled -> Row(Modifier.height(CONTROL_HEIGHT).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    LocalCommandIcon.current(iconId, 16.dp)
                    Text(caption, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp))
                }
                ButtonSize.Icon -> Box(Modifier.size(CONTROL_HEIGHT + 4.dp), contentAlignment = Alignment.Center) { LocalCommandIcon.current(iconId, 18.dp) }
            }
        }
        }
    }
    KeytipBadge(keytip)
    }
}

/** The thin outlined frame behind the font and size boxes. */
@Composable
fun FieldFrame(width: Dp, content: @Composable () -> Unit) {
    Surface(
        shape = CONTROL_SHAPE,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier.width(width).height(CONTROL_HEIGHT),
        content = content,
    )
}

/**
 * A box showing [text] with a chevron that opens a scrolling list of [options]; picking one calls
 * [onPick]. The option equal to [text] is drawn bold. Used for the font name.
 */
@Composable
fun DropdownField(text: String, width: Dp, options: List<String>, placeholder: String, previews: Map<String, FontFamily> = emptyMap(), onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        KeytipTarget(tr(placeholder), { open = true }, opensMenu = true) {
            FieldFrame(width) {
                Row(Modifier.clickable { open = true }.padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text.ifEmpty { placeholder },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (text.isEmpty()) MaterialTheme.colorScheme.outline else Color.Unspecified,
                        fontFamily = previews[text],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    DropdownChevron(16.dp)
                }
            }
        }
        KeytipDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val list = rememberLazyListState()
            KeytipPaging(list) { list.layoutInfo.viewportSize.height }
            // A list of hundreds of families: lazy, and a fixed height so the menu doesn't grow past the window.
            // A fixed size: a menu measures its content's intrinsic width, which a lazy list can't answer.
            LazyColumn(Modifier.width(width.coerceAtLeast(200.dp)).height(320.dp), state = list) {
                items(options) { name ->
                    val pick = { open = false; onPick(name) }
                    KeytipTarget(name, pick, badge = Alignment.CenterEnd) {
                        Text(
                            name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (name == text) FontWeight.Bold else FontWeight.Normal,
                            fontFamily = previews[name],
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clickable(onClick = pick).padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The Font Size box: type a size and press Enter/Done, or pick from the chevron's list. A value
 * that isn't a size (see [parseFontSize]) is dropped and the box goes back to the current size.
 */
@Composable
fun SizeField(size: Float?, onPick: (Float) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shown = sizeText(size)
    // Starts over when the selection's size changes.
    var typed by remember(shown) { mutableStateOf(shown) }
    Box {
        KeytipTarget(tr("Font Size"), { open = true }, opensMenu = true) {
            FieldFrame(60.dp) {
                Row(Modifier.padding(start = 6.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = typed,
                        onValueChange = { v -> typed = v.filter { it.isDigit() || it == '.' }.take(6) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { parseFontSize(typed)?.let(onPick) ?: run { typed = shown } }),
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.size(24.dp).testTag("sizes").clickable { open = true }, contentAlignment = Alignment.Center) { DropdownChevron(16.dp) }
                }
            }
        }
        KeytipDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.width(80.dp)) {
                for (s in FONT_SIZES) {
                    val pick = { open = false; onPick(s.toFloat()) }
                    KeytipTarget(s.toString(), pick, badge = Alignment.CenterEnd) {
                        Text(
                            s.toString(),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (size == s.toFloat()) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.fillMaxWidth().clickable(onClick = pick).padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

/** An icon button that opens a list of text choices (Line Spacing). [checked] marks the current one. */
@Composable
fun IconMenuButton(
    iconId: String,
    label: String,
    choices: List<String>,
    checked: String?,
    disabledReason: String?,
    size: ButtonSize = ButtonSize.Icon,
    onPick: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RibbonButton(iconId, label, size, disabledReason = disabledReason, opensMenu = true) { open = true }
        }
        KeytipDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            choices.forEachIndexed { i, c -> MenuTextRow((if (c == checked) "✓ " else "    ") + c, c) { open = false; onPick(i) } }
        }
    }
}

/** The narrow arrow beside a split button, which opens its menu. */
@Composable
private fun SplitArrow(label: String, disabledReason: String?, onOpen: () -> Unit) {
    val name = trf("{name} options", "name" to label)
    KeytipTarget(name, onOpen, enabled = disabledReason == null, opensMenu = true) {
        Box(
            Modifier.height(CONTROL_HEIGHT + 4.dp).width(14.dp).clickable(enabled = disabledReason == null, role = Role.Button, onClick = onOpen).semantics { contentDescription = name },
            contentAlignment = Alignment.Center,
        ) {
            DropdownChevron(12.dp)
        }
    }
}

/**
 * A line of text in a menu that does something when pressed, reached by keytip under its [name]. [selected], when not
 * null, is said to a screen reader as the row's state (a ticked choice), not only drawn as a tick. Not [enabled], it is
 * greyed out; [opensMenu] is for a row that opens another menu, which takes over the keytips.
 */
@Composable
fun MenuTextRow(text: String, name: String = text, selected: Boolean? = null, enabled: Boolean = true, opensMenu: Boolean = false, onClick: () -> Unit) {
    KeytipTarget(name, onClick, enabled, opensMenu = opensMenu, badge = Alignment.CenterEnd) {
        val state = if (selected == null) Modifier else Modifier.semantics { this.selected = selected }
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f).then(state).clickable(enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

/**
 * A split colour button: the icon with a bar of the last colour under it, which applies that colour
 * again; and a chevron that opens the palette. [onApply] gets a [Swatch.param], or null for the
 * "no colour" row ([noneLabel]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorSplitButton(
    iconId: String,
    label: String,
    palette: List<Swatch>,
    initial: Swatch,
    noneLabel: String,
    disabledReason: String?,
    /** Adds More Colors…, for a colour that isn't in [palette]. */
    custom: Boolean = false,
    /** Whether a sticky mode (such as Text Highlight Color) is currently active. */
    checked: Boolean = false,
    toggleable: Boolean = false,
    /** Clicking the button face instead of picking from the palette; defaults to [onApply]. */
    onFaceClick: ((String?) -> Unit)? = null,
    onApply: (String?) -> Unit,
) {
    var last by remember { mutableStateOf(initial) }
    var open by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        ColorDialog(last.color, onPick = { hex ->
            picking = false
            parseHexColor(hex)?.let { (r, g, b) -> last = Swatch("Custom", hex, Color(r, g, b)) }
            onApply(hex)
        }, onDismiss = { picking = false })
    }
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.BottomCenter) {
                RibbonButton(
                    iconId, label, ButtonSize.Icon,
                    // While a sticky mode is on, clicking its button can still turn it off even in a protected spot.
                    disabledReason = if (checked) null else disabledReason,
                    checked = checked,
                    toggleable = toggleable,
                ) { (onFaceClick ?: onApply)(last.param) }
                Box(Modifier.padding(bottom = 4.dp).width(16.dp).height(3.dp).background(last.color))
            }
            SplitArrow(label, disabledReason) { open = true }
        }
        KeytipDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            FlowRow(Modifier.widthIn(max = 36.dp * 4 + 16.dp).padding(horizontal = 8.dp), maxItemsInEachRow = 4) {
                for (sw in palette) {
                    val pick = { last = sw; open = false; onApply(sw.param) }
                    ColorSwatch(sw.color, tr(sw.name), 32.dp, onPick = pick)
                }
            }
            MenuTextRow(noneLabel) { open = false; onApply(null) }
            if (custom) MenuTextRow("More Colors…") { open = false; picking = true }
        }
    }
}

/**
 * One colour of a menu's palette: a box of [color], reached by keytip under [name], the colour's name, which is also
 * what a screen reader hears. With [chosen] it is one of a group of radio buttons that says whether it is the chosen
 * colour, which a thicker border also shows; without, it is a button that applies the colour.
 */
@Composable
fun ColorSwatch(color: Color, name: String, size: Dp, chosen: Boolean? = null, onPick: () -> Unit) {
    val shape = RoundedCornerShape(4.dp)
    val press = if (chosen == null) Modifier.clickable(role = Role.Button, onClick = onPick) else Modifier.selectable(chosen, role = Role.RadioButton, onClick = onPick)
    KeytipTarget(name, onPick) {
        Box(
            Modifier.padding(2.dp).size(size).background(color, shape)
                .border(if (chosen == true) 3.dp else 0.dp, MaterialTheme.colorScheme.primary, shape)
                .then(press)
                .semantics { contentDescription = name },
        )
    }
}

/**
 * One row of a [SplitMenuButton]: [command] runs with [params]. A blank [command] makes it a heading, or with [more] a
 * row that opens a menu of those. Not [enabled], the row is greyed out.
 */
class MenuChoice(
    val label: String,
    val command: String = "",
    val params: JsonObject = JsonObject(emptyMap()),
    val checked: Boolean = false,
    val more: List<MenuChoice> = emptyList(),
    val enabled: Boolean = true,
)

/**
 * A button that runs its command when pressed, with a chevron that opens a list of variants. [size] is the button's, as
 * [RibbonButton] draws it: an icon alone by default, or with its name beside or under it.
 */
@Composable
fun SplitMenuButton(
    iconId: String,
    label: String,
    checked: Boolean,
    disabledReason: String?,
    choices: List<MenuChoice>,
    onClick: () -> Unit,
    size: ButtonSize = ButtonSize.Icon,
    /** A shorter name to draw, as [RibbonButton]'s `caption`. */
    caption: String = label,
    onPick: (MenuChoice) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RibbonButton(iconId, label, size, disabledReason = disabledReason, checked = checked, caption = caption, onClick = onClick)
            SplitArrow(label, disabledReason) { open = true }
        }
        KeytipDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (c in choices) {
                if (c.more.isNotEmpty()) SubmenuRow(c) { open = false; onPick(it) } else ChoiceRow(c) { open = false; onPick(c) }
            }
        }
    }
}

/** A [MenuChoice] in its menu: a row that is pressed, or a heading. */
@Composable
private fun ChoiceRow(c: MenuChoice, onPick: () -> Unit) {
    if (c.command.isEmpty()) {
        Text(c.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
    } else {
        MenuTextRow((if (c.checked) "✓ " else "    ") + c.label, c.label, selected = c.checked, enabled = c.enabled, onClick = onPick)
    }
}

/** A row that opens a menu of its own over the one it is in; choosing there closes both, and Esc goes back to this one. */
@Composable
private fun SubmenuRow(c: MenuChoice, onPick: (MenuChoice) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        MenuTextRow("    ${c.label} ›", c.label, enabled = c.enabled, opensMenu = true) { open = true }
        KeytipDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (m in c.more) ChoiceRow(m) { open = false; onPick(m) }
        }
    }
}

/** More Colors: red, green and blue sliders and a hex box, with a preview. [onPick] gets `RRGGBB`. */
@Composable
fun ColorDialog(initial: Color, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var r by remember { mutableStateOf((initial.red * 255).toInt()) }
    var g by remember { mutableStateOf((initial.green * 255).toInt()) }
    var b by remember { mutableStateOf((initial.blue * 255).toInt()) }
    var hex by remember { mutableStateOf(hexOf(r, g, b)) }
    fun channels(nr: Int, ng: Int, nb: Int) { r = nr; g = ng; b = nb; hex = hexOf(nr, ng, nb) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("More Colors")) },
        text = {
            Column {
                Box(Modifier.fillMaxWidth().height(40.dp).background(Color(r, g, b), RoundedCornerShape(6.dp)))
                for ((name, v, set) in listOf<Triple<String, Int, (Int) -> Unit>>(
                    Triple("Red", r) { channels(it, g, b) }, Triple("Green", g) { channels(r, it, b) }, Triple("Blue", b) { channels(r, g, it) },
                )) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(48.dp))
                        Slider(value = v.toFloat(), onValueChange = { set(it.toInt()) }, valueRange = 0f..255f, modifier = Modifier.weight(1f))
                    }
                }
                OutlinedTextField(
                    hex,
                    { t ->
                        hex = t.take(7)
                        parseHexColor(hex)?.let { (nr, ng, nb) -> r = nr; g = ng; b = nb }
                    },
                    label = { Text(tr("Hex")) },
                    singleLine = true,
                    isError = parseHexColor(hex) == null,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onPick(hexOf(r, g, b)) }) { Text(tr("OK")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}
