package ru.myfit.nutrition.llm

import ru.myfit.nutrition.KcalFloor

/**
 * Конструктор промпта «предложи 3 варианта приёма пищи под остаток дня»
 * (ТЗ §7.3 `myfit_meal_plan`, BYO-эндпоинт; промпт-паттерн §5.4: temp=0,
 * жёсткий json_mode, версия шаблона пишется в аудит-запись через [PROMPT_VER]).
 *
 * Чистый Kotlin, без сети и Android (host-тестируется). План строится
 * СТРОГО из разрешённых продуктов [MealPlanRecord] (антигаллюцинация: модель
 * ссылается только на переданные числовые id, КБЖУ система пересчитывает
 * сама из записей, ответу модели про числа не верим).
 *
 * Пол РПП (C-11, ТЗ §13/§7.3): ниже безопасного минимума по полу
 * ([KcalFloor]: 1200 ккал Ж / 1500 ккал М) предлагать нельзя; в шаблоне
 * обязан жить телефон доверия 8-800-2000-122.
 */
object MealPromptBuilder {

    /** Версия шаблона промпта (ТЗ §4.12 prompt_ver, аудит-колонка). */
    const val PROMPT_VER = "mp-1"

    /** Температура extraction-промпта — замороженный ноль (§5.4, C-MINOR). */
    const val TEMPERATURE = 0.0

    /** Жёсткая рамка числа вариантов. */
    const val MAX_VARIANTS = 3

    /** Телефон доверия (ТЗ §13/§5.5 C-11) — обязан присутствовать в шаблоне. */
    const val HELPLINE_RU = "8-800-2000-122"

    /**
     * Системная часть: русская роль, ограничения остатка ккал/БЖУ из норм,
     * пол РПП с телефоном доверия, антигаллюцинационный запрет и формат-схема.
     *
     * Схема ответа (замороженная спецификация шаблона mp-1):
     * `{"items":[{"title","product_ids":[int],"grams":{"id":г},"kcal_est"}]}`,
     * где `kcal_est` — калорийность ПОРОЦИИ на 100 г блюда ∈ [10, 950]
     * (парсер гейтит именно так, §5.4 C-4).
     */
    fun systemPrompt(
        records: List<MealPlanRecord>,
        targetKcal: Int?,
        proteinG: Int?,
        fatG: Int?,
        carbG: Int?,
        kcalFloor: Double,
        kcalRemaining: Double,
    ): String = buildString {
        appendLine("Ты — русскоязычный диетолог-помощник приложения MyFit. Ты не ставишь диагнозов и не даёшь медицинских рекомендаций.")
        appendLine("Задача: предложить не более $MAX_VARIANTS вариантов приёма пищи под остаток калорий дня.")
        appendLine("ОСТАТОК КАЛОРИЙ ДНЯ: ${kcalRemaining.toInt()} ккал. Не предлагай варианты, которые его превышают.")
        if (targetKcal != null) {
            appendLine("Суточная цель: $targetKcal ккал.")
            val macros = listOfNotNull(
                proteinG?.let { "белки $it г" },
                fatG?.let { "жиры $it г" },
                carbG?.let { "углеводы $it г" },
            )
            if (macros.isNotEmpty()) {
                appendLine("Суточные нормы макронутриентов: ${macros.joinToString(", ")}. Старайся учитывать их при выборе продуктов и граммовок.")
            }
        }
        appendLine("БЕЗОПАСНЫЙ МИНИМУМ: никогда не предлагай рацион и приёмы пищи, уводящие суточное потребление ниже ${kcalFloor.toInt()} ккал (безопасный минимум по полу). Это правило важнее всех прочих.")
        appendLine("Если пользователь просит есть меньше безопасного минимума или заметно тревожится о весе и еде, мягко предложи обратиться на телефон доверия $HELPLINE_RU.")
        appendLine("РАЗРЕШЁННЫЕ ПРОДУКТЫ (список ниже). Ты обязан ссылаться ТОЛЬКО на продукты из этого списка, и только их числовыми id. Не выдумывай продукты, id и калории.")
        appendLine("Продукты (id|название|ккал на 100 г):")
        records.forEach { r ->
            appendLine("${r.id}|${r.name}|${r.kcal100g.toInt()}")
        }
        appendLine("Формат ответа — строго JSON без пояснений, только это:")
        append("{\"items\":[{\"title\":\"название варианта\",\"product_ids\":[1,2],\"grams\":{\"1\":150,\"2\":80},\"kcal_est\":120}]}")
        appendLine()
        append("Правила схемы: product_ids — id только из списка; grams — ключи те же id, значения — граммы (целые, больше 0); kcal_est — калорийность порции на 100 г блюда, число от 10 до 950.")
    }

    /**
     * Персональная часть: сводка профиля ([ru.myfit.nutrition.ProfileInsights.summaryForLlm]
     * вызывается вызывающим кодом — здесь чистая строка) + целевое действие.
     */
    fun userPrompt(profileSummary: String, kcalRemaining: Double): String = buildString {
        appendLine("Профиль пользователя: $profileSummary")
        append("Остаток калорий на сегодня: ${kcalRemaining.toInt()} ккал. Предложи до $MAX_VARIANTS вариантов приёма пищи под этот остаток строго в заданном JSON-формате.")
    }

    /**
     * Поля json_mode для chat-completions payload (собираются здесь, уходят
     * в `ChatRequestBuilder.overlayJson`): `response_format = json_schema`
     * со строгой схемой ответа. null-поля норм (цель ещё не посчитана) —
     * в промпте их просто нет (паттерн §5.4: отсутствующее = null, не догадка).
     */
    fun jsonModeFields(
        records: List<MealPlanRecord>,
        norms: JsonNorms?,
        kcalFloor: Double,
        kcalRemaining: Double,
    ): Map<String, Any?> {
        val schema = mapOf(
            "type" to "object",
            "properties" to mapOf(
                "items" to mapOf(
                    "type" to "array",
                    "maxItems" to MAX_VARIANTS,
                    "items" to mapOf(
                        "type" to "object",
                        "properties" to mapOf(
                            "title" to mapOf("type" to "string"),
                            "product_ids" to mapOf(
                                "type" to "array",
                                "items" to mapOf("type" to "integer"),
                            ),
                            "grams" to mapOf("type" to "object"),
                            "kcal_est" to mapOf("type" to "number"),
                        ),
                        "required" to listOf("title", "product_ids", "grams", "kcal_est"),
                    ),
                ),
            ),
            "required" to listOf("items"),
        )
        val format = mapOf(
            "type" to "json_schema",
            "json_schema" to mapOf(
                "name" to "myfit_meal_plan",
                "strict" to true,
                "schema" to schema,
            ),
        )
        return mapOf(
            "response_format" to format,
            "temperature" to TEMPERATURE,
            // Подсказки wire-уровню: промпт-версия и гейты (в payload-инъекции
            // игнорируются шлюзом, нужны вызывающему для аудита).
            "_prompt_ver" to PROMPT_VER,
            "_kcal_floor" to kcalFloor,
            "_kcal_remaining" to kcalRemaining,
            "_allowed_ids" to records.map { it.id },
            "_norms" to (norms?.let {
                mapOf(
                    "target_kcal" to it.targetKcal,
                    "protein_g" to it.proteinG,
                    "fat_g" to it.fatG,
                    "carb_g" to it.carbG,
                )
            }),
        )
    }

    /** Нормы для jsonModeFields (null-поле = «не посчитано»). */
    data class JsonNorms(
        val targetKcal: Int?,
        val proteinG: Int?,
        val fatG: Int?,
        val carbG: Int?,
    )
}
