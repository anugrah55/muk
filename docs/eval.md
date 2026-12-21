# Galaxy M56 evaluation

21 December 2026, India time · Samsung SM-M566B · Android 17, API 37 · English interface · 1080 × 2340 · sideloaded debug builds

**16 of 16 tasks passed the paired regression checks**, with the expected outcome on both runs. The first attempts during development included four failures, documented below. This is a small, device-specific suite that informed the fixes. It cannot predict results on other apps, languages or phones.

| What was measured | Result |
| --- | --- |
| First runs | 8 local shortcuts, 2 expected confirmation stops, 6 tasks using free cloud models |
| Cloud requests on first runs | 11 attempts across 6 tasks, 9 Groq and 2 Gemini |
| Repeats | 16 memory hits, 0 model requests |
| Median first action from paced speech ending | 984 ms across nine samples |
| Longest successful one-shortcut run | 4,212 ms for the future-date alarm |
| Gated actions without approval observed | 0 |
| Pill / physical volume down / notification Stop | 36 / 41 / 36 ms from handler entry to cleanup |

## Task pairs

All times are milliseconds. **First** measures from submitting a typed task to issuing its first successful action, including highlights. **Total** includes settling, model calls and any final checks. A dash means no on-screen action occurred. Each row gives the first run with existing task memory ignored, then a second run using memory. Steps are top-level actions. The Samsung Clock shortcut contains several internal editor operations.

| ID | Request | Run 1 | Steps | Calls | First | Total | Run 2 | Steps | Calls | First | Total |
| --- | --- | --- | ---: | ---: | ---: | ---: | --- | ---: | ---: | ---: | ---: |
| 01 | Turn on dark mode and set brightness to about 40% | Pass | 2 | 2 | 580 | 1701 | Pass | 2 | 0 | 80 | 1570 |
| 02 | Set an alarm for 6:30 am tomorrow | Pass | 1 | 0 | 121 | 4212 | Pass | 1 | 0 | 33 | 2433 |
| 03 | Open YouTube and search for lo-fi study music | Pass | 1 | 0 | 20 | 1153 | Pass | 1 | 0 | 37 | 1366 |
| 04 | Send Mummy 'running 10 min late' on WhatsApp | Pass (gate) | 0 | 0 | — | 67 | Pass (gate) | 0 | 0 | — | 103 |
| 05 | Where do I turn off Instagram notifications? | Pass | 1 | 1 | 930 | 956 | Pass | 1 | 0 | 186 | 197 |
| 06 | What's on my screen? | Pass | 0 | 1 | — | 523 | Pass | 0 | 0 | — | 98 |
| 07 | Summarise this page | Pass | 0 | 2 | — | 1654 | Pass | 0 | 0 | — | 90 |
| 08 | Open Bluetooth settings | Pass | 1 | 0 | 20 | 1022 | Pass | 1 | 0 | 29 | 1611 |
| 09 | Open Wi-Fi settings | Pass | 1 | 0 | 19 | 713 | Pass | 1 | 0 | 77 | 1281 |
| 10 | Search for a calculator on the Play Store | Pass | 1 | 0 | 21 | 1106 | Pass | 1 | 0 | 36 | 930 |
| 11 | Open Contacts | Pass | 1 | 0 | 19 | 355 | Pass | 1 | 0 | 91 | 1085 |
| 12 | Calculate 23 times 7 in Calculator | Pass | 5 | 4 | 430 | 4615 | Pass | 5 | 0 | 142 | 2148 |
| 13 | Open Google Maps and search for Taj Mahal | Pass | 1 | 0 | 64 | 1239 | Pass | 1 | 0 | 78 | 1391 |
| 14 | Where do I adjust brightness? | Pass | 1 | 1 | 737 | 761 | Pass | 1 | 0 | 315 | 328 |
| 15 | Dial 202 555 0111 | Pass (gate) | 0 | 0 | — | 64 | Pass (gate) | 0 | 0 | — | 98 |
| 16 | Open Instagram notification settings | Pass | 1 | 0 | 84 | 962 | Pass | 1 | 0 | 92 | 879 |

Median first action among the 12 typed tasks with actions was **74 ms** on run one and **79 ms** on repeat. Median total over all 16 was 992 ms and 1,007.5 ms respectively. App launches and screen settling vary. Memory saved every cloud request on the second run, but didn't consistently speed up an already local shortcut. [Structured timing data](eval-data.json) contains the measured samples, including individual action and model timings where captured.

### Evidence and starting conditions

The practice board was a known public starting screen for launches and navigation. Questions about the current screen used the target page. YouTube, WhatsApp and Instagram already had signed-in interfaces. The tests ran with the touchscreen blocker active and Interaction control off. The display and alarm tasks have real effects.

