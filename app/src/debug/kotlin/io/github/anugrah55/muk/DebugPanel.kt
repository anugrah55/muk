package io.github.anugrah55.muk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/** The panel and the adb receiver both exercise the production executor. */
object DebugPanel {
    private var current: Job? = null
    var status by mutableStateOf("Select a tool. The panel moves to the background before it runs.")

    @Composable fun Controls() {
        val activity = LocalActivity.current ?: return
        var show by remember { mutableStateOf(false) }
        var selected by remember { mutableStateOf("tap") }
        var args by remember { mutableStateOf(mapOf<String, String>()) }
        var menu by remember { mutableStateOf(false) }
        Panel {
            TextButton({ show = !show }) { Text(if (show) "Hide action panel" else "Action panel · debug") }
            if (show) {
                Detail(status)
                Box {
                    FilledTonalButton({ menu = true }) { Text(selected + "  ▾") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        Tools.formats.keys.forEach { key ->
                            DropdownMenuItem(text = { Text(key) }, onClick = {
                                selected = key
                                args = emptyMap()
                                menu = false
                            })
                        }
                    }
                }
                Tools.fields(selected).forEach { field ->
                    val key = field.removeSuffix("?")
                    Field(args[key].orEmpty(), field) {
                        args = if (it.isBlank()) args - key else args + (key to it)
                    }
                }
                WideButton("Run once") {
                    val a = runCatching { Tools.checked(Act(selected, args)) }.getOrNull()
                    if (a == null) status = "Check arguments. Use 0–1000 for gestures and 0–100 for percentages."
                    else {
                        val service = MukService.connected.value ?: return@WideButton
                        val before = service.changes.value
                        activity.moveTaskToBack(true)
                        run(service, a, before)
                    }
                }
                TextButton({ cancel() }) { Text("Stop test") }
            }
        }
    }

    private fun preview(service: MukService, jpeg: String) {
        val bytes = Base64.decode(jpeg, Base64.NO_WRAP)
        val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
        val preview = android.widget.ImageView(service).apply {
            setImageBitmap(bitmap)
            setBackgroundColor(android.graphics.Color.BLACK)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }
        val wm = service.getSystemService(android.view.WindowManager::class.java)
        val flags = android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val params = android.view.WindowManager.LayoutParams(-1, -1,
            android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags,
            android.graphics.PixelFormat.OPAQUE)
        wm.addView(preview, params)
        service.scope.launch {
            try { delay(4200) }
            finally {
                runCatching { wm.removeViewImmediate(preview) }
                bitmap.recycle()
            }
        }
    }
    fun cancel() { current?.cancel() }
    fun run(service: MukService, a: Act, before: Long? = null) {
        if (service.running || current?.isActive == true || service.consent.waiting) return
        current = service.scope.launch {
            try {
                if (before != null) {
                    withTimeoutOrNull(1000) { service.changes.first { it != before } }
                    Settle(service.changes).after(Act("back"), before)
                }
                val snapshot = service.observer.read()
                val outcome = when (a.tool) {
                    "screenshot" -> {
                        val started = now()
                        val frame = service.vision.capture(snapshot.screen)
                        if (frame.jpeg != null) preview(service, frame.jpeg)
                        Outcome(frame.jpeg != null, frame.note, now() - started)
                    }
                    "done", "ask_user" -> {
                        android.widget.Toast.makeText(service, a["summary"] + a["question"], android.widget.Toast.LENGTH_LONG).show()
                        Outcome(true, "displayed")
                    }
                    else -> service.hands.run(a, snapshot, Mode.ACT, a.args.values.joinToString(" ")) { check ->
                        service.consent.request(check.reason)
                    }
                }
                status = a.tool + " ok=" + outcome.ok + " actionMs=" + outcome.actionMs +
                    " settleMs=" + outcome.settleMs + " gated=" + outcome.gated
                Log.i("MukAction", status)
            } catch (e: CancellationException) {
                Log.i("MukAction", "stopped")
                throw e
            } catch (e: Exception) {
                Log.e("MukAction", a.tool + " " + e.javaClass.simpleName)
            }
        }
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val service = MukService.connected.value ?: return
        val payload = intent.getStringExtra("action") ?: return
        if (payload == "stop") { DebugPanel.cancel(); return }
        val a = runCatching {
            Tools.parse(JSONObject(String(Base64.decode(payload, Base64.URL_SAFE), Charsets.UTF_8)))
        }.getOrNull() ?: return
        DebugPanel.run(service, a)
    }
}
