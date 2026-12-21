package io.github.anugrah55.muk

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable fun NicknamePanel() {
    val library = LocalContext.current.muk.library
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    LaunchedEffect(library) {
        try {
            value = library.voiceNames().text
            ready = true
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { note = "Couldn’t read nicknames on this device." }
    }
    Panel {
        Title("WhatsApp nicknames")
        Detail("One per line. Put the name you say first and the exact name in Contacts second. “Send hi to Sam” will prepare a WhatsApp message for the saved name.")
        OutlinedTextField(value, {
            value = it.take(4800)
            note = ""
        }, modifier = Modifier.fillMaxWidth(), enabled = ready, minLines = 2, maxLines = 5,
            label = { Text("Nickname = saved name") }, placeholder = { Text("Sam = Sam Rao") })
        Detail("Encrypted here. Nicknames help offline speech. The list is never sent to an AI provider. You still confirm the number and message. Clear the list and save to remove it.")
        WideButton("Save nicknames",ready) {
            val parsed = runCatching { VoiceNames.parse(value) }.getOrNull()
            if (parsed == null) note = "Use up to 32 unique nicknames, one pair per line. Leave out numbers and private codes."
            else {
                ready = false
                scope.launch {
                    try {
                        library.saveNames(parsed)
                        value = parsed.text
                        note = if (parsed.empty) "Nicknames cleared." else "Saved on this phone."
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { note = "Couldn’t save nicknames." }
                    finally { ready = true }
                }
            }
        }
        if (note.isNotBlank()) Detail(note)
    }
}
