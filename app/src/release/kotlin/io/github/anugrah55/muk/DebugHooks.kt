package io.github.anugrah55.muk

internal object DebugHooks {
    @androidx.compose.runtime.Composable fun Panel() = Unit
    fun stop() = Unit
    fun error(e: Exception) = Unit
    fun report(report: RunReport) = Unit
    fun stopped(source: String, ms: Long) = Unit
    fun connect(service: MukService) = Unit
}
