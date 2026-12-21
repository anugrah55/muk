package io.github.anugrah55.muk

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.speech.SpeechRecognizer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

/** Only the visible setup screen can start the microphone. No boot or sticky restart. */
class WakeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var detector: Job? = null
    private var reader: Deferred<Boolean>? = null

    companion object {
        private const val OFF = "wake.off"
        private const val CHANNEL = "wake"
        private const val ID = 917
        val enabled = MutableStateFlow(false)
        val error = MutableStateFlow("")
        private var current: WakeService? = null

        fun supported(context: Context): Boolean =
            context.granted(Manifest.permission.RECORD_AUDIO) &&
                context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

        fun start(context: Context) {
            error.value = ""
            if (!context.muk.foreground || !supported(context) || !context.muk.library.hasWake()) {
                error.value = "Check microphone, notifications and offline speech."
                return
            }
            runCatching { context.startForegroundService(Intent(context,WakeService::class.java)) }
                .onFailure { error.value = "Android couldn’t start the microphone. Reopen .muk and try again." }
        }

        fun disable(context: Context) {
            current?.detector?.cancel()
            context.stopService(Intent(context,WakeService::class.java))
        }

        /** Called on the main thread. Let Android's recognizer own the mic during a task. */
        fun pauseReader(): Job? = current?.reader?.also { it.cancel() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Hey Muk",
            NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val off = PendingIntent.getService(this,ID,Intent(this,WakeService::class.java).setAction(OFF),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_voice)
            .setContentTitle("Hey Muk is on")
            .setContentText("Listens locally while unlocked. Tap to turn off.")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(off).addAction(Notification.Action.Builder(null,"Turn off",off).build()).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == OFF || intent == null) {
            detector?.cancel()
            stopSelf()
            return START_NOT_STICKY
        }
        if (detector?.isActive == true) return START_NOT_STICKY
        try {
            check(supported(this) && muk.foreground)
            startForeground(ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (_: Exception) {
            error.value = "Allow microphone and notifications, then turn on Hey Muk from this page."
            stopSelf()
            return START_NOT_STICKY
        }
        current = this
        enabled.value = true
        detector = scope.launch {
            try {
                val matcher = checkNotNull(muk.library.wake())
                val power = getSystemService(PowerManager::class.java)
                var checkedAt = now()
                while (isActive) {
                    val service = MukService.connected.value ?: break
                    if (!muk.prefs.getBoolean("ready",false)) break
                    if (now()-checkedAt > 5000) {
                        if (!supported(this@WakeService)) break
                        checkedAt = now()
                    }
                    fun available() = power.isInteractive && !service.locked && !muk.foreground &&
                        !service.running && !service.consent.waiting && !service.voice.replying &&
                        !service.pill.editingTask && MukService.connected.value === service
                    if (!available()) { delay(300); continue }
                    var matched = false
                    val mic = async {
                        try {
                            WakeAudio.capture { sample ->
                                if (matcher.accepts(sample)) { matched = true; true } else false
                            }
                            true
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { false }
                    }
                    reader = mic
                    try {
                        while (mic.isActive && available()) delay(100)
                        if (mic.isActive) mic.cancelAndJoin()
                        else if (!mic.isCancelled) check(mic.await())
                    } finally {
                        mic.cancel()
                        reader = null
                    }
                    ensureActive()
                    if (matched && !mic.isCancelled && available()) {
                        DebugHooks.voice("wake matched")
                        service.listen(fromWake = true)
                    }
                    delay(250)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                error.value = "Couldn’t use this microphone. Close other audio apps and try again."
            } finally {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (current === this) {
            current = null
            enabled.value = false
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
