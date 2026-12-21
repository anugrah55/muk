package io.github.anugrah55.muk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64
import android.util.Log

/** Every externally invoked task uses evaluation policy. There is no approve or live-run flag. */
class EvalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val service = MukService.connected.value
        if (service == null || service.locked) {
            Log.w("MukEval", "Unavailable or locked")
            return
        }
        if (intent.getBooleanExtra("stop", false)) { service.stopEvaluation(intent.getStringExtra("ticket")); return }
        if (intent.getBooleanExtra("voiceSequence",false)) {
            SequenceProbe.start(service,intent.getBooleanExtra("alternate",false))
            return
        }
        val text = intent.getStringExtra("task") ?: intent.getStringExtra("encoded")?.let {
            runCatching { String(Base64.decode(it, Base64.URL_SAFE)) }.getOrNull()
        } ?: return
        if (intent.getBooleanExtra("speechFixture", false)) {
            SpeechProbe.run(service, text, intent.getBooleanExtra("decisionOnly", false),
                intent.getBooleanExtra("listenOnly", false), intent.getStringExtra("language"),
                intent.getBooleanExtra("hints", true), intent.getBooleanExtra("segments", false),
                intent.getBooleanExtra("autoEnd", false))
            return
        }
        val vision = intent.getStringExtra("vision")?.takeIf { it in listOf("text", "image", "auto") } ?: "auto"
        Log.i("MukEval", "START eval=true vision=$vision")
        service.begin(RunOptions(text, eval = true, vision = vision,
            previewAlarm = intent.getBooleanExtra("previewAlarm", false),
            cloud = intent.getBooleanExtra("cloud", false),
            fresh = intent.getBooleanExtra("fresh", false),
            memory = !intent.getBooleanExtra("noMemory", false),
            ticket = intent.getStringExtra("ticket")?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{1,24}")) }.orEmpty()))
    }
}
