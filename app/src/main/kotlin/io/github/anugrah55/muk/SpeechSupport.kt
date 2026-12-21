package io.github.anugrah55.muk

import android.content.Context
import android.content.Intent
import android.os.Build
import android.speech.RecognitionSupport
import android.speech.ModelDownloadListener
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import java.util.Locale
import kotlinx.coroutines.*

data class SpeechSupport(
    val installed: List<String> = emptyList(),
    val offered: List<String> = emptyList(),
    val pending: List<String> = emptyList(),
    val checked: Boolean = false
) {
    companion object {
        fun language(context: Context): String = context.muk.prefs.getString("speechLanguage", null)
            ?.takeIf { it.isNotBlank() } ?: Locale.getDefault().toLanguageTag()

        fun request(language: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)

        suspend fun inspect(context: Context, language: String = language(context)): SpeechSupport {
            if (Build.VERSION.SDK_INT < 33 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
                return SpeechSupport()
            return withContext(Dispatchers.Main.immediate) {
                try { languages(context.applicationContext, language) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { SpeechSupport() }
            }
        }

        /** User-initiated only. Android manages the offline speech pack. */
        @RequiresApi(33)
        suspend fun download(context: Context, language: String, progress: (String) -> Unit): String {
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            val intent = request(language)
            return try {
                if (Build.VERSION.SDK_INT >= 34) monitor(context, recognizer, intent, progress)
                else {
                    recognizer.triggerModelDownload(intent)
                    "Requested. Check again when Android finishes."
                }
            } finally { recognizer.destroy() }
        }

        @RequiresApi(34)
        private suspend fun monitor(context: Context, recognizer: SpeechRecognizer, intent: Intent,
                                    progress: (String) -> Unit): String {
            val result = CompletableDeferred<String>()
            recognizer.triggerModelDownload(intent, context.mainExecutor, object : ModelDownloadListener {
                override fun onSuccess() { result.complete("Installed. Select the language to use it.") }
                override fun onScheduled() { result.complete("Queued by Android. Check again after installation.") }
                override fun onProgress(completedPercent: Int) {
                    if (result.isActive) progress("Downloading · $completedPercent%")
                }
                override fun onError(error: Int) {
                    result.complete("Android couldn’t complete this download ($error). Check the offline speech settings.")
                }
            })
            return withTimeoutOrNull(15 * 60_000L) { result.await() } ?: "Check again when Android finishes."
        }

        @RequiresApi(33)
        private suspend fun languages(context: Context, language: String): SpeechSupport {
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            val response = CompletableDeferred<SpeechSupport>()
            fun tags(values: List<String>) = values.map {
                Locale.forLanguageTag(it.replace('_','-')).toLanguageTag()
            }.filter { it != "und" }.distinct().sorted()
            try {
                recognizer.checkRecognitionSupport(request(language), context.mainExecutor,
                    object : RecognitionSupportCallback {
                        override fun onSupportResult(support: RecognitionSupport) {
                            response.complete(SpeechSupport(tags(support.installedOnDeviceLanguages),
                                tags(support.supportedOnDeviceLanguages), tags(support.pendingOnDeviceLanguages), true))
                        }
                        override fun onError(error: Int) { response.complete(SpeechSupport()) }
                    })
                return withTimeoutOrNull(3500L) { response.await() } ?: SpeechSupport()
            } finally { recognizer.destroy() }
        }
    }
}
