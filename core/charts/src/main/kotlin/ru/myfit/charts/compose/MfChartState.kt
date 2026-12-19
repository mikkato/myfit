package ru.myfit.charts.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * Состояние графика (CHARTS-DESIGN §2): выбранный тапом день (подсветка +
 * подпись значения). null — нет выбора. [pressedFraction] — доля нажатия для
 * будущей анимации (внутреннее, волной 2).
 */
@Stable
class MfChartState internal constructor() {

    /** День, выбранный тапом (подсветка + подпись значения). null — нет выбора. */
    var selectedDay: String? by mutableStateOf(null)

    /**
     * Выключенные тумблерами легенды серии (правка владельца 19.12): id серий
     * и специальное "goal" — скрытые элементы не участвуют в плане графика.
     */
    var hiddenIds: Set<String> by mutableStateOf(emptySet())

    /** Переключить элемент легенды (серия или "goal"). */
    fun toggle(id: String) {
        hiddenIds = if (id in hiddenIds) hiddenIds - id else hiddenIds + id
    }

    internal var pressedFraction: Float? by mutableStateOf(null)

    companion object {
        /** selectedDay + hiddenIds через Saver (listSaver: слот 0 — день,
         *  слот 1..N — скрытые id). */
        val Saver: Saver<MfChartState, Any> = listSaver(
            save = { listOf(it.selectedDay ?: "") + it.hiddenIds.sorted() },
            restore = { list ->
                MfChartState().apply {
                    selectedDay = list[0].ifEmpty { null }
                    hiddenIds = list.drop(1).toSet()
                }
            },
        )
    }
}

/** rememberSaveable-состояние графика (переживает поворот/восстановление). */
@Composable
fun rememberMfChartState(): MfChartState =
    rememberSaveable(saver = MfChartState.Saver) { MfChartState() }
