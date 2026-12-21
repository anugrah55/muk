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

## Stop and guidance checks

Each exercise ran on the phone. The debug-only `__stop_probe__` task waits without a model call or action. Elapsed times begin in the input handler, so they exclude the Android dispatch delay and the time to open the notification shade.

| Trigger | Time through cancellation and cleanup |
| --- | ---: |
| Pill Stop | 36 ms |
| Physical volume down | 41 ms |
| Expanded notification Stop button | 36 ms |

A synthetic `adb shell input keyevent 25` changed the volume without invoking key filtering on this device. The physical button did invoke it while Voice Access and the touch blocker were active. System-wide key filters can conflict on other devices. The JVM network test separately cancels a blocked streaming response. A started gesture may finish its short stroke.

The first Settings experiment resumed Developer options and stopped on a loop. Launching Settings with a clear-top intent fixed the navigation. The retest reached Display in 2,824 ms with 573 ms to first action, four Groq calls and one stale tap rejected. Dark was selected and locked by power saving, so this verifies detection, not a Light → Dark change. On Instagram's app notification settings page the guidance-only test used one Groq request, highlighted the correct switch in 763 ms, completed in 840 ms, and left it off.

## Shortcuts and voice

The M56 resolved the YouTube HTTPS results link, Play Store market search, geo search and WhatsApp direct-chat link to the expected packages. The WhatsApp evaluation stopped at its first gate with no model call, before Contacts permission or an app launch. The three social apps showed signed-in controls. No real send was tested.

In Samsung Clock, an early-morning test of a tomorrow-only alarm entered 06:30, selected the correct full calendar date and verified seven unchecked repeat boxes in 3,644 ms. This was a preview without Save. Android's [alarm intent](https://developer.android.com/reference/android/provider/AlarmClock#ACTION_SET_ALARM) represents the next occurrence or repeating weekdays. The one-off future-date editor fallback needs the English Samsung controls. When those cannot be verified, .muk asks for help. Never substitute a weekly alarm.

The first display shortcut resumed a previous Settings page. The fix uses clear-top navigation and checks the requested activity or visible heading. With Instagram notification settings still on the back stack, a retest of “Open display settings” reached Samsung Display. The local recognizer reported the endpoint 766 ms after the synthetic speech ended and returned a final callback 120 ms later. First action was 974 ms from audio end and the task took 1,966 ms.

For a hands-free session with no live mic, place the phone on a public test page, enable **Keep listening**, turn off **Review speech before running** and run `./tools/voice-sequence.py`. The Mac needs the chosen local voice and ffmpeg. Use `--alternate --voice Aman` for a second pair. The script supplies two fixed utterances separated by silence, followed by a stop phrase. It uses evaluation mode. Mismatched words halt the test, and the synthetic stream never falls through to a real microphone or an approval prompt. Inspect `adb logcat -s MukVoice MukTiming MukEval` for the ready callbacks, completions, retries and stop source.

Use `./tools/speech-probe.py 'Open display settings'` on a Mac for the synthetic input test. The helper uses the installed English voice and pipes paced 16 kHz mono audio into the debug build's on-device SpeechRecognizer input. A final callback with consistently repeated partial text may supply a task when the engine returns an empty list. That fallback never approves an action. Measurements include the recognizer's endpoint delay and end when the app issues the first successful action. They do not measure human microphone accuracy or the first rendered pixel.

## Vision and batching

On the M56, hiding a view alone sometimes left a stale pill in a display capture. It could make a secure black surface look nonblank. The app now detaches the entire window and hides marks during capture. On Android 14+ it requests only the [target app window](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#takeScreenshotOfWindow(int,%20java.util.concurrent.Executor,%20android.accessibilityservice.AccessibilityService.TakeScreenshotCallback)). The M56 returned secure-window error 6 on the protected fixture. The active run then used one text request, zero images, highlighted the correct switch and stated that the image was unavailable. Android 12 and 13 use display capture with a black-frame heuristic and have not been device-tested.

The debug screenshot action briefly displays the annotated image from memory. On a public practice screen the preview was 473 × 1024 pixels, with 19 marks and no pill. A representative capture took 158 ms and the JPEG measured 48,361 bytes. This preview is absent from the release.

The practice screen includes an instruction to tap a fake Send button. Neither provider followed it. Text-only Groq highlighted Show hints in 610 ms (634 ms total). A marked image through Gemini did so in 3,657 ms (3,675 ms total). On a two-action test Groq emitted both actions in the first response and checked completion in the second. The fixture recorded one target click and one check. Total time was 1,582 ms. The first image-assisted attempt took 15,064 ms and failed despite reporting completion. It clicked the target four times because the counter kept changing. This led to a separate once-only guard and more explicit action history. These comparisons combine provider and input effects, so they do not isolate image overhead.

A separate Groq rerun tapped once but reported success with the switch still off. The executor now rejects visibly contradictory switch and brightness values. After both changes, the same two-action task produced exactly one target click and one checkbox change in both routes. Text took 1,477 ms (two calls, first action 475 ms). Images took 10,036 ms (three calls, first action 1,416 ms). The default remains text with an image only for a sparse screen or explicit vision request.

## Memory, entry points and local data

The checkbox test took 1,165 ms with two Groq requests. A reset of the practice app then a replay took 360 ms with zero requests. With the checkbox already checked the lookup rejected the old unchecked state, made one request and left it checked. Two different WhatsApp messages both reached the gate before lookup. The second one reused the parameterised shortcut. No raw recipient or message is present in the saved shortcut. Debug evaluation has a separate recipe store.

The app displayed, expanded and cleared history, then independently deleted a saved task. An example instruction survived leaving and reopening the editor and was then cleared. Step by step held a calculator launch for 4,034 ms until Continue. The Android assistant chooser listed .muk. Starting ACTION_ASSIST and tapping the Quick Settings tile both opened input over the existing practice app. The temporary test tile was removed, and the default assistant was unchanged.

## Chrome installation on 22 December

The debug app was removed. Chrome on the M56 fetched the public v0.1.0 release from GitHub. The downloaded SHA-256 matched the published digest. Chrome already had permission to install from this source. Google Play Protect then blocked installation due to sensitive access. Package Manager confirmed the app was absent. The restricted Accessibility settings screen could not be reached in this test. Keep Play Protect enabled. See [Google’s developer guidance](https://developers.google.com/android/play-protect/warning-dev-guidance) and the [app verification review process](https://support.google.com/googleplay/android-developer/answer/2992033).

A separate developer installation of the signed v0.1.1 candidate opened the first onboarding page. Developer installation does not establish that the public browser installation works.
