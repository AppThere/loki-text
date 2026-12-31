package com.appthere.loki.text

import com.appthere.loki.kit.*

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AArrowDown
import com.composables.icons.lucide.Settings2
import com.composables.icons.lucide.StickyNote
import com.composables.icons.lucide.AlignCenterHorizontal
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.LayoutDashboard
import com.composables.icons.lucide.RotateCw
import com.composables.icons.lucide.TextWrap
import com.composables.icons.lucide.Blend
import com.composables.icons.lucide.Crop
import com.composables.icons.lucide.ImageMinus
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Scaling
import com.composables.icons.lucide.Shrink
import com.composables.icons.lucide.SquareRoundCorner
import com.composables.icons.lucide.SunMedium
import com.composables.icons.lucide.WandSparkles
import com.composables.icons.lucide.AlignHorizontalDistributeCenter
import com.composables.icons.lucide.AlignVerticalDistributeCenter
import com.composables.icons.lucide.BetweenHorizontalEnd
import com.composables.icons.lucide.BetweenHorizontalStart
import com.composables.icons.lucide.BetweenVerticalEnd
import com.composables.icons.lucide.BetweenVerticalStart
import com.composables.icons.lucide.MoveVertical
import com.composables.icons.lucide.PilcrowLeft
import com.composables.icons.lucide.Repeat
import com.composables.icons.lucide.RotateCwSquare
import com.composables.icons.lucide.Rows2
import com.composables.icons.lucide.Rows3
import com.composables.icons.lucide.SquareDashed
import com.composables.icons.lucide.SquareMinus
import com.composables.icons.lucide.SquarePen
import com.composables.icons.lucide.SquarePlus
import com.composables.icons.lucide.SquareX
import com.composables.icons.lucide.Table2
import com.composables.icons.lucide.TableCellsMerge
import com.composables.icons.lucide.TableCellsSplit
import com.composables.icons.lucide.TableProperties
import com.composables.icons.lucide.TableRowsSplit
import com.composables.icons.lucide.Trash
import com.composables.icons.lucide.UnfoldHorizontal
import com.composables.icons.lucide.FilePlus
import com.composables.icons.lucide.Menu
import com.composables.icons.lucide.SaveAll
import com.composables.icons.lucide.AArrowUp
import com.composables.icons.lucide.ALargeSmall
import com.composables.icons.lucide.Accessibility
import com.composables.icons.lucide.AppWindow
import com.composables.icons.lucide.ArrowUpDown
import com.composables.icons.lucide.Baseline
import com.composables.icons.lucide.ArrowDownAZ
import com.composables.icons.lucide.Bold
import com.composables.icons.lucide.ChevronsDown
import com.composables.icons.lucide.ChevronsUp
import com.composables.icons.lucide.Columns3
import com.composables.icons.lucide.RectangleHorizontal
import com.composables.icons.lucide.CaseSensitive
import com.composables.icons.lucide.Paintbrush
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.PaintBucket
import com.composables.icons.lucide.RemoveFormatting
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Printer
import com.composables.icons.lucide.BookA
import com.composables.icons.lucide.BookMarked
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.BringToFront
import com.composables.icons.lucide.Calendar
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.Captions
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CheckCheck
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronsLeft
import com.composables.icons.lucide.ChevronsRight
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.Columns2
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Copyright
import com.composables.icons.lucide.Droplet
import com.composables.icons.lucide.Eraser
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.File
import com.composables.icons.lucide.FileCog
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Focus
import com.composables.icons.lucide.Frame
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Grid3x3
import com.composables.icons.lucide.Group
import com.composables.icons.lucide.Hash
import com.composables.icons.lucide.Highlighter
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Italic
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.LassoSelect
import com.composables.icons.lucide.Library
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.List
import com.composables.icons.lucide.ListIndentDecrease
import com.composables.icons.lucide.ListIndentIncrease
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.ListTree
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.MousePointer2
import com.composables.icons.lucide.MoveHorizontal
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.PanelBottom
import com.composables.icons.lucide.PanelLeft
import com.composables.icons.lucide.PanelTop
import com.composables.icons.lucide.Pen
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.PencilLine
import com.composables.icons.lucide.Pilcrow
import com.composables.icons.lucide.Printer
import com.composables.icons.lucide.Quote
import com.composables.icons.lucide.Redo2
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Replace
import com.composables.icons.lucide.Ruler
import com.composables.icons.lucide.Save
import com.composables.icons.lucide.Scissors
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.SendToBack
import com.composables.icons.lucide.SeparatorHorizontal
import com.composables.icons.lucide.Sigma
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.SpellCheck
import com.composables.icons.lucide.Split
import com.composables.icons.lucide.SquareCheck
import com.composables.icons.lucide.Strikethrough
import com.composables.icons.lucide.Subscript
import com.composables.icons.lucide.Superscript
import com.composables.icons.lucide.Table
import com.composables.icons.lucide.TableOfContents
import com.composables.icons.lucide.Tag
import com.composables.icons.lucide.TextAlignCenter
import com.composables.icons.lucide.TextAlignEnd
import com.composables.icons.lucide.TextAlignJustify
import com.composables.icons.lucide.TextAlignStart
import com.composables.icons.lucide.TextCursorInput
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Type
import com.composables.icons.lucide.Underline
import com.composables.icons.lucide.Undo2
import com.composables.icons.lucide.Ungroup
import com.composables.icons.lucide.Unlink
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.X
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.ZoomOut

