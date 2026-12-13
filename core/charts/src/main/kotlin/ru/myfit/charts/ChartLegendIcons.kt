package ru.myfit.charts

/**
 * Чистая логика легенды (правка владельца 13.12: легенда графика — таблица
 * с пиктограммами). Маппинг «подпись серии -> глиф пика» держим здесь
 * (чистый Kotlin, хост-тест), Compose-слой только рисует строку таблицы.
 * [fallback] — глиф по умолчанию (linechart), когда подпись не опознана.
 */
object ChartLegendIcons {

    /**
     * Ключи проверяются по вхождению в нижний регистр, порядок = приоритет
     * (специфичные раньше общих: «глубокий + REM» раньше «REM»).
     * Значения — имена глифов реестра MfGlyph (пак ui3_*, core/ui); сюда
     * попадают СТРОКИ-имена, Compose-слой резолвит их в ресурс — ядро
     * остаётся без Android-импортов (доктрина C-2).
     */
    private val rules: List<Pair<List<String>, String>> = listOf(
        listOf("в цели", "цель достигнута") to "target",
        listOf("недобор", "сверх нормы", "перебор") to "battery",
        listOf("ma7", "ema", "скользящ") to "linechart",
        listOf("ккал", "калор") to "flame",
        listOf("норма") to "target",
        listOf("белк") to "steak",
        listOf("жир") to "avocado",
        listOf("углевод") to "bread",
        listOf("глубокий + rem", "глубокий+rem") to "moon",
        listOf("глубокий") to "moon",
        listOf("rem") to "sparkles",
        listOf("лёгкий", "легкий") to "meditate",
        listOf("бодрство") to "timer",
        listOf("длительность", "сон") to "stopwatch",
        listOf("шаг") to "steps",
        listOf("пульс покоя") to "heart",
        listOf("hrv", "вариабельн") to "heartEcg",
        listOf("пульс") to "heartEcg",
        listOf("вес") to "scale",
        listOf("вода") to "drop",
    )

    const val FALLBACK = "linechart"

    /** Имя глифа реестра MfGlyph для подписи легенды; FALLBACK — не опознана. */
    fun glyphName(label: String): String {
        val lower = label.lowercase()
        for ((keys, glyph) in rules) {
            if (keys.any { lower.contains(it) }) return glyph
        }
        return FALLBACK
    }
}
