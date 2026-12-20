package io.github.anugrah55.muk

import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private fun countOf(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"

@Composable fun Destination(name: String, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=click).heightIn(min=52.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f))
        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize=24.sp)
    }
}

@Composable fun StartOptions() {
    val activity = LocalActivity.current ?: return
    Panel {
        Title("Ways to start")
        Detail("Add a tile or choose .muk as your digital assistant. You can always type or speak from the pill.")
        Destination("Quick Settings tile") { activity.offerTile() }
        Destination("Digital assistant settings") { activity.openSettings(Settings.ACTION_VOICE_INPUT_SETTINGS) }
    }
}

@Composable fun Instructions() {
    val app = LocalContext.current.muk
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        try {
            value = app.library.preferences()
            ready = true
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "Can't open instructions on this device." }
    }
    Hero("Personalisation", "Instructions", "Each model request includes these instructions. Leave out secrets and private details.")
    OutlinedTextField(value, {
        value = it.take(1200)
        message = ""
    }, Modifier.fillMaxWidth(), enabled = ready, minLines = 5,
        shape = RoundedCornerShape(16.dp),
        placeholder = { Text("Use WhatsApp for messages.\nMom is saved as Mummy.") })
    Detail("Stored encrypted on this phone. Leave blank and save to remove.")
    WideButton("Save instructions", ready) {
        if (Guard.secretText(value)) message = "Remove passwords, codes and payment details."
        else scope.launch {
            try {
                app.library.instruct(value)
                message = "Saved"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "Couldn't save instructions." }
        }
    }
    if (message.isNotBlank()) Detail(message)
}

@Composable fun SavedTasks() {
    val app = LocalContext.current.muk
    val scope = rememberCoroutineScope()
    var tasks by remember { mutableStateOf<List<Recipe>?>(null) }
    var eval by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(eval) {
        error = false
        tasks = null
        try { tasks = app.library.tasks(eval) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }
    Hero("Memory", "Saved tasks", "Use the same request again to replay it. Changed or missing controls trigger a fresh plan. Confirmations still apply.")
    Preference("memory", "Remember tasks", "Save and replay up to 50 successful tasks on this phone.", true)
    if (BuildConfig.DEBUG) Toggle("Show evaluation tasks",eval, "Debug runs are kept separate.") { eval = it }
    if (error) Detail("Couldn't read saved tasks.")
    if (tasks?.isEmpty() == true) Detail("No saved tasks yet.")
    tasks.orEmpty().forEach { entry ->
        key(entry.pattern.id) {
            var open by remember { mutableStateOf(false) }
            Panel {
                Title(entry.pattern.title)
                val local = entry.pattern.localTool
                Detail(if (local.isNotEmpty()) "Shortcut · " + local.replace('_',' ')
                    else if (entry.steps.isEmpty()) "Answer for matching screen text"
                    else entry.pattern.app + " · " + countOf(entry.steps.size,"step"))
                if (open) entry.steps.forEachIndexed { index, item ->
                    val name = item.target?.let { it.label.ifBlank { it.viewId.substringAfterLast('/') } }
                    Detail((index + 1).toString() + ". " + item.action.label() + name?.let { " · " + it }.orEmpty())
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (entry.steps.isNotEmpty()) TextButton({ open = !open }) {
                        Text(if (open) "Hide steps" else "View steps")
                    }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton({
                        val namespace = eval
                        scope.launch {
                            try {
                                app.library.delete(entry,namespace)
                                if (eval == namespace) tasks = tasks?.filterNot { it.pattern.id == entry.pattern.id }
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { error = true }
                        }
                    }) { Text("Delete") }
                }
            }
        }
    }
}

@Composable fun History() {
    val app = LocalContext.current.muk
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<HistoryEntry>?>(null) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try { entries = app.library.history() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }
    Hero("On this phone", "Run history", "The last 50 runs, with text and timings only. Clearing history keeps saved tasks.")
    if (error) Detail("Couldn't read run history.")
    if (entries?.isEmpty() == true) Detail("No runs yet.")
    if (entries?.isNotEmpty() == true || error) OutlinedButton({
        scope.launch {
            try {
                app.library.clearHistory()
                MukService.connected.value?.lastReport?.value = null
                entries = emptyList()
                error = false
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
        }
    }) { Text("Clear history") }
    val formatter = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT) }
    entries.orEmpty().forEach { entry ->
        key(entry.at) {
            var open by remember { mutableStateOf(false) }
            Panel {
                Eyebrow(formatter.format(Date(entry.at)) + " · " + entry.status)
                Title(entry.title)
                if (entry.summary.isNotBlank()) Text(entry.summary)
                Detail(countOf(entry.steps,"step") + " · " + countOf(entry.requests,"request") + " · " + entry.totalMs + " ms")
                if (entry.timings.isNotBlank()) TextButton({ open = !open }) {
                    Text(if (open) "Hide timings" else "View timings")
                }
                if (open) Detail(entry.timings)
            }
        }
    }
}
