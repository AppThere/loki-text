package com.appthere.loki.text

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.key
import com.appthere.loki.kit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import androidx.compose.runtime.key

// View › Window: the engine has one document per session and leaves windows to the front end.
internal fun DocumentWindow.startSideBySide(other: Int) {
    val why = windowHost?.sideBySide(other, true)
    if (why != null) status = why else { sideBySideWith = other; status = "" }
}

// View Side by Side: ends it, or starts it with the one other window, or asks which.
private fun DocumentWindow.toggleSideBySide(host: WindowHost?, others: List<OpenWindow>) {
    when {
        sideBySideWith != null -> { sideBySideWith?.let { host?.sideBySide(it, false) }; sideBySideWith = null; syncScroll = false; host?.setSyncScroll(false) }
        host == null -> status = tr("This device shows one window at a time")
        others.isEmpty() -> status = tr("Open another document to compare it with this one")
        others.size == 1 -> startSideBySide(others.single().id)
        else -> pickSideBySide = others
    }
}

private fun DocumentWindow.runWindowCommand(id: String) {
    val host = windowHost
    val others = host?.others().orEmpty()
    when (id) {
        "view.switchWindows" -> if (others.isEmpty()) status = tr("This is the only open window") else switchWindows = others
        "view.arrangeAll" -> status = when {
            host == null -> tr("This device shows one window at a time")
            others.isEmpty() -> tr("This is the only open window")
            else -> host.arrangeAll() ?: ""
        }
        "view.sideBySide" -> toggleSideBySide(host, others)
        "view.syncScroll" -> if (sideBySideWith == null) status = tr("Turn on View Side by Side first") else { syncScroll = !syncScroll; host?.setSyncScroll(syncScroll) }
    }
}

// Runs a command picked from the ribbon, a menu or the all-commands list. One the app has its own
// dialog or pane for goes there; one that needs values opens its form; one that only reports
// shows what it answered.
internal suspend fun DocumentWindow.runFromUi(id: String) {
    if (!openedHere(id)) runFromCatalog(id)
}

// A command this app opens a dialog or mode of its own for, from the ribbon or a menu; false for the rest.
private suspend fun DocumentWindow.openedHere(id: String): Boolean {
    when {
        id == CROP_MODE -> cropMode = !cropMode && selection.obj?.kind == "image"
        id == "file.recover" -> recoverDialog = true
        id in WINDOW_COMMANDS -> runWindowCommand(id)
        id == "mailings.editRecipients" -> openRecipients()
        id == "tools.customizeKeyboard" -> openKeyboard()
        id == "tools.customizeRibbon" -> openRibbonDialog()
        id == "file.info" || id == "file.properties" -> infoDialog = true
        id == "file.options" -> optionsPane = OptionsPane.General
        // Create Link: the text box to continue in is the next one tapped.
        id == "shape.link" -> { pagePointer.linkMode = true; status = tr("Tap the empty text box the text should continue in") }
        else -> return false
    }
    return true
}

// A command from the catalog: one that needs values opens its form, and one that only reports shows what it answered.
private suspend fun DocumentWindow.runFromCatalog(id: String) {
    val c = catalogById[id]
    when {
        c == null || id in APP_DIALOGS || id in LOCAL_PANES || id in CLIPBOARD_COMMANDS || id == "tools.search" -> runCommand(id)
        c.needsInput || (FORM_DEFAULTS[id]?.opensForm == true && c.hasParams) -> commandForm = c
        !c.mutates -> executeFromUi(c, JsonObject(emptyMap()))?.let { status = it }
        else -> runCommand(id)
    }
}

// Asks where to write, suggesting [name], then has the engine write there with [params] (Export PDF, Export PNG,
// Save as Template, and Export a Copy, which is Save As with `copy`).
internal suspend fun DocumentWindow.exportTo(
    id: String,
    name: String = (docPath?.substringAfterLast('/')?.substringAfterLast('\\')?.substringBeforeLast('.') ?: "Document") + EXPORT_EXTENSIONS[id].orEmpty(),
    params: JsonObject = JsonObject(emptyMap()),
) {
    val c = catalogById[id] ?: return
    val path = withContext(Dispatchers.IO) { PlatformFiles.pick(save = true, suggestedName = name, failed = pickFailed) } ?: return
    executeFromUi(c, JsonObject(params + ("path" to JsonPrimitive(path))), showResult = false)?.let { status = it }
}

internal suspend fun DocumentWindow.runFileMenu(id: String) {
    val newWindow = onNewWindow
    when (id) {
        // New and Open go to a new window unless this one is blank (Open) or the platform has only one. On the start
        // screen New is its own button: the blank document is there already.
        "file.new" -> if (start) start = false else if (newWindow != null) newWindow(null) else guarded {
            unreached = null
            scope.launch { perform { execute("file.new") }; stylesRevision++ }
        }
        "file.open" -> openDocument(newWindow)
        "file.save" -> saveDocument()
        "file.saveAs" -> {
            val path = withContext(Dispatchers.IO) { usersFiles.pick(save = true, failed = pickFailed) } ?: return
            writeFile("file.saveAs", buildJsonObject { put("path", path) })
        }
        // The Print dialog collects the pages and options; printing itself is [printWith].
        "file.print" -> printDialog = true
        in EXPORTS -> exportTo(id)
        else -> runAppMenu(id)
    }
}

