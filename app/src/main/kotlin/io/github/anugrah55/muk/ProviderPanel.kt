package io.github.anugrah55.muk

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable fun ProviderList(onChange: () -> Unit) {
    val context = LocalContext.current
    val store = context.muk.providers
    var providers by remember { mutableStateOf(store.all()) }
    var draft by remember { mutableStateOf<Provider?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    fun reload() {
        revision++
        draft = null
        providers = store.all()
        onChange()
    }
    (providers + listOfNotNull(draft)).forEach { p ->
        key(p.id, revision) {
            ProviderPanel(p, store) { reload() }
        }
    }
    if (draft == null) OutlinedButton({
        draft = Provider(UUID.randomUUID().toString(), "", "", "", 2, 10, false, custom = true)
    }) { Text("Add a compatible provider") }
    Detail("Keys stay encrypted on this device. Only add providers you trust with screen data. A provider’s own terms and limits apply.")
}

@Composable private fun ProviderPanel(p: Provider, store: Providers, changed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = store.hasKey(p)
    var open by remember { mutableStateOf(!saved && (p.custom || p.id == "groq")) }
    var name by remember { mutableStateOf(p.name) }
    var base by remember { mutableStateOf(p.base) }
    var model by remember { mutableStateOf(p.model) }
    var rpm by remember { mutableStateOf(p.rpm.toString()) }
    var rpd by remember { mutableStateOf(p.rpd.toString()) }
    var vision by remember { mutableStateOf(p.vision) }
    val secret = remember { TextFieldState() }
    var agreed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf("") }
    Panel {
        Title(p.name.ifBlank { "New provider" } + if (saved) "  ·  Saved" else "")
        Detail(p.note.ifBlank { "Use an HTTPS chat completions endpoint with a free model. Your host may store, review or train on anything you send." })
        if (p.keyPage.isNotBlank()) TextButton({ context.openSettings(Intent.ACTION_VIEW, p.keyPage) }) {
            Text("Get a " + p.name + " key ↗")
        }
        if (saved) {
            var usage by remember(p) { mutableStateOf("") }
            LaunchedEffect(p, testResult) {
                val quota = context.muk.quota
                val day = when (p.id) {
                    "gemini" -> " (Pacific time)"
                    "router" -> " (UTC)"
                    else -> ""
                }
                while (true) {
                    usage = "Requests today · " + quota.today(p) + day +
                        "\nLast minute · " + quota.inLastMinute(p) + " requests" +
                        "\nCounts on this phone only." +
                        quota.blocked(p, 1)?.let { "\n$it" }.orEmpty()
                    kotlinx.coroutines.delay(5000)
                }
            }
            Detail(usage)
            OutlinedButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    testResult = context.muk.brain.test(p)
                    busy = false
                }
            }) { Text(if (busy) "Working…" else "Test saved key & model") }
            if (testResult.isNotBlank()) Detail(testResult)
        }
        if (!open) {
            Detail(p.model + "  ·  " + p.rpm + "/min  ·  " + p.rpd + "/day")
            FilledTonalButton({ open = true }) { Text(if (saved) "Edit provider" else "Add key") }
        } else {
            if (p.custom) {
                Field(name, "Name") { name = it }
                Field(base, "HTTPS base URL ending in /v1") { base = it }
            }
            OutlinedSecureTextField(state = secret, modifier = Modifier.fillMaxWidth(),
                label = { Text(if (saved) "New key (optional)" else "API key") },
                textObfuscationMode = TextObfuscationMode.Hidden,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Field(model, "Model ID") { model = it }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(rpm, "Per minute", Modifier.weight(1f), true) { rpm = it }
                Field(rpd, "Per day", Modifier.weight(1f), true) { rpd = it }
            }
            Detail("Local limits for this phone. Use the limits shown in your provider console.")
            if (p.id == "gemini") TextButton({
                context.openSettings(Intent.ACTION_VIEW, "https://aistudio.google.com/rate-limit")
            }) { Text("Check project limits ↗") }
            Toggle("Model accepts images", vision) { vision = it }
            Toggle("Free use verified", agreed, if (p.id == "gemini")
                "I meet the age, region and use rules above and have billing off."
                else "This is my own free key and model with no paid usage enabled.") { agreed = it }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            WideButton("Save provider", agreed && !busy && (saved || secret.text.isNotBlank())) {
                val edited = p.copy(name = name.trim(), base = base.trim(), model = model.trim(),
                    rpm = rpm.toIntOrNull() ?: 0, rpd = rpd.toIntOrNull() ?: 0, vision = vision)
                if (!edited.valid()) {
                    error = "Check the URL, model and limits. Edit listed providers in their own section. OpenRouter requires a free model."
                } else {
                    busy = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { store.save(edited, secret.text.toString()) } }
                        busy = false
                        if (result.isSuccess) {
                            secret.clearText()
                            changed()
                        } else error = "Could not store that key. Re-enter the key when changing hosts."
                    }
                }
            }
            if (saved) TextButton({ store.remove(p); changed() }) { Text("Remove key") }
            TextButton({ if (p.custom && !saved) changed() else { secret.clearText(); open = false } }) { Text("Cancel") }
        }
    }
}

@Composable fun Field(value: String, label: String, modifier: Modifier = Modifier,
                     numeric: Boolean = false, onValue: (String) -> Unit) {
    OutlinedTextField(value, onValue, modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text))
}
