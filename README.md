<img src="docs/logo.svg" alt=".muk" width="88" />

# .muk

Speak or type a task on your Android phone. **.muk** can operate visible controls, point out the right switch, or explain a page. It runs on your phone and connects directly to free cloud models using your own keys. There’s no .muk server, subscription, or bundled key.

**[Get the signed APK](https://github.com/anugrah55/muk/releases/latest) · [Device results](docs/eval.md) · [Provider limits and privacy](docs/providers.md)**

<img src="docs/demo.gif" alt="The floating .muk pill follows along while Samsung Calculator enters 23 times 7 and displays 161." width="260" />

*Recorded on a Galaxy M56. The rings show where .muk tapped.*

## Install on Android 12 or newer

This is an early sideloaded build. Accessibility can read and operate other apps. Review the source, the signing certificate and the provider terms before granting access. Start with a public screen.

**Installation warning** — On the Galaxy M56 test phone, Chrome downloaded the signed v0.1.0 APK with a matching hash, then Google Play Protect blocked installation. [Google’s developer guidance](https://developers.google.com/android/play-protect/warning-dev-guidance) describes this protection for browser downloads that request Accessibility in some markets. Keep Play Protect enabled. If it blocks installation, stop there. This is separate from the restricted setting shown after installation. The project cannot guarantee a successful browser install.

1. In Chrome on your phone, open [Releases](https://github.com/anugrah55/muk/releases) and download the `.apk` under **Assets**. The `.sha256` file is for verification. Open the APK. Android may ask you to [allow installs from this source](https://support.google.com/android/answer/9457058). Restore the previous setting after installation.
2. On Samsung, if [Auto Blocker](https://www.samsung.com/us/support/answer/ANS10003636/) prevents sideloading, review the warning under **Settings → Security and privacy → Auto Blocker**. Turn it off temporarily only if you trust this build, then turn it back on. Keep Play Protect enabled.
3. Open .muk and choose **Review access → Accessibility settings → Installed apps** (or **Downloaded apps**) **→ .muk**. Read the system disclosure and enable the service.
4. If Android 13 or later shows a [restricted setting](https://support.google.com/android/answer/12623953), return to .muk and tap **App info → ⋮ → Allow restricted settings**. Authenticate with Android if asked. Return to Accessibility and enable .muk. Some phones show the menu only after the first blocked attempt.
5. Allow notifications for the **Stop** action. Allow the microphone for voice, or use typing. Under **Speech language**, select an installed language and **Test microphone** to try a phrase without running it. Download another English pack over Wi-Fi if Android offers one. If the pill disappears in the background, review **Battery settings** and optionally exempt .muk from optimisation.
6. Choose at least one free provider below. Paste the key into .muk, verify the account and model are free with billing off, select **Free use verified**, then **Save provider**. Use **Test saved key & model** for a short test without screen data. Scroll to **Finish setup**.

### Bring your own free key

| Provider | How .muk uses it | What to know |
| --- | --- | --- |
| [Groq](https://console.groq.com/keys) | Recommended first for text. The default Qwen model also accepts images. | [Groq](https://trust.groq.com/faq) says it does not train its own models on customer data. It may [retain requests](https://console.groq.com/docs/your-data) for troubleshooting or abuse checks. |
| [Gemini](https://aistudio.google.com/api-keys) | Optional first choice for eligible images and a fallback for text. Check [your project limits](https://aistudio.google.com/rate-limit). | [Google’s terms](https://ai.google.dev/gemini-api/terms) allow training and human review of unpaid requests. Only eligible adult developers using public, non-personal material for professional purposes should enable it. Free use is unavailable for apps offered in the EEA, UK or Switzerland. |
| [OpenRouter](https://openrouter.ai/settings/keys) | Free router or a model ending in `:free`. | [Host policies vary](https://openrouter.ai/docs/guides/privacy/data-collection). .muk requests hosts that decline data collection. Screening and human review may still occur. |

**Use your own account with billing disabled.** .muk cannot check whether a key can incur charges. Free plans change. Check the provider console before saving a model. A custom HTTPS chat completions endpoint is also supported. Only add a host you trust with your screen.

**Providers & keys** shows requests made by this installation today and in the last minute. Tests and failed requests count. Other apps or people sharing a project can use capacity too. .muk skips routes that would exceed local budgets and tries another eligible provider after a rate limit. See [the dated provider checks](docs/providers.md) for defaults, reset times and limitations.

## Use it

* Drag the logo to move the pill. Tap it to start, switch between voice and typing, or use the app’s **Start** and **Speak** buttons. Tap a live caption to correct it while listening or thinking. Enable **Review speech before running** to check every transcript.
* Try “Open YouTube and search for lo-fi study music” or “Turn on dark mode and set brightness to about 40%”. These can change what’s on your phone.
* To get help without acting, ask “Where do I turn off Instagram notifications?” On the app’s notification page, .muk highlights the switch and explains its current state. From another page it can give directions. For a public page, try “Summarise this page”.
* In **Settings**, add a **Quick Settings tile**, open **Digital assistant settings** to select .muk, or enable **Speak replies** for an installed offline voice. On supported Samsung phones, use [Settings → Advanced features → Side button → Double press → Open app](https://www.samsung.com/us/support/answer/ANS10002033/) and select .muk.
* **Custom instructions** travel with model requests. **Saved tasks** lets you review, delete or disable remembered steps. A replay checks the controls again and can return to the model if the screen changed. **History → View timings** shows where time went. **Clear history** keeps saved tasks.

### Hands-free voice

Tap the microphone once. Say a task, then wait for **Listening** before giving the next one. You can tap the result to read it. With **Keep listening** on, the on-device recognizer starts a new turn after a completed task or a spoken reply. It can miss words spoken during an action or between turns. The approval prompt listens separately for a decision. Saying “stop listening”, tapping Stop, pressing volume down or locking the phone ends the session. Turn off **Settings → Keep listening** for one task at a time.

**Hey Muk** is optional and experimental. In .muk, choose **Hey Muk → Record three examples**. Say the phrase once per prompt. Choose **Turn on Hey Muk** and leave the app. While the phone is unlocked, say “Hey Muk”, pause for **Listening**, then give your task. The wake detector pauses during tasks and while .muk is open. Use its separate notification to turn it off. It needs microphone and notification access, uses extra battery and must be restarted after a reboot. Similar sounds can trigger it. Nearby speech may become a task and be sent as text to an enabled provider. Avoid using hands-free voice near private conversations.

For a spoken contact name that differs from a saved name, add a mapping under **WhatsApp nicknames**. Try a sample in **Speech language → Test microphone**. Check the recipient and message in the confirmation.

### Restaurant menus · v0.1.1

For supported English Zomato screens, try “Open Zomato and order [dish] from [restaurant]” or “Find [dish] from [restaurant] on Zomato”. The menu lookup reads current labels and prices on the phone. Zomato receives any searches entered in the app. A broad name can return several portions. In a hands-free session, say “first” or “second” within 45 seconds while still in the restaurant. This selects the dish for review. It never authorizes an order.

The app requires confirmation before tapping **Add** for a verified item. Review any existing cart, options, delivery address, fees and payment yourself. Missing controls, other app layouts or similar names can interrupt the lookup. The v0.1.0 APK predates these safeguards. Avoid ordering tasks on that version.

### Stop and review

Tap **Stop** on the pill or notification, or press **volume down** while running. Saying “stop” only works while the recognizer is listening. Stopping cancels the current network request and prevents the next action. It cannot undo an action already taken.

**Step by step** pauses before individual actions. Sensitive actions such as sending, calling, buying, deleting, sharing, installing and changing security or account settings require your review or a manual handoff. The confirmation button unlocks after a short delay and there is no automatic approval. An on-device yes or no can answer a prompt. A sensitive step ends the current batch, including during replay.

The WhatsApp shortcut requests Contacts permission only when needed, looks for a unique contact on the phone, and shows the number and draft for approval. Check both carefully. The dialer shortcut leaves placing the call to you. Enter passwords, verification codes and card details yourself. **Never rely on an automation to recognize every dangerous control.** Cancel if the action or target is unclear.

## What leaves the phone

* The planner sends the task, custom instructions, recent steps, active app and compact visible controls to enabled providers. This can include private text. The default adds a numbered screenshot on sparse screens or when requested by the model. **Always send screenshot** includes an available image on every eligible model call. Images stay in memory on the phone and are never saved by .muk. A provider may retain what it receives.
* Avoid private screens, especially messages, financial data and confidential documents. Redaction can miss things. Turn off **Model accepts images** for every provider to avoid image requests. Local shortcuts and matching replays need no model request. Listening may warm a provider connection. Destination apps receive the searches or actions you ask for.
* Speech uses Android’s on-device recognizer where available. If it is missing, the optional system recognizer may send audio to Google or Samsung. Leave that option off to type instead. Hands-free turns and Hey Muk require on-device speech. Wake matching runs locally. Raw audio is discarded. Encrypted features from your three examples stay on the phone until you choose **Delete voice examples** or remove app data.
* API keys, custom instructions, saved tasks and text history are encrypted locally using Android Keystore. History and saved tasks each hold up to 50 entries. Uninstalling removes local data. Removing a key in .muk does not revoke it at the provider.

## Results and limits

On one English-language Galaxy M56, the [16-task development suite](docs/eval.md) passed 12 of 16 first attempts and all 16 paired checks after fixes. Two expected stops at confirmation counted as passes. All 16 repeats used zero model calls. Median time from the end of paced synthetic speech to issuing the first action was 984 ms across nine samples. Eight of twelve [additional everyday tasks](docs/eval.md#additional-tasks-and-voice-sessions) had verified first-run success. Only one of seven two-command synthetic voice sessions across development builds completed both tasks and spoken Stop. If the caption is wrong, tap it to edit or type instead. Real voices, app versions, network conditions and screen layouts vary.

Protected windows can hide screenshots or controls. Some apps expose little usable text. The dated one-off alarm editor and verified calculator keypad depend on Samsung’s English UI. Power saving can lock Dark mode and adaptive brightness can change a slider after adjustment. The loop stops after about 25 steps or repeated actions. Verify results on screen.

## Verify and build

The Android package is `io.github.anugrah55.muk`. The release signing certificate SHA-256 is

```text
ae575636f9bdd4cd23e97f72c13cb3f72eef58f8c8e0934cb68f871cfd9a3dce
```

With both release files in the same folder, use the Android SDK’s `apksigner` to compare the signer above and check the file digest.

```sh
shasum -a 256 -c muk-0.1.1.apk.sha256
apksigner verify --verbose --print-certs muk-0.1.1.apk
```

Native Kotlin and Jetpack Compose. Use JDK 21, Android SDK Platform 37.2, Android Build Tools 37.0.0 and the included Gradle wrapper. Set `ANDROID_HOME` to the SDK directory.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

**Use debug builds only on a test phone.** They log visible screen text to local logcat and include shell evaluation tools. The public APK excludes these tools. Debug and release signatures differ, so switching requires uninstalling and loses app data. See the [device guide](docs/device.md) for the practice app, adb commands, evaluation and failure cases.