// With one window, unsaved work is asked about before the file is fetched: a save from that question to
// the file being opened must be in what opens.
private suspend fun DocumentWindow.openDocument(newWindow: ((String?) -> Unit)?) {
    if (newWindow == null) guarded {
        scope.launch {
            val path = withContext(Dispatchers.IO) { usersFiles.pick(save = false, failed = pickFailed) } ?: return@launch
            openHere(path)
        }
    } else {
        val path = withContext(Dispatchers.IO) { usersFiles.pick(save = false, failed = pickFailed) } ?: return
        if (!isBlank()) newWindow(path) else guarded { scope.launch { openHere(path) } }
    }
}

// The File menu's app commands (about, theme, size, language) and, past them, the rest of the commands.
private suspend fun DocumentWindow.runAppMenu(id: String) {
    when (id) {
        "app.about" -> showAbout = true
        "app.updates" -> showUpdates = true
        "app.templates" -> templateDialog = true
        "app.commands" -> showCommands = ""
        "app.theme.system", "app.theme.light", "app.theme.dark" -> setTheme(id.substringAfterLast('.'))
        "app.uiSize.small", "app.uiSize.normal", "app.uiSize.large", "app.uiSize.larger" -> UiSize.set(id.substringAfterLast('.'))
        "app.language" -> languageDialog = true
        "app.exportCopy" -> exportCopyDialog = true
        else -> runFromUi(id)
    }
}

// What a command asked the window to open, for [handleUiRequest].
private suspend fun DocumentWindow.openFromRequest(open: String, text: (String) -> String?) {
    when (open) {
        "saveAs" -> runFileMenu("file.saveAs")
        "print" -> runFileMenu("file.print")
        "openFile" -> runFileMenu("file.open")
        // Installed fonts are part of the font list already; reading it again picks up any added since.
        "loadSystemFonts" -> { fontsRevision++; status = tr("The fonts installed on this device are in the font list") }
        "customizeKeyboard" -> openKeyboard()
        "customizeRibbon" -> openRibbonDialog()
        "exportPdf" -> exportTo("file.exportPdf")
        "exportPng" -> exportTo("file.exportPng")
        "saveEmbedded" -> exportTo("object.saveEmbedded", text("name")?.takeIf { it.isNotEmpty() } ?: "embedded")
        else -> openWindowPart(open, text)
    }
}

// A window, list, pane or bar a command asked for, or the form of the command a request names.
private suspend fun DocumentWindow.openWindowPart(open: String, text: (String) -> String?) {
    when (open) {
        "newWindow" -> { val newWindow = onNewWindow; if (newWindow != null) newWindow(null) else status = tr("This device shows one document at a time") }
        "commands" -> showCommands = ""
        "options" -> optionsPane = OptionsPane.forId(text("pane"))
        "find" -> findBar = (findBar ?: FindState()).copy(mode = FindMode.Find)
        "replace" -> findBar = (findBar ?: FindState()).copy(mode = FindMode.Replace)
        "goto" -> findBar = (findBar ?: FindState()).copy(mode = FindMode.GoTo)
        else -> openRequestedDialog(open)
    }
}

// The dialog a request names: this app's own, or the form of the command behind it.
private suspend fun DocumentWindow.openRequestedDialog(open: String) {
    val id = REQUEST_DIALOGS[open] ?: return
    if (id in APP_DIALOGS) runCommand(id) else catalogById[id]?.let { commandForm = it }
}

// What a command asked of the window: a picker, a dialog of this app's, the form of the command
// that takes the values, the theme, or closing.
internal suspend fun DocumentWindow.handleUiRequest(r: JsonObject) {
    fun text(k: String) = (r[k] as? JsonPrimitive)?.contentOrNull
    val theme = text("interfaceTheme")
    val open = text("open")
    when {
        (r["close"] as? JsonPrimitive)?.booleanOrNull == true -> guarded(onClose)
        theme != null -> setTheme(theme)
        text("toggle") == "split" -> split = !split
        text("toggle") == "interfaceTheme" -> setTheme(if (darkTheme) "light" else "dark")
        open != null -> openFromRequest(open, ::text)
    }
}

// A command from the ribbon, a menu, a pane or the all-commands list.
internal suspend fun DocumentWindow.runAny(id: String) { if (id in FILE_MENU_COMMANDS) runFileMenu(id) else runFromUi(id) }

// A key's command: file commands that need a picker or a window go through the File menu's path.
internal fun DocumentWindow.runKey(k: KeyCommand) {
    // The same press may also reach the menu bar's key equivalent: whichever comes second is dropped.
    if (menuBridge?.allow(k.command, fromMenu = false) == false) return
    scope.launch {
        pagePointer.awaitPresses()
        if (k.command in FILE_MENU_COMMANDS) runFileMenu(k.command) else runCommand(k.command, k.params)
    }
}
