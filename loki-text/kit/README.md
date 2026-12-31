# Loki Kit

What every Craft front end of this kind shares, as one Kotlin Multiplatform module
(`com.appthere.loki:kit`, package `com.appthere.loki.kit`). It knows nothing about any one engine. An app gives it
two things:

* an `EngineTransport`: the one JSON call of the engine's C ABI (`loki_call`), from the app's own
  platform binding;
* a `CommandProfile`: the app's ribbon tabs, the places outside the ribbon, and a few named sets
  of command ids.

From `engine.commands` and those, the kit builds the parts that were the same work in every app.
Loki Text (`../app`) is the first user and the worked example; how to port an app is in
[`../docs/kmp-responsive-ui-playbook.md`](../docs/kmp-responsive-ui-playbook.md), and
[`../scripts/egui2compose.py`](../docs/egui2compose.md) writes a new app's starting project on the
kit from its egui front end.

## What is in it

| File | Gives an app |
|---|---|
| `EngineClient.kt` | `EngineClient`: `call`, `execute`, `commands`, `commandState`, `uiRequests`; `EngineException`. An app extends it with what its surface needs (rendering, selection geometry). |
| `NativeSession.kt`, `javaMain/JnaSession.kt`, `iosMain/CinteropSession.kt` | `NativeSession`: one session of an engine's C ABI (the JSON call, `renderPage`, `renderStrip`, close), and `PageBitmap`. `nativeSession(library)` gives the platform's binding: `JnaSession(library)` on the desktop and Android, by the library's name (`"loki_ffi"`), loading each library once, with `-Dloki.lib=<dir>` (or the `pathProperty` it is given) naming the folder on the desktop; on iOS a `CinteropSession` over the C declarations in `src/nativeInterop/cinterop/lokiAbi.def`, linked against the app's static library, which must define all seven functions (`loki_render_slice` may answer NULL). Closing waits for calls running on other threads, and calls after it are refused. `oneCallAtATime()` makes a session take its calls in turn, for an app with no lock of its own around its commands and its surface's renders; `borrowed()` lends an engine to a user that must not close it. |
| `UsersFiles.kt` | The person's files by the platform's means: `usersFiles(FilesConfig(...))` gives the desktop's file dialog (`DesktopFiles`), Android's Storage Access Framework (`AndroidFiles`, which opens its pickers on `HostActivity`'s activity) or iOS's document picker (`IosFiles`, which keeps the picked documents' bookmarks under the app's `id`), the last two with the app's copies in `Staging`. `UsersFiles` is what the save flow and the start screen use: `pick`, `prepare`, `publish`, `isUnsent`, `discard`, `source`, `destination`, `currentCopy`, `available` and `reopen`. `FilesConfig` names the app's own format (`defaultName`), the media type of each kind of file it writes, and the two messages that name the app. `safeName` keeps a picked name to one path segment. |
| `Commands.kt` | `CommandInfo`, `CommandProfile`, `parseCommands`; the ribbon model (`RibbonItem`, `RibbonGroup`, `RibbonTab`, `parseRibbon`); `catalogSections`, `matchesQuery`; results (`isInformative`, `describeResult`); `fitZoom`; `displayShortcut`; and **`coverageProblems`**, the check that every command has a way to it. |
| `CommandParams.kt` | `parseParamForm`: a params doc into form fields; `buildParams`: the filled form into JSON. The grammar is in the playbook, §5.3. |
| `FormDefaults.kt` | Forms that start with the document's values: `DefaultsSource` names the command that reports them (never the setter, which would change the document) and where each field's value is in its answer; `formDefaults` turns that answer into the form's starting text (`fieldText`, `pointer`). The app keeps its own list of which commands do this, since matching names alone gets them wrong. |
| `CommandBar.kt` | `CommandBar`: tabs, then one scrolling row of each group's buttons and menu. Works for a ribbon's tabs and a menu bar's menus, at every width. The floor an app starts from. |
| `CanvasWorkspace.kt` | The art apps' window: `MenuBar` (text menus from the engine's), `ToolRail` (icon tools with alternates on a long press or right click; its footer, an art app's colours, stays put while the tools scroll), `PanelDock` (icon strip, tabbed panels), `DocumentTab`, `StatusBar`, and `CanvasWorkspace`, which lays them out and moves them on a phone. |
| `ArtCanvas.kt` | The art apps' canvas: the page on a pasteboard (`CanvasView`: fit, pan, zoom about a point, a zoom pill), and every press turned into document-space `CanvasInput` for the app's tools. Pens are first-class: pressure, tilt and rotation on every point, the eraser end, the high-rate samples between frames, and palm rejection (once a pen has touched the canvas, fingers only pan and pinch). `penPose` reads tilt and the side button where only the platform has them (Android: `MotionEvent` axes; desktop and iOS: none yet). `WorkspaceContext` is what the generated workspace hands its canvas. `renderScaleFor` picks a render scale that does not change at every frame of a pinch. |
| `MenuSheet.kt`, `Platform.kt` | On a phone or tablet (`isTouchPlatform`) the art workspace's menus open from one button as a sheet (`MenuSheet`: from the bottom on a phone, from the side on a tablet), with finger-sized rows and the reason a command can't run written out; `TouchTopBar` holds it, the document title (which opens File) and the app's buttons. |
| `CanvasText.kt`, `SvgPath.kt` | `CanvasTextEditor`: a text field floating on the canvas where a Type tool was tapped. `svgPath`: an engine's SVG path data as a Compose path, for drawing its overlays. `FileIo` and `addToFileMenu` (in `ArtCanvas.kt`) let an app add its own File actions. |
| `InkLayer.kt` | Low-latency ink: `InkLayer` and `InkSurface`. On Android 10+ a stroke's segments go straight into the display's front buffer as the pen moves (androidx.graphics `CanvasFrontBufferedRenderer`, Apache-2.0, a dependency), are committed when it lifts, and cleared once the engine's picture shows the stroke. Elsewhere the layer is inactive and the canvas overlay draws the wet ink. |
| `ColorPicker.kt`, `NumberChip.kt` | An art app's controls. `ColorPickerDialog`: a saturation and brightness square, a hue strip, a hex field, a palette and the colours picked lately (`allowNone` for a vector fill or stroke); `ColorWell` is the swatch that opens it. `NumberChip` (a slider, steps and a typed value; a logarithmic scale for sizes), `ChoiceChip` and `ToggleChip` are the options bar's controls: each opens under itself, and the engine hears a value when the slider is let go, not at every pixel. |
| `Shortcuts.kt` | `parseShortcuts` reads every command's shortcut from `engine.commands` (`Mod+` or the art engines' `Cmd+`); `Modifier.shortcutKeys` runs them for a whole window from the keys nothing inside used, so a text field keeps its typing. The art workspace adds each tool's letter. |
| `TransformBox.kt` | Handles to scale and turn a selection, sized for a finger: `TransformBox` (eight handles and a turning knob on a box that may itself be turned; the knob stands where the canvas has room), which handle a press is on, and the math of a drag (`scaled`: the opposite side or the centre stays put, Shift keeps the shape; `rotated`: about the centre, Shift in steps of 15°). `ArtCanvas(claimsTouch = …)` lets a finger grab a handle even after a pen has been used, when fingers otherwise only pan. `TouchModifiers` and `ModifierChips`: Shift and Alt as chips for the options bar, since a touch screen has neither key; they feed every input's `mods`. |
| `Dialogs.kt` | `SheetDialog` (the responsive dialog frame), `CommandFormDialog`, `ResultDialog`. |
| `AllCommandsDialog.kt` | Every command by place, with search. |
| `Panes.kt` | `PaneContent`, `PaneRow`, `PaneAction`, `PaneStep` and `PaneList`: a task pane that lists a command's answer with actions on each row. |
| `Shortcuts.kt` | `Chord`, `parseShortcuts`: the engine's own key bindings from `engine.commands`. |
| `Customization.kt`, `RibbonDialog.kt`, `KeyboardDialog.kt` | The person's ribbon, Quick Access Toolbar and keys, for an engine with `tools.customizeRibbon` and `tools.customizeKeyboard`: `parseRibbonLayout` and `applyRibbonLayout` (the ribbon in their order, hidden tabs left out, their tabs and groups added), `KeyCustom` with `applyKeyOverrides`, `applyKeyText` and `applyRibbonKeyText` (their keys over the built-in ones, in shortcuts, menus and the ribbon), `applyCustomization` (puts a saved layout and keys back into a fresh engine) and `CustomizationChanges` (a change in one window reaching the others). `RibbonDialog` (Customize Ribbon) and `KeyboardDialog` (Customize Keyboard) send the commands' arguments through the app's `run`. |
| `KeptCustomization.kt` | The same for an engine without those commands: `KeptCustomization` keeps the person's ribbon, toolbar and keys itself and answers `tools.customizeRibbon`'s and `tools.customizeKeyboard`'s arguments as an engine would (the same rules, answers and reasons), so `RibbonDialog` and `KeyboardDialog` work unchanged. The app gives it its tabs, the tool tabs' names, the toolbar's default commands, its command ids and built-in keys, and keeps `ribbonToSave` and `keysToSave` in its settings. |
| `Keytips.kt` | Keytips: Alt on its own or F10 shows a letter on each tab, then on the open tab's controls; Esc goes back a step. `KeytipState` is a window's keytips (an app gives it its tabs' letters, `tabLetters`, any hidden menu sequences, `legacy`, and Search's letter); `rememberKeytip` and `KeytipTarget` make a control reachable, `KeytipDropdownMenu` gives a menu keytips of its own, `KeytipPaging` lets Page Up and Page Down bring a long menu's rows into view, and `assignKeytips` picks the letters. |
| `RibbonControls.kt` | A ribbon's controls: `RibbonButton` (large, labelled or icon-only, with its tooltip, shortcut, the reason it is off and its keytip), `DropdownField` and `SizeField` (the font and size boxes), `IconMenuButton`, `SplitMenuButton`, `ColorSplitButton` with `ColorDialog`, and `MenuTextRow`. The app draws its commands' icons through `LocalCommandIcon`. |
| `Ribbon.kt` | The ribbon itself: `Ribbon` draws a wide window's tabs and grouped panels and a narrow window's single scrolling row, with keytips, the collapse button and the legacy-menu hint. The app gives it the tabs to show, a `RibbonCommandState` (`ribbonCommandState` makes one), `RibbonParts` (which commands have icons, the groups it draws itself, value controls beside a group's buttons, each group's corner control) and, if it has one, a `RibbonGallery` (Loki Text's Styles). `SizeClass`, the tab strip's heights (`tabStripHeight`), `CommandIconButton`, the `Stateful…Button`s and `CommandMenu` are the pieces it is made of, for an app's own groups. |
| `I18n.kt`, `Plurals.kt`, `KitText.kt` | Translation, with English as the key: `tr`, `trf` (`{name}` placeholders) and `trn` (counted strings by the language's plural rules) for the app's own strings, `kt` for the kit's, both through one table. The app sets `I18n.source` to a `TranslationSource` (its catalog files from craft-i18n, how to read its resources, and its engine's `loki.pluralTable`) and calls `I18n.load` with the saved choice; `LanguageDialog` is the interface-language picker and `I18n.version` changes when the language does. A string no catalog has shows in English. |
| `SaveFlow.kt`, `Recovery.kt` | What counts as saved, by the rules of [`../docs/saving.md`](../docs/saving.md): `saveToUsersFile` runs a command that writes a file and gets it to the person's own through the app's `prepare` and `publish`, with saves to one destination taking turns in every window, and answers a `SaveOutcome`; `restoreAndWait`, `OpeningDocument`, `SaveFailureDialog` and the messages a failed save shows. Recovery of unsaved work: `parseRecoveryState`, `RecoveryList` (for a start screen) and `RecoveryDialog`. They take any `EngineClient` whose engine answers `file.info` (`path`), writes with the command's `path` and `copy` params, holds a document unsaved with `loki.holdUnsaved` until `loki.confirmSaved` (`saved`, `keepsAll`), and keeps copies through `file.recover` and `loki.recoveryTick`; that is part of the FFI crate's shape. The pickers and the copies are in `UsersFiles.kt`; the app keeps the messages that name it. |
| `KeptSettings.kt`, `Recents.kt`, `StartScreen.kt` | Settings kept between runs: a `SettingsStore` (`FileSettingsStore` on the desktop and Android, with `desktopConfigDir` for the desktop's folder; `UserDefaultsSettingsStore` on iOS) and `KeptSettings`, which an app gives its own settings type, how to read it and how to write it, and which every window then shares. The recent documents: `RecentDocument`, `withRecent`, `withoutRecent`, `parseRecents` and `recentsToJson` for the settings file, and `ageLabel` for the start screen. `UI_SIZES`, the interface sizes. `StartScreen`: what shows before a document is open (New, Open, unsaved work to restore, the app's own template gallery if it gives one, and the recent documents). |
| `About.kt`, `Updates.kt` | `AboutDialog`: the app's name and version, its engine's credit, how it is licensed with the full texts in tabs, and what it depends on, all from an `AboutInfo` the app fills in its own words. `UpdatesDialog`: the version and the app's own advice on how this platform is updated; `appPlatform` says which platform it is (`AppPlatform`). |
| `Staging.kt`, `SafeCopy.kt`, `LocalFiles.kt` | The saving rules of [`../docs/saving.md`](../docs/saving.md) for a platform that hands out documents, not paths (Android, iOS): `Staging` keeps the engine's working copies and the unsent version of each of the user's files and sends a save on to the file through a `CopyTarget` (the platform's document stream), keeping what the file held when a copy fails. `LocalFile`, `ByteInput`, `ByteOutput` and `Lock` are `java.io`'s and `java.util`'s own on the desktop and Android (`javaMain`) and POSIX calls on iOS (`PosixFiles.kt`). The app gives `Staging` its folders and turns `PublishResult` into its own words. |
| `Theme.kt` | `CraftTheme` (light, dark or the system's, with the content colour set), `LocalBaseColors`. |
| `PlatformServices.kt` | The system clipboard: plain text (`clipboardText`, `setClipboardText`) and formatted content (`clipboardContent`, `setClipboardContent`, a `ClipContent` of text, HTML and RTF; Android has no RTF, iOS keeps the text only), printing a PDF the engine wrote (`printJobPath`, then `printPdf`: Android's print dialog, the desktop's system print dialog, through PDFBox, or with no printer set up the system's PDF handler; iOS's print sheet) and `rgbaToImageBitmap` for the engine's pictures. On Android these act through `HostActivity`, which the app attaches in its activity's `onCreate` and `onResume` and detaches in `onDestroy`. `iosMain/UiKit.kt` has the main-thread helpers they use (`onMain`, `awaitOnMain`, `topController`, `stagingDir`). |
| `jvmMain/ShotScript.kt` | `runShotScript`: draws an app off screen at any window size and saves PNGs. |

## What is not in it yet

Still in Loki Text, to be moved when a second app shows where the seam is:

* **The app shell**: the engine lock, the snapshot, `perform`, `handleUiRequest`, the size classes
  and the status bar (`App.kt`, `DocumentWindow.kt`, `CommandRunning.kt`, `MenuCommands.kt` and
  `WindowLayout.kt`).
* **The FFI crate's shape** (`../ffi`): the six functions and their hostile-argument tests.

## Using it from an app

Inside this build it is `implementation(project(":kit"))`. Another Craft app builds against it
from a checkout of loki-text beside its own repository: the kit is not published, and an app
follows loki-text's `main` (#148 kept it this way for now). Three pieces:

```text
work/
  loki-text/            AppThere/loki-text, at main
  loki-grid/            the other app's repository
    loki-grid/          its Compose folder (settings.gradle.kts is here)
```

```kotlin
// settings.gradle.kts of the other app's Compose folder
dependencyResolutionManagement {
    versionCatalogs {
        // One set of versions for the suite: the kit's.
        create("libs") { from(files("../../loki-text/loki-text/gradle/libs.versions.toml")) }
    }
}
includeBuild("../../loki-text/loki-text")       // this folder, from the app's Compose folder

// app/build.gradle.kts, commonMain
implementation("com.appthere.loki:kit")
```

Gradle substitutes the coordinates `com.appthere.loki:kit` with the `:kit` project of the
included build, so no version is named and nothing is downloaded for it.

In the app's CI, clone loki-text beside the repository before the build, in the command its
workflow gives the suite's gate (as `.github/workflows/loki-grid.yml` in loki-grid does):

```sh
git clone --depth 1 https://github.com/AppThere/loki-text.git ../loki-text
loki-grid/scripts/check.sh
```

What following `main` means: a kit change reaches every app at its next build, and can break one
that this repository's checks don't build. Before merging a change to the kit's public API, build
one port against it. When the suite needs releases an app can stay on, the kit can be published
(GitHub Packages or Maven Central) under the same coordinates, and only each app's settings change.

Then, in the app:

```kotlin
val PROFILE = CommandProfile(
    tabs = listOf("Home", "Edit", "View"),            // from the engine's `location`s
    contextualTabs = listOf("Layer"),
    otherPlaces = listOf("File"),
    pointerGaps = setOf(/* every pointer command, until its gesture is built */),
    stateReaders = setOf("view.state"),
)

// JNA on the desktop and Android, cinterop on iOS.
class Engine(native: NativeSession = nativeSession("myapp_ffi")) : EngineClient(native)

// The person's files, kept for the whole run. On Android, attach the activity to HostActivity in onCreate and onResume.
val files = usersFiles(FilesConfig(
    id = "com.example.myapp", defaultName = "Untitled.myd",
    mimeTypes = mapOf("myd" to "application/x-myapp", "pdf" to "application/pdf"),
    linkLost = { tr("My App no longer knows which file this is a copy of. Use Save As to choose the file again.") },
    accessLost = { tr("My App may no longer change this file. Use Save As to choose the file again.") },
))

val commands = parseCommands(engine.commands(), PROFILE)
val ribbon = parseRibbon(engine.commands(), PROFILE)
```

and the test that measures the port (the app's `jvmTest`):

```kotlin
val problems = coverageProblems(fixtureJson, PROFILE, ribbon, ::drawsGroup, namedIds, ownDialogs, maxGaps = PROFILE.pointerGaps.size)
assertEquals(emptyList(), problems, problems.joinToString("\n"))
```

## Rules for changing it

* **Nothing app-specific.** No command id, tab name, colour or string that belongs to one engine.
  If a function needs one, it takes it as a parameter or from the `CommandProfile`.
* **Parsers never throw** on what an engine sends, and each has a test that feeds it junk.
* **A change here changes every app.** Run `./gradlew :kit:jvmTest :app:jvmTest`, and look at the app
  (`ScreenshotHarness`) when a composable changed.

## State

Compiled and tested on the JVM (`./gradlew :kit:jvmTest`, 21 tests; Loki Text's 148 tests run on top
of it, and the app was re-rendered through it at phone and desktop sizes). Eleven projects
generated by [`scripts/egui2compose.py`](../docs/egui2compose.md), one per Craft repository,
compile against it and pass their coverage tests. The Android and iOS
targets are declared but **have not been compiled**: no Android SDK or macOS was available. Loki
Grid builds against it from its own repository by the recipe above, in its CI (loki-grid#26).
