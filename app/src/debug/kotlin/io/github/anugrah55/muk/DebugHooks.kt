package io.github.anugrah55.muk

import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

object DebugHooks {
    @androidx.compose.runtime.Composable fun Panel() = DebugPanel.Controls()
    fun stop() = DebugPanel.cancel()

    @OptIn(FlowPreview::class)
    fun connect(service: MukService) {
        Log.i("MukProbe", "service connected")
        service.scope.launch {
            var previous: Int? = null
            service.changes.debounce(100).collect {
                try {
                    val s = service.observer.read().screen
                    if (s.fingerprint != previous && s.app.isNotBlank()) {
                        previous = s.fingerprint
                        Log.d("MukTree", s.app + " " + s.activity + " elements=" + s.elements.size)
                        s.elements.forEach { e -> Log.d("MukTree", e.line()) }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Log.d("MukProbe", e.javaClass.simpleName) }
            }
        }
    }
}
