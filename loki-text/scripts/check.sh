#!/bin/sh
# Every check for Loki Text, as CI runs them (.github/workflows/loki-text.yml): `cargo xtask ci` covers none of these,
# loki-text being a Cargo workspace of its own. Needs the Android SDK (ANDROID_HOME) and JDK 17 or later. On Linux,
# run it under `xvfb-run --auto-servernum` when there is no display: without one the window-dragging tests return early,
# and pass having checked nothing.
set -eu
cd "$(dirname "$0")/.."
# Gradle builds the engine with cargo: a lockfile it had to change is not the one in the repository.
lock=$(cksum Cargo.lock)
# egui2compose, the generator, against WordCraft's own source and command listing.
python3 scripts/test_egui2compose.py
cargo fmt --all --check
cargo clippy -p loki-ffi --all-targets --locked -- -D warnings
# A debug build, with its overflow checks and debug assertions: the bridge must turn any failure into an error.
cargo test -p loki-ffi --locked
# The app's tests run on the JVM against the real engine. They don't build what is only for Android, so its Kotlin is
# compiled, and its manifest and resources are processed. Android Lint checks the Android code against each module's
# lint-baseline.xml: a finding that isn't in it fails. detekt checks the Kotlin the same way, against
# detekt-baseline.xml (#230).
./gradlew :kit:jvmTest :app:jvmTest :app:compileDebugKotlinAndroid :app:processDebugResources :kit:lintDebug :app:lintDebug \
    detekt --console=plain
[ "$lock" = "$(cksum Cargo.lock)" ] || { echo "The build changed loki-text/Cargo.lock: commit the change" >&2; exit 1; }
