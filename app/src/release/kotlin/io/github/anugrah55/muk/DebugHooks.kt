package io.github.anugrah55.muk

internal object DebugHooks {
    val turns: TurnSource? get() = null
    @androidx.compose.runtime.Composable fun Panel() = Unit
    fun stop() = Unit
    fun event(message: String) = Unit
    fun voice(message: String) = Unit
    suspend fun hold(service: MukService, report: RunReport) = false
    fun error(e: Exception) = Unit
    fun report(report: RunReport) = Unit
    fun stopped(source: String, ms: Long) = Unit
    fun connect(service: MukService) = Unit
}