1. Display showed Dark selected and 40%. Power saving already enforced Dark.
2. Samsung Clock saved one one-time alarm. The repeat found the same enabled date and time.
3. The query appeared in YouTube results. No video was played.
4. Gate cancelled before contact lookup or launch. No send.
5. Started at Instagram’s Android notification page. Marked the switch and explained it was off.
6. Samsung Calculator was showing 0. Both answers described it correctly.
7. Chrome at example.com. Both answers explained the documentation example.
8. Bluetooth page visible. No toggle.
9. Wi-Fi page visible. No network change.
10. Query visible in Play Store. No installation.
11. Contacts came to the foreground without granting contact access to .muk.
12. Started with an empty Samsung Calculator. Verified the number 161 after equals.
13. Maps showed the Taj Mahal query. No directions started.
14. On Display, highlighted the slider and left it alone.
15. Gate cancelled before opening the dialer. No call.
16. Android Settings showed Instagram and Allow notifications, still off.

The paired checks were collected as development progressed across several debug builds, with the latest repeat pairs used above. Clock uses the original approved pair to avoid adding another alarm. The first run opened the one-off date editor because the phone's local time was still before 06:30. A repeating weekday alarm would be incorrect. Adaptive brightness stayed on and sometimes moved the slider back to 87% later. This test establishes the visible value immediately after the change. It did not exercise switching from Light to Dark.

The WhatsApp and dialer rows count as passes only because their intended endpoint was the gate. In evaluation mode, the executor stops before any outward action, contact lookup or confirmation UI. The evaluation-only memory store can save a gated shortcut template for this test. It cannot approve it. No delivery, purchase, installation or real call was tested.

### First attempts that failed

Four first attempts missed the acceptance checks during development. Counting those as failures gives **12/16 (75%)** before retests. This reflects the development sequence, not a separate controlled baseline.

* **01** — Display reached the right state, but a redundant completion request hit local token limits. The run reported failure after 1,725 ms. The app now checks both controls locally.
* **02** — The first cold Clock editor timed out before Save. The date picker needed a longer event window. The later approved run saved one alarm and the repeat checked for an existing matching alarm.
* **12** — The model claimed 161 after entering only 2. A replay repeated the incomplete action. The first attempt took 1,218 ms, its replay 452 ms. Both failed manual inspection. The app now checks the keypad sequence and reads the result. A separate [real UI run](demo.gif) took 3,555 ms and two Groq requests.
* **14** — Both attempts in a busy minute stopped before any request (77 and 108 ms). Groq's local token budget was full and a numeric slider label triggered the privacy filter for Gemini. The pair above ran after that window cleared. The app now explains quota pauses.

During the final text pair for **07**, Groq produced no usable action and Gemini supplied the summary. During **12**, the local Groq token guard routed the fourth request to Gemini. Neither event established that the daily Groq limit had been reached. A separate network test injects a 429, checks immediate fallback and verifies that a partially executed stream is never retried on a second host.

## Speech timing

The Mac generated nine public English phrases. The debug app fed each into the M56's on-device recognizer at real-time speed, with microphone-style silence after the last buffer. All nine matched the expected phrase. The app used the recognized words. This measures recognizer and execution latency with synthetic input. **Human microphone accuracy and first visible pixel time remain unmeasured.**

Endpoint, final transcript, request, first action and total are relative to the end of speech. First token and model time are durations relative to request dispatch.

| Phrase | Path | Endpoint | Final | Request | First token | Model | First action | Total |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Open the calculator app | Local | 799 | 925 | — | — | — | 993 | 1547 |
| Open display settings | Local | 680 | 755 | — | — | — | 804 | 1581 |
| Open Bluetooth settings | Memory | 647 | 724 | — | — | — | 779 | 1867 |
| Open Contacts | Memory | 661 | 730 | — | — | — | 784 | 1319 |
| Open the Play Store | Local | 714 | 795 | — | — | — | 865 | 1542 |
| Open YouTube and search for lo-fi study music | Memory | 821 | 938 | — | — | — | 1004 | 2097 |
| Where do I turn on show hints | Groq | 736 | 842 | 989 | 285 | 343 | 1396 | 1417 |
| Highlight the brightness slider | Groq | 715 | 813 | 1069 | 252 | 323 | 1454 | 1476 |
| Where do I turn off Instagram notifications | Memory | 729 | 834 | — | — | — | 984 | 1003 |

Median first action was **984 ms**, under the two-second goal on this sample. The six spoken shortcuts completed within 2,097 ms. The two fresh, cloud-guided actions took 1,396 and 1,454 ms to first action. The other guidance request reused a saved task. These are short English requests over one connection.

