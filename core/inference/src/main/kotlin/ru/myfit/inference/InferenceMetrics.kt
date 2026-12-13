package ru.myfit.inference

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Метрики последнего обращения к модели (порт InferenceMetrics). Нужны
 * информеру: TTFT (время до первого токена) и PG (скорость генерации,
 * токенов в секунду). Пишутся движком, читаются любым экраном — без обращения к сети.
 */
object InferenceMetrics {

    data class Sample(
        val ttftMs: Long = 0L,
        val tokensPerSecond: Double = 0.0,
        val completionTokens: Int = 0,
        val at: Long = 0L,
    )

    private val _last = MutableStateFlow(Sample())
    val last: StateFlow<Sample> = _last.asStateFlow()

    fun recordTtft(ms: Long) {
        if (ms <= 0) return
        _last.value = _last.value.copy(ttftMs = ms, at = System.currentTimeMillis())
    }

    fun recordGeneration(tokensPerSecond: Double, completionTokens: Int) {
        if (tokensPerSecond < 0) return
        _last.value = _last.value.copy(
            tokensPerSecond = tokensPerSecond,
            completionTokens = completionTokens,
            at = System.currentTimeMillis(),
        )
    }

    fun reset() {
        _last.value = Sample()
    }
}
