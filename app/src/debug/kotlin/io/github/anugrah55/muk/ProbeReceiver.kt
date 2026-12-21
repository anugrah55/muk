package io.github.anugrah55.muk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Explicit, shell-only debug probe. Sends no credentials, task or screen content. */
class ProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i("MukProbe", "onDevice=" + SpeechRecognizer.isOnDeviceRecognitionAvailable(context) +
            " default=" + SpeechRecognizer.isRecognitionAvailable(context) +
            " connected=" + (MukService.connected.value != null) +
            " providers=" + context.muk.providers.active().joinToString { it.id } +
            " ready=" + context.muk.prefs.getBoolean("ready", false))
        if (intent.getBooleanExtra("speechInfo", false)) {
            val service = MukService.connected.value ?: return
            if (service.running) return
            service.scope.launch {
                for (language in listOf("en-US", "en-IN")) {
                    val state = SpeechSupport.inspect(service, language)
                    fun english(v: List<String>) = v.filter { it.startsWith("en") }.joinToString(",")
                    Log.i("MukProbe", "English language=$language checked=" + state.checked +
                        " ready=" + english(state.installed) + " offered=" + english(state.offered) +
                        " pending=" + english(state.pending))
                }
            }
            return
        }
        if (intent.getBooleanExtra("latency", false)) {
            val service = MukService.connected.value ?: return
            service.scope.launch {
                // Report numbers only. Never log user requests, text fields, answers or past screen contents.
                context.muk.library.history().take(15).forEach { item ->
                    val values = Regex("""\d+ ms""").findAll(item.timings).map { it.value.dropLast(3) }
                    Log.i("MukProbe", "Latency total=" + item.totalMs + " steps=" + item.steps +
                        " calls=" + item.requests + " status=" + item.status + " ms=" + values.joinToString(","))
                }
            }
            return
        }
        if (intent.getBooleanExtra("embeddedVoice", false)) {
            val service = MukService.connected.value ?: return
            if (!service.running && !service.locked) service.scope.launch { SpeechProbe.reply(service) }
            return
        }
        if (intent.getBooleanExtra("usage", false)) {
            context.muk.providers.active().forEach { provider ->
                Log.i("MukProbe", "Usage " + provider.id + " today=" + context.muk.quota.today(provider))
            }
        }
        intent.getStringExtra("test")?.let { id ->
            val service = MukService.connected.value ?: return
            val provider = context.muk.providers.active().firstOrNull { it.id == id } ?: return
            service.scope.launch {
                val result = context.muk.brain.test(provider)
                Log.i("MukProbe", provider.name + " " + result + " today=" + context.muk.quota.today(provider))
            }
            return
        }
        if (intent.getBooleanExtra("tree", false)) {
            val service = MukService.connected.value ?: return
            service.scope.launch {
                val s = service.observer.read().screen
                Log.i("MukProbe", "screen=" + s.app + " count=" + s.elements.size)
                s.elements.forEach { Log.d("MukProbe", it.line()) }
            }
        }
        if (intent.getBooleanExtra("importFreeKeys", false)) {
            // Shell only. A private FIFO has no disk payload and auto-unlinks after this import.
            val pipe = java.io.File(context.filesDir, "free-key-input")
            if (pipe.exists()) return
            android.system.Os.mkfifo(pipe.path, 384)
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val contents = pipe.bufferedReader().use { reader ->
                        listOf(reader.readLine().orEmpty(), reader.readLine().orEmpty())
                    }
                    Catalog.defaults.take(2).zip(contents).forEach { (provider, key) ->
                        if (key.length in 20..300) context.muk.providers.save(provider, key)
                    }
                    Log.i("MukProbe", "Saved providers=" + context.muk.providers.active().joinToString { it.id })
                } catch (_: Exception) {
                    Log.e("MukProbe", "Key import failed")
                } finally {
                    pipe.delete()
                    pending.finish()
                }
            }
            return
        }
        if (!intent.getBooleanExtra("network", false)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val http = OkHttpClient.Builder().callTimeout(4, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(false).followRedirects(false).build()
                coroutineScope {
                    Catalog.defaults.take(2).forEach { provider ->
                        launch {
                            repeat(2) { index ->
                                val start = SystemClock.elapsedRealtime()
                                val request = Request.Builder().url(provider.base.removeSuffix("/openai") + "/models").get().build()
                                val result = runCatching { http.newCall(request).execute().use { it.code.toString() } }
                                    .getOrElse { it.javaClass.simpleName }
                                Log.i("MukProbe", provider.name + " probe=" + index + " status=" + result +
                                    " elapsedMs=" + (SystemClock.elapsedRealtime() - start))
                            }
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
