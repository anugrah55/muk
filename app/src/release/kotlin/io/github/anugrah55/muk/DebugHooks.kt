package io.github.anugrah55.muk

internal object DebugHooks {
    @androidx.compose.runtime.Composable fun Panel() = Unit
    fun stop() = Unit
    fun connect(service: MukService) = Unit
}
