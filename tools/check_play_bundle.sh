#!/usr/bin/env bash
# Verify the upload signature and the APKs Play can generate from this bundle.
set -euo pipefail
bundle=${1:?Usage: check_play_bundle.sh path/to/app-release.aab}
: "${ANDROID_RELEASE_KEYSTORE:?}" "${ANDROID_RELEASE_PASSWORD:?}" "${EXPECTED_CERT_SHA256:?}"
: "${BUNDLETOOL_JAR:?}" "${VERSION_CODE:?}" "${VERSION_NAME:?}"
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?}}
aapt="$sdk/build-tools/36.0.0/aapt"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# Trust only the pinned upload alias, including for self-signed certificates.
key_args=(-keystore "$ANDROID_RELEASE_KEYSTORE" -storepass:env ANDROID_RELEASE_PASSWORD)
keytool -exportcert "${key_args[@]}" -alias androshogi > "$tmp/upload.der"
echo "$EXPECTED_CERT_SHA256  $tmp/upload.der" | sha256sum -c -
jarsigner -verify -strict "${key_args[@]}" "$bundle" androshogi

java -jar "$BUNDLETOOL_JAR" validate --bundle="$bundle" > "$tmp/validation.txt" || { cat "$tmp/validation.txt"; exit 1; }
printf "%s" "$ANDROID_RELEASE_PASSWORD" > "$tmp/password"
java -jar "$BUNDLETOOL_JAR" build-apks --bundle="$bundle" --output="$tmp/test.apks" \
    --ks="$ANDROID_RELEASE_KEYSTORE" --ks-key-alias=androshogi \
    --ks-pass="file:$tmp/password" --key-pass="file:$tmp/password"
unzip -q "$tmp/test.apks" 'splits/base-*.apk' -d "$tmp"

base="$tmp/splits/base-master.apk"
info=$("$aapt" dump badging "$base")
if [[ "$info" != "package: name='org.androshogi' versionCode='$VERSION_CODE' versionName='$VERSION_NAME'"* ]]; then
    echo "Unexpected app ID or version: ${info%%$'\n'*}" >&2
    exit 1
fi
# The NNUE executables must exist as files under nativeLibraryDir.
"$aapt" dump xmltree "$base" AndroidManifest.xml > "$tmp/manifest.txt"
grep -E 'android:extractNativeLibs.*0xffffffff' "$tmp/manifest.txt"
for abi in arm64-v8a x86_64; do
    split="$tmp/splits/base-${abi//-/_}.apk"
    bash tools/check_apk_pages.sh "$split"
    unzip -Z1 "$split" > "$tmp/files.txt"
    grep -Fx "lib/$abi/libandroshogi.so" "$tmp/files.txt"
    for kind in halfkp_256x2_32_32 halfkp_512x2_8_64 halfkp_768x2_16_64; do
        grep -Fx "lib/$abi/libYaneuraOu_NNUE_${kind}_${abi}.so" "$tmp/files.txt"
    done
done