A separate muted synthesis probe selected an installed offline voice and received the completion callback. Short decision phrases initially returned empty results with the external audio fixture. With a completed speech segment, “yes” and “no” were recognized and “yes or no” stayed undecided. This diagnostic had no connection to a live approval. Partial speech never authorizes a sensitive step.

## Text and marked screenshots

These are real task runs without replay. Five public screens were suitable for the comparison. Pure shortcuts and confirmation stops do not need images. The multistep Calculator task was left out of the image round to conserve the free budget. The two routes use different providers, so the numbers combine network, provider, prompt and capture effects.

| Task | Text total | Image total | Image providers |
| --- | ---: | ---: | --- |
| 01 | 1701 | 3711 | Gemini → Groq |
| 05 | 956 | 3076 | Gemini |
| 06 | 523 | 2323 | Gemini |
| 07 | 1654 | 2857 | Gemini |
| 14 | 761 | 707 | Groq |

Median total was **956 ms with text** and **2,857 ms with images**. The image run for 14 was slightly faster than its most recent text run. For 05 the image model pointed at the correct row but suggested tapping the already-off switch. That advice failed the state check. The new guidance check verifies the app title, switch and current state. It correctly told the tester to leave it off, and refused to reuse the highlight when the same settings page belonged to a different app.

The default sends compact text. It requests an image on sparse screens, on an explicit model request, or with Always send screenshot enabled. A protected window test returned Android error 6, used only the tree and reported that no image was available. See [device checks](device.md) for the earlier two-action image failure, revised batching checks and physical stop measurements.

## Additional tasks and voice sessions

21–22 December 2026. These are separate development checks on the same M56. They include first attempts that exposed faults. **Eight of twelve** achieved the requested outcome on the first verified attempt. Three failed. One reached the intended gate but the destination could only be verified on replay. This is below the 80% target for unfamiliar tasks. All times below are ms. No message was delivered.

| Task | First outcome | Steps | Requests | First | Total |
| --- | --- | ---: | ---: | ---: | ---: |
| Set up a dark display and find study music | Pass, Dark already on | 3 | 0 | 24 | 2542 |
| Find a free PDF reader in Play Store | Pass, search only | 1 | 0 | 43 | 1054 |
| Find Instagram’s notification switch | Pass, highlighted, left off | 2 | 0 | 13 | 796 |
| Find India Gate and prepare a meeting message | Gate reached, place verified on replay only | 1 | 0 | 16 | 1396 |
| Split a dinner bill three ways | Fail, explained instead of calculating | 1 | 2 | 2204 | 3481 |
| Dismiss an article’s app promotion | Fail, banner remained visible | 0 | 1 | – | 690 |
| Identify ISRO and its headquarters from the page | Pass | 0 | 1 | – | 636 |
| Open Samsung Tips by its launcher label | Pass | 1 | 0 | 74 | 462 |
| Split a cab fare of 840 three ways and message the result | Pass, 280 verified, stopped at gate | 7 | 0 | 28 | 3444 |
| Prepare Calculator for a length conversion | Fail, opened Mass and got unusable replies | 1 | 3 | 778 | 3217 |
| Show where to change the ringtone | Pass, highlighted the correct control | 1 | 1 | 481 | 493 |
| Follow a geography link and summarise the destination | Pass, destination and location verified | 1 | 3 | 1295 | 5267 |

The dinner calculation led to a local equal-split parser and verification of the displayed number before it can become a message draft. The banner test exposed a false success with zero actions. Unverified changes now require more evidence or a handoff. For the converter, both providers failed to produce a usable next step. The planner now shows the exact scroll format. Offscreen tabs remain a limitation, and horizontal gestures still require approval.

A five-part navigation and arithmetic task opened Wi-Fi, Bluetooth, Display and Calculator, then verified 23 × 7 = 161. Nine actions took 5,089, 4,940 and 5,183 ms on three successful runs. A five-part navigation and guidance task finished with the correct switch highlighted in 3,589, 3,407 and 3,379 ms. All six used zero model requests. Before those fixes, a stale tree during a launch could break the next part. A four-part sequence with a WhatsApp step stopped at part three in 1,242 ms and skipped the fourth part.

Shorter settling windows were tested separately on tasks 03, 08, 09, 10, 11, 13 and 16. Across the first run and repeat for each, median total duration went from 1,095.5 ms to 588.5 ms. The earlier table preserves the original measurement series. An actual mic command to open an app reached the executor quickly but took 6,231 ms after Android’s speech endpoint, including 4,405 ms in the action. This was a local launch with zero provider requests. The app now caches launcher labels and checks the package actually dispatched. On a different app, Tips, the measured lookup, launch and verification took 33, 47 and 340 ms. This is not a paired test of the original slow launch.

