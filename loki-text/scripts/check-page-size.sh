#!/usr/bin/env sh
# Checks an Android App Bundle (.aab) or APK for 16 KB memory pages, as Google Play does for apps that target Android 15
# or later: every native library for a 64-bit ABI must have its LOAD segments aligned to 16 KB or more. It also checks
# that the engine library is there for each ABI, so a bundle built without it fails here rather than on a phone.
#
#   scripts/check-page-size.sh app/build/outputs/bundle/release/app-release.aab
#   ABIS="arm64-v8a" scripts/check-page-size.sh app/build/outputs/apk/release/app-release.apk
#
# Needs unzip and readelf (binutils) or llvm-readelf.
set -eu
[ $# -eq 1 ] && [ -f "$1" ] || { echo "Usage: $0 FILE.aab|FILE.apk" >&2; exit 2; }
ABIS="${ABIS:-arm64-v8a x86_64}"
READELF=$(command -v readelf || command -v llvm-readelf) || { echo "Needs readelf or llvm-readelf" >&2; exit 2; }
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
unzip -qo "$1" -d "$dir"

failed=0
for abi in $ABIS; do
    # An APK keeps them in lib/<abi>/, a bundle in base/lib/<abi>/.
    libs=$(find "$dir" -path "*lib/$abi/*.so" | sort)
    if ! echo "$libs" | grep -q "/libloki_ffi\.so$"; then
        echo "MISSING $abi/libloki_ffi.so: the engine library was not built for $abi" >&2
        failed=1
    fi
    for so in $libs; do
        name="$abi/$(basename "$so")"
        aligns=$("$READELF" -lW "$so" | awk '$1 == "LOAD" { print $NF }')
        [ -n "$aligns" ] || { echo "UNREADABLE $name: no LOAD segments" >&2; failed=1; continue; }
        smallest=""
        for a in $aligns; do
            if [ -z "$smallest" ] || [ $((a)) -lt $((smallest)) ]; then smallest=$a; fi
        done
        if [ $((smallest)) -ge 16384 ]; then
            echo "ALIGNED   $name ($smallest)"
        else
            echo "UNALIGNED $name ($smallest): Google Play needs 0x4000 or more" >&2
            failed=1
        fi
    done
done
[ "$failed" -eq 0 ] || { echo "$1 is not ready for 16 KB pages" >&2; exit 1; }
echo "$1: every 64-bit native library is aligned for 16 KB pages"
