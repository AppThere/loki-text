package com.appthere.loki.text

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.Arrangement
import com.appthere.loki.kit.announces
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.focusable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// About, printing, the document, other windows, languages, recovery copies and templates.
@Composable
internal fun DocumentWindow.FileDialogs() {
    if (showAbout) AboutDialog(lokiTextAbout()) { showAbout = false }
    if (showUpdates) UpdatesDialog(APP_NAME, APP_VERSION, updateAdvice(appPlatform)) { showUpdates = false }
    if (printDialog) PrintDialog(
        preview = { page ->
            engineLock.withLock {
                withContext(Dispatchers.Default) { runCatching { engine.renderPage(page, PREVIEW_SCALE)?.let { rgbaToImageBitmap(it.width, it.height, it.rgba) } }.getOrNull() }
            }
        },
        totalPages = counts?.pages ?: pages.sizes.size, currentPage = (selection.caret?.page ?: 0) + 1, hasSelection = selection.hasContent,
        onPrint = { o -> printDialog = false; scope.launch { printWith(o) } },
        onDismiss = { printDialog = false },
    )
    if (infoDialog) InfoDialog(docInfo, infoError, ::saveProperties) { infoDialog = false; docInfo = null }
    recipients?.let { RecipientsDialog(it, recipientsError, ::saveRecipients) { recipients = null } }
    keyboard?.let { k -> KeyboardDialog(k, catalogById, ::keyboardCall, launch = { b -> scope.launch { b() } }) { keyboard = null } }
    ribbonDialog?.let { l -> RibbonDialog(l, catalogById, ::ribbonCall, launch = { b -> scope.launch { b() } }) { ribbonDialog = null } }
    switchWindows?.let { list ->
        WindowListDialog(tr("Switch windows"), windowChoices(windowTitle(docPath, unsaved, shownNumber), list), onPick = { id -> switchWindows = null; if (id != null) windowHost?.focus(id) }) { switchWindows = null }
    }
    pickSideBySide?.let { list ->
        WindowListDialog(tr("Compare side by side with"), list.map { it.id to it.title }, onPick = { id -> pickSideBySide = null; if (id != null) startSideBySide(id) }) { pickSideBySide = null }
    }
}

// Export a Copy, with its question about radio controls, and an embedded file's choices.
@Composable
internal fun DocumentWindow.ExportDialogs() {
    if (exportCopyDialog) ExportCopyDialog(onPick = { format ->
        exportCopyDialog = false
        if (commandState.hasRadioControls && isWordPackageExtension(format.extension)) {
            pendingRadioExport = Triple(commandState.document, revision, format)
        } else {
            scope.launch { exportTo("file.saveAs", copyName(docPath, format.extension), buildJsonObject { put("copy", true) }) }
        }
    }, onDismiss = { exportCopyDialog = false })
    pendingRadioExport?.let { (doc, rev, format) ->
        RadioExportConfirmDialog(
            onConfirm = {
                pendingRadioExport = null
                if (commandState.document != doc || revision != rev) {
                    status = tr("The document changed. Choose Export again to confirm the current document.")
                } else {
                    scope.launch {
                        exportTo(
                            "file.saveAs",
                            copyName(docPath, format.extension),
                            buildJsonObject { put("copy", true); put("flattenRadioControls", true) },
                        )
                    }
                }
            },
            onDismiss = { pendingRadioExport = null },
        )
    }
    embeddedFileDialog?.let { file ->
        EmbeddedFileDialog(
            file = file,
            onOpenWith = { embeddedFileDialog = null; scope.launch { openEmbeddedWith() } },
            onSaveAs = { embeddedFileDialog = null; scope.launch { exportTo("object.saveEmbedded", file.name) } },
            onDismiss = { embeddedFileDialog = null },
        )
    }
}

