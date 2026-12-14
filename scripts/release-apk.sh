#!/usr/bin/env bash
# Produce a single signed APK and its checksum from a local keystore or a pre-signed build.
set -euo pipefail
cd "$(dirname "$0")/.."

tag=${1:?Expected a tag such as v2.6}
[[ $tag =~ ^v[0-9]+\.[0-9]+(\.[0-9]+)?$ ]] || { echo "Invalid version tag" >&2; exit 1; }
version=${tag#v}
tools="${ANDROID_HOME:?}/build-tools/34.0.0"
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
out=app/build/outputs/releases
name="TinyASR-$version.apk"
mkdir -p "$out"
temp=$(mktemp -d "$out/.sign.XXXXXXXX")
trap 'rm -f "$temp/app.apk" "$temp/app.apk.idsig"; rmdir "$temp"' EXIT

metadata() {
    "$tools/aapt" dump badging "$1" | sed -n "s/^package: name='io.github.asrkeyboard' versionCode='\([0-9]*\)' versionName='\([^']*\)'.*/\1 \2/p"
}
expected=$(metadata "$unsigned")
[[ $expected == *" $version" ]] || { echo "APK version ($expected) differs from $tag" >&2; exit 1; }

if [[ -n ${2:-} ]]; then
    cp "$2" "$temp/app.apk"
else
    export ANDROID_KEY_PASSWORD="${ANDROID_KEY_PASSWORD:-${ANDROID_STORE_PASSWORD:?}}"
    "$tools/apksigner" sign --ks "${ANDROID_KEYSTORE:?}" --ks-key-alias "${ANDROID_KEY_ALIAS:?}" \
        --ks-pass env:ANDROID_STORE_PASSWORD --key-pass env:ANDROID_KEY_PASSWORD \
        --out "$temp/app.apk" "$unsigned"
fi
"$tools/zipalign" -c 4 "$temp/app.apk"
certs=$("$tools/apksigner" verify --print-certs "$temp/app.apk")
# Android upgrades must retain the certificate used by the previously distributed APKs.
fingerprint=e956c83ee9d3d82eda127d6d7d3f0820a6ecdaca10d7e204ab0f4117070f3b9b
[[ $(sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p' <<<"$certs") == "$fingerprint" ]] \
    || { echo "Wrong signing certificate" >&2; exit 1; }
[[ $(metadata "$temp/app.apk") == "$expected" ]] || { echo "Wrong app ID or version" >&2; exit 1; }
badging=$("$tools/aapt" dump badging "$temp/app.apk")
[[ $badging != *application-debuggable* && $badging == *"provides-component:'ime'"* \
   && $badging == *"'arm64-v8a'"* && $badging == *"'x86_64'"* ]] \
    || { echo "Expected a release keyboard for arm64-v8a and x86_64" >&2; exit 1; }
mv "$temp/app.apk" "$out/$name"
(cd "$out" && shasum -a 256 "$name" > "$name.sha256" && shasum -a 256 -c "$name.sha256")
