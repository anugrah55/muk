package io.github.anugrah55.muk

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        muk.foreground = true
        MukService.connected.value?.let { if (!it.running) it.pill.remove() }
    }
    override fun onStop() {
        muk.foreground = false
        MukService.connected.value?.let { if (!it.running) it.pill.idle() }
        super.onStop()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        enableEdgeToEdge()
        setContent { MukTheme { MukHome() } }
    }
}

fun Context.openSettings(action: String, uri: String? = null) {
    runCatching { startActivity(Intent(action, uri?.let(Uri::parse))) }
        .onFailure { Toast.makeText(this, "No app can open that page on this phone.", Toast.LENGTH_LONG).show() }
}
fun Context.granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

@Composable fun MukHome() {
    val context = LocalContext.current
    val app = context.muk
    val service by MukService.connected.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(if (app.prefs.getBoolean("ready", false)) 4 else 0) }
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    val microphone = remember(refresh) { context.granted(Manifest.permission.RECORD_AUDIO) }
    val notification = remember(refresh) {
        Build.VERSION.SDK_INT < 33 || context.granted(Manifest.permission.POST_NOTIFICATIONS)
    }
    val offline = remember(refresh) { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }
    val unbounded = remember(refresh) {
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val ready = app.providers.active().isNotEmpty()
    var parent by rememberSaveable { mutableIntStateOf(4) }
    fun open(destination: Int) {
        parent = page
        page = destination
    }
    fun back() {
        page = when (page) {
            in 1..3 -> page - 1
            5,7,8,9,10,11,12 -> parent
            else -> 4
        }
    }
    BackHandler(page in 1..3 || page > 4 || page == 0 && app.prefs.getBoolean("ready",false)) { back() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground) {
        key(page) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = Gutter, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Brand {
                    if (page < 4) StepCount(page + 1)
                    else if (page == 4) {
                        TextButton({ open(8) }) { Text("History") }
                        TextButton({ page = 6 }) { Text("Settings") }
                    } else TextButton({ back() }) { Text("Back") }
                }
                when (page) {
                    0 -> {
                        Hero("Welcome", "Your phone, by voice.", "Speak or type a task. .muk can find settings, open apps and explain what’s on screen.") {
                            Text("“Set an alarm for 6:30 tomorrow”", color = MaterialTheme.colorScheme.onBackground)
                        }
                        Panel {
                            Title("You stay in control")
                            Detail(".muk can read your screen and control apps using Accessibility. Confirm sensitive actions yourself. Stop via the pill, notification or volume down.")
                            Title("What leaves this phone")
                            Detail("Enabled providers receive your task, instructions, recent steps and screen text. Screenshots can include chats. They’re sent when needed or requested and never saved to disk.")
                            Detail("Free plans may use requests for training or human review. Avoid personal or confidential screens. There is no .muk server.")
                            if (BuildConfig.DEBUG) Detail("Developer build. Visible screen text is logged to local logcat while the service is on, even between tasks.")
                        }
                        WideButton("Review access") { page = 1 }
                    }
                    1 -> {
                        Hero("Screen access", if (service == null) "Connect .muk" else ".muk is connected",
                            "In Accessibility, open Installed apps or Downloaded apps, choose .muk and turn it on. Only grant access if you trust this build.")
                        Panel {
                            Title("Restricted setting?")
                            Detail("On Android 13 and newer, sideloaded apps can be blocked. In App info, open the ⋮ menu and choose Allow restricted settings. Return here to enable .muk.")
                            OutlinedButton({ context.openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:" + context.packageName) }) { Text("App info") }
                            FilledTonalButton({ context.openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }) { Text("Accessibility settings") }
                        }
                        WideButton("Continue", service != null) { page = 2 }
                    }
                    2 -> {
                        Hero("Voice & safety", "Stay in reach", "Allow the microphone for voice tasks and notifications for a Stop button outside the app. Typing works without the microphone.")
                        Panel {
                            Title(if (offline) "On-device speech available" else "Use typing for privacy")
                            Detail(if (offline) "Voice tasks run with offline speech. After a task, say the next one when Listening appears. Say Stop or press volume down to end. You can change this in Settings."
                                else "No on-device recognizer detected. The system recognizer may send audio to Google or Samsung. It stays off unless you opt in.")
                            if (offline) Destination("Speech language") { open(10) }
                            if (!microphone) FilledTonalButton({ permission.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Allow microphone") }
                            else Detail("Microphone allowed")
                            if (Build.VERSION.SDK_INT >= 33 && !notification) FilledTonalButton({ permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow notifications") }
                            else Detail("Notification permission available")
                            if (!notification) Detail("Without notification access, use the pill or volume down to stop.")
                        }
                        Panel {
                            Title("Battery optimisation")
                            Detail(if (unbounded) ".muk is unrestricted." else "Optional. Choose All apps, find .muk and select Don’t optimise to keep the pill available.")
                            if (!unbounded) OutlinedButton({ context.openSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }) { Text("Battery settings") }
                        }
                        WideButton("Choose free providers") { page = 3 }
                    }
                    3, 5 -> {
                        Hero("Your keys", "Choose your providers", "Start with Groq. Add Gemini for eligible, non-private image tasks. Use keys from free accounts with billing disabled. .muk cannot see your billing plan.")
                        ProviderList { refresh++ }
                        if (page == 3) WideButton("Finish setup", ready && service != null) {
                            app.prefs.edit().putBoolean("ready", true).apply()
                            page = 4
                        }
                    }
                    4 -> {
                        TaskComposer(service)
                        if (offline) Destination("Hey Muk") { open(12) }
                        if (service == null) WideButton("Open Accessibility") { context.openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
                        Panel {
                            Destination("Saved tasks") { open(7) }
                            Destination("Providers & keys") { open(5) }
                            Destination("Custom instructions") { open(9) }
                            Destination("WhatsApp nicknames") { open(11) }
                        }
                        DebugHooks.Panel()
                    }
                    6 -> {
                        Hero("Preferences", "Settings", "")
                        if (offline) Destination("Hey Muk") { open(12) }
                        Panel {
                            Destination("Providers & keys") { open(5) }
                            Destination("Custom instructions") { open(9) }
                            Destination("WhatsApp nicknames") { open(11) }
                            Destination("Saved tasks") { open(7) }
                            Destination("Run history") { open(8) }
                        }
                        Panel {
                            Title("Behaviour")
                            Preference("pill", "Floating pill", "Drag the .muk logo to move it.", true)
                            Preference("images", "Always send screenshot", "Include a marked image on model calls when available. It can expose private details. Shortcuts stay local.")
                            Preference("steps", "Step by step", "Review each proposed action before it runs.")
                            if (offline) Destination("Speech language") { open(10) }
                            if (offline) Preference("handsFree", "Keep listening",
                                "After a voice task, listen for another one on this device. Say Stop, press volume down or lock the phone to end.", true)
                            Preference("speak", "Speak replies", "Uses an installed offline voice only.")
                            if (!offline) Preference("systemSpeech", "Use system speech", "Google or Samsung may receive audio. Turn this off to type only.")
                            if (!microphone) OutlinedButton({ permission.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Allow microphone") }
                            if (Build.VERSION.SDK_INT >= 33 && !notification) OutlinedButton({ permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow notifications") }
                        }
                        StartOptions()
                        Panel {
                            Title("Access & privacy")
                            Detail("Review what providers receive and how to control screen access.")
                            Destination("Review setup") { page = 0 }
                            Destination("App info") { context.openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:" + context.packageName) }
                            Destination("Battery settings") { context.openSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }
                        }
                    }
                    7 -> SavedTasks()
                    8 -> History()
                    9 -> Instructions()
                    10 -> SpeechSettings()
                    11 -> NicknamePanel()
                    12 -> WakeSettings()
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