// The interface language, the recovery copies on offer, and the template gallery.
@Composable
internal fun DocumentWindow.AppDialogs() {
    if (languageDialog) LanguageDialog(AppSettings.value.language, onPick = { code ->
        languageDialog = false
        AppSettings.update { it.copy(language = code) }
        scope.launch { I18n.load(code) }
    }) { languageDialog = false }
    var recoveryOffered by remember { mutableStateOf(false) }
    // After what the window has to say about its document: the offer would cover it.
    val telling = saveFailure != null || openFailure != null || passwordAsk != null
    LaunchedEffect(recovery.copies.isNotEmpty(), opening, telling) {
        val toOffer = restoredWindow && !recoveryOffered && recovery.copies.isNotEmpty()
        if (toOffer && !opening && !telling) {
            recoveryOffered = true
            // The start screen lists them itself.
            if (!start) recoverDialog = true
        }
    }
    if (recoverDialog) RecoveryDialog(
        recovery, ::restoreCopy, ::discardCopy,
        restoreWaits = if (savesUnderWay > 0) tr("Wait for the save to finish, then try again.") else null,
        onReclaimBackups = ::reclaimBackups,
    ) { recoverDialog = false }
    if (templateDialog) TemplateGalleryDialog(personalTemplates, ::newFromTemplate, ::browseTemplate) { templateDialog = false }
}

// The all-commands list, a command's form and its answer.
@Composable
internal fun DocumentWindow.CommandDialogs() {
    showCommands?.let { section ->
        AllCommandsDialog(
            shownCatalog, LOKI_PROFILE, section.ifEmpty { null }, commandState.disabled, commandState.on,
            icon = { id -> if (hasRibbonIcon(id)) RibbonIcon(id) },
            // Home's groups in the ribbon's order; the other tabs keep the engine's.
            groupRank = { tab, group -> if (tab == "Home") HOME_GROUP_ORDER.indexOf(group).let { if (it < 0) HOME_GROUP_ORDER.size else it } else 0 },
            onRun = { id -> sendAny(id) },
            onOptions = { id -> commandForm = catalogById[id] },
            onDismiss = { showCommands = null },
        )
    }
    // The form opens once the current values it starts with have been read (a moment, or none for most commands).
    val formStart = formInitial
    commandForm?.let { c ->
        if (formStart != null && formStart.first == c.id) CommandFormDialog(c, pickFile = { save -> PlatformFiles.pick(save, failed = pickFailed) }, writesFile = ::writesFile, run = { params -> executeFromUi(c, params) }, onDismiss = { commandForm = null }, initial = formStart.second)
    }
    commandResult?.let { (c, result) ->
        ResultDialog(c, result, onChange = if (c.hasParams) ({ commandResult = null; commandForm = c }) else null, onDismiss = { commandResult = null })
    }
}

// The list definition, Zotero's questions and what couldn't be done.
@Composable
internal fun DocumentWindow.ListAndNoticeDialogs() {
    listLevels?.let { start ->
        DefineListDialog(
            start,
            styleEntries.filter { (it.type == "paragraph" || it.type == "linked") && !it.hidden }.map { it.id to it.name }.sortedBy { it.second },
            onApply = { p -> listLevels = null; send("list.define", p) },
            onDismiss = { listLevels = null },
        )
    }
    zoteroQuestion?.let { q ->
        ZoteroQuestionDialog(q) { button ->
            if (zoteroAnswering) return@ZoteroQuestionDialog
            zoteroAnswering = true
            scope.launch {
                perform(requests = false) { execute("ui.zotero.answer", buildJsonObject { put("button", button) }) }
                zoteroQuestion = null
                zoteroAnswering = false
            }
        }
    }
    zoteroFailure?.let { ZoteroFailureDialog(it) { zoteroFailure = null } }
    saveFailure?.let { SaveFailureDialog(it) { saveFailure = null } }
    openFailure?.let { SaveFailureDialog(it, tr("Couldn't open")) { openFailure = null } }
    passwordAsk?.let { ask -> PasswordDialog(ask, onOpen = { secret -> scope.launch { openHere(ask.path, secret) } }, onCancel = { passwordAsk = null }) }
    pickFailure.value?.let { SaveFailureDialog(it, tr("Couldn't use that file")) { pickFailure.value = null } }
}

