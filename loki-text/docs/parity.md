# Loki Text: parity with the WordCraft desktop front end

Status: 1 January 2027 (after the WordCraft sync of 1 January, which added no commands, and the move of shared code into Loki Kit, ending with #180). Measured against the engine's own command list (700 commands) and the egui front end
(`crates/ui-egui`). Checked by `:app:jvmTest` (`EngineCoverageTest`)
and looked at with the off-screen screenshot harness at phone (390 dp), tablet (760–800 dp) and
desktop (1280 dp) widths, light and dark. Android release builds are built and tried on devices (a
Chromebook and a Fire HD 8). iOS builds and starts on the simulator (`scripts/build-ios.sh run`) but has not been used
beyond its start screen, and the desktop app has not been tried as a whole; see [What is left](#what-is-left).

## How parity is measured

Everything in WordCraft is a command, so parity here is a question with a number for an answer:
*of the commands the engine has, how many can a person reach from this app, at every window size?*

* `ffi/src/tests.rs::kotlin_command_fixture_follows_the_engine` writes `engine.commands` to
  `app/src/jvmTest/resources/engine-commands.json` and fails when the engine and the copy differ
  (`LOKI_UPDATE_FIXTURES=1 cargo test -p loki-ffi kotlin_command_fixture` refreshes it).
* `EngineCoverageTest` reads that copy and fails when a command is neither listed (ribbon and
  all-commands list) nor a named pointer gesture, when a command that needs values has a form with
  no fields, or when the app names a command the engine does not have.

| | Before | Now |
|---|---|---|
| Commands with a way to them | roughly 500 of 678 by a source scan, and fewer on a phone (value controls were desktop-only) | 700 of 700, at every size |
| Commands outside the ribbon tabs (File › Info/Export/Options, Navigation, Reading…) | 5 (the File menu) | all, in the all-commands list |
| Commands that take a value | only those with a hand-built control | every one: its control, or a form built from its params doc |
| Not reachable | not counted | none: `POINTER_GAPS` is empty (below) |

## What gives every command a way in

| Piece | Where | What it does |
|---|---|---|
| Command form | the kit: `CommandParams.kt`, `Dialogs.kt` | Reads a params doc (`{"kind": "box\|none", "width"?: pt, "color"?: "RRGGBB"}`) into fields: choice chips, number and text boxes, a colour box with swatches, a file box with Browse, yes/no chips, and a raw JSON box as the last resort. Errors from the engine stay in the form. |
| Result dialog | the kit: `Commands.kt` (`describeResult`) | A command that reports instead of changing (Word Count, Info, Check Compatibility, Theme List…) shows its answer as named lines; **Change…** opens the same command's form. |
| All-commands list | the kit: `AllCommandsDialog.kt` | Every command by place (ribbon tabs, then File, Quick Access Toolbar, Editing, Navigation, Reading…) with search over names, places and ids. The magnifier beside Undo/Redo opens it at every size; so does `tools.search` (Alt+Q). |
| Ribbon | the kit's `parseRibbon`, drawn by `Ribbon.kt` | Lists every command of its tabs. One that needs a value is in the group's menu with an ellipsis. Groups the app draws itself have a `…` at the left of their name that lists all the group's commands. |
| Engine requests | `ffi/src/lib.rs` (`loki.uiRequests`), `MenuCommands.kt` (`handleUiRequest`) | When a command asks the front end for a dialog or a picker (`{"open": "exportPdf"}`), the app opens its own dialog, the platform picker, or that command's form. |

## Responsive layout

One size class from the window width (`Compact` < 600 dp, `Medium` < 900 dp, `Expanded`), as before.
What changed is that nothing is desktop-only any more:

| Feature | Compact (phone) | Medium (tablet) | Expanded (desktop) |
|---|---|---|---|
| Ribbon groups with value controls (font boxes, colours, spacing, table sizes, picture and shape controls) | a button named after the group opens the same controls in a panel that scrolls sideways | same | laid out in the group |
| Commands without an icon | a menu under the group's name in the scrolling row | same | the group's **More** menu |
| All commands / search | magnifier in the row | magnifier in the row | magnifier beside Undo/Redo |
| Zoom | the percentage in the status bar opens Zoom in/out, 100%, Page width, One page; pinch | −, %, + ; pinch | −, %, + ; Ctrl and the View tab |
| Task panes | above the page, 260 dp, one at a time with chips to switch | beside the page, 320 dp | beside the page, 320 dp |
| Dialogs (form, result, all-commands) | full width less a margin; title and buttons fixed, body scrolls | capped at 560 dp (720 dp for the list) | same |
| Ruler | not shown (the text reflows; there is no page to measure) | shown in Print Layout | shown in Print Layout |

## View features the app now draws

The engine's renderer draws plain pages; the egui front end adds the rest on its own canvas. Loki
Text now does the same from `view.state` (`ViewState.kt`):

* **Zoom** lives in the engine: View › Zoom, Page Width, One Page, the status bar and a pinch all
  set `view.zoom`, and each render reads it back. Fits are worked out from the window (`fitZoom`).
* **Dark pages** (View › Switch Modes), **Screen Paper Color** and Read Mode's page colour: a colour
  filter over the page image.
* **Gridlines**: a grid every eighth of an inch over the page.
* **Ruler**: margins, inch marks from the left margin, the caret paragraph's indents and tab stops;
  all of them can be dragged (see Direct manipulation below).
* **Interface theme**: light, dark, or the system's (File menu, and View › Interface Theme).
* **Task panes** (`SidePanes.kt`): Styles, Clipboard, Reviewing (accept and reject each change),
  Accessibility, Alt Text, Style Inspector and Selection join Comments in one pane host; Navigation
  keeps its own place on the left.
* **Draw tab**: with a pen, pencil or highlighter in hand a drag on the page is ink (`draw.stroke`);
  the eraser removes the stroke under a press; the lasso selects the ink inside a loop. Esc puts the
  tool down.
* **File menu**: Save as Template, Export PDF, Export Page as PNG, Export a Copy (Word, OpenDocument or RTF; the
  document keeps its own file and unsaved changes) (each asks where to write, with the right name and type on Android), Info, Properties, Options, the theme, All Commands.

## Pointer gestures

The commands whose parameters are page positions are driven by the page itself (`POINTER_GESTURES`).
What is under the pointer is the engine's to say: `loki.hit` (text position, line, selection-bar
line, text box) and `loki.tableSpot` (border, move handle, insert button, selection area), in
`ffi/src/pointer.rs`. `PageMouse.kt` turns a mouse or pen press, its moves and its release into
commands; a finger's drag still scrolls.

| Gesture | Command |
|---|---|
| Drag a table border or the corner resize handle (Shift: only the column on the left; Ctrl: share by proportion) | `table.resizeDrag` |
| Double-click a column border | `table.fitColumn` |
| Press above a column, left of a row, along a cell's edge; drag to go on selecting; Ctrl or triple-click beside a row selects the document | `table.selectAt` |
| Press an insert button (the "+" at a border) | `table.insertAt` |
| Drag the move handle past a table's top-left corner (a click selects the table) | `table.moveDrag` |
| Ctrl+click a hyperlink (on text, a picture, a shape or a text box): go to its bookmark, or open its web or email address; other addresses are refused in the status line | `loki.linkAt`, `edit.goto` |
| Double-click or triple-click, then drag: grow by words, paragraphs; Ctrl+click: sentences; the selection bar (left margin): lines, paragraphs, document | `select.dragUnit` |
| Alt+drag | `select.column` |
| Ctrl+drag a picture, shape or text box (an object in the text lands at the text position under the drop) | `arrange.copyTo` |
| Drag either end of a selected connector | `shape.connect` |
| Create Link, then tap the empty text box to continue in | `shape.link` |

They are covered by `PageMouseTest` (a fake host records the commands) and
`pointer_hit_tests_report_positions_and_table_spots` (the hit-testing against a real table). Column
border and move-handle drags show the real result as they go (`loki.preview`, below). What a selection
shades is the engine's too: the cells, the block or the text chosen (`selected_rects` in `ffi/src/lib.rs`).
All but Create Link were tried on an Android 13 Chromebook (#49) with mouse events sent over adb, and a
plain drag with a pen's; not with Shift held, nor with a real pen. Ctrl+click, Ctrl+drag and the
highlight of cells and blocks failed there; they are fixed since, but not tried on a device again.

## What is done beyond the command list

What the egui front end does itself (`ui.*` commands and its own widgets), and how far this app has
come with each. What is still missing is gathered in [What is left](#what-is-left).

* **Bespoke dialogs.** The desktop has about sixty; this app has its own Font, Paragraph, Page
  Setup, Styles, Lists, Table, Find/Replace/Go To, Insert, Print, Info, Recipient List, Customize
  Keyboard, Symbol, Date and Time, Columns, Drop Cap, Tabs, Borders and Shading, and Zoom dialogs,
  and the generated form for everything else.
  * Symbol (Insert › Symbol › More Symbols…, `SymbolDialog.kt`): sixteen Unicode subsets in a grid,
    a character code box (beyond the Basic Multilingual Plane too), the symbols used lately in this
    window, and the font to write it in; Insert keeps the dialog open. The grid is drawn in the
    interface's font, so a symbol font's own pictures show only on the page.
  * Date and Time (`DateTimeDialog.kt`): today in each format, English (United States) or Portuguese
    (Brazil), from `loki.dateFormats`, and Update automatically; it opens on the last choice. There is
    no Set as Default yet.
  * Columns (Layout › Columns › More Columns…, `ColumnsDialog.kt`): presets, the number, each column's
    width and spacing (a change is taken from the next column, so they still fill the text), equal
    widths, a line between, Apply to, and a picture of the page.
  * Drop Cap (Insert › Drop Cap, now a menu: None, Dropped, In margin, Drop Cap Options…;
    `DropCapDialog.kt`): position, font, lines and distance, starting from the paragraph's drop cap
    (`loki.dropCap`), with a picture.
  * Tabs (Paragraph › Tabs, `TabsDialog.kt`): the stops in force to pick from, a position with an
    alignment and a leader to set or clear, Clear All and the default interval. Only what changed is
    sent.
  * Borders and Shading (Home › Borders › Borders and Shading…, `BordersDialog.kt`): the sides, one
    line (style, width, colour) and the paragraph's fill, with a picture; OK is one undo step
    (`loki.runSteps`). Sides that differ keep their own lines until another line is chosen. Both
    start from `loki.paraLines` (the caret paragraph's). The desktop's Page Border tab and Apply to:
    Text are not in it.
  * Zoom (View › Zoom, `ZoomDialog.kt`): preset percentages, Page width, Whole page, Many pages, or
    a typed percentage within what the page area draws (25% up to 200%, less on a dense screen).
  * Object and list parameters are fields, not JSON (the kit's `StructuredParams.kt`): an object is a
    nested form, a list is rows to add, remove and reorder, `where X = {…}` types are followed, fixed
    pairs (`[[width pt, space after pt], …]`) are side-by-side fields, and chart data is a grid. A map
    from names (the TOC's style levels) is rows of a name and a level, rows of any length (spreadsheet
    values) are a grid, and table-style parts are rows with the part to pick and its settings (a
    part's `borders` is still a JSON box). Each
    keeps "Edit as JSON". `StructuredFieldsTest` fails when a written-out object or list in the engine's
    docs has no fields; left as JSON on purpose: engine positions (set by pressing on the page), types a
    doc names without spelling out (`CharProps`, `ParaProps`, `SectionProps`, `Source`) and the recipient
    list's rows (it has its own editor).
  * Forms start with the document's current values for the 39 commands in `FORM_DEFAULTS`: Options,
    tracking and privacy options, AutoCorrect Options, user name; margins, page layout, paper size,
    orientation, columns, vertical alignment, line numbers, page number format, document grid, text
    direction and section direction; indents, spacing, alignment, the break options and paragraph
    direction; font, size, colour, underline and its colour, character spacing, emphasis mark, paragraph
    style and proofing language; zoom, numerals, the Styles pane's dock, reading speed and skipping
    citations. Each is read with a command that only reports (`format.state`, `para.state`,
    `layout.section`, `view.state`, `readAloud.status`, `file.options`, …), and
    `FormDefaultsReadersTest` checks against a real engine that reading changes nothing. Others start
    blank: their values have no reader (character scale and position, line spacing, shading, borders,
    Reading Mode's layout, theme and design choices) or are a choice to make each time (break kind,
    symbol, table size). Chart › Edit Data starts with the chart's categories and series, read with
    the engine's `chart.data`.
  * Customize Keyboard edits the engine's key changes, and the app's own key map takes them up
    (see Customize Ribbon below). The engine answers `{custom: [{command, keys}]}`, not the
    `{assigned, removed}` its params doc describes; the dialog reads both.
* **Backstage pages**: File › Options has pages of its own (`OptionsDialog.kt`: General, Display, Proofing, Save, Language, Advanced; a list then a page on phones, side by side on wider windows). The engine's Accessibility and Agents panes have no settings in this app yet and open General. Done: the start screen (the kit's `StartScreen.kt`, given the app's name and template gallery: New, Open, templates, recent documents, unsaved
  documents), File › New from Template (`TemplateGallery.kt`: five built-in templates with first-page
  pictures, personal templates from `file.listTemplates`, theirs drawn when the gallery shows them and again
  when a file changes, up to 100 of them, Browse), File › Print (`PrintDialog.kt`: page
  preview, range, odd/even, pages to a sheet, paper, copies, what it comes to; the options go to
  `file.printPdf`), File › Info and Properties (`InfoDialog.kt`: the facts, and the properties to edit),
  and recovery of unsaved documents (the kit's `Recovery.kt`).
  Recovery: `loki-ffi` turns the engine's recovery on in the app's folder (`loki.enableRecovery`) and
  the app ticks it every two seconds (`loki.recoveryTick`); a copy of unsaved work is kept at most once
  in ten seconds (and at once when the window goes out of sight, `loki.recoveryCopyNow`), after a crash or a kill the start screen and File › Recover Unsaved Documents list it,
  and Restore opens it as an unsaved document. Don't save discards the copy. Tried on a device: type, wait,
  kill the app, relaunch, restore. The print preview
  shows the pages the window has drawn, so a far page may show only its number. On Android a recent
  document keeps the system's permission to read (and write) where it was picked
  (`takePersistableUriPermission`), and opening it from the list copies it afresh; a provider that
  refuses a persistable grant falls back to the staged copy.
* **Window management** (`WindowHost.kt`, `WindowChrome.kt`; desktop `DesktopWindows.kt`, Android in
  `MainActivity.kt`). Split shows the page area twice, each half scrolled on its own (the lower one
  follows the caret). Focus (the page on black) and Full Screen view (the pages alone, with Search) hide
  the title bar, ribbon, panes, ruler and status bar behind a slim bar, and Esc leaves them; they and
  View › Full Screen put the window in full screen (Android hides the system bars). Switch Windows lists
  the app's other windows and brings one to the front (Android: the other document tasks). On the
  desktop, Arrange All tiles the windows, View Side by Side puts two windows on the two halves of the
  screen, and Synchronous Scrolling makes them scroll together; Android places windows itself, so those
  say so. Tried on an Android device: Focus, Esc, Split, a second window and Switch Windows. The
  desktop's tiling, side by side and synchronous scrolling are covered by `DesktopWindowsTest`, not
  tried on a desktop. Untitled windows are numbered across the app while it runs: Document1, Document2…
* **Customize Ribbon / Customize Keyboard / Quick Access Toolbar** now take effect: the app reads the
  engine's layout and key changes after start-up and after each change (the kit's `Customization.kt`), shows the
  ribbon in the person's order with hidden tabs left out and their tabs and groups added, takes the
  toolbar's commands from the layout, and puts their keys over the built-in ones. They are kept in the
  settings file and put back into each fresh engine at start-up (the layout through
  `tools.customizeRibbon`'s `layout`, the keys replayed as `tools.customizeKeyboard` removals and
  assignments). Customize Ribbon has a dialog of its own (the kit's `RibbonDialog.kt`): the commands on one
  side; the tabs, the person's groups and the Quick Access Toolbar on the other; New tab, New group,
  Add, Remove, Rename, show or hide a tab, reset, and reordering by a drag handle or Move up and
  Move down. Menus,
  tooltips and the Quick Access Toolbar show the person's keys after a key change (the macOS menu bar
  falls back to its built-in key for a command whose keys were all taken away), and a change made in
  one desktop window reaches the other open windows at once (each takes up the saved settings into
  its own engine, undoing what they no longer mention; not tried on a running desktop). A
  customization dialog already open in another window shows it after its next change.
* **User name and initials** (File › Options › General) are kept in the settings file and given to every window's engine
  (`UserName.kt`), at start-up and when any window changes them. A window whose document is protected takes a new name
  up once it may. With none set the name is "Loki Text User".
* **Direct manipulation** (item 6). The ruler drags the indent markers, the margins' edges (its middle
  band) and the tab stops; a click in the text area sets a left tab and a tab dragged off it goes
  (`Ruler.kt`; the paragraph's tabs come from `loki-ffi`'s layout state). Picture Format › Crop puts
  crop handles on the picture, which trim it in one `picture.crop` (Crop Values keeps the dialog). A
  floating object being moved snaps to the page's edges, margins and middle, with the guide drawn (Alt
  moves freely); guides to other objects are not drawn. Dragging a table's column border or move handle
  shows the real result as it goes: `loki.preview` runs the command and takes it back
  (`revert_since`), so only the drag's own command is an undo step. Tried on an Android device: tab
  stops, the margin, a live column drag undone in one step, and a crop.
* **Item 7.** Done: system fonts on Android (the font database scans `/system/fonts` and the font
  APEX), Read Aloud speech on Android (Android's text-to-speech; `loki.speechVoice` holds the engine's
  player on each sentence while the app reads it; the desktop keeps the engine's own voice), interface
  size (File menu; the pages keep the screen's density), the SmartArt Text Pane (`ShapePanes.kt`) and a
  Format Shape pane (fill, line colour and width, size and position), and interface language
  (the kit's `I18n.kt`, fed by `Translations.kt`: craft-i18n's catalogs copied in from `CRAFT_I18N_DIR` at build time and never committed;
  command labels, tabs, groups, the File menu, the kit's dialog words, the app's own dialogs, panes, bars,
  messages and context menu, and counted strings by each language's plural rules (the kit's `Plurals.kt`;
  `loki.pluralTable` asks `craft-i18n` which form a count takes). A string the catalogs don't have shows in
  English; translations are added in craft-i18n. `UntranslatedTextGuardTest` fails for English written
  straight into `Text`, a content description, label, title or placeholder; it can't follow a string through
  a variable, a list or a helper of the app's own. Still English: many labels and menu choices of the ribbon's own controls, colour names,
  the About box's license and third-party names, the iOS print messages, the kit's form validation messages, what
  the kit's result dialogs report, and the engine's less common messages (`EngineMessages.kt` words the common failures,
  and looks up the rest and the reasons commands are off in the catalogs). The pinned catalogs have no `@plural` rows for the app's counts in
  the two files it loads, so counts show in English until craft-i18n adds them.
  File › Interface Language or the system's), and keytips (the kit's `Keytips.kt`, with Loki Text's letters in the app's: Alt alone or F10 shows the tabs'
  letters, as the desktop's, and the Quick Access Toolbar's numbers; a tab's letter shows its
  controls' letters, taken from their names in drawing order; Esc goes back a step; the desktop's hidden legacy Alt
  sequences (Alt, V, P and the rest) work off Mac, with the desktop's hint while one waits for its
  next letter; Q runs Search, badged on the Search all commands button). F opens the File menu, with the
  desktop Backstage's letters for the entries it has. A menu opened by a keytip (split buttons,
  galleries, group panels, the font name and size lists, the File menu) shows letters of its own: Esc
  closes it and goes back, Alt leaves keytips. A menu opened any other way (the pointer, the context
  menu's right-click or long press, the phone status bar's zoom menu) shows its letters when Alt or F10
  asks. In the font list and the Styles gallery only the rows in view have letters; Page Up and Page
  Down scroll them. The full ribbon's Styles gallery, group corner buttons, single-button groups, and
  the small ribbons' group, More and Styles buttons have keytips too, as do the Table Style Options checkboxes,
  the cell alignment grid and the ribbon's size boxes (row height, column width, picture height and width). A size
  box's keytip ends keytips and puts the keyboard in the box, with its value selected. The Format Shape pane
  has not been tried on a device.
* **Zotero** (the Citations tab; [`../../docs/zotero.md`](../../docs/zotero.md)): the desktop (JVM) app talks to a
  running Zotero through `crates/zotero` behind `loki-ffi` (`ffi/src/zotero.rs`, `Zotero.kt`), with the egui app's
  `ui.zotero.*` ids, including `status` and `answer`. `loki-ffi` adds the six actions to `engine.commands`. A command
  runs on a thread of its own; the app answers Zotero's calls with `loki.zoteroPoll` while it runs, shows Zotero's
  questions as a dialog, and says how it ended: in the status bar, or in a dialog when it failed. On Android and iOS
  the commands say, in that dialog, that there is no Zotero on the device. They have no keyboard shortcuts, and Customize Ribbon and Customize Keyboard don't take them
  (the engine doesn't have them). The desktop's Provider menu (Zotero only) is not shown. Tried on the desktop
  against a stand-in for Zotero in the screenshot harness, not against Zotero itself.
* **Updates** (File › Check for Updates…, and the menu bar's Help; `Updates.kt`, in the kit's `UpdatesDialog`): a dialog shows the version and how
  this platform is updated. The desktop has no updater, so it says the app doesn't check, and to build the newer source
  from the project page. The mobile apps are to be distributed through Google Play and the App Store, which update
  them, so it names the store.
  It is only in the interface: unlike the desktop's `help.checkForUpdates`, no command or automation call gives the
  answer, as it is fixed text and none of this app's own `app.*` entries has one.
* **Collapse the ribbon**: a button at the end of the tab bar (and Ctrl+F1; Command+Option+R where the app has a Mac's
  menu bar) leaves only the tab bar, for screens where the keyboard leaves little room, such as a tablet held sideways.
  The File button and Quick Access Toolbar move into the tab bar, so their own row goes too. Choosing a tab, by touch or
  keytip, opens the ribbon again. It stays collapsed after a restart. Not tried on a device.
* **Saving on Android and iOS**: the engine writes a copy in the app's storage, which is then sent to the picked file.
  The rules that keep work from being lost on the way, and their limits, are in [`saving.md`](saving.md); the kit's `SaveFlow.kt`,
  `Staging.kt` and `SafeCopy.kt` apply them. A document stays unsaved (`loki.holdUnsaved`) until the
  user's file holds all of it (`loki.confirmSaved`). While a save is on its way the window doesn't close or change
  documents. A failure is said in a dialog, and a version that never reached its file opens as unsaved, saying so. iOS
  uses the same rules (its limits are in `saving.md`) but has not been run. Not tried with a cloud provider.
* **Saved settings** (`Settings.kt`, on the kit's `KeptSettings` and `Recents.kt`; `settings.json` in the platform's config folder, app storage on
  Android, user defaults on iOS): the theme, the screen paper colour, the recent documents, the
  person's ribbon layout and key changes, the interface size, the interface language, and how documents are shown
  (`KeptView.kt`): the view mode, zoom or fit, ruler, gridlines, dark pages and the open panes, put back into each new
  window's engine before its document opens. A document saved with a zoom still opens at it, and that zoom is not kept.
  Only what a window changes is kept, so the last change wins and an older window doesn't undo it. A page area too
  narrow for the whole page (at the zoom, or at 100% when zoomed in) shows Print Layout as Web Layout, and goes back
  when widened; a Page Width or other fit keeps the pages, and a chosen Draft, Outline or Read Mode stays. This switch
  is not kept. It is looked at when the area's width or the document changes, so zooming, or a wider section further
  down, doesn't switch; side panes narrow the area.
  A pane the app opens itself (Comments, after adding one) is kept as open. A change drawn together with a new document
  path, such as one made during a first Save, is not, except a task pane opened or closed while the app starts (#215);
  that is written once the document is open, so quitting before then loses it. Not kept: Focus,
  the full screen views, Split, the Draw tool, Show/Hide ¶ and the Styles pane's position. Pane widths and positions
  aren't settings here. Not tried by quitting and relaunching on a device or the desktop.
* **System fonts**: the engine's font database scans the platform's font folders (on Android
  `/system/fonts`, `/product/fonts` and the font APEX), and `font.loadSystem` loads them into the
  font list.
* **From the WordCraft 0.20.x sync** (#98, December 2026): what the upstream update added that this app now shows.
  * Page Setup keeps an exact (negative) top or bottom margin it isn't given, and turning the page turns the margins
    it isn't given, as Word does; the dialog turns its margin fields to match (#99).
  * Page text as upstream draws it on screen: baselines snapped to the pixel grid, light hinting on Linux and BSD
    desktops, macOS's default smoothing. Subpixel edges are never drawn (the pages are bitmaps Compose scales and
    turns), so Screen Text Smoothing's `subpixel` is refused with the reason (#100).
  * Comments pane: a resolved thread is read-only, and resolving posts a reply or saves an edit being typed first
    (#101); Delete resolved, and the ribbon's Delete All Resolved Comments and Delete All Comments in Document, say
    how many went (#104).
  * File › Export a Copy (Word, OpenDocument, RTF): the document keeps its own file and unsaved changes; a copy over
    its own file is refused (#102).
  * Review › Changes: Accept and Reject are buttons with a menu that decide the change and move to the next (#103).
  * The Numbering gallery has `a. b. c.` and ticks the preset of the caret's list (#105). Bullets and Numbering both
    have Change List Level, which ticks the caret's level (#288), as a plain list where upstream now draws tiles.
    A bullet made with Define New Bullet stays in the Bullets menu (#286).
  * A mouse or pen resting on a tracked change shows its kind, author and time (#106).
* **From the WordCraft sync of 1 January**: no new commands. The engine's fixes to layout, tables, the caret, paste,
  equations and failed commands come with it. Two options have no controls here yet: a default document zoom
  (`file.options` `defaultZoom`, #285), and changing one part of a shadow or glow (`shape.effects` `merge`, #287).
* **From the WordCraft sync of 13 December** (#158): five new commands, Set As Default for the font, the paragraph
  and Page Setup, New Documents Based on This Template (Modify Style) and Reset Default Formatting (File › Options ›
  Advanced). The app has no code of its own for them: they are in their groups' command lists and the all-commands
  list, as `EngineCoverageTest` checks.
* **From the WordCraft sync of 22 December** (#200): `object.saveEmbedded` (Save Embedded File As…) and Open Embedded
  File With… (`loki.openEmbeddedWith`, using the desktop portal on Linux and `OpenWith.exe` on Windows, with the same
  macro-free content checks as upstream) in the picture context menu and on double-clicking/double-tapping an embedded
  object (`EmbeddedFileDialog.kt`), with `handleUiRequest` handling `"saveEmbedded"` through the platform save picker;
  Reclaim temporary save backups (`file.recover {"reclaimBackups": true}` and `retainedBackupCount`) in
  `RecoveryDialog`; confirmation before flattening ODF radio groups (`flattenRadioControls`) when exporting a Word copy
  in `ExportCopyDialog`; and sticky Text Highlight Color mode (click the highlight face at a caret or pick a colour to
  drag-highlight across text until toggled off or Esc is pressed).
* **Loki Kit** (#159 to #168, #174, #175, #178 to #180, 12 to 16 December): saving and recovery, kept settings,
  recent files and the start screen, About and updates, the clipboard and printing, translation, keytips, the
  ribbon and its customisation, forms that start with the document's values, the engine binding on every platform
  and the person's files are now in the kit, so Loki Grid and Loki Decks can build on the same code. Each was a move
  with what Loki Text does kept, apart from one fix: a word typed into a form's JSON field, such as a colour
  `#00B050`, now goes to the engine as text (#175).

## What is left

Roughly largest first. Do not assume any of these are solved without checking.

1. **Bespoke dialogs.** The desktop has about sixty; this app has twenty-one of its own and the
   generated form for the rest. Forms start with the document's values for the 39 commands in
   `FORM_DEFAULTS`; the rest start blank, mostly because nothing reports their current value. A few parameter types stay JSON on purpose (listed above). The Tabs, Borders and
   Shading and Zoom dialogs and the new map and grid fields have not been tried in a running app.
2. **Backstage and customization.** File › Options pages are not tried on a device yet; the folders are text boxes, not pickers.
   The Customize Ribbon dialog has not been tried in a running app, a dragged row does not scroll
   the list, and commands are added with Add, not dragged in. The macOS menu bar still shows
   a built-in key for a command whose keys were all taken away.
   The print preview may show a far page as only its number.
3. **Item 7 remainders.**
   * Update checks: the desktop app doesn't check. No releases are published to look for, and the builds are not
     packaged for an updater.
4. **Smaller gaps.** Alignment guides snap to the page, not to other objects. The tip on a tracked change shows only
   for a mouse or pen. Export a Copy's name waits for a Craft owner's confirmation (#110).
5. **Platforms and testing.**
   * iOS: builds for devices and the simulator and opens on the simulator's start screen. Not tried yet:
     opening and saving through the document picker (Save asks for the place first, then writes back
     to it, as Android does), printing, Read Aloud (AVSpeechSynthesizer), the clipboard, and anything
     on a device. There is no app icon, and no signing set up for a device. The engine binding and the document
     picker are now the kit's (`CinteropSession`, `lokiAbi.def`, `UsersFiles.ios.kt`, #180) and have never been
     compiled: CI builds no iOS.
   * Desktop (JVM): the app has not been tried as a whole; tiling, side by side and synchronous
     scrolling are covered only by `DesktopWindowsTest`.
   * Not tried by hand: Export a Copy on the desktop (it is tried on an Android emulator by
     `scripts/device/check.py`), and the tip on a tracked change with a real mouse (only `ChangeTipAppTest`).
   * The root CI gate passes on `main` again (last on 16 December, after #180): upstream's fix for its flaky
     status-bar test came in with #123, and the sync of 13 December (#158) brought upstream's later changes. The
     interface tests can still fail now and then by waiting for state that arrives late (#225); the one watched in
     #115, `RibbonButtonNamesTest`, was fixed by #116.
   * Not tried on a device: keytips in menus, on the smaller ribbons and in the size boxes (menus and size boxes are
     tested only by `KeytipMenuTest` on the JVM). Tried on an Android 13 Chromebook for #49: the Format Shape pane,
     interface size, the mouse gestures above and the Quick Access Toolbar's keytip numbers. Still to
     try for #49: embedded files, the sticky highlighter, typing right after a tap, and the message without Zotero.

## Checking it

```sh
cd loki-text
cargo test -p loki-ffi                 # FFI round trip, loki.uiRequests, the command fixture
./gradlew :kit:jvmTest :app:jvmTest    # the shared kit; then panes, view state, engine coverage
cargo build -p loki-ffi                # then look at it:
LOKI_LIB=$PWD/target/debug LOKI_SHOTS=/tmp/shots \
LOKI_SHOT_SCRIPT='size=390x780@2; wait=3000; shot=phone.png; click=116,66; wait; shot=commands.png' \
./gradlew :app:jvmTest --tests '*ScreenshotHarness*' --rerun
```
