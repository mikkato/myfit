package ru.myfit.nutrition.llm

import ru.myfit.model.Norms
import ru.myfit.nutrition.KcalFloor
import ru.myfit.nutrition.ProfileInsights

/**
 * Оркестратор чистой формы «план приёма пищи через BYO-LLM» (ТЗ §7.3,
 * независимый от ВкусВилл путь M5-подготовки). Сеть/эндпоинт НЕ здесь:
 * [buildRequest] собирает промпт и json_mode-поля, [ingest] валидирует
 * сырой ответ — транспорт вешает M5-чат (RemoteChatClient/ChatEngine).
 *
 * РПП-гейт (C-11): [MealPlanRequest.kcalFloor] — пол по полу профиля
 * ([KcalFloor.floorKcal]); если остаток дня уже ниже пола, план не
 * предлагается вообще (ниже минимума есть нельзя — предлагаю отказ с
 * замороженной русской строкой [KcalFloor.BELOW_FLOOR_MESSAGE_RU]).
 */
object MealPlanFlow {

    /** Собранный запрос: промпт-пара + json_mode-поля для payload. */
    data class MealPlanRequest(
        val system: String,
        val user: String,
        /** Поля chat-completions payload (response_format/temperature; см. MealPromptBuilder.jsonModeFields). */
        val jsonModeFields: Map<String, Any?>,
        /** Версия шаблона — пишется в аудит (prompt_ver, ТЗ §4.12). */
        val promptVer: String = MealPromptBuilder.PROMPT_VER,
        /** Пол РПП, использованный в промпте (Ж 1200 / М 1500). */
        val kcalFloor: Double,
        /** Остаток ккал дня, переданный модели. */
        val kcalRemaining: Double,
    )

    /**
     * Сборка запроса. [profileSummary] — строка
     * `ProfileInsights.summaryForLlm(...)` (вызывающий получает её сам —
     * здесь чистая строка); [norms] — нормы дня (null → в промпте нет
     * целей/БЖУ, не додумываем); [kcalFloor] — [KcalFloor.floorKcal] по полу
     * профиля; [kcalRemaining] — остаток ккал дня (норма минус факт).
     *
     * Гейт C-11 зеркала MealPlanBudget: пол сравнивается с ДНЕВНОЙ ЦЕЛЬЮ
     * ([Norms.targetKcal]) — остаток дня ниже пола сам по себе нормален
     * (вечер), блокируем только цель ниже безопасного минимума. При
     * заблокированной цели возвращаем запрос с пустым [MealPlanRequest.system]
     * и замороженной русской строкой в [MealPlanRequest.user]; вызывающий
     * обязан показать отказ и НЕ идти в сеть ([isFloorBlocked]).
     */
    fun buildRequest(
        records: List<MealPlanRecord>,
        profileSummary: String,
        norms: Norms?,
        kcalFloor: Double,
        kcalRemaining: Double,
    ): MealPlanRequest {
        if (isTargetBelowFloor(norms, kcalFloor)) {
            return MealPlanRequest(
                system = "",
                user = KcalFloor.BELOW_FLOOR_MESSAGE_RU,
                jsonModeFields = emptyMap(),
                kcalFloor = kcalFloor,
                kcalRemaining = kcalRemaining,
            )
        }
        val system = MealPromptBuilder.systemPrompt(
            records = records,
            targetKcal = norms?.let { it.targetKcal.toInt() },
            proteinG = norms?.let { it.proteinG.toInt() },
            fatG = norms?.let { it.fatG.toInt() },
            carbG = norms?.let { it.carbG.toInt() },
            kcalFloor = kcalFloor,
            kcalRemaining = kcalRemaining,
        )
        val user = MealPromptBuilder.userPrompt(profileSummary, kcalRemaining)
        val fields = MealPromptBuilder.jsonModeFields(
            records = records,
            norms = MealPromptBuilder.JsonNorms(
                targetKcal = norms?.let { it.targetKcal.toInt() },
                proteinG = norms?.let { it.proteinG.toInt() },
                fatG = norms?.let { it.fatG.toInt() },
                carbG = norms?.let { it.carbG.toInt() },
            ),
            kcalFloor = kcalFloor,
            kcalRemaining = kcalRemaining,
        )
        return MealPlanRequest(
            system = system,
            user = user,
            jsonModeFields = fields,
            kcalFloor = kcalFloor,
            kcalRemaining = kcalRemaining,
        )
    }

    /** True — дневная цель ниже безопасного минимума, план не предлагаем (C-11). */
    fun isTargetBelowFloor(norms: Norms?, kcalFloor: Double): Boolean =
        norms != null && norms.targetKcal < kcalFloor

    /** True — запрос заблокирован РПП-полом, в сеть идти нельзя. */
    fun isFloorBlocked(request: MealPlanRequest): Boolean =
        request.system.isEmpty()

    /**
     * Приём сырого ответа модели: полная валидация/гейты
     * ([MealPlanParser.parse]). Как и в [buildRequest], гейт C-11 сравнивает
     * с дневной целью [targetKcal] (null — цель не известна, проверяет только
     * парсер по остатку).
     */
    fun ingest(
        rawAnswer: String,
        records: List<MealPlanRecord>,
        kcalRemaining: Double,
        kcalFloor: Double? = null,
        targetKcal: Double? = null,
    ): MealPlanOutcome {
        if (targetKcal != null && kcalFloor != null && targetKcal < kcalFloor) {
            return MealPlanParser.Reject(KcalFloor.BELOW_FLOOR_MESSAGE_RU)
        }
        return MealPlanParser.parse(rawAnswer, records, kcalRemaining)
    }

    /**
     * Удобный маппинг записей дневника: вызывающий (M5-чат) один раз маппит
     * `FoodEntry`/продукты каталога в [MealPlanRecord] — хелпер держит нумерацию
     * id 1..N стабильной и уникальной (промпт и парсер видят один и тот же
     * список). Профили-сводка — [ProfileInsights.summaryForLlm] на стороне
     * вызывающего (нужен Profile + вес + нормы).
     */
    fun recordsFrom(
        entries: List<Pair<String, ru.myfit.model.Nutriments>>,
    ): List<MealPlanRecord> = entries.mapIndexed { index, (name, nutriments) ->
        MealPlanRecord(
            id = index + 1,
            name = name,
            kcal100g = nutriments.kcal100g,
            protein100g = nutriments.protein100g,
            fat100g = nutriments.fat100g,
            carb100g = nutriments.carb100g,
        )
    }

    /** Профильная сводка для user-промпта (делегат, единая точка правды). */
    fun profileSummary(
        profile: ru.myfit.model.Profile,
        lastWeightKg: Double?,
        norms: Norms?,
    ): String = ProfileInsights.summaryForLlm(profile, lastWeightKg, norms)
}