// Paste Special, lists, styles, and the Insert, Layout and Format dialogs.
@Composable
internal fun DocumentWindow.FormatDialogs() {
    pasteSpecial?.let { req ->
        PasteSpecialDialog(req, onPaste = { p -> pasteSpecial = null; send("edit.pasteSpecial", p) }, onDismiss = { pasteSpecial = null })
    }
    when (listDialog) {
        "para.defineBullet" -> DefineBulletDialog({ symbol ->
            listDialog = null
            bulletParams(symbol)?.let { send("para.defineBullet", it) }
            BulletLibrary.add(symbol)
        }, { listDialog = null })
        "para.defineNumber" -> DefineNumberDialog({ p -> listDialog = null; send("para.defineNumber", p) }, { listDialog = null })
        "para.setNumberingValue" -> NumberingValueDialog({ p -> listDialog = null; send("para.setNumberingValue", p) }, { listDialog = null })
    }
    if (manageStyles) {
        ManageStylesDialog(
            styleEntries, stylesAlphabetical, { stylesAlphabetical = it },
            run = { cmd, p -> send(cmd, p) },
            onModify = { modifyStyle = it },
            onNew = { newStyleBase = it; newStyleOpen = true },
            onClose = { manageStyles = false },
        )
    }
    modifyStyle?.let { st ->
        ModifyStyleDialog(st, onApply = { p ->
            modifyStyle = null
            if (p.isNotEmpty()) send("styles.modify", p)
        }, onDismiss = { modifyStyle = null })
    }
    if (newStyleOpen) {
        NewStyleDialog(newStyleBase?.name, onCreate = { p ->
            newStyleOpen = false
            send("styles.create", p)
        }, onDismiss = { newStyleOpen = false })
    }
}

// Page Setup, Symbol, Date & Time, Columns and Tabs.
@Composable
internal fun DocumentWindow.InsertDialogs() {
    pageDialog?.let { start ->
        PageSetupDialog(start, onApply = { changes ->
            pageDialog = null
            if (changes.isNotEmpty()) send("layout.pageLayout", changes)
        }, onDismiss = { pageDialog = null })
    }
    if (symbolDialog) SymbolDialog(recentSymbols, fontFamilies, onInsert = { p, symbol ->
        recentSymbols = withRecentSymbol(recentSymbols, symbol)
        send("insert.symbol", p)
    }, onDismiss = { symbolDialog = false })
    if (dateDialog) DateTimeDialog(dateChoice, formatsFor = { language ->
        engineLock.withLock { withContext(Dispatchers.Default) { parseDateFormats(runCatching { engine.call("loki.dateFormats", buildJsonObject { put("language", language) }) }.getOrNull()) } }
    }, onInsert = { choice, p ->
        dateDialog = false; dateChoice = choice
        send("insert.dateTime", p)
    }, onDismiss = { dateDialog = false })
    columnsDialog?.let { start ->
        ColumnsDialog(start, selected = start.apply == "selection", onApply = { p ->
            columnsDialog = null
            send("layout.columns", p)
        }, onDismiss = { columnsDialog = null })
    }
    tabsDialog?.let { start ->
        TabsDialog(start, onApply = { p ->
            tabsDialog = null
            if (p != null) send("para.tabs", p)
        }, onDismiss = { tabsDialog = null })
    }
}

// Borders, Zoom, Drop Cap, Paragraph and Font.
@Composable
internal fun DocumentWindow.ParagraphDialogs() {
    bordersDialog?.let { start ->
        BordersDialog(start, onApply = { steps ->
            bordersDialog = null
            // Borders and shading changed together are one Undo.
            if (steps.size > 1) scope.launch { perform { call("loki.runSteps", stepsParams(steps)) } }
            else steps.singleOrNull()?.let { send(it.command, it.params) }
        }, onDismiss = { bordersDialog = null })
    }
    zoomDialog?.let { start ->
        ZoomDialog(start, zoomRange(screenDensity), onApply = { p ->
            zoomDialog = null
            send("view.zoom", p)
        }, onDismiss = { zoomDialog = null })
    }
    dropCapDialog?.let { start ->
        DropCapDialog(start, fontFamilies, onApply = { p ->
            dropCapDialog = null
            send("insert.dropCap", p)
        }, onDismiss = { dropCapDialog = null })
    }
    paraDialog?.let { start ->
        ParagraphDialog(start, onApply = { changes ->
            paraDialog = null
            if (changes.isNotEmpty()) send("para.set", changes)
        }, onDismiss = { paraDialog = null })
    }
    fontDialog?.let { start ->
        FontDialog(start, fontFamilies, onApply = { changes ->
            fontDialog = null
            if (changes.isNotEmpty()) send("format.set", buildJsonObject { put("props", changes) })
        }, onDismiss = { fontDialog = null })
    }
}

