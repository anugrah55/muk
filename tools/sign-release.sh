#!/bin/sh
# Sign a verified local Android release. Never generate or replace an update key.
set -eu
umask 077
cd "$(dirname "$0")/.."
if [ -z "${JAVA_HOME:-}" ] && [ -x /opt/homebrew/opt/openjdk@21/bin/java ]; then
    export JAVA_HOME=/opt/homebrew/opt/openjdk@21
fi
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}}
bt="$sdk/build-tools/37.0.0"
signing=${MUK_SIGNING_DIR:-"$HOME/.local/share/muk-signing"}
if [ ! -r "$signing/muk-release.p12" ] || [ ! -r "$signing/store.pass" ]; then
    echo "Expected an existing muk-release.p12 and store.pass in MUK_SIGNING_DIR." >&2
    exit 1
fi
if [ ! -x "$bt/apksigner" ]; then
    echo "Set ANDROID_HOME to the SDK with build-tools 37.0.0." >&2
    exit 1
fi

./gradlew -q --console=plain :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleRelease
dir=app/build/outputs/apk/release
unsigned="$dir/app-release-unsigned.apk"
version=$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["elements"][0]["versionName"])' "$dir/output-metadata.json")
case "$version" in
    ""|*[!a-zA-Z0-9.-]*) echo "Invalid version name" >&2; exit 1 ;;
esac
mkdir -p dist
name="muk-$version.apk"
stage=$(mktemp -d dist/sign.XXXXXX)
trap 'rm -f "$stage/$name"; rmdir "$stage"' EXIT
"$bt/zipalign" -c -P 16 4 "$unsigned"
"$bt/apksigner" sign --ks "$signing/muk-release.p12" --ks-key-alias muk \
    --ks-pass "file:$signing/store.pass" \
    --v4-signing-enabled false --out "$stage/$name" "$unsigned"
"$bt/zipalign" -c -P 16 4 "$stage/$name"
"$bt/apksigner" verify --verbose --print-certs "$stage/$name"
python3 tools/check-apk.py "$stage/$name" "$bt/aapt"
mv "$stage/$name" "dist/$name"
(cd dist && shasum -a 256 "$name" > "$name.sha256" && shasum -a 256 -c "$name.sha256")
printf 'Ready in dist/%s\n' "$name"
