#!/usr/bin/env bash
# Check both the APK container and the ELF segments of every bundled engine and JNI library.
set -euo pipefail
apk=${1:?Usage: check_apk_pages.sh path/to/app.apk}
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME or ANDROID_SDK_ROOT}}
"$sdk/build-tools/36.0.0/zipalign" -c -P 16 4 "$apk"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
unzip -q "$apk" 'lib/*/*.so' -d "$tmp"
for lib in "$tmp"/lib/*/*.so; do
    alignments=$(readelf -lW "$lib" | awk '$1 == "LOAD" {print $NF}')
    for alignment in ${alignments:?Missing ELF LOAD segments}; do
        if (( alignment < 16384 )); then
            echo "Invalid alignment $alignment: ${lib#"$tmp"/}" >&2
            exit 1
        fi
    done
    echo "16 KB aligned: ${lib#"$tmp"/}"
done