/*
 * Ribbon icons are Lucide (https://lucide.dev, ISC licence) through the `icons-lucide-cmp`
 * Compose Multiplatform package; see the README's credits. A command without an entry here has no
 * icon and appears by name in its group's menu.
 */

/** Each command id with an icon, built only when first drawn. */
private val ICONS: Map<String, () -> ImageVector> = mapOf(
    "file.open" to { Lucide.FolderOpen },
    "file.new" to { Lucide.FilePlus },
    "file.save" to { Lucide.Save },
    // Save As writes a copy elsewhere, so it gets a different glyph from Save.
    "file.saveAs" to { Lucide.SaveAll },
    "app.menu" to { Lucide.Menu },
    "file.print" to { Lucide.Printer },
    // Not an engine command: the About button in the quick-access toolbar.
    "app.about" to { Lucide.Info },
    "app.updates" to { Lucide.RefreshCw },
    "edit.paste" to { Lucide.ClipboardPaste },
    "edit.cut" to { Lucide.Scissors },
    "edit.copy" to { Lucide.Copy },
    "edit.findReplace" to { Lucide.Replace },
    "edit.undo" to { Lucide.Undo2 },
    "edit.redo" to { Lucide.Redo2 },
    "format.bold" to { Lucide.Bold },
    "format.italic" to { Lucide.Italic },
    "format.underline" to { Lucide.Underline },
    "format.strikethrough" to { Lucide.Strikethrough },
    "format.subscript" to { Lucide.Subscript },
    "format.superscript" to { Lucide.Superscript },
    "format.changeCase" to { Lucide.CaseSensitive },
    "para.sort" to { Lucide.ArrowDownAZ },
    "para.borders" to { Lucide.Square },
    // Not an engine command: the Home tab's two-tap Format Painter button.
    "app.formatPainter" to { Lucide.Paintbrush },
    "layout.orientation" to { Lucide.RectangleHorizontal },
    "layout.columns" to { Lucide.Columns3 },
    // Not engine commands: the Layout tab's paragraph menus.
    "app.indentLeft" to { Lucide.ListIndentIncrease },
    "app.indentRight" to { Lucide.ListIndentDecrease },
    "app.spaceBefore" to { Lucide.ChevronsUp },
    "app.spaceAfter" to { Lucide.ChevronsDown },
    "format.clear" to { Lucide.RemoveFormatting },
    // Controls with values (colours, spacing): drawn by the Home tab's own widgets, which look these up.
    "format.color" to { Lucide.Baseline },
    "format.highlight" to { Lucide.Highlighter },
    "para.lineSpacing" to { Lucide.ArrowUpDown },
    "para.shading" to { Lucide.PaintBucket },
    "ui.dropdown" to { Lucide.ChevronDown },
    "format.growFont" to { Lucide.AArrowUp },
    "format.shrinkFont" to { Lucide.AArrowDown },
    "para.bullets" to { Lucide.List },
    "para.numbering" to { Lucide.ListOrdered },
    "para.multilevel" to { Lucide.ListTree },
    "para.outdent" to { Lucide.ListIndentDecrease },
    "para.indent" to { Lucide.ListIndentIncrease },
    "para.alignLeft" to { Lucide.TextAlignStart },
    "para.alignCenter" to { Lucide.TextAlignCenter },
    "para.alignRight" to { Lucide.TextAlignEnd },
    "para.justify" to { Lucide.TextAlignJustify },
    "view.marks" to { Lucide.Pilcrow },
    "insert.pageBreak" to { Lucide.SeparatorHorizontal },
    "text.pageBreak" to { Lucide.SeparatorHorizontal },
    "insert.blankPage" to { Lucide.File },
    "insert.coverPage" to { Lucide.FileText },
    "insert.picture" to { Lucide.Image },
    "insert.textBox" to { Lucide.TextCursorInput },
    "insert.dateTime" to { Lucide.CalendarClock },
    "insert.pageNumber" to { Lucide.Hash },
    "insert.equation" to { Lucide.Sigma },
    "insert.header" to { Lucide.PanelTop },
    "insert.footer" to { Lucide.PanelBottom },
    "link.targets" to { Lucide.Link },
    "insert.removeLink" to { Lucide.Unlink },
    "table.quick" to { Lucide.Table },
    "table.fromText" to { Lucide.Table },
    "picture.removeBackground" to { Lucide.ImageMinus },
    "picture.corrections" to { Lucide.SunMedium },
    "picture.color" to { Lucide.Palette },
    "picture.effects" to { Lucide.WandSparkles },
    "picture.transparency" to { Lucide.Blend },
    "picture.compress" to { Lucide.Shrink },
    "picture.change" to { Lucide.Replace },
    "picture.reset" to { Lucide.RotateCcw },
    "picture.iconColor" to { Lucide.PaintBucket },
    "picture.style" to { Lucide.SquareRoundCorner },
    "picture.border" to { Lucide.Frame },
    "picture.altText" to { Lucide.Accessibility },
    "picture.crop" to { Lucide.Crop },
    "picture.size" to { Lucide.Scaling },
    "app.pictureOriginal" to { Lucide.Maximize },
    "app.pictureHeight" to { Lucide.MoveVertical },
    "app.pictureWidth" to { Lucide.MoveHorizontal },
    "table.draw" to { Lucide.Pencil },
    "table.eraser" to { Lucide.Eraser },
    "table.insertRowAbove" to { Lucide.BetweenHorizontalStart },
    "table.insertRowBelow" to { Lucide.BetweenHorizontalEnd },
    "table.insertColumnLeft" to { Lucide.BetweenVerticalStart },
    "table.insertColumnRight" to { Lucide.BetweenVerticalEnd },
    "table.deleteRow" to { Lucide.Rows2 },
    "table.deleteColumn" to { Lucide.Columns2 },
    "table.deleteTable" to { Lucide.Trash },
    "table.deleteCells" to { Lucide.SquareX },
    "table.merge" to { Lucide.TableCellsMerge },
    "table.split" to { Lucide.TableCellsSplit },
    "table.splitTable" to { Lucide.TableRowsSplit },
    "table.distributeRows" to { Lucide.AlignVerticalDistributeCenter },
    "table.distributeColumns" to { Lucide.AlignHorizontalDistributeCenter },
    "table.repeatHeader" to { Lucide.Repeat },
    "table.sort" to { Lucide.ArrowDownAZ },
    "table.toText" to { Lucide.FileText },
    "table.formula" to { Lucide.Sigma },
    "table.selectTable" to { Lucide.Table2 },
    "table.selectRow" to { Lucide.Rows3 },
    "table.selectColumn" to { Lucide.Columns3 },
    "table.selectCell" to { Lucide.Square },
    "table.viewGridlines" to { Lucide.Grid3x3 },
    "table.properties" to { Lucide.TableProperties },
    "table.rtl" to { Lucide.PilcrowLeft },
    "table.textDirection" to { Lucide.RotateCwSquare },
    "table.cellMargins" to { Lucide.SquareDashed },
    "table.borderPainter" to { Lucide.Paintbrush },
    "table.newStyle" to { Lucide.SquarePlus },
    "table.modifyStyle" to { Lucide.SquarePen },
    "table.deleteStyle" to { Lucide.SquareMinus },
    "table.altText" to { Lucide.Captions },
    "table.style" to { Lucide.Table },
    "table.shading" to { Lucide.PaintBucket },
    "table.borders" to { Lucide.Frame },
    "table.autofit" to { Lucide.UnfoldHorizontal },
    "app.rowHeight" to { Lucide.MoveVertical },
    "app.columnWidth" to { Lucide.MoveHorizontal },
    "insert.dropCap" to { Lucide.Type },
    "text.copyright" to { Lucide.Copyright },
    "layout.margins" to { Lucide.Frame },
    "layout.size" to { Lucide.Ruler },
    "text.columnBreak" to { Lucide.Columns2 },
    "layout.lineNumbers" to { Lucide.ListOrdered },
    "layout.pageSetup" to { Lucide.FileCog },
    "arrange.bringForward" to { Lucide.BringToFront },
    "arrange.position" to { Lucide.LayoutDashboard },
    "arrange.wrap" to { Lucide.TextWrap },
    "arrange.align" to { Lucide.AlignCenterHorizontal },
    "arrange.rotate" to { Lucide.RotateCw },
    "arrange.selectionPane" to { Lucide.Layers },
    "arrange.sendBackward" to { Lucide.SendToBack },
    "arrange.group" to { Lucide.Group },
    "arrange.ungroup" to { Lucide.Ungroup },
    "view.printLayout" to { Lucide.Printer },
    "view.webLayout" to { Lucide.Globe },
    "view.draft" to { Lucide.FileText },
    "view.outline" to { Lucide.ListTree },
    "view.readMode" to { Lucide.BookOpen },
    "view.ruler" to { Lucide.Ruler },
    "view.gridlines" to { Lucide.Grid3x3 },
    "view.navigationPane" to { Lucide.PanelLeft },
    "view.zoomIn" to { Lucide.ZoomIn },
    "view.zoomOut" to { Lucide.ZoomOut },
    "view.pageWidth" to { Lucide.MoveHorizontal },
    "view.fullScreen" to { Lucide.Maximize },
    "view.focus" to { Lucide.Focus },
    "view.darkMode" to { Lucide.Moon },
    "view.newWindow" to { Lucide.AppWindow },
    "view.split" to { Lucide.Split },
    "review.trackChanges" to { Lucide.PencilLine },
    "review.acceptAll" to { Lucide.CheckCheck },
    "review.rejectAll" to { Lucide.X },
    "review.accept" to { Lucide.Check },
    "review.acceptAndNext" to { Lucide.Check },
    "review.reject" to { Lucide.X },
    "review.rejectAndNext" to { Lucide.X },
    "review.nextChange" to { Lucide.ChevronRight },
    "review.previousChange" to { Lucide.ChevronLeft },
    "review.wordCount" to { Lucide.ALargeSmall },
    "review.spelling" to { Lucide.SpellCheck },
    "review.thesaurus" to { Lucide.BookA },
    "review.comments" to { Lucide.MessageSquare },
    "review.nextComment" to { Lucide.ChevronRight },
    "review.previousComment" to { Lucide.ChevronLeft },
    "review.resolveComment" to { Lucide.CircleCheck },
    "review.deleteComment" to { Lucide.Trash2 },
    "review.compare" to { Lucide.GitCompare },
    "review.language" to { Lucide.Languages },
    "review.restrict" to { Lucide.Lock },
    "review.readAloud" to { Lucide.Volume2 },
    "file.accessibility" to { Lucide.Accessibility },
    "references.toc" to { Lucide.TableOfContents },
    "references.caption" to { Lucide.Captions },
    "references.citation" to { Lucide.Quote },
    "ui.zotero.addEditCitation" to { Lucide.Quote },
    "ui.zotero.addNote" to { Lucide.StickyNote },
    "ui.zotero.addEditBibliography" to { Lucide.Library },
    "ui.zotero.refresh" to { Lucide.RefreshCw },
    "ui.zotero.setDocPrefs" to { Lucide.Settings2 },
    "ui.zotero.removeCodes" to { Lucide.Unlink },
    "references.bibliography" to { Lucide.Library },
    "references.updateToc" to { Lucide.RefreshCw },
    "references.updateFields" to { Lucide.RefreshCw },
    "references.updateIndex" to { Lucide.RefreshCw },
    "references.sources" to { Lucide.BookMarked },
    "references.markEntry" to { Lucide.Tag },
    "references.index" to { Lucide.ListTree },
    "design.themes" to { Lucide.Palette },
    "design.themeColors" to { Lucide.Palette },
    "design.watermark" to { Lucide.Droplet },
    "design.effects" to { Lucide.Sparkles },
    "mailings.editRecipients" to { Lucide.Users },
    "mailings.preview" to { Lucide.Eye },
    "mailings.next" to { Lucide.ChevronRight },
    "mailings.previous" to { Lucide.ChevronLeft },
    "mailings.first" to { Lucide.ChevronsLeft },
    "mailings.last" to { Lucide.ChevronsRight },
    "mailings.finish" to { Lucide.Send },
    "mailings.printDocuments" to { Lucide.Printer },
    "mailings.checkErrors" to { Lucide.CircleAlert },
    "draw.pen" to { Lucide.Pen },
    "draw.pencil" to { Lucide.Pencil },
    "draw.highlighter" to { Lucide.Highlighter },
    "draw.eraser" to { Lucide.Eraser },
    "draw.select" to { Lucide.MousePointer2 },
    "draw.lasso" to { Lucide.LassoSelect },
    "developer.checkBox" to { Lucide.SquareCheck },
    "developer.datePicker" to { Lucide.Calendar },
    "developer.richText" to { Lucide.Type },
    "developer.plainText" to { Lucide.TextCursorInput },
    "developer.picture" to { Lucide.Image },
)

private fun iconFor(id: String): ImageVector? = ICONS[id]?.invoke()

/** Does [id] have an icon (and so appear as a button rather than only in the group menu)? */
fun hasRibbonIcon(id: String): Boolean = iconFor(id) != null

@Composable
fun RibbonIcon(id: String, size: Dp = 18.dp) {
    val icon = iconFor(id) ?: return
    Icon(icon, contentDescription = null, modifier = Modifier.size(size))
}

/** [RibbonIcon] as the kit's controls draw a command's icon ([LocalCommandIcon]). */
internal val drawRibbonIcon: @Composable (id: String, size: Dp) -> Unit = { id, size -> RibbonIcon(id, size) }
