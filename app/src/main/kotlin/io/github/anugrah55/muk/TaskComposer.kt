package io.github.anugrah55.muk

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable fun TaskComposer(service: MukService?) {
    val activity = LocalActivity.current ?: return
    val app = LocalContext.current.muk
    var task by remember { mutableStateOf("") }
    Hero(if (service != null) "Connected" else "Assistant", if (service == null) "Reconnect .muk" else "What can I do?",
        if (service == null) "Enable .muk in Accessibility to start." else "Volume down stops a running task.")
    if (service == null) return
    val last by service.lastReport.collectAsStateWithLifecycle()
    fun submit() {
        if (task.isBlank() || service.running) return
        val request = RunOptions(task)
        task = ""
        activity.moveTaskToBack(true)
        service.begin(request, fromInput = true)
    }
    OutlinedTextField(task, { task = it.take(2000) }, Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp), placeholder = { Text("Type a task…") },
        minLines = 2, maxLines = 5,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { submit() }))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ submit() }, Modifier.weight(1f).height(52.dp), enabled = task.isNotBlank()) {
            Text("Start")
        }
        OutlinedButton({ activity.moveTaskToBack(true); service.listen() }, Modifier.height(52.dp)) {
            Icon(painterResource(R.drawable.ic_voice), null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Speak")
        }
    }
    last?.let { report ->
        if (!report.options.eval) Panel {
            Eyebrow("Last result")
            Text(report.summary)
            report.continuation?.let { rest ->
                Text("Remaining steps · " + rest)
                OutlinedButton({
                    if (!service.running && !service.locked && report.continuation == rest) {
                        report.continuation = null
                        activity.moveTaskToBack(true)
                        service.begin(RunOptions(rest),fromInput = true)
                    }
                }) { Text("Continue remaining steps") }
            }
        }
    }
    Panel {
        Eyebrow("Try a task")
        listOf("Open Settings and turn on dark mode", "Set an alarm for 6:30 am tomorrow", "Summarise this page").forEach {
            TextButton({ task = it }, contentPadding = PaddingValues(0.dp)) { Text(it) }
        }
    }
}

@Composable fun Preference(key: String, name: String, description: String, default: Boolean = false) {
    val prefs = LocalContext.current.muk.prefs
    var value by remember(key) { mutableStateOf(prefs.getBoolean(key, default)) }
    Toggle(name, value, description) {
        value = it
        prefs.edit().putBoolean(key, it).apply()
        if (key == "handsFree" && !it) MukService.connected.value?.endHandsFree()
    }
}
