#!/usr/bin/env sh
# Builds libloki_ffi for Android into app/src/androidMain/jniLibs, then the debug APK.
#
#   scripts/build-android.sh          # arm64-v8a (phones, ARM Chromebooks) and the APK
#   ABIS="arm64-v8a x86_64" scripts/build-android.sh
#   VARIANT=Release scripts/build-android.sh   # the release APK
#   ABIS="arm64-v8a x86_64" VARIANT=Release FORMAT=bundle scripts/build-android.sh   # the bundle Google Play takes
#
# A release build is signed with Google Play's upload key when LOKI_UPLOAD_KEYSTORE and the rest are set, and with the
# debug key otherwise (docs/android-release.md). scripts/check-page-size.sh then checks a bundle or APK for 16 KB pages.
# At the end it prints the package's size and the engine library's for each ABI.
#
# Needs the Android SDK + NDK (ANDROID_HOME, default ~/Android/Sdk) and rustup. On x86_64 hosts it
# uses cargo-ndk. The NDK's compiler is x86_64-only, so on an aarch64 Linux host (an ARM
# Chromebook) it uses the host's clang and lld against the NDK's sysroot instead.
set -eu
cd "$(dirname "$0")/.."
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
ABIS="${ABIS:-arm64-v8a}"
API=26
OUT=app/src/androidMain/jniLibs

NDK="${ANDROID_NDK_HOME:-$(ls -d "$ANDROID_HOME"/ndk/* 2>/dev/null | sort -V | tail -1)}"
[ -d "$NDK" ] || { echo "No Android NDK under $ANDROID_HOME/ndk (set ANDROID_NDK_HOME)" >&2; exit 1; }

triple_for() { case "$1" in
    arm64-v8a) echo aarch64-linux-android ;;
    x86_64) echo x86_64-linux-android ;;
    *) echo "unsupported ABI $1" >&2; exit 1 ;;
esac; }

if [ "$(uname -m)" = "aarch64" ] && [ "$(uname -s)" = "Linux" ]; then
    command -v clang >/dev/null && command -v ld.lld >/dev/null || { echo "Install clang and lld (the NDK's own compiler is x86_64-only)" >&2; exit 1; }
    PRE="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
    RES=$(ls -d "$PRE"/lib/clang/* | head -1)
    AR=$(command -v llvm-ar || command -v llvm-ar-19 || command -v ar)
    for abi in $ABIS; do
        t=$(triple_for "$abi")
        rustup target add "$t"
        # A fixed path: cc-rs tracks the compiler path, so a fresh temp file each run rebuilt every C crate.
        mkdir -p target
        wrapper="$PWD/target/android-clang-$t.sh"
        # The versioned --target goes last: cc-rs adds an unversioned one, clang obeys the last, and NDK
        # headers reject an unversioned triple.
        printf '#!/bin/sh\nexec clang --sysroot=%s/sysroot -resource-dir=%s -fuse-ld=lld "$@" --target=%s%s\n' "$PRE" "$RES" "$t" "$API" > "$wrapper"
        chmod +x "$wrapper"
        up=$(echo "$t" | tr 'a-z-' 'A-Z_')
        env "CARGO_TARGET_${up}_LINKER=$wrapper" "CC_$(echo "$t" | tr - _)=$wrapper" "AR_$(echo "$t" | tr - _)=$AR" \
            cargo build --release -p loki-ffi --target "$t"
        mkdir -p "$OUT/$abi"
        cp "target/$t/release/libloki_ffi.so" "$OUT/$abi/"
    done
else
    export ANDROID_NDK_HOME="$NDK"
    targets=""
    for abi in $ABIS; do targets="$targets -t $abi"; rustup target add "$(triple_for "$abi")"; done
    # shellcheck disable=SC2086
    cargo ndk $targets -o "$OUT" build --release -p loki-ffi
fi

# Gradle strips native libraries only with the NDK version it pins, so strip them here: the engine's
# symbols add a third to the APK and nothing on a device reads them.
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
# The NDK's tools are x86_64-only: on an aarch64 host (an ARM Chromebook) use the host's.
"$STRIP" --version >/dev/null 2>&1 || STRIP=$(command -v llvm-strip || command -v llvm-strip-19 || command -v llvm-strip-18 || command -v llvm-strip-20 || true)
if [ -n "$STRIP" ]; then
    for abi in $ABIS; do "$STRIP" --strip-unneeded "$OUT/$abi/libloki_ffi.so"; done
else
    echo "No llvm-strip found: the APK carries the library's symbols" >&2
fi

VARIANT="${VARIANT:-Debug}"
lower=$(echo "$VARIANT" | tr 'A-Z' 'a-z')
case "${FORMAT:-apk}" in
    apk)
        ./gradlew ":app:assemble$VARIANT"
        PACKAGE="app/build/outputs/apk/$lower/app-$lower.apk"
        echo "APK: $PACKAGE"
        echo "Install: adb install -r $PACKAGE"
        ;;
    bundle)
        ./gradlew ":app:bundle$VARIANT"
        PACKAGE="app/build/outputs/bundle/$lower/app-$lower.aab"
        echo "Bundle: $PACKAGE"
        ;;
    *) echo "FORMAT is apk or bundle, not ${FORMAT}" >&2; exit 1 ;;
esac

# The sizes, so that a change can show it made the app smaller (#233): the package, which holds every ABI built, and
# the engine library for each ABI, of which Google Play sends a device only its own. In a GitHub Actions run they also
# go in the run's summary.
mb() { awk -v b="$(wc -c < "$1")" 'BEGIN { printf "%.1f MB", b / 1048576 }'; }
echo "Sizes:"
echo "  $(basename "$PACKAGE"): $(mb "$PACKAGE")"
for abi in $ABIS; do echo "  libloki_ffi.so ($abi): $(mb "$OUT/$abi/libloki_ffi.so")"; done
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
    {
        echo "### Loki Text Android sizes ($lower)"
        echo
        echo "| File | Size |"
        echo "| --- | --- |"
        echo "| \`$(basename "$PACKAGE")\` (every ABI) | $(mb "$PACKAGE") |"
        for abi in $ABIS; do echo "| \`libloki_ffi.so\` ($abi) | $(mb "$OUT/$abi/libloki_ffi.so") |"; done
    } >> "$GITHUB_STEP_SUMMARY"
fi
