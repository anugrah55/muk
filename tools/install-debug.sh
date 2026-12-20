#!/bin/sh
# Invoke only on your own unlocked test phone. This grants accessibility control.
set -eu
cd "$(dirname "$0")/.."
component=io.github.anugrah55.muk/io.github.anugrah55.muk.MukService
user=$(adb shell am get-current-user | tr -d '\r')
adb install -r --user "$user" app/build/outputs/apk/debug/app-debug.apk
services=$(adb shell settings --user "$user" get secure enabled_accessibility_services | tr -d '\r')
case "$services" in
    null|'') services=$component ;;
    *"$component"*) ;;
    *) services="$services:$component" ;;
esac
# Package replacement and service discovery are asynchronous on One UI.
for try in 1 2 3 4 5 6; do
    adb shell settings --user "$user" put secure enabled_accessibility_services "$services"
    adb shell settings --user "$user" put secure accessibility_enabled 1
    sleep 1
    if adb shell dumpsys accessibility | grep -q 'Service\[label=\.muk, id=io.github.anugrah55.muk'; then
        echo ".muk connected"
        exit 0
    fi
done
echo ".muk did not bind. Check App info for restricted settings." >&2
exit 1