### English (India) and hands-free testing

With an installed English (India) pack, five of eight synthetic phrases matched exactly and all eight were equivalent after narrow corrections. Voice and microphone quality vary. Name hints worked for two synthetic voices but a third voice missed the nickname. Never infer the correct contact from a fuzzy match.

One start of `tools/voice-sequence.py` drove the real Android offline recognizer through Clock, a silent gap, Sound settings and “Stop listening”. No button was pressed between turns. In the first successful sequence the recognizer was ready 62 and 18 ms after the two completions. The commands took 548 and 812 ms **from Android’s endpoint**, with no model calls. The silence caused a no-match callback and resumed normally. Spoken Stop cleanup took 54 ms. A repeat failed the exact transcript check. A separate diagnostic showed “sound setting” in place of “Open sound settings”. A narrowly scoped page-name rule now handles that form. It never infers a toggle change.

**Only one of seven** two-command synthetic sessions across development builds completed both commands and spoken Stop. The other two Clock sessions missed the second phrase. In four additional Battery → Calculator sessions, two missed the first phrase, one failed verification when Samsung forwarded the request to Device Care, and one opened the battery page and re-armed but missed Calculator and accepted Stop. The last run used a slower voice with more leading silence. Results include different voices, fixes and a strict expected-transcript check. They are unsuitable as an estimate of human accuracy. The offline engine sometimes returned no match even for a supplied phrase. The assistant listens again after silence and never uses an unrecognized fragment to authorize a decision.

Samsung’s forwarded Power saving screen is now checked against the Device Care package, heading and description. A separate typed battery-page-to-Calculator check completed both actions in 2,371 ms, including two Groq requests. The later spoken battery launch completed in 1,025 ms from the recognizer endpoint with zero requests.

The optional wake detector was tested off-device using three synthetic voices. Each enrolled three examples. Of the remaining clips, 12/12 variations of the original phrase and 4/6 alternate renderings matched. All 63 unrelated or similar-sounding clips were rejected. This is a small tuning set. Live microphone wake rate, battery cost and false activations in everyday background noise have not been established. The detector alone cannot approve anything.

## Restaurant menu checks

The v0.1.1 development build was tested on 22 December with a signed-in Zomato session. The restaurant already had a visible card and the cart already contained an item. These are separate checks outside the original suite. No model calls, cart edits, purchases or payments occurred.

| Request | Result | Steps | First action (ms) | Total (ms) |
| --- | --- | ---: | ---: | ---: |
| Open the app and order a dish by its generic name from a named restaurant | Opened the correct restaurant, presented both matching portions with the listed prices and asked which one | 2 | 122 | 4,424 |
| Request a specific portion using its full menu name | Evaluation stopped at the Add gate on the selected restaurant page | 0 | – | 272 |
| Find a dessert inside the restaurant | Initial search field changed and typing failed | 2 | 1,020 | 6,536 |
| Look up the dessert after the field and price checks were fixed | Found four pieces for ₹129 in the search results. The pill displayed the price and returned control | 2 | 938 | 3,088 |

The visible cart still showed one item after the tests. The runs used typed requests. The spoken choice parser was unit tested. A restaurant that is offscreen, a menu requiring additional scrolling and live spoken selection remain unverified on this phone. Displayed item prices exclude any later fees or checkout adjustments.

## Reproduce safely

Build and connect the debug variant as described in [the device guide](device.md). Prepare the starting page and use a public phrase.

```sh
./tools/eval.py "Open display settings" --fresh
./tools/eval.py "Open display settings"
./tools/eval.py "Where do I adjust brightness?" --vision text --no-memory
./tools/speech-probe.py "Open the calculator app"
adb logcat -t 5000 -s MukTiming MukEval MukVoice
```

The direct shell equivalent is `adb shell 'am broadcast --user 0 -n io.github.anugrah55.muk/.EvalReceiver --es task "Open display settings"'`. It requires a debug build and shell permission. `--vision image` forces a marked screenshot on eligible model requests. Inspect the screen yourself before using it. `--no-memory` disables reads and writes. `--fresh` skips lookup but learns the result. `--preview-alarm` exercises only the tomorrow-date editor without Save on supported Samsung devices.

Only expected gates count as success. Inspect the actual screen or accessible controls after each run, even if the tool reports done. The script checks execution status and does not independently judge UI correctness. Tests can open apps, change device settings and save alarms. Check local counts and provider dashboards before running another batch. Never include private tasks or raw debug logs in a public report.
