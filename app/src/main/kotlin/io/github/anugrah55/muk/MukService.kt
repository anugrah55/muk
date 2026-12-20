package io.github.anugrah55.muk

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

class MukService : AccessibilityService() {
    companion object {
        val connected = MutableStateFlow<MukService?>(null)
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val observer = Observer(this)
    val changes = MutableStateFlow(0L)

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected.value = this
        DebugHooks.connect(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() == packageName) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            observer.windowChanged(event.packageName?.toString().orEmpty(), event.className?.toString().orEmpty())
        }
        changes.value = SystemClock.elapsedRealtimeNanos()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (connected.value === this) connected.value = null
        scope.cancel()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (connected.value === this) connected.value = null
        scope.cancel()
        super.onDestroy()
    }
}
