# Compose front ends for the Loki apps: what Loki Text took, and the roadmap for the rest

Status: written 12 December 2026, with what has changed since in [§0](#0-since-12-december), checked on
18 December. Written from Loki Text's history on `main` (its merged pull requests and closed
issues, #1 to #129), its docs (the [playbook](kmp-responsive-ui-playbook.md), [`egui2compose.md`](egui2compose.md),
[`parity.md`](parity.md), [`saving.md`](saving.md)) and, for the other apps, each repository's `main`, its
other branches, its open issues and pull requests, and the Compose folder's `README.md`, `Profile.kt` and command
fixture.

**What was run:** `scripts/egui2compose.py` on Loki Notes and Loki Music (source reading only), and an attempt to
compile Loki Grid's Kotlin against today's kit, which stopped before compiling because this machine cannot reach
Google's Maven repository. Nothing else was built or run. Statements about what an app does come from its README
and sources, not from using it.

## 0. Since 12 December

Read from GitHub on 18 December 2026 (merged pull requests and issue states). The sections after this one are the
12 December picture and stay as written, except that §6's tables now mark the issues that are closed.

**Shared work (§3).**

| §3 | Issue | Where it stands |
|---|---|---|
| 1. A home for the kit | #148 | Closed 13 December: apps build against a checkout of this repository beside them, as documented in #171. |
| 2. Saving and recovery | #149 | Closed 15 December. The save flow, safe copies, staging and recovery are in the kit (#160, #161), and Grid and Decks save through it. Their recovery copies are empty because their engines keep none (loki-grid#16, loki-decks#16). |
| 3. Settings, recent files, start screen | #150 | Closed 15 December. In the kit (#162, #163); Grid and Decks have the start screen and kept settings (loki-grid#31, loki-decks#31, loki-decks#34). |
| 4. Ribbon, keytips, customisation | #151 | Open. All of it is in the kit (#166, #167, #168, #178), and the kit keeps the person's ribbon and keys for engines without the customisation commands (#179). It is done when a ribbon app shows it. loki-decks#35 puts it in Decks; it is still a draft, its one failed check ran before #178 and #179 reached `main`, and it changes files that loki-decks#36 has changed since. |
| 5. Translation | #152 | Open. In the kit (#159); no other app uses it yet. |
| 6. The platform edge | #153 | Open. The kit binds an engine on every platform and reaches the person's files (#180, 16 December), with the clipboard and printing (#164). Grid and Decks use it and keep only their entry points (loki-grid#34, loki-decks#36, 18 December). The kit's iOS binding and picker have never been compiled. |
| 7. One FFI crate | #154 | Closed 15 December: `craft-loki-ffi` in AppThere/craft-libs, used by Loki Sound and Loki Animation. |
| 8. egui2compose writes the whole app | #155 | Open. It reads LoopCraft's commands (#170) and writes the Android and iOS parts and the check script (#173), and its own tests pass and run in CI (#177, which closed #169). Loki Music has no Compose project yet. |
| 9. Playback | #156 | Open. Measured (#172, playbook §11), and the approach was chosen on 16 December: the engine plays. Decoding, mixing and sound output stay in Rust behind the existing JSON calls, and the app draws the frame the engine has ready. Nothing is built yet. |

**Steps in the apps (§4).** Closed step issues, by app:

