package com.appthere.loki.text

import com.appthere.loki.kit.*
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.appthere.loki.text.engine.Engine
import com.appthere.loki.text.engine.SelectionGeometry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * One window's document and everything shown about it: the engine it drives, what was last read from the engine, and
 * which dialogs, panes and bars are open. [AppContent] keeps one for the window's lifetime; what the window is given
 * by the platform each time it is drawn (its host, the theme, the files) is set on it then.
 */
internal class DocumentWindow(
    /** A document to open at start (a new window opened for a file). */
    val initialPath: String?,
    /** The system ended the app and has brought this window back on [initialPath]. */
    val restoredWindow: Boolean,
    /** Show the start screen (recent documents, New, Open) first. */
    startScreen: Boolean,
    /** Where the window's work is launched: it lasts as long as the window. */
    val scope: CoroutineScope,
) {
    // Given each time the window is drawn (see AppContent).
    var onClose: () -> Unit = {}
    /** Opens a document (a path, or null for a new one) in a new window; null where the platform has only one. */
    var onNewWindow: ((String?) -> Unit)? = null
    /** Set where the platform has a menu bar (macOS): it shows this window's commands. */
    var menuBridge: MenuBridge? = null
    /** What the platform does with windows (full screen, switching, arranging); null where it does none of it. */
    var windowHost: WindowHost? = null
    var pickFailure: MutableState<String?> = mutableStateOf(null)
    var pickFailed: (String) -> Unit = {}
    var usersFiles: UsersFiles = AppFiles
    /** Opens a web or email address in the system's own app for it; throws when there is none. */
    var openUrl: (String) -> Unit = {}
    var themeChoice: String = ""
    var darkTheme: Boolean = false
    // The choice is kept for the next launch.
    var setTheme: (String) -> Unit = {}
    /** The screen's own density, which the pages are drawn at whatever the interface size. */
    var pageDensity: Density = Density(1f)
    // How far apart two taps on a page may be and still count together.
    var tapSlopPx: Float = 0f

    var start by mutableStateOf(startScreen && initialPath == null)
    val engine = Engine()
    // The engine is freed after any call already under way: off the UI thread, behind the lock every engine call takes, so
    // a render or recovery tick still running when the window closes never touches a freed session.
    val engineLock = EngineWork.lock()
    var revision by mutableStateOf(0)
    var pages by mutableStateOf(DrawnPages.NONE)
    // What each page area shows (true: the main one; false: the second pane of a split), so those strips are drawn.
    val paneWindows = mutableStateMapOf<Boolean, PaneWindow>()
    val layoutCount = intArrayOf(0)
    var selection by mutableStateOf(SelectionGeometry(null, emptyList()))
    // Which commands can't run now and which toggles are on; refreshed with every render.
    var commandState by mutableStateOf(CommandState.EMPTY)
    var ribbon by mutableStateOf<List<RibbonTab>>(emptyList())
    // The person's ribbon layout and key changes (see readCustomization).
    var ribbonLayout by mutableStateOf<RibbonLayout?>(null)
    var keyCustom by mutableStateOf(KeyCustom(emptyList()))
    // Read Aloud: the engine keeps the place and the state; the platform's voice speaks the sentence, and when it has
    // finished the next one is asked for (or reading stops after the last).
    val speech = platformSpeech()
    var readAloud by mutableStateOf<ReadAloudState?>(null)
    var readAloudRevision by mutableStateOf(0)
    // Bumped when a Zotero command starts; its calls are then answered until it ends, and its questions asked.
    var zoteroRevision by mutableStateOf(0)
    var zoteroQuestion by mutableStateOf<ZoteroQuestion?>(null)
    var zoteroBusy by mutableStateOf(false)
    var zoteroFailure by mutableStateOf<String?>(null)
    // Set while an answer is on its way, so a second press doesn't send another.
    var zoteroAnswering by mutableStateOf(false)
    // The selection's font, size and colours, for the Home tab's boxes; and the families to pick from.
    var formatState by mutableStateOf(FormatState.EMPTY)
    var fontFamilies by mutableStateOf<List<String>>(emptyList())
    var styles by mutableStateOf<List<StylePreview>>(emptyList())
    // Bumped when a command may have changed the styles (editing them, opening another file).
    var stylesRevision by mutableStateOf(0)
    var status by mutableStateOf("")
    // Draw Table or Eraser while one is on: presses on the page draw instead of moving the caret.
    var tableTool by mutableStateOf<String?>(null)
    val pagePointer = PagePointer()
    // The Font dialog's starting values while it is open.
    var fontDialog by mutableStateOf<FontForm?>(null)
    var paraDialog by mutableStateOf<ParaForm?>(null)
    var pageDialog by mutableStateOf<PageForm?>(null)
    // Insert and Layout dialogs: Symbol (with the symbols used lately), Date and Time (with the last choice), Columns, Drop Cap.
    var symbolDialog by mutableStateOf(false)
    var recentSymbols by mutableStateOf<List<String>>(emptyList())
    var dateDialog by mutableStateOf(false)
    var dateChoice by mutableStateOf(DateChoice(dateLanguageFor(I18n.current)))
    var columnsDialog by mutableStateOf<ColumnsForm?>(null)
    var dropCapDialog by mutableStateOf<DropCapForm?>(null)
    // Tabs, Borders and Shading, and Zoom: each form's starting values while it is open.
    var tabsDialog by mutableStateOf<TabsForm?>(null)
    var bordersDialog by mutableStateOf<BordersForm?>(null)
    var zoomDialog by mutableStateOf<ZoomForm?>(null)
    // Manage Styles: open or not, its sort order, the list it shows, and the Modify / New dialogs over it.
    var manageStyles by mutableStateOf(false)
    // List dialogs: the multilevel definition (levels as read), and the three small ones.
    var listLevels by mutableStateOf<List<LevelForm>?>(null)
    var listDialog by mutableStateOf<String?>(null)
    var pasteSpecial by mutableStateOf<PasteSpecialRequest?>(null)
    var stylesAlphabetical by mutableStateOf(false)
    var styleEntries by mutableStateOf<List<StyleEntry>>(emptyList())
    var modifyStyle by mutableStateOf<StyleEntry?>(null)
    var newStyleBase by mutableStateOf<StyleEntry?>(null)
    var newStyleOpen by mutableStateOf(false)
    // The Find / Replace / Go To bar; null while it is closed.
    var findBar by mutableStateOf<FindState?>(null)
    // Unsaved changes, from the engine; and the action (Open, closing the window) waiting on the user's answer.
    var unsaved by mutableStateOf(false)
    // The file the document is saved to, or null for one that has none yet.
    var docPath by mutableStateOf<String?>(null)
    var pendingAction by mutableStateOf<(() -> Unit)?>(null)
    // The save from that question kept only part of the document (plain text, say): asked again, about that.
    var pendingKeptLess by mutableStateOf(false)
    // A recovery copy is on its way into the window: nothing is typed meanwhile.
    var restoreLoading by mutableStateOf(false)
    // How the engine says the document is shown (view, zoom, dark pages, ruler, panes); refreshed with every render.
    var viewState by mutableStateOf(ViewState.DEFAULT)
    // The zoom the pages on screen were rendered at. The engine holds the zoom (View › Zoom, the status
    // bar and a pinch all set it there); each render reads it back.
    var zoom by mutableStateOf(1f)
    // A pinch has ended and its zoom is on the way: the pages stay scaled on screen until they are re-rendered.
    var pinchPending by mutableStateOf(false)
    // The first page's size in points and the page area's size in pixels, for Page Width and One Page.
    var pagePt by mutableStateOf<Size?>(null)
    var viewportPx by mutableStateOf(IntSize.Zero)
    var rulerInfo by mutableStateOf<RulerInfo?>(null)
    var sectionInfo by mutableStateOf<RulerInfo?>(null)
    // Picture Format › Crop: the selected picture shows crop handles instead of its frame's.
    var cropMode by mutableStateOf(false)
    // Every engine command, for the all-commands list and the command form; and what is open of each.
    var catalog by mutableStateOf<List<CommandInfo>>(emptyList())
    var showCommands by mutableStateOf<String?>(null)
    var commandForm by mutableStateOf<CommandInfo?>(null)
    // The command a set of starting values was read for, and the values: a form waits for its own.
    var formInitial by mutableStateOf<Pair<String, Map<String, String>>?>(null)
    var commandResult by mutableStateOf<Pair<CommandInfo, JsonElement?>?>(null)
    // Panes the engine keeps no open flag for (Reviewing, Selection).
    var localPanes by mutableStateOf<Set<PaneKind>>(emptySet())
    // The colour laid over the page (View › Screen Paper Color, and Read Mode's page colour), by the engine's name.
    var paperColor by mutableStateOf(AppSettings.value.paperColor)
    // The view mode, zoom, ruler, panes and the like: put back into this window's fresh engine at start-up, and kept as
    // the person changes them. Nothing is kept, and the window changes no view itself, until the engine has them back.
    var viewRestored by mutableStateOf(false)
    // Set while the window shows Web Layout of its own accord, the page being wider than it.
    var autoWeb by mutableStateOf(false)
    val viewKeeper = ViewKeeper { change -> AppSettings.update { it.copy(view = change(it.view ?: KeptView())) } }
    // What commands ask of the window (open a picker, change the theme, close), handled in order.
    val uiRequests = Channel<JsonObject>(Channel.UNLIMITED)
    // While two fingers are down the pages are only scaled on screen; the zoom is applied (and the
    // pages re-rendered sharply) when they lift.
    var pinch by mutableStateOf(1f)
    // The floating toolbar hides while the mouse is moving the selection (or a handle is: see PagePointer).
    var mouseSelecting by mutableStateOf(false)
    // Where each page and the page area sit on screen, to place the floating toolbar over the selection.
    val pageOrigin = mutableStateMapOf<Int, Offset>()
    var viewportOrigin by mutableStateOf(Offset.Zero)
    // From the engine's word count; of the selection when there is one.
    var counts by mutableStateOf<Counts?>(null)
    // The user name this window's engine has, once it has been given one.
    var givenUser by mutableStateOf<UserName?>(null)
    // Sticky text-highlighter mode: active highlight colour name, or null when off.
    var highlighterColor by mutableStateOf<String?>(null)
    // The person's ribbon layout and key changes (Customize Ribbon, Customize Keyboard, the Quick Access Toolbar), as the
    // engine holds them. They are read after start-up and after each change, kept in the settings file, and put back
    // into a fresh engine at start-up, since the engine itself forgets them. Another open window takes up a saved change
    // the same way, at once.
    val thisWindow = Any()
    // The layout a fresh engine starts with, so an unchanged one isn't saved (and doesn't pin today's tabs).
    var defaultLayout by mutableStateOf<RibbonLayout?>(null)
    // Runs a command, bridging the system clipboard: Copy and Cut hand the engine's text to it,
    // and Paste passes its text in (the engine pastes its own richer copy when the text matches).
    var lastCopied by mutableStateOf<String?>(null)
    var saveFailure by mutableStateOf<String?>(null)
    var openFailure by mutableStateOf<String?>(null)
    // A document that has a password, waiting for it: the dialog asks, and opens it again with what is typed.
    var passwordAsk by mutableStateOf<PasswordAsk?>(null)
    // A window brought back fetches its document before there is anything to type on.
    var opening by mutableStateOf(restoredWindow && initialPath != null)
    val stopWaiting = CompletableDeferred<Unit>()
    // The document the window was to have and couldn't open: still the one it has, until it moves to another.
    var unreached by mutableStateOf<String?>(null)
    // How many saves are on their way to the person's file. The window doesn't close or change documents meanwhile.
    var savesUnderWay by mutableStateOf(0)
    // Set when the last save worked but left the document unsaved (it changed on the way).
    var savedBehind by mutableStateOf(false)
    // Local recovery: the engine keeps a copy of unsaved work in the app's folder and is ticked now and then to do it.
    var recovery by mutableStateOf(RecoveryState.NONE)
    var recoverDialog by mutableStateOf(false)
    var languageDialog by mutableStateOf(false)
    var exportCopyDialog by mutableStateOf(false)
    var pendingRadioExport by mutableStateOf<Triple<Long?, Int, CopyFormat>?>(null)
    var embeddedFileDialog by mutableStateOf<EmbeddedFileInfo?>(null)
    // View › Split: the page area twice, one above the other (the engine asks for it with a `toggle` request).
    var split by mutableStateOf(false)
    // View Side by Side: the window this one is beside, and whether they scroll together; Switch Windows' list.
    var sideBySideWith by mutableStateOf<Int?>(null)
    var syncScroll by mutableStateOf(false)
    var switchWindows by mutableStateOf<List<OpenWindow>?>(null)
    var pickSideBySide by mutableStateOf<List<OpenWindow>?>(null)
    var keyboard by mutableStateOf<KeyCustom?>(null)
    var ribbonDialog by mutableStateOf<RibbonLayout?>(null)
    // An untitled document's number (#46), the window's while its document has no file: kept as one untitled document
    // replaces another (the blank one under the start screen by a new one, say), given up once there is a file. None
    // for the start screen, or before the document a window was opened for has arrived.
    var untitledNumber by mutableStateOf<Int?>(null)
    // A window opened for a file first shows the blank document that file replaces: that one is never named. (One opened
    // for a template keeps the number its blank document took: the template's replaces it.)
    var placeholder by mutableStateOf<Long?>(null)
    var recipients by mutableStateOf<RecipientTable?>(null)
    var recipientsError by mutableStateOf<String?>(null)
    var printDialog by mutableStateOf(false)
    var infoDialog by mutableStateOf(false)
    // File › Options: the page asked for, once open, and the settings read when it opens.
    var optionsPane by mutableStateOf<OptionsPane?>(null)
    var optionsForm by mutableStateOf<OptionsForm?>(null)
    var optionsError by mutableStateOf<String?>(null)
    var docInfo by mutableStateOf<DocInfo?>(null)
    var infoError by mutableStateOf<String?>(null)
    // The copy being restored: it loads in the background and opens on a tick, after which it is no longer listed.
    var restoring by mutableStateOf<String?>(null)
    // The font families to pick from: the bundled ones, the document's, and those installed on the system (which the font
    // database scans as it needs them); read again when asked to load the system's.
    var fontsRevision by mutableStateOf(0)
    // Every engine command's keyboard shortcuts, by chord.
    var shortcuts by mutableStateOf<Map<Chord, String>>(emptyMap())
    // The Equation tab's structures and symbols don't change while the app runs.
    var equationGallery by mutableStateOf(EquationGallery.EMPTY)
    var showAbout by mutableStateOf(false)
    var showUpdates by mutableStateOf(false)
    // Bumped when the recent list changes so the start screen redraws.
    var recentsRevision by mutableStateOf(0)
    // The gallery over the document (File › New from Template), and the personal templates it and the start screen list.
    var templateDialog by mutableStateOf(false)
    var personalTemplates by mutableStateOf<List<TemplateChoice.File>>(emptyList())
    // What the person chooses with the mouse ends keytips where it is chosen, as a press on the page does (PageAreaView);
    // keys do in KeytipState. A new picture of the document alone doesn't: opening a tab whose row is of another height
    // lays the page out again (#126).
    val keytips = keytipState()
    val shortcutTyping = ShortcutTyping()
    val startFocus = FocusRequester()

    // The space between two pages, in the page areas' pixels.
    val pageGapPx: Int get() = with(pageDensity) { PAGE_GAP.roundToPx() }
    val screenDensity: Float get() = pageDensity.density
    val flat: Boolean get() = viewState.flat
    // What menus, tooltips and lists show for a shortcut is the person's keys, not the built-in ones (`catalog` keeps those).
    val shownCatalog by derivedStateOf { applyKeyText(catalog, keyCustom) }
    val catalogById by derivedStateOf { shownCatalog.associateBy { it.id } }
    val shownRibbon by derivedStateOf {
        val keyed = applyRibbonKeyText(ribbon, keyCustom)
        ribbonLayout?.let { applyRibbonLayout(keyed, it, catalogById) } ?: keyed
    }
    // The engine's keys for the File menu's commands, as the person has them now.
    val fileKeys by derivedStateOf { FILE_MENU.mapNotNull { item -> catalogById[item?.id]?.let { it.id to it.shortcut } }.toMap() }
    val keyMap by derivedStateOf { applyKeyOverrides(shortcuts, keyCustom) }
    // The number an untitled document shows as, while it has no file and the start screen doesn't cover it.
    val shownNumber: Int? get() = untitledNumber?.takeIf { docPath == null && !start }
    // Whether closing would ask: where the system's Back closes windows, it comes to the app only then.
    val closeAsks: Boolean get() = unsaved || savesUnderWay > 0
    // The tip on a tracked change under a resting mouse or pen (#106).
    val changeTips = ChangeTips(scope) { point ->
        engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.changeAt", point) }.getOrNull() } }
    }
}
