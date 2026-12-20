# M56 development checks

The test handset reported SM-M566B, Android 17 (API 37), 1080 × 2340 at 450 dpi on 21 December 2026 (IST). Check the installed build with `adb shell getprop ro.build.version.sdk`. Do not assume the originally reported Android 16.

## Debug install

1. On the test Mac, start `~/phone-tools/phone --no-audio` in Terminal.app. It starts scrcpy and the owner's touch blocker. Keep Samsung Interaction control off.
2. Run `./gradlew :app:assembleDebug` and `./tools/install-debug.sh` on an authorized, unlocked test phone. The latter explicitly enables .muk's accessibility service while keeping other services. Use the normal onboarding route for a fresh release.
3. Run `adb shell am broadcast --user 0 -n io.github.anugrah55.muk/.ProbeReceiver --ez tree true`. Add `--ez network true` only for unauthenticated Groq and Google connection probes. This does not test inference.
4. Inspect `adb logcat -t 2000 -s MukProbe MukTree`. Debug logs can contain personal screen content. Do not upload them. Use `adb shell -tt uiautomator dump /dev/tty` to compare a non-private page with the tree.
5. The debug probe requires the shell-level DUMP permission. The release manifest excludes it. `tools/phone-view.sh` uses ffmpeg to resize an in-memory adb screencap for manual inspection.

## Initial observations

* On-device recognition and the default recognition service both reported available. A language pack is still needed for an actual session.
* Initial cold/warm unauthenticated GET timings were 500/354 ms for Groq (401) and 287/60 ms for the Google compatibility base's models URL (404). These include transport and HTTP handling, not model latency. The Google probe now uses the native models path.
* On Samsung Display, the compact list contained 28 items versus 80 nodes including containers in UI Automator. Both found Dark and the brightness slider at the same bounds. UI Automator also saw an Adaptive brightness control that was absent from the service. Power saving locked the theme to Dark on this device. .muk's own key page returned zero elements.
* Do not change the declared accessibility tool classification to obtain additional data. Some screens are intentionally unavailable to third-party services.

## Action panel and offline fixture

Run `./gradlew :lab:assembleDebug`, install `lab/build/outputs/apk/debug/lab-debug.apk` with adb, and launch `io.github.anugrah55.muk.lab/.Board`. This separate fixture has no network permission. Its fake Send button only logs an event. The assistant app does not depend on it.

Use Action panel in the debug app or `tools/action.py '{"tool":"tap","id":4}'` after checking the current IDs with the probe above. The debug tool exercises the real gate. It never supplies a confirmation. Stop a panel test with `tools/action.py stop`. Check `adb logcat -t 2500 -s MukAction MukLab`.

On this M56 with touchblock active, a 500,191 normalised coordinate landed on the practice target once. Dispatch plus callback took 94 ms. A vertical swipe took 267 ms and reached row 20. The separate click on the child label triggered its parent's click handler. Long press, entering test text, IME Done, slider 40% (80/200), both node and screen scrolling, and a visibly aligned guidance outline worked. The simulated Send gate was cancelled and the fake handler was never invoked. Home, recents, back, notifications and quick settings were checked against foreground window changes. A misspelt calculator name opened Samsung Calculator. The wait, ask and done panel commands returned successfully.

The separate test controller and action panel are debug-only. The shell import helper takes hidden input from a terminal and pipes it into the debug app, which encrypts it immediately. Do not use that helper for a release build.