| App | Closed | Under way (merged pull requests that say "Part of") |
|---|---|---|
| Loki Grid | 1, 2, 3, 5 | 6 forms (loki-grid#32), 7 files (loki-grid#29), 8 start screen and settings (loki-grid#31) |
| Loki Decks | 1, 2, 3, 5 | 6 forms (loki-decks#32), 7 files (loki-decks#30), 8 start screen and settings (loki-decks#31, loki-decks#34) |
| Loki Raster | 1, 2, 3 | |
| Loki Vector | 1, 3 | |
| Loki Photo | 1, 3 | |
| Loki UX | 1, 3 | |
| Loki Film | 1, 3 | |
| Loki Sound | 1, 3 | |
| Loki Animation | 1 | |
| Loki Notes | none | |
| Loki Music | none | |

**Also merged:** upstream synced into all twelve apps on 13 December; the Compose checks stop failing on Maven
Central's download limit in the ten repositories that build with Gradle; and the macOS menu bar pull requests that
§2 lists as open (loki-grid#9, loki-decks#9, loki-raster#11). Loki Music has no CI runs at all, which suggests GitHub
Actions is off for that repository; that was not confirmed.

**Next, by §5's order:** Decks on the kit's ribbon (loki-decks#35), then Grid; translation (#152) in Grid or Decks;
the rest of Grid's and Decks' steps 6 to 8; then Loki Vector's name (step 2) and step 4 in Loki Raster and
Loki Vector.

## 1. How Loki Text got its Compose front end

Loki Text took about four weeks, in roughly this order. Each row is the work, the pull requests that did it, and
what made it hard.

| Stage | What was done | Loki Text PRs | What was hard |
|---|---|---|---|
| 1. Engine first | Checked the engine against the playbook's §1: a command registry with places and params docs, run by id, an enabled check, state queries, a headless backend, rendering, and a queue of requests to the front end | (upstream WordCraft) | Rows 6 to 9 (render, geometry, requests, bytes for paths) are engine work, not front-end work |
| 2. Bridge and kit | A six-function C ABI (`ffi/`), the command fixture, the Compose app on a shared kit, and `egui2compose.py` | #3, #2 | Keeping the ABI small; making the kit engine-agnostic |
| 3. Android on devices | A release APK with both ABIs, the engine library stripped | #5 | A stale native library in the APK; Gradle and AGP versions; Google's Maven repository |
| 4. Suite pieces in the kit | Icons, art workspace and canvas, pen input and low-latency ink, colour picker, transform handles, lane timeline, the soft-keyboard bridge, the window frame, the Mac menu bar machinery | #4, #6 to #13, #16 | Pen pressure and palm rejection; dialogs whose parameter names were guessed (`wire_dialogs.py`, #12) |
| 5. Surface and gestures | Table, selection, object and connector gestures; ruler, crop and guide handles | #17, #27 | Moving each pointer command from `POINTER_GAPS` to `POINTER_GESTURES` honestly |
| 6. Desktop parity | Settings, start screen, templates, recovery, print, info (#22); forms with current values (#23, #51); structured fields (#24); customisation (#25, #64, #69, #70); views and windows (#26); fonts, speech, interface size and language (#28); keytips (#29, #65, #73); dedicated dialogs (#50, #57); Options pages (#55); Zotero (#77); updates (#79); translations (#80); view kept between launches (#81); untitled windows named apart (#97) | as listed | Most of this was built in the app, not the kit, so every other app would copy it today |
| 7. Engineering | Gradle wrapper and engine rebuilt before tests (#60); the Loki name, `com.appthere.loki` and no ArtCraft branding (#61); Kotlin tests, bridge tests and the Android compile in CI (#67, #68, #75), all from one script (#86); notes for agents (#85, #94) | as listed | A CI change has to be its own pull request (AGENTS.md rule 17) |
| 8. Mobile platforms | iOS compiled and run on the simulator (#59); safe saving on Android, Back asks, a recovery copy when leaving (#87, #91, #96); the saving rules shared and used on iOS (#124, #125); a scripted emulator check (#89, #95) | as listed | Losing typing on a swipe from Recents (#92); Android's verifier rejecting one huge composable (#118 to #121) |
| 9. Accessibility | Icon buttons named, toggles say whether they are on (#88); keytip gaps still open (#126 and #127) | as listed | Every control needs a role, name and state, not only a look |
| 10. Keeping up | Upstream WordCraft merged every week or two (#18, #21, #71, #98), each time refreshing the fixture; the parity record redone (#30, #117) | as listed | Each engine merge changes the command list, which the fixture test catches |

Lessons that apply to every app:

* **The engine decides how far a port can go.** A missing request queue (playbook §1, row 8) means Export, Save As
  and Options do nothing; no app other than Loki Text has one wired up yet.
* **The coverage test is the to-do list.** Write it first and let it fail. PhotoThere's `PointerGapsTest` showed
  that 27 of its 45 "gaps" were already built, so a count is only honest when a test checks it.
* **Build shared pieces in the kit, not the app.** The kit has the command model, forms, canvas, ink and menus. The
  saving rules, settings, start screen, keytips, customisation, translations and the ribbon's composables are still
  in Loki Text's app, so the ports have none of them.
* **Android needs its own checks.** The JVM tests do not run `androidMain`; saving, Back, Recents and the bytecode
  verifier only fail on a device or an emulator.
* **Long-running media is an open design question.** Playback in a video, sound, music or animation app cannot be one
  JSON call per frame; the playbook's §11 leaves it open.

## 2. Where each app stands

The nine ports were made on 15 to 17 November 2026 by running `egui2compose.py` and carrying each through the
playbook's phases 1 to 4 and part of 5. They have not changed since, except PhotoThere's parity record (26 November).

| App | Repository | Compose folder | Window | Engine commands | Surface and gestures | Android | iOS |
|---|---|---|---|---|---|---|---|
| Loki Grid | AppThere/loki-grid | `loki-grid/` | ribbon | 386 | sheet drawn by the app, drag selection, keyboard, clipboard, headers | launches on a Pixel 9 | not started |
| Loki Decks | AppThere/loki-decks | `loki-decks/` | ribbon | 332 | slides rendered by the engine, editing by pointer and keyboard, a soft-keyboard bridge, slide strip | launches | not started |
| Loki Vector | AppThere/loki-vector | `vecthere/` | art workspace | 1430 | artboards, pen input, low-latency ink, transform handles, panels; 48 pointer commands still listed as gaps | launches | not started |
| Loki Raster | AppThere/loki-raster | `photothere/` | art workspace | 1009 | 58 tools, 9 panels, 3 adjustment dialogs with preview; 18 real gaps; a parity record held by a test | launches | not started |
| Loki Photo | AppThere/loki-photo | `lightthere/` | art workspace | 392 | library grid with search, rating and sort; Develop sliders; 9 gaps | launches | not started |
| Loki UX | AppThere/loki-ux | `figthere/` | art workspace | 651 | the engine's tools by pointer, text on the canvas; 19 gaps | launches | not started |
| Loki Animation | AppThere/loki-animation | `anithere/` | art workspace and timeline | 352 | stage at the frame, shape tools, layer spans can be dragged; no playback; 30 gaps | launches | not started |
| Loki Film | AppThere/loki-film | `filmthere/` | art workspace and timeline | 718 | frame at the playhead, timeline, razor; no playback, no clip dragging | launches | not started |
| Loki Sound | AppThere/loki-sound | `soundthere/` | art workspace and arrangement | 483 | arrangement drawn from `session.inspect`; no audio, no waveforms, no clip dragging | launches | not started |
| Loki Notes | AppThere/loki-notes | none | | 73 read from source | | | |
| Loki Music | AppThere/loki-music | none | | not readable from source | | | |

What all nine share:

* **They no longer build against Loki Text's `main`.** Each includes this build (`../../loki-text/loki-text`) and
  asks for `app.loki:kit` with `app.loki.kit` imports. Loki Text renamed the kit to `com.appthere.loki:kit`,
  package `com.appthere.loki.kit`, in #61, so the dependency no longer resolves. This is read from the sources;
  the build itself could not be run here.
* **Old names.** Seven folders and every package still use the pre-Loki names (`app.loki.photothere`, PhotoThere,
  and so on). The ribbon apps' folders are already `loki-grid/` and `loki-decks/`.
* **Phase 6 is not started.** `loki.commandState` reports no toggles as on, and `loki.uiRequests` is always empty.
* **None of Loki Text's polish.** No safe saving or recovery, settings, start screen, app icon, translations,
  accessibility names, keytips, CI, or iOS.
* **A pull request for the macOS menu bar** in each (the `suite-menu-bar` branch, 17 November). Merged on
  12 December in loki-vector #11, loki-photo #6, loki-ux #6, loki-animation #5, loki-film #5 and loki-sound #5.
  Still open, because their checks fail: loki-grid #9, loki-decks #9, loki-raster #11. No issue was filed for that
  step.

Loki Notes (from NoteCraft): `egui2compose.py` found a command registry with 73 commands, 65 of whose params docs
are prose rather than the form grammar, a headless backend in `crates/mcp`, and no request queue.

Loki Music (from LoopCraft): `egui2compose.py` found no commands, because LoopCraft declares them in per-module
`COMMANDS` arrays. Its `engine.commands` lists `id`, `label`, a `menu` written as `"File/Save"`, `shortcut` and
`params`, with no `undoable` or enabled check, and `crates/automation` has a headless backend. The kit reads
neither the slash-separated menu nor a listing without an undo flag.

Old branches that hold nothing new: `ccr-07f07c48-su7omk` (the October `kmp/` scaffold) in seven repositories,
`ccr-e25c09e1-6f9yez` in loki-grid and `ccr-ca73e41e-2audnz` in loki-vector (the first Compose clients, replaced
by the ports), and the merged feature branches (`compose-frontend`, `wire-dialogs`, `own-frame-and-forms` and so
on, 0 commits ahead of `main`). `art-controls` in loki-raster and loki-vector holds one commit each that `main`
already has in another form. Deleting them is the owner's call.

## 3. Shared work first (in this repository)

Every port needs these, and doing them once here saves doing them eleven times. They are issues in
AppThere/loki-text, listed under "Loki Kit" in §6.

1. **A home for Loki Kit** other apps can build against without a sibling checkout of this repository: its own
   repository, a published artifact, or the include kept and documented. The owner decides (playbook §10).
2. **Saving and recovery in the kit**: `SaveFlow`, `SafeCopy`, `Recovery`, `Staging` and the rules in
   [`saving.md`](saving.md), behind the app's own file kinds.
3. **Settings, recent files and the start screen in the kit**: `Settings`, `PlatformSettings`, `KeptView`,
   `StartScreen`, `TemplateGallery`, `Updates`, `About` and `LicenseTexts`.
4. **The ribbon, keytips and customisation in the kit** for the two ribbon apps: `Ribbon`, `RibbonControls`,
   `Keytips`, `Customization`, `KeyboardDialog`.
5. **Translation in the kit**: `I18n`, `Plurals` and the interface-language switch, so every app's own strings go
   through one system.
6. **The platform edge in the kit**: `NativeEngine` (JNA and cinterop), pickers, clipboard and printing, so a new
   app does not copy them.
7. **One FFI crate shape** shared by the apps (`ffi/src/lib.rs` is already the same file in each port), with the
   hostile-argument tests.
8. **egui2compose writes the whole app**: Android and iOS parts, the check script, and readers for LoopCraft's
   command listing.
9. **A streaming path for playback**: decide, with measurements, how frames and sound reach the UI without one JSON
   call per frame (playbook §11). Loki Film, Loki Sound, Loki Animation and Loki Music wait on it.

## 4. Steps for each app

Each app's issues follow this list. A step an app has already done, or that does not apply, has no issue. The
"Loki Text" column is where to look for a worked example.

| # | Step | Done when | Loki Text |
|---|---|---|---|
| 0a | Engine ready (new ports) | `engine.commands` from the headless backend has an id, label, place, params doc, shortcut and undo flag for every command, and a command that needs a window queues a request | playbook §1 |
| 0b | Bridge and fixture (new ports) | `cargo test -p loki-ffi` passes; the fixture test writes `engine-commands.json` | #3 |
| 0c | Generated app and coverage (new ports) | the project from `egui2compose.py` is on today's kit with Loki names, shows a rendered surface, and its coverage test passes | #3, #2 |
| 1 | Build on today's Loki Kit | `com.appthere.loki:kit` imports; the Gradle wrapper is committed; the engine is rebuilt before tests; `:app:jvmTest` passes against this repository's `main` | #60, #61 |
| 2 | Loki name and package | the folder is `loki-<app>/`, the package and application id are `com.appthere.loki.<app>`, the window and launcher say the Loki name, no ArtCraft branding | #61 |
| 3 | Checks in CI | one `scripts/check.sh` runs the bridge tests, the Kotlin tests and the Android compile, and CI runs it (the workflow in its own pull request) | #67, #68, #75, #86 |
| 4 | Surface and gestures | the app's basic task works with a mouse and a finger; `POINTER_GAPS` is held honest by a test like PhotoThere's `PointerGapsTest` | #17, #27 |
| 5 | Command state, requests and view state | toggles show as on; commands that need a picker or dialog open one; every View toggle changes the screen | playbook §5.5, §5.6 |
| 6 | Dialogs and forms | forms start with the document's current values; structured fields; the translated dialogs send the keys their command documents, or are hidden; dedicated dialogs where the form is clumsy | #23, #24, #50, #51, #57 |
| 7 | Files and safe saving | Open, Save, Save As and Export with the platform's pickers; nothing lost on Android or iOS when the app is left, swiped away or Back is pressed; untitled windows named apart | #87, #91, #96, #97, #124, #125 |
| 8 | App shell | app icon and splash; a start screen with recent files and templates; settings and the view kept between launches; About with licences | #19, #22, #79, #81 |
| 9 | Keyboard | shortcuts shown in menus and tooltips; shortcuts can be changed; the menu bar or ribbon can be reached from the keyboard | #25, #29, #64, #65, #69 |
| 10 | Accessibility | every control has a role, a name starting with its label, and its state; focus moves by keyboard with no trap; changes away from focus are announced | #88, AGENTS.md rule 21 |
| 11 | Translation | the app's own strings and counts go through the translation system | #28, #80 |
| 12 | Android on devices | the emulator check runs in the repository; the app is used with a finger on a phone and a tablet, rotated and in split screen; release signing and R8 keep rules settled | #5, #89, #95 |
| 13 | iOS | builds and starts on the simulator; pickers, clipboard, print and saving work there | #59, #125 |
| 14 | Parity record | `docs/parity.md` in the Compose folder, its counts checked by a test | #30, PhotoThere's `ParityDocTest` |
| 15 | Playback (media apps) | the app plays at the project's rate, with sound where there is sound, on the streaming path from §3 | none yet |

## 5. Order

1. **This repository first**: the kit's home (§3.1), then saving and settings (§3.2, §3.3), since every app's
   steps 7 and 8 wait on them.
2. **Step 1 in all nine ports**, before anything else in them: they cannot be worked on until they build.
3. **Loki Grid and Loki Decks next**: they are closest to Loki Text (a ribbon, documents, pages or sheets), so the
   ribbon move (§3.4) and most of Loki Text's polish carry over directly.
4. **Loki Raster and Loki Vector**: the furthest along of the art apps; they test the art workspace's polish.
5. **Loki Photo and Loki UX**, then the media apps (**Loki Film, Loki Sound, Loki Animation**) once the streaming
   path (§3.9) is decided.
6. **Loki Notes and Loki Music last**: their engines need work first (step 0a), and Loki Music also needs the
   streaming path.

Within an app, steps 1 to 3 come first, then 4 to 6 (where the app's own nature shows), then 7 to 15.

## 6. Issues

Filed 12 December 2026, one per step, labelled `enhancement` and `needs-triage`. The macOS menu bar step already has a
pull request in each port (§2), so it has no issue.

### Shared work (AppThere/loki-text)

- §3.1: #148 Loki Kit: a home other apps can build against (closed 13 December)
- §3.2: #149 Loki Kit: saving and recovery for every app (closed 15 December)
- §3.3: #150 Loki Kit: settings, recent files and the start screen for every app (closed 15 December)
- §3.4: #151 Loki Kit: the ribbon, keytips and customisation
- §3.5: #152 Loki Kit: translation and the interface language
- §3.6: #153 Loki Kit: the platform edge (engine binding, pickers, clipboard, print)
- §3.7: #154 Loki Kit: one shared FFI crate shape for the Craft engines (closed 15 December)
- §3.8: #155 egui2compose: write the whole app, and read LoopCraft's command listing
- §3.9: #156 Loki Kit: a streaming path for playback

### Loki Raster (AppThere/loki-raster)

| Step | Issue |
|---|---|
| 1 | [loki-raster#13](https://github.com/AppThere/loki-raster/issues/13) build on today's Loki Kit (closed 14 December) |
| 2 | [loki-raster#14](https://github.com/AppThere/loki-raster/issues/14) Loki name and package (closed 15 December) |
| 3 | [loki-raster#15](https://github.com/AppThere/loki-raster/issues/15) run its checks in CI (closed 14 December) |
| 4 | [loki-raster#16](https://github.com/AppThere/loki-raster/issues/16) surface and pointer gestures |
| 5 | [loki-raster#17](https://github.com/AppThere/loki-raster/issues/17) command state, engine requests and view state |
| 6 | [loki-raster#18](https://github.com/AppThere/loki-raster/issues/18) dialogs and forms that start with the document's values |
| 7 | [loki-raster#19](https://github.com/AppThere/loki-raster/issues/19) files, saving and recovery |
| 8 | [loki-raster#20](https://github.com/AppThere/loki-raster/issues/20) app shell: icon, start screen, settings |
| 9 | [loki-raster#21](https://github.com/AppThere/loki-raster/issues/21) keyboard: shortcuts and access keys |
| 10 | [loki-raster#22](https://github.com/AppThere/loki-raster/issues/22) accessibility |
| 11 | [loki-raster#23](https://github.com/AppThere/loki-raster/issues/23) translation |
| 12 | [loki-raster#24](https://github.com/AppThere/loki-raster/issues/24) Android on phones and tablets |
| 13 | [loki-raster#25](https://github.com/AppThere/loki-raster/issues/25) iOS |
| 14 | done: `photothere/docs/parity.md` and `ParityDocTest` |

### Loki Grid (AppThere/loki-grid)

| Step | Issue |
|---|---|
| 1 | [loki-grid#10](https://github.com/AppThere/loki-grid/issues/10) build on today's Loki Kit (closed 14 December) |
| 2 | [loki-grid#11](https://github.com/AppThere/loki-grid/issues/11) Loki name and package (closed 14 December) |
| 3 | [loki-grid#12](https://github.com/AppThere/loki-grid/issues/12) run its checks in CI (closed 14 December) |
| 4 | [loki-grid#13](https://github.com/AppThere/loki-grid/issues/13) surface and pointer gestures |
| 5 | [loki-grid#14](https://github.com/AppThere/loki-grid/issues/14) command state, engine requests and view state (closed 14 December) |
| 6 | [loki-grid#15](https://github.com/AppThere/loki-grid/issues/15) dialogs and forms that start with the document's values |
| 7 | [loki-grid#16](https://github.com/AppThere/loki-grid/issues/16) files, saving and recovery |
| 8 | [loki-grid#17](https://github.com/AppThere/loki-grid/issues/17) app shell: icon, start screen, settings |
| 9 | [loki-grid#18](https://github.com/AppThere/loki-grid/issues/18) keyboard: shortcuts and access keys |
| 10 | [loki-grid#19](https://github.com/AppThere/loki-grid/issues/19) accessibility |
| 11 | [loki-grid#20](https://github.com/AppThere/loki-grid/issues/20) translation |
| 12 | [loki-grid#21](https://github.com/AppThere/loki-grid/issues/21) Android on phones and tablets |
| 13 | [loki-grid#22](https://github.com/AppThere/loki-grid/issues/22) iOS |
| 14 | [loki-grid#23](https://github.com/AppThere/loki-grid/issues/23) a parity record held by tests |

### Loki Decks (AppThere/loki-decks)

| Step | Issue |
|---|---|
| 1 | [loki-decks#10](https://github.com/AppThere/loki-decks/issues/10) build on today's Loki Kit (closed 14 December) |
| 2 | [loki-decks#11](https://github.com/AppThere/loki-decks/issues/11) Loki name and package (closed 14 December) |
| 3 | [loki-decks#12](https://github.com/AppThere/loki-decks/issues/12) run its checks in CI (closed 14 December) |
| 4 | [loki-decks#13](https://github.com/AppThere/loki-decks/issues/13) surface and pointer gestures |
| 5 | [loki-decks#14](https://github.com/AppThere/loki-decks/issues/14) command state, engine requests and view state (closed 14 December) |
| 6 | [loki-decks#15](https://github.com/AppThere/loki-decks/issues/15) dialogs and forms that start with the document's values |
| 7 | [loki-decks#16](https://github.com/AppThere/loki-decks/issues/16) files, saving and recovery |
| 8 | [loki-decks#17](https://github.com/AppThere/loki-decks/issues/17) app shell: icon, start screen, settings |
| 9 | [loki-decks#18](https://github.com/AppThere/loki-decks/issues/18) keyboard: shortcuts and access keys |
| 10 | [loki-decks#19](https://github.com/AppThere/loki-decks/issues/19) accessibility |
| 11 | [loki-decks#20](https://github.com/AppThere/loki-decks/issues/20) translation |
| 12 | [loki-decks#21](https://github.com/AppThere/loki-decks/issues/21) Android on phones and tablets |
| 13 | [loki-decks#22](https://github.com/AppThere/loki-decks/issues/22) iOS |
| 14 | [loki-decks#23](https://github.com/AppThere/loki-decks/issues/23) a parity record held by tests |

### Loki Vector (AppThere/loki-vector)

| Step | Issue |
|---|---|
| 1 | [loki-vector#12](https://github.com/AppThere/loki-vector/issues/12) build on today's Loki Kit (closed 14 December) |
| 2 | [loki-vector#13](https://github.com/AppThere/loki-vector/issues/13) Loki name and package |
| 3 | [loki-vector#14](https://github.com/AppThere/loki-vector/issues/14) run its checks in CI (closed 14 December) |
| 4 | [loki-vector#15](https://github.com/AppThere/loki-vector/issues/15) surface and pointer gestures |
| 5 | [loki-vector#16](https://github.com/AppThere/loki-vector/issues/16) command state, engine requests and view state |
| 6 | [loki-vector#17](https://github.com/AppThere/loki-vector/issues/17) dialogs and forms that start with the document's values |
| 7 | [loki-vector#18](https://github.com/AppThere/loki-vector/issues/18) files, saving and recovery |
| 8 | [loki-vector#19](https://github.com/AppThere/loki-vector/issues/19) app shell: icon, start screen, settings |
| 9 | [loki-vector#20](https://github.com/AppThere/loki-vector/issues/20) keyboard: shortcuts and access keys |
| 10 | [loki-vector#21](https://github.com/AppThere/loki-vector/issues/21) accessibility |
| 11 | [loki-vector#22](https://github.com/AppThere/loki-vector/issues/22) translation |
| 12 | [loki-vector#23](https://github.com/AppThere/loki-vector/issues/23) Android on phones and tablets |
| 13 | [loki-vector#24](https://github.com/AppThere/loki-vector/issues/24) iOS |
| 14 | [loki-vector#25](https://github.com/AppThere/loki-vector/issues/25) a parity record held by tests |

### Loki Photo (AppThere/loki-photo)

| Step | Issue |
|---|---|
| 1 | [loki-photo#7](https://github.com/AppThere/loki-photo/issues/7) build on today's Loki Kit (closed 14 December) |
| 2 | [loki-photo#8](https://github.com/AppThere/loki-photo/issues/8) Loki name and package |
| 3 | [loki-photo#9](https://github.com/AppThere/loki-photo/issues/9) run its checks in CI (closed 14 December) |
| 4 | [loki-photo#10](https://github.com/AppThere/loki-photo/issues/10) surface and pointer gestures |
| 5 | [loki-photo#11](https://github.com/AppThere/loki-photo/issues/11) command state, engine requests and view state |
| 6 | [loki-photo#12](https://github.com/AppThere/loki-photo/issues/12) dialogs and forms that start with the document's values |
| 7 | [loki-photo#13](https://github.com/AppThere/loki-photo/issues/13) files, saving and recovery |
| 8 | [loki-photo#14](https://github.com/AppThere/loki-photo/issues/14) app shell: icon, start screen, settings |
| 9 | [loki-photo#15](https://github.com/AppThere/loki-photo/issues/15) keyboard: shortcuts and access keys |
| 10 | [loki-photo#16](https://github.com/AppThere/loki-photo/issues/16) accessibility |
| 11 | [loki-photo#17](https://github.com/AppThere/loki-photo/issues/17) translation |
| 12 | [loki-photo#18](https://github.com/AppThere/loki-photo/issues/18) Android on phones and tablets |
| 13 | [loki-photo#19](https://github.com/AppThere/loki-photo/issues/19) iOS |
| 14 | [loki-photo#20](https://github.com/AppThere/loki-photo/issues/20) a parity record held by tests |

### Loki UX (AppThere/loki-ux)

| Step | Issue |
|---|---|
| 1 | [loki-ux#7](https://github.com/AppThere/loki-ux/issues/7) build on today's Loki Kit (closed 14 December) |
| 2 | [loki-ux#8](https://github.com/AppThere/loki-ux/issues/8) Loki name and package |
| 3 | [loki-ux#9](https://github.com/AppThere/loki-ux/issues/9) run its checks in CI (closed 14 December) |
| 4 | [loki-ux#10](https://github.com/AppThere/loki-ux/issues/10) surface and pointer gestures |
| 5 | [loki-ux#11](https://github.com/AppThere/loki-ux/issues/11) command state, engine requests and view state |
| 6 | [loki-ux#12](https://github.com/AppThere/loki-ux/issues/12) dialogs and forms that start with the document's values |
| 7 | [loki-ux#13](https://github.com/AppThere/loki-ux/issues/13) files, saving and recovery |
| 8 | [loki-ux#14](https://github.com/AppThere/loki-ux/issues/14) app shell: icon, start screen, settings |
| 9 | [loki-ux#15](https://github.com/AppThere/loki-ux/issues/15) keyboard: shortcuts and access keys |
| 10 | [loki-ux#16](https://github.com/AppThere/loki-ux/issues/16) accessibility |
| 11 | [loki-ux#17](https://github.com/AppThere/loki-ux/issues/17) translation |
| 12 | [loki-ux#18](https://github.com/AppThere/loki-ux/issues/18) Android on phones and tablets |
| 13 | [loki-ux#19](https://github.com/AppThere/loki-ux/issues/19) iOS |
| 14 | [loki-ux#20](https://github.com/AppThere/loki-ux/issues/20) a parity record held by tests |

### Loki Animation (AppThere/loki-animation)

| Step | Issue |
|---|---|
| 1 | [loki-animation#6](https://github.com/AppThere/loki-animation/issues/6) build on today's Loki Kit (closed 14 December) |
| 2 | [loki-animation#7](https://github.com/AppThere/loki-animation/issues/7) Loki name and package |
| 3 | [loki-animation#8](https://github.com/AppThere/loki-animation/issues/8) run its checks in CI |
| 4 | [loki-animation#9](https://github.com/AppThere/loki-animation/issues/9) surface and pointer gestures |
| 5 | [loki-animation#10](https://github.com/AppThere/loki-animation/issues/10) command state, engine requests and view state |
| 6 | [loki-animation#11](https://github.com/AppThere/loki-animation/issues/11) dialogs and forms that start with the document's values |
| 7 | [loki-animation#12](https://github.com/AppThere/loki-animation/issues/12) files, saving and recovery |
| 8 | [loki-animation#13](https://github.com/AppThere/loki-animation/issues/13) app shell: icon, start screen, settings |
| 9 | [loki-animation#14](https://github.com/AppThere/loki-animation/issues/14) keyboard: shortcuts and access keys |
| 10 | [loki-animation#15](https://github.com/AppThere/loki-animation/issues/15) accessibility |
| 11 | [loki-animation#16](https://github.com/AppThere/loki-animation/issues/16) translation |
| 12 | [loki-animation#17](https://github.com/AppThere/loki-animation/issues/17) Android on phones and tablets |
| 13 | [loki-animation#18](https://github.com/AppThere/loki-animation/issues/18) iOS |
| 14 | [loki-animation#19](https://github.com/AppThere/loki-animation/issues/19) a parity record held by tests |
| 15 | [loki-animation#20](https://github.com/AppThere/loki-animation/issues/20) playback |

### Loki Film (AppThere/loki-film)

| Step | Issue |
|---|---|
| 1 | [loki-film#6](https://github.com/AppThere/loki-film/issues/6) build on today's Loki Kit (closed 14 December) |
| 2 | [loki-film#7](https://github.com/AppThere/loki-film/issues/7) Loki name and package |
| 3 | [loki-film#8](https://github.com/AppThere/loki-film/issues/8) run its checks in CI (closed 14 December) |
| 4 | [loki-film#9](https://github.com/AppThere/loki-film/issues/9) surface and pointer gestures |
| 5 | [loki-film#10](https://github.com/AppThere/loki-film/issues/10) command state, engine requests and view state |
| 6 | [loki-film#11](https://github.com/AppThere/loki-film/issues/11) dialogs and forms that start with the document's values |
| 7 | [loki-film#12](https://github.com/AppThere/loki-film/issues/12) files, saving and recovery |
| 8 | [loki-film#13](https://github.com/AppThere/loki-film/issues/13) app shell: icon, start screen, settings |
| 9 | [loki-film#14](https://github.com/AppThere/loki-film/issues/14) keyboard: shortcuts and access keys |
| 10 | [loki-film#15](https://github.com/AppThere/loki-film/issues/15) accessibility |
| 11 | [loki-film#16](https://github.com/AppThere/loki-film/issues/16) translation |
| 12 | [loki-film#17](https://github.com/AppThere/loki-film/issues/17) Android on phones and tablets |
| 13 | [loki-film#18](https://github.com/AppThere/loki-film/issues/18) iOS |
| 14 | [loki-film#19](https://github.com/AppThere/loki-film/issues/19) a parity record held by tests |
| 15 | [loki-film#20](https://github.com/AppThere/loki-film/issues/20) playback |

### Loki Sound (AppThere/loki-sound)

| Step | Issue |
|---|---|
| 1 | [loki-sound#6](https://github.com/AppThere/loki-sound/issues/6) build on today's Loki Kit (closed 14 December) |
| 2 | [loki-sound#7](https://github.com/AppThere/loki-sound/issues/7) Loki name and package |
| 3 | [loki-sound#8](https://github.com/AppThere/loki-sound/issues/8) run its checks in CI (closed 14 December) |
| 4 | [loki-sound#9](https://github.com/AppThere/loki-sound/issues/9) surface and pointer gestures |
| 5 | [loki-sound#10](https://github.com/AppThere/loki-sound/issues/10) command state, engine requests and view state |
| 6 | [loki-sound#11](https://github.com/AppThere/loki-sound/issues/11) dialogs and forms that start with the document's values |
| 7 | [loki-sound#12](https://github.com/AppThere/loki-sound/issues/12) files, saving and recovery |
| 8 | [loki-sound#13](https://github.com/AppThere/loki-sound/issues/13) app shell: icon, start screen, settings |
| 9 | [loki-sound#14](https://github.com/AppThere/loki-sound/issues/14) keyboard: shortcuts and access keys |
| 10 | [loki-sound#15](https://github.com/AppThere/loki-sound/issues/15) accessibility |
| 11 | [loki-sound#16](https://github.com/AppThere/loki-sound/issues/16) translation |
| 12 | [loki-sound#17](https://github.com/AppThere/loki-sound/issues/17) Android on phones and tablets |
| 13 | [loki-sound#18](https://github.com/AppThere/loki-sound/issues/18) iOS |
| 14 | [loki-sound#19](https://github.com/AppThere/loki-sound/issues/19) a parity record held by tests |
| 15 | [loki-sound#20](https://github.com/AppThere/loki-sound/issues/20) playback |

### Loki Notes (AppThere/loki-notes)

| Step | Issue |
|---|---|
| 0a | [loki-notes#1](https://github.com/AppThere/loki-notes/issues/1) get the engine ready for a Compose front end |
| 0b | [loki-notes#2](https://github.com/AppThere/loki-notes/issues/2) the bridge to the engine and the command fixture |
| 0c | [loki-notes#3](https://github.com/AppThere/loki-notes/issues/3) generate the app and make the coverage test pass |
| 3 | [loki-notes#4](https://github.com/AppThere/loki-notes/issues/4) run its checks in CI |
| 4 | [loki-notes#5](https://github.com/AppThere/loki-notes/issues/5) surface and pointer gestures |
| 5 | [loki-notes#6](https://github.com/AppThere/loki-notes/issues/6) command state, engine requests and view state |
| 6 | [loki-notes#7](https://github.com/AppThere/loki-notes/issues/7) dialogs and forms that start with the document's values |
| 7 | [loki-notes#8](https://github.com/AppThere/loki-notes/issues/8) files, saving and recovery |
| 8 | [loki-notes#9](https://github.com/AppThere/loki-notes/issues/9) app shell: icon, start screen, settings |
| 9 | [loki-notes#10](https://github.com/AppThere/loki-notes/issues/10) keyboard: shortcuts and access keys |
| 10 | [loki-notes#11](https://github.com/AppThere/loki-notes/issues/11) accessibility |
| 11 | [loki-notes#12](https://github.com/AppThere/loki-notes/issues/12) translation |
| 12 | [loki-notes#13](https://github.com/AppThere/loki-notes/issues/13) Android on phones and tablets |
| 13 | [loki-notes#14](https://github.com/AppThere/loki-notes/issues/14) iOS |
| 14 | [loki-notes#15](https://github.com/AppThere/loki-notes/issues/15) a parity record held by tests |

### Loki Music (AppThere/loki-music)

| Step | Issue |
|---|---|
| 0a | [loki-music#1](https://github.com/AppThere/loki-music/issues/1) get the engine ready for a Compose front end |
| 0b | [loki-music#2](https://github.com/AppThere/loki-music/issues/2) the bridge to the engine and the command fixture |
| 0c | [loki-music#3](https://github.com/AppThere/loki-music/issues/3) generate the app and make the coverage test pass |
| 3 | [loki-music#4](https://github.com/AppThere/loki-music/issues/4) run its checks in CI |
| 4 | [loki-music#5](https://github.com/AppThere/loki-music/issues/5) surface and pointer gestures |
| 5 | [loki-music#6](https://github.com/AppThere/loki-music/issues/6) command state, engine requests and view state |
| 6 | [loki-music#7](https://github.com/AppThere/loki-music/issues/7) dialogs and forms that start with the document's values |
| 7 | [loki-music#8](https://github.com/AppThere/loki-music/issues/8) files, saving and recovery |
| 8 | [loki-music#9](https://github.com/AppThere/loki-music/issues/9) app shell: icon, start screen, settings |
| 9 | [loki-music#10](https://github.com/AppThere/loki-music/issues/10) keyboard: shortcuts and access keys |
| 10 | [loki-music#11](https://github.com/AppThere/loki-music/issues/11) accessibility |
| 11 | [loki-music#12](https://github.com/AppThere/loki-music/issues/12) translation |
| 12 | [loki-music#13](https://github.com/AppThere/loki-music/issues/13) Android on phones and tablets |
| 13 | [loki-music#14](https://github.com/AppThere/loki-music/issues/14) iOS |
| 14 | [loki-music#15](https://github.com/AppThere/loki-music/issues/15) a parity record held by tests |
| 15 | [loki-music#16](https://github.com/AppThere/loki-music/issues/16) playback |

## 7. Repositories looked at

Every repository in AppThere whose name starts with `loki-` and that is an app was reachable and read:
loki-text, loki-grid, loki-decks, loki-vector, loki-raster, loki-photo, loki-ux, loki-animation, loki-film,
loki-sound, loki-notes and loki-music.

Left out: `loki` (the earlier Loki app, not a Craft fork), `loki-file-access` (a library), `AppThere-Loki-Text`
(archived), `fxthere` (an effects app still under its old name, last changed 31 October), `PRoot-IDE`,
`openoffice`, `appthere-color`, `appthere-dcmetadata` and the website.