// A recovery copy on its way in, and the question about unsaved changes.
@Composable
internal fun DocumentWindow.UnsavedDialogs() {
    if (restoreLoading) Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(shape = MaterialTheme.shapes.large, tonalElevation = 6.dp) {
            Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
                Text(tr("Opening the recovery copy…"), Modifier.announces())
            }
        }
    }
    pendingAction?.let { action ->
        val keptLess = pendingKeptLess
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text(if (keptLess) tr("Not all of it was saved") else tr("Save changes?")) },
            text = {
                Text(
                    if (keptLess) tr("The format you saved in doesn't keep everything in this document, so it still has changes that are not saved. Save it as a Word document to keep all of it.")
                    else tr("This document has changes that are not saved. If you don't save them, they will be lost."),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingAction = null
                    scope.launch {
                        val outcome = saveDocument(asWord = keptLess)
                        pendingKeptLess = outcome is SaveOutcome.Saved && !outcome.keepsAll
                        when {
                            outcome is SaveOutcome.Saved && outcome.upToDate -> action()
                            // Saved, but changed meanwhile, or as a copy that keeps less: asked again, about what is
                            // unsaved now.
                            pendingKeptLess || savedBehind -> pendingAction = action
                        }
                    }
                }) { Text(if (keptLess) tr("Save as Word Document") else tr("Save")) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        pendingAction = null
                        // The changes are given up, so their recovery copy goes too.
                        scope.launch {
                            engineLock.withLock { withContext(Dispatchers.Default) { runCatching { engine.call("loki.recoveryDiscard") } } }
                            docPath?.let { withContext(Dispatchers.Default) { usersFiles.discard(it) } }
                            action()
                        }
                    }) { Text(tr("Don't save")) }
                    TextButton(onClick = { pendingAction = null }) { Text(tr("Cancel")) }
                }
            },
        )
    }
}

@Composable
internal fun DocumentWindow.StartScreenView(titleBar: TitleBarConfig?) {
    if (start) StartScreen(
        appName = APP_NAME,
        recents = remember(recentsRevision, start) { AppSettings.value.recents }, exists = PlatformFiles::available, now = nowMillis(),
        recoveryCopies = recovery.copies, onRestore = ::restoreCopy, onDiscard = ::discardCopy,
        onNew = { start = false },
        onOpen = {
            scope.launch {
                // Cancelling the picker leaves the start screen where it is.
                val path = withContext(Dispatchers.IO) { PlatformFiles.pick(save = false, failed = pickFailed) } ?: return@launch
                openHere(path)
            }
        },
        onOpenRecent = { r ->
            scope.launch {
                val path = withContext(Dispatchers.IO) { PlatformFiles.reopen(r) }
                if (path == null) {
                    // Out of reach for now is not gone: it stays listed.
                    if (PlatformFiles.available(r)) openFailure = tr("That file couldn't be read. It may be out of reach just now. If it has been moved or deleted, use Remove.")
                    else { AppSettings.update { it.withoutRecent(r) }; recentsRevision++ }
                    return@launch
                }
                openHere(path)
            }
        },
        onForget = { r -> AppSettings.update { it.withoutRecent(r) }; recentsRevision++ },
        templates = { TemplateGallery(personalTemplates, ::newFromTemplate, ::browseTemplate, limit = 4, onMore = { templateDialog = true }) },
        modifier = Modifier.padding(top = titleBar?.height ?: 0.dp).onKeyEvent { takeShortcut(it) }.focusRequester(startFocus).focusable(),
    )
}
// Android 15 draws edge to edge; keep content clear of the system bars, display cutout and keyboard.
