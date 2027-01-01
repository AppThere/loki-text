# Loki Text: audit of missing and incorrect behavior

An audit, made on 2026-12-12 against `main` at `abc6b9a4`, of what Loki Text does differently from what its labels, keys,
options or guides say. It came out of writing the user guide. Each finding has a GitHub issue (#130 to #147), and most are
fixed since: the [summary](#summary) says which. Each finding below is kept as it was found.

Each finding says what is wrong, where it is in the code, how someone would run into it, how serious it is and a
suggested fix. **Verified in code** means the code was read (and, for the shortcut findings, checked against the
engine's own command list from `wordcraft-cli commands --json`); it was not run in the app. **Needs a device test**
means the code points to the problem but only running the app on that platform can confirm it.

**Re-checked on 2026-12-20** against `main` at `a4d5c7a54` (1,296 commits after `abc6b9a4`): 16 of the 18 findings still hold, and
L6 and L7 are fixed. Where a reference below was re-verified its line number is current; see
[Re-check on 2026-12-20](#re-check-on-2026-12-20).

**Re-checked on 2027-01-01** against `main` at `968997d27`: 13 of the 18 findings are fixed, 4 are fixed in part or not yet
confirmed (M6, M7, M8, L6), and 1 still holds (L3); see [Re-check on 2027-01-01](#re-check-on-2027-01-01).

Paths are relative to `loki-text/`. `kit/…/Shortcuts.kt` is `kit/src/commonMain/kotlin/com/appthere/loki/kit/Shortcuts.kt`,
and `app/…/X.kt` is `app/src/commonMain/kotlin/com/appthere/loki/text/X.kt`.

Severity:

- **High:** blocks a common task with no way round it in the app, or breaks a MUST rule in `AGENTS.md`.
- **Medium:** a feature that the app shows or documents doesn't work or does something else; there is a way round it.
- **Low:** inconsistent, misleading or cosmetic; or a documentation problem.

## Summary

| # | Finding | Severity | Status | Issue |
|---|---|---|---|---|
| H1 | Password-protected documents can't be opened | High | Fixed (#187) | #130 |
| H2 | "SmartArt" still shown as a feature name | High | Fixed (#186) | #131 |
| M1 | 28 Alt shortcuts never run off a Mac | Medium | Fixed (#189) | #132 |
| M2 | Ctrl+Shift+> and Ctrl+Shift+< (font size) and Alt+Shift+> never run | Medium | Fixed (#190) | #133 |
| M3 | Decorative Text style gallery and diagram color menu lost after an engine rename | Medium | Fixed (#188) | #134 |
| M4 | Markdown Source view can be turned on but has no editor | Medium | Fixed (#191): it can't be turned on; there is still no editor | #135 |
| M5 | On a Mac, Control and Command are treated as the same key | Medium | Fixed (#192) | #136 |
| M6 | On Windows, AltGr characters can run Ctrl+Alt shortcuts | Medium | Fixed in code (#193); needs a test on Windows | #137 |
| M7 | Copy and paste between apps is plain text only | Medium | Fixed on the desktop and Android (#194); iOS is still plain text | #138 |
| M8 | Desktop printing has no printer choice | Medium | Fixed in code (#196, #197); needs a test on all three systems | #139 |
| M9 | "Use the Insert key to switch to overtype" does nothing | Medium | Fixed (#198) | #140 |
| L1 | Shortcut labels always say Ctrl, even on a Mac or iPad | Low | Fixed (#199) | #141 |
| L2 | Ctrl+Shift+S is Apply Styles, not Save As; the fallback key table disagrees | Low | Fixed (#205); the website's guide is left | #147 |
| L3 | On a Mac, Command+M is both Minimize and Increase Indent | Low | Still holds; needs a device test | #142 |
| L4 | Esc doesn't collapse the selection, and Shift+Insert doesn't paste | Low | Fixed (#195) | #143 |
| L5 | Engine messages reach the status bar untranslated and naming WordCraft | Low | Fixed (#223); rarer messages stay in English | #144 |
| L6 | Other names that may belong to another company's product | Low | Renamed (#181); the naming review is left | #145 |
| L7 | `parity.md` contradicts itself on Customize Keyboard | Low | Fixed (#117) | #146 |

Count: 2 High, 9 Medium, 7 Low when written; on 2027-01-01, 1 Low (L3) still holds, and 3 Medium and 1 Low are left in part. [Already known](#already-known-from-paritymd) lists what `parity.md` already records.

## High

### H1. Password-protected documents can't be opened

- **What's wrong:** opening a Word or OpenDocument file that has a password fails with the engine's message "this
  document is protected with a password" in the status bar. Loki Text never asks for the password, and there is no
  other way in the app to give one. The engine supports it: `file.open` takes a `password` parameter, and returns a
  separate message for a wrong password.
- **Where:** `app/…/UsersFiles.kt:61` (`execute("file.open", …)` sends only `path`); `app/…/App.kt:1148` (`openHere`) and
  `app/…/App.kt:1334` (File › Open). The engine side is `crates/engine/src/cmd/file.rs:94` (params) and
  `crates/engine/src/io.rs:105-111` (`needs_password`, `wrong_password`). No Kotlin file other than `InfoDialog.kt`
  mentions a password.
- **How a user hits it:** opens any encrypted `.docx` or `.odt`, from File › Open, Recent, or another app's Open with.
  On desktop with a document already open, the file opens in a new window, which then shows the error.
- **Suggested fix:** when `file.open` fails with the password-required message, show a password dialog and run
  `file.open` again with `password`; on the wrong-password message, say so in the dialog and let them try again.
  Match on the engine's constant rather than the English text, or have `loki-ffi` return an error code. Add a JVM test
  with an encrypted fixture.

### H2. "SmartArt" still shown as a feature name

- **What's wrong:** `AGENTS.md` rule 22 says feature names MUST NOT use another company's product or feature names.
  The engine renamed the feature to Diagram (`docs/feature-names.md`), and the desktop front end maps the stable
  contextual tab key `SmartArt Design` to **Diagram Design** when it draws it. Loki Text draws the key as it is.
- **Where:**
  - The contextual tab's title: `app/…/Ribbon.kt:270` lists `"SmartArt Design"`, and `kit/…/Ribbon.kt:337` draws
    the title as `tr(t.name)`, so in English it reads "SmartArt Design".
  - The diagram text pane's empty message: `app/…/ShapePanes.kt:129`, "Select a SmartArt graphic to type its text
    here."
  - Places in the all-commands list and tooltips come from the engine's locations, such as "SmartArt Design ›
    Layouts".
- **How a user hits it:** inserts a diagram (Insert › Diagram) and selects it.
- **Suggested fix:** map the tab key to "Diagram Design" when drawing it (title, keytip name, all-commands section and
  places), as `crates/ui-egui` does, and reword the pane message ("Select a diagram to type its text here."). Add a
  test like `crates/ui-egui/tests/display_names.rs` that scans the app's `tr("…")` strings and drawn tab names.

## Medium

### M1. 28 Alt shortcuts never run off a Mac

- **What's wrong:** `isShortcutChord` treats Alt with a letter, digit or symbol as typing, because Option+letter types
  a character on a Mac. That rule is applied on every platform, so on Windows, Linux, ChromeOS and Android no engine
  shortcut of that shape ever reaches the engine. Holding Alt+Shift+D, for example, does nothing.
- **Where:** `kit/…/Shortcuts.kt:102-108` (`isShortcutChord`), used by `shortcutCommand` in `app/…/Shortcuts.kt:11`,
  which both key paths call (`app/…/App.kt:1544` for the page, `app/…/App.kt:1872` for the window).
- **The 28 shortcuts:** Alt+X (Toggle Unicode Character); Alt+= (Equation); Alt+Shift+D, T and P (date, time and page
  fields); Alt+Shift+. (Next Footnote); Alt+Q (Search); Alt+Shift+R (Link to Previous); Alt+Shift+I and X (Mark
  Citation, Mark Entry); Alt+Shift+E, F, K, N and M (mail merge); and the 13 Outline keys: Alt+Shift+= and - (Expand,
  Collapse), Alt+Shift+1 to 9 (Show Level), Alt+Shift+A (Show All), Alt+Shift+L (First Line Only).
- **How a user hits it:** presses any of them with a keyboard, as the user guide and the tooltips say. Alt then Q
  pressed one after the other still works, because keytips handle it.
- **Suggested fix:** treat Alt with a printable key as a shortcut when the engine's key map has that chord, except
  where Option types (a Mac desktop, and an iPad with a keyboard). Pass the platform in, as the engine does with
  `mac_or`. Add a `KeysTest` case for Alt+Shift+D off a Mac and Option+E on a Mac.

### M2. Ctrl+Shift+> and Ctrl+Shift+< (font size) and Alt+Shift+> never run

- **What's wrong:** the engine names these keys `>` and `<`, which `KEY_NAMES` doesn't have, so `parseChord` drops
  them. Increase Font Size and Decrease Font Size have no working key at all; Next Footnote keeps its other key,
  Alt+Shift+., which M1 stops.
- **Where:** `kit/…/Shortcuts.kt:37-52` (`KEY_NAMES`) and `:61` (`parseChord`); the engine's keys are at
  `crates/engine/src/cmd/format.rs:141-142` and `crates/engine/src/cmd/references.rs:83`.
- **How a user hits it:** selects text and presses Ctrl+Shift+> to make it bigger.
- **Suggested fix:** read `>` as Shift+Period and `<` as Shift+Comma (US layout, as the engine means them) in
  `parseChord`, and add them to the shortcut test.

### M3. Decorative Text style gallery and diagram color menu lost after an engine rename

- **What's wrong:** the engine's 2026-12-07 rename moved `wordArt.style` to the group **Decorative Text Styles** on
  Shape Format and `smartArt.colors` to **Diagram Styles** on the diagram tab. Loki Text still matches the old group
  names, so its own controls for those groups are never drawn. The groups fall back to generic buttons, which open a
  form instead of the style gallery and the color menu.
- **Where:** `app/…/ShapeRibbon.kt:21` (`SHAPE_GROUPS` has `"WordArt Styles"`, used at `:107`);
  `app/…/ExtraControls.kt:27` and `:108` (`"SmartArt Styles"`).
- **How a user hits it:** inserts Decorative Text and looks for its styles on Shape Format, or changes a diagram's
  colors.
- **Suggested fix:** use the engine's current group names, and add a JVM test that every (tab, group) the app draws
  itself exists in `engine.commands`. A quick check of all the app's group tables against the engine found only these
  two out of date.

### M4. Markdown Source view can be turned on but has no editor

- **What's wrong:** the engine's `view.markdownSource` (View › Views) turns a Markdown file's view into its source text.
  The desktop front end draws a text editor for it (`crates/ui-egui/src/md_source.rs`); Loki Text has nothing for it.
  While it is on, the engine refuses commands that edit the document.
- **Where:** `crates/engine/src/cmd/md_source.rs:125` (the command, enabled for a `.md` file outside Read Mode with no
  tracked changes). No Kotlin file mentions `markdownSource`.
- **How a user hits it:** opens a `.md` file (Loki Text opens them, and Android's picker offers them) and runs
  Markdown Source from the View tab or the all-commands list. What the page then shows, and whether they can tell why
  typing is refused, needs a device test. Choosing another view, such as Print Layout, leaves it.
- **Suggested fix:** for now, leave `view.markdownSource` and `view.markdownSourceText` out of Loki Text's command
  profile, or answer them with "Not in Loki Text yet". Later, draw a text view that sends `view.markdownSourceText`.

### M5. On a Mac, Control and Command are treated as the same key

- **What's wrong:** `chordOf` sets `mod` for either Ctrl or Command, and `parseChord` reads the engine's `Ctrl+` as
  `Mod`. On a Mac the engine deliberately puts some commands on Control because Command is taken there: Ctrl+Q (Reset
  Paragraph), Ctrl+Space (Reset Character), Ctrl+H (Replace), and Ctrl+Shift+D, T and P (fields). In Loki Text each of
  those also answers Command+Q, Command+Space, Command+H and Command+Shift+D, T, P. In the other direction, the
  system's Control keys for text (Ctrl+A and Ctrl+E for line start and end, Ctrl+K and so on) run Select All, Center
  and Link.
- **Where:** `kit/…/Shortcuts.kt:92-95` (`chordOf`) and `:61-72` (`parseChord`).
- **How a user hits it:** on a Mac, presses Control+A expecting the start of the line, or Command+Q expecting to quit
  (the system's app menu may take Command+Q first; a device test will tell).
- **Suggested fix:** on a Mac, keep Control and Command apart: `Mod` and `Cmd` mean Command, `Ctrl` means Control.
  Elsewhere both stay Ctrl. Test with the Mac key map.

### M6. On Windows, AltGr characters can run Ctrl+Alt shortcuts

- **What's wrong:** on Windows, AltGr reaches Java as Ctrl+Alt. `chordOf` doesn't tell them apart, so a character typed
  with AltGr can run the engine's Ctrl+Alt shortcut for that letter. With a Polish keyboard, for example, AltGr+S (ś)
  would be Split, AltGr+O (ó) Outline view, AltGr+N (ń) Draft view, AltGr+C (ć) a © sign and AltGr+Z (ż) Go Back.
  Other European layouts have the same problem with other letters.
- **Where:** `kit/…/Shortcuts.kt:92-95` and `:102-104`. The engine's Ctrl+Alt letter and digit keys are Ctrl+Alt+C, R,
  T, G, V, H, P, N, O, S, M, F, D, I, Z, 1, 2, 3, plus Ctrl+Alt+-, . and Space.
- **How a user hits it:** types in a language whose keyboard uses AltGr, on the Windows desktop app.
- **Suggested fix:** confirm on Windows first. If it happens, when a Ctrl+Alt key event also produces a character
  (the typed-character event follows), treat it as typing, as desktop word processors do; or check AWT's AltGraph
  state through the desktop source set.

### M7. Copy and paste between apps is plain text only

- **What's wrong:** the platform clipboard functions take and give a `String`. Copying from Loki Text into a mail or
  another editor loses all formatting, and pasting formatted text from a browser or another word processor pastes
  plain text. Inside Loki Text formatting is kept, through the engine's own clipboard.
- **Where:** `setClipboardText` / `clipboardText` in `kit/src/jvmMain/…/PlatformServices.jvm.kt:36` and `:40`,
  `kit/src/androidMain/…/PlatformServices.android.kt:69` and `:75`, and `kit/src/iosMain/…/PlatformServices.ios.kt:44` and `:46`
  (they moved into the kit after this audit was written).
- **How a user hits it:** copies a formatted paragraph into an email.
- **Suggested fix:** offer HTML (and RTF on desktop) alongside plain text when copying, using the engine's HTML or RTF
  writer, and read HTML or RTF first when pasting. Already noted in the user guide as a limitation.

### M8. Desktop printing has no printer choice

- **What's wrong:** after Loki Text's own Print dialog, the desktop hands the PDF to `java.awt.Desktop.print`, which on
  Windows and macOS usually prints straight to the default printer with no system dialog, so there is no way to pick a
  printer or its settings. Where `print` isn't supported (often on Linux) it opens the PDF in the default viewer
  instead, and where neither is, says "This system has no print handler".
- **Where:** `kit/src/jvmMain/…/PlatformServices.jvm.kt:18` (`printPdf`, moved into the kit after this audit was written), called from
  `app/…/App.kt:1179` (`printWith`).
- **How a user hits it:** prints from the desktop app with more than one printer.
- **Suggested fix:** use `javax.print` with `PrinterJob.printDialog()`, or Apache PDFBox's printing if its licence is on
  the allowed list, so the system dialog chooses the printer. Device tests on all three systems.

### M9. "Use the Insert key to switch to overtype" does nothing

- **What's wrong:** File › Options › Advanced offers the option and the engine stores it (`insert_key_overtype`), but
  nothing reads it: Loki Text has no handling for the Insert key, and neither do the engine or the desktop front end.
  The separate "Overtype mode" option does work.
- **Where:** `app/…/OptionsDialog.kt:227`; `crates/engine/src/prefs.rs:33`. Outside the options code, nothing in the
  repository reads `insert_key_overtype`. `app/…/Keys.kt` has no `Key.Insert` case.
- **How a user hits it:** ticks the option and presses Insert.
- **Suggested fix:** in the page's key handling, when the option is on, run `text.overtype` for a bare Insert key.
  Since the desktop front end lacks it too, the fix could also go upstream.

## Low

### L1. Shortcut labels always say Ctrl, even on a Mac or iPad

- **What's wrong:** `displayShortcut` turns `Mod+` into `Ctrl+` everywhere, so tooltips, the File menu and the
  all-commands list say Ctrl+S on a Mac, where the key is Command+S. It also shows only the first of several keys. The
  File menu's own keys are hard-coded strings ("Ctrl+N") rather than the engine's, and Save As shows none though F12
  works.
- **Where:** `kit/…/Commands.kt:251` (`displayShortcut`); `app/…/FileMenu.kt:32-43`.
- **Suggested fix:** draw shortcuts for the platform (⌘ ⌥ ⇧ ⌃ on Apple devices), and take the File menu's keys from
  the engine's catalog.

### L2. Ctrl+Shift+S is Apply Styles, not Save As; the fallback key table disagrees

- **Fixed (2026-12-23):** off a Mac Ctrl+G is Go To in the engine, and `Keys.kt` agrees with the engine's keys, Shift and
  Alt included; `KeysTest` compares the two. The website's shortcut table is left. What follows is as it was found.
- **Decision (2026-12-12):** match Word. Off a Mac, Ctrl+Shift+S stays Apply Styles, as in Word for Windows; on a
  Mac, Command+Shift+S stays Save As, as in Word for Mac. The engine already does this.
- **What's wrong:** the app's fallback key table, which is used only if the engine's key map can't be read, disagrees
  with the engine: Ctrl+Shift+S there is Save As and Ctrl+Shift+G is Find Previous (the engine, like Word for Windows,
  has Word Count). Checking against Word also showed that the engine gives Ctrl+G to Find Next on every platform,
  where Word for Windows uses Ctrl+G for Go To; `docs/ui-parity.md:362` still records Ctrl+G as Go To.
- **Where:** `app/…/Keys.kt:37` and `:42`; `crates/engine/src/cmd/edit.rs:138` (Find Next) and `:169` (Go To).
- **Suggested fix:** make `Keys.kt` agree with the engine, or drop the overlapping entries; off a Mac, give Ctrl+G to
  Go To in the engine and keep Command+G as Find Next on a Mac. Issue #147.

### L3. On a Mac, Command+M is both Minimize and Increase Indent

- **What's wrong:** the Mac menu bar's Window › Minimize uses Command+M, which is also the engine's Increase Indent.
  `runKey` drops a second run of the *same* command from the menu bar and the key, but these are different commands,
  so one press may minimize the window, indent, or both.
- **Where:** `app/…/AppMenus.kt:71`; `app/…/App.kt:1395` (`runKey`).
- **Suggested fix:** test on a Mac. Word for Mac keeps Command+M for Minimize, so the engine's Mac key map could move
  Increase Indent.

### L4. Esc doesn't collapse the selection, and Shift+Insert doesn't paste

- **What's wrong:** the engine has Escape for Collapse Selection and Shift+Insert for Paste, but neither counts as a
  shortcut chord and `keyCommand` doesn't handle them, so neither reaches the engine from the page.
- **Where:** `kit/…/Shortcuts.kt:102-108`; `app/…/Keys.kt` (no `Key.Escape` or `Key.Insert`); the engine's keys at
  `crates/engine/src/cmd/caret.rs:77` and `crates/engine/src/cmd/edit.rs:93`.
- **Suggested fix:** handle both in `keyCommand`, after the page's own Esc cases (table pen, drawing tool).

### L5. Engine messages reach the status bar untranslated and naming WordCraft

- **Fixed (2026-12-27):** `EngineMessages.kt` puts the app's name for WordCraft's, words the common failures itself and looks
  up the reasons commands are off in the catalogs; the engine's rarer messages stay in English. What follows is as it
  was found.
- **What's wrong:** when a command fails, the app shows the engine's message as it is: English only, starting in lower
  case, and some name WordCraft rather than Loki Text. Examples: opening an unreadable file gives "name.docx: not a
  document WordCraft can open (…)"; a diagram or chart from another program says "WordCraft shows it but can't edit
  it"; Researcher says "WordCraft keeps your documents offline"; Zotero errors name WordCraft (`parity.md` notes this).
- **Where:** `kit/…/SaveFlow.kt:74` (`engineFailed` passes the message through); `crates/engine/src/io.rs:474-477`,
  `crates/engine/src/cmd/smart_art.rs:177`, `crates/engine/src/cmd/chart.rs:158`,
  `crates/engine/src/cmd/citations.rs:92`, `crates/zotero/src/`.
- **Suggested fix:** in the engine, name the app through the host ("this app") or a setting `loki-ffi` provides; in
  the app, map the common failures (can't open, needs a password, disabled reasons) to its own translated text.

### L6. Other names that may belong to another company's product

- **Fixed on `main` (2026-12-20):** #181 renamed all five labels in the engine, the egui app and the Compose app: Fit Table,
  Typing Correction Options, Snippets, Saved Text and Research Sources. Command ids are unchanged. What #181 leaves
  (translations, and the EUIPO, TMview and WIPO searches) is tracked in #145. The finding below is kept as it was written.

- **What's wrong:** besides SmartArt (H2), the app shows Microsoft Word's own names for some features: **AutoFit**
  (Table Layout), **AutoCorrect Options**, **Quick Parts** and **AutoText** (Insert › Text), and **Researcher**. The
  engine's own name check bans only SmartArt and WordArt. Whether each is a trademark wasn't checked; rule 22 and
  `standards/naming.md` ask for that before a name is used.
- **Where:** engine labels in `crates/engine/src/cmd/`; in the app, `app/…/TableRibbon.kt:85` and `:236`,
  `app/…/AppMenus.kt:61`.
- **Suggested fix:** a naming review under `standards/naming.md`, done in the engine so both front ends follow.

### L7. `parity.md` contradicts itself on Customize Keyboard

- **Fixed on `main` (2026-12-20):** `docs/parity.md:158` now says the app's key map takes Customize Keyboard's changes up, and
  #146 is closed. The finding below is kept as it was written.

- **What's wrong:** one line says "the app's own key map does not read [Customize Keyboard's changes] yet"; a later
  section says they "now take effect". The code agrees with the later one: `app/…/App.kt:960` builds the key map with
  `applyKeyOverrides`.
- **Where:** `docs/parity.md:157` and `:187`.
- **Suggested fix:** delete the outdated sentence.

## Already known (from `parity.md`)

These are recorded in [parity.md](parity.md) under "What is left" and elsewhere, so they aren't counted above:

- Twenty-one dialogs of Loki Text's own; other commands open a generated form, and most forms start blank. The Tabs,
  Borders and Shading, and Zoom dialogs haven't been tried in a running app.
- Borders and Shading has no page border and no Apply to: Text. Date and Time has no Set as Default.
- File › Options pages aren't tried on a device, and its folders are text boxes, not pickers.
- Customize Ribbon isn't tried in a running app; a dragged row doesn't scroll the list; commands are added with Add,
  not by dragging. The macOS menu bar still shows a built-in key for a command whose keys were all removed.
- Print preview may show a far page as only its number. Alignment guides snap only to the page.
- The desktop app doesn't check for updates, and there are no published releases.
- iOS is largely untried (document picker, printing, Read Aloud, clipboard, a real device), has no app icon and no
  signing. The desktop app hasn't been tried as a whole. Several keytip cases aren't tried on a device.
- Zotero is tried only against a stand-in, has no shortcuts, and can't be added to the ribbon or given keys.

## How this was checked

- The engine's commands and keys come from `wordcraft-cli commands --json`, built on Linux, so the keys are the
  non-Mac ones. Mac keys were read from the `mac_or` and `non_mac` calls in `crates/engine/src/cmd/`.
- Every engine key was run through a copy of `parseChord` and `isShortcutChord` to find the ones that can't reach the
  engine (M1, M2, L4). The engine's key map has no chord given to two commands.
- Every command id the app names was checked against the engine's list (all exist), and every ribbon group the app
  draws itself against the engine's groups (M3).
- Every `"open"` request the engine sends was checked against `handleUiRequest`; all are handled.
- Nothing was run on a device or in the desktop app.

## Re-check on 2026-12-20

Each finding was read again against `main` at `a4d5c7a54`. Nothing was run in the desktop app or on a device.

- **Fixed:** L6 (#181) and L7 (#146).
- **Still present (16):** H1, H2, M1 to M9, L1 to L5. Findings M6 and L3 still need a device test, as above.
- **Moved since this was written:** the clipboard and printing code (M7, M8) and `SaveFlow.kt` (L5) are now in the kit, and
  file opening (H1) is in `app/…/UsersFiles.kt`. The line numbers for these were updated, as were those for the other
  references this re-check read again.
- **Not re-verified:** the line numbers of the engine references not named above (for example `format.rs`, `references.rs`,
  `md_source.rs`, `smart_art.rs`, `chart.rs`, `citations.rs` and `crates/zotero/`), and `docs/ui-parity.md:362` in L2, where
  the only Go To line found was a changelog entry at line 388. Search by the names given; the lines may have moved.

## Re-check on 2027-01-01

Each finding was checked against `main` at `968997d27`, which has the upstream syncs of 22 and 26 December: by its
issue, the pull request that fixed it and, for most, the code. Nothing was run in the app. The findings above keep the
places and line numbers they had when they were read; the app's large files have been split since (#269), so search by
the names given.

- **Fixed (13):** H1, H2, M1 to M5, M9, L1, L2, L4, L5 and L7. Their issues are closed. H1 was also tried in the running
  desktop app on Linux (#130). M4 is fixed by greying the command out with the reason; a source editor would be new work.
- **Fixed in code, not confirmed:** M6 (#137 wants AltGr typed on Windows) and M8 (#139 wants the printer chosen on all three
  desktop systems).
- **Fixed in part:** M7. iOS still copies and pastes plain text only (`PlatformServices.ios.kt`), so #138 stays open. L6: the
  labels are renamed, and the trademark searches are left in #145.
- **Still holds:** L3. Increase Indent is `Mod+M` in `crates/engine/src/cmd/para.rs` and Window › Minimize is `Mod+M` in
  `app/…/AppMenus.kt` (#142).
- **Outside this repository:** L2's shortcut table in the website's user guide was not checked here.
