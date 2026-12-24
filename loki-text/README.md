# Loki Text

A Kotlin Multiplatform (Compose) front end for the WordCraft engine, for Android, iOS and JVM
desktop. It is separate from the egui front end (`crates/ui-egui`) and shares only the Rust engine.

```
Compose UI (app/, Kotlin)  ──  Engine.kt (commands as JSON)  ──  C ABI  ──  loki-ffi (ffi/, Rust)  ──  wordcraft-mcp::Headless / wordcraft-engine
```

## Why a C ABI with JSON

Everything in WordCraft is a command (`CLAUDE.md`), so the UI needs only: run a command or
control-protocol method by id (`engine.execute`, `engine.commands`, `document.inspect`), and draw a
page. `ffi/` exposes exactly that (`ffi/include/loki.h`): `loki_session_new/free`, `loki_call`,
`loki_render_page` and `loki_render_slice` (a strip of a page, which is how the app draws pages, so one of any height
can be shown). One ABI serves JVM and Android (JNA) and iOS (Kotlin/Native cinterop), both bound by Loki Kit
(`kit`, `nativeSession("loki_ffi")`). New engine features reach the UI with no binding changes.

## Layout

- `Cargo.toml`, `ffi/`: own Cargo workspace (the engine workspace forbids `unsafe`; the FFI crate
  needs it). Depends on `../crates/*` by path. Panics are caught at the boundary.
- `app/`: the Gradle KMP module. `commonMain` has the UI and `Engine`; `jvmMain`, `androidMain`,
  `iosMain` have the entry points, image conversion and (iOS) the native binding.
- `kit/`: Loki Kit, the engine-agnostic part (command model, generated forms, all-commands list,
  coverage check, screenshot runner) that other Craft front ends depend on. See `kit/README.md`.
- `scripts/`: build the Rust library per target; `egui2compose.py` starts a new app on the kit from
  a Craft repository's egui front end (`docs/egui2compose.md`).

## Run

Gradle comes through the wrapper (`./gradlew`). Desktop: `scripts/build-desktop.sh run`. Android:
`scripts/build-android.sh`, then run `./gradlew :app:installDebug` (set `ANDROID_HOME` first when you call
Gradle directly for Android). iOS (needs Xcode and XcodeGen):
`scripts/build-ios.sh run` builds the engine and the app and starts it on a simulator. The thin host
app in `iosApp/` calls `MainViewControllerKt.MainViewController()`; its Xcode project is generated
from `iosApp/project.yml` and rebuilds both libraries in its build phase.

## Build and install

- **JDK:** `./gradlew :app:run` works on any JDK 17+, including Android Studio's. `:app:packageDeb`, `packageMsi` and
  `packageDmg` need a JDK that has `jpackage` (Android Studio's does not): set `JAVA_HOME` to a full JDK 21.
- **Android release, ARM and Intel in one APK:** `ABIS="arm64-v8a x86_64" VARIANT=Release scripts/build-android.sh`
  writes `app/build/outputs/apk/release/app-release.apk`. It is signed with the debug key, so it installs over a debug
  build only if that build used the same key; an app with a different id or key installs beside it or needs an uninstall.
- **Google Play:** `FORMAT=bundle` builds the App Bundle Play takes, signed with your upload key when it is set:
  [docs/android-release.md](docs/android-release.md) says how, and how CI builds one.
- **Privacy policy:** [PRIVACY.md](PRIVACY.md), the page the store listings link to. The repository's root
  `PRIVACY.md` is the upstream WordCraft desktop app's, not Loki Text's. Change this one when the app starts keeping or
  sending anything new.
- **Install on a device:** use a USB cable for the APK (about 120 MB; wireless debugging drops during it). When adb
  lists the same phone twice (USB and wireless), name one: `adb -s <serial> install -r app-release.apk`, then
  `adb -s <serial> shell monkey -p com.appthere.loki.text -c android.intent.category.LAUNCHER 1`.

## Test

From `loki-text/`. The "Loki Text" CI job runs both, and also compiles the Android Kotlin, which the JVM tests don't
(`./gradlew :app:compileDebugKotlinAndroid`, with the Android SDK):

- `cargo test -p loki-ffi --locked`: the Rust bridge, with its copy of the engine's command list.
- `./gradlew :kit:jvmTest :app:jvmTest`: the Kotlin tests, against the real engine, which Gradle builds first.

While changing only Kotlin, add `-x buildEngine` to reuse the engine library already built. It must come from the
current engine source, so leave the flag off after a merge or branch switch that changes Rust, and on the final run.

On a machine short of memory, a bridge test build can stall at linking. Prefix it with
`CARGO_PROFILE_DEV_DEBUG=0 CARGO_PROFILE_TEST_DEBUG=0` and pass `-j 2`. Afterwards `./gradlew --stop` frees the
Gradle daemon's memory.

## Credits

Ribbon icons are [Lucide](https://lucide.dev) (ISC licence; some derived from Feather, MIT),
through the Compose Multiplatform package `com.composables:icons-lucide-cmp`. They are a
dependency, not files in this repository.

## Rules that still apply

The repository rules in `CLAUDE.md` hold here: never crash (the FFI layer returns errors, and
Kotlin code surfaces `EngineException` rather than throwing into the UI), and no Microsoft/Adobe
assets or iconography; add a row to `ATTRIBUTION.md` for every asset file.

## Status

Every engine command is reachable at every window size: see [`docs/parity.md`](docs/parity.md) for
how that is measured, what the app draws itself (zoom, dark pages, ruler, panes, ink) and the gaps
that remain. Built and tested on JVM desktop; Android builds with `scripts/build-android.sh` on a
machine with the SDK; iOS builds and starts on the simulator, and is otherwise untried.
