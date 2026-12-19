package ru.myfit

import ru.myfit.aichat.ChatToolSource
import ru.myfit.data.ProfileRepository
import ru.myfit.data.TrendRepository
import ru.myfit.model.DayBoundary
import ru.myfit.model.FoodEntry
import ru.myfit.model.MealType
import ru.myfit.nutrition.DiaryRepository
import ru.myfit.nutrition.SqlGateway
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeParseException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Реестр инструментов ассистента (ТЗ §7.3): myfit-поверхности, доступные
 * модели через OpenAI function-calling — дневник, нормы, шаги, каталог,
 * рецепты ВкусВилла под остаток ккал дня (§6.3).
 *
 * Стыковка (AppContainer, волна родителя):
 * ```
 * val toolRegistry by lazy {
 *     MyFitToolRegistry(
 *         diary = diaryRepository,
 *         profiles = profileRepository,
 *         trends = trendRepository,
 *         gateway = nutritionSqlGateway(),
 *         // Рецепт-мост §6.3: vkusvill_recipes через VvCatalog; null или
 *         // пустой tools_cache сервера ВкусВилла → tool отвечает «недоступно».
 *         recipes = { query, _ ->
 *             when (val out = vvCatalog.recipes(query)) {
 *                 is ru.myfit.catalog.vv.VvResult.Ok ->
 *                     ru.myfit.jsonArrayOfRecipes(out.value) // своя сериализация или строка
 *                 is ru.myfit.catalog.vv.VvResult.Fail ->
 *                     error(out.error.message)
 *             }
 *         },
 *     )
 * }
 * ```
 * `ChatScreen(engine = ..., toolSource = toolRegistry,
 * onConfirmWrite = toolRegistry::commit)` — контракт подтверждения ниже.
 *
 * ПОДТВЕРЖДЕНИЕ ЗАПИСИ ([requiresConfirmation]): [execute] для `mf_diary_add`
 * НЕ пишет в БД, а возвращает черновик `{"status":"pending_confirmation",
 * "draft":{...}}`; запись делает [commit] после тапа «Подтвердить» в карточке
 * ChatScreen (колбэк onConfirmWrite). [commit] возвращает
 * `{"status":"recorded","id":...}` или `{"status":"error","note":"русский"}`.
 *
 * Диспетчер плоский и без Android: всё через репозитории-параметры
 * (SqlGateway-паттерн), host-тесты гоняют на фейках. org.json — только в
 * [definitions] (рантайм Android); разбор аргументов — мини-парсер [JsonLite],
 * чтобы диспетчер тестировался на JVM без android.jar-заглушек org.json.
 *
 * @param gateway nutrition-SqlGateway контейнера — поиск по каталогу идёт
 *        напрямую по user_products/products: у `CatalogRepository.searchLocal`
 *        SELECT задевает колонку user_products.image_url, которой нет в схеме
 *        V01 (латентный баг чужого модуля; здесь тот же каскад «свои → срез
 *        OFF» без неё).
 * @param recipes мост `vkusvill_recipes` (строка JSON-результата наружу);
 *        null — инструмент отвечает graceful «недоступно» (ТЗ §6.3).
 * @param today ключ «сегодня» (сутки 04:00, DayBoundary) — инъекция для тестов.
 */
class MyFitToolRegistry(
    private val diary: DiaryRepository,
    private val profiles: ProfileRepository,
    private val trends: TrendRepository,
    private val gateway: SqlGateway,
    private val recipes: (suspend (query: String, kcalRemaining: Int) -> String)? = null,
    // Правка владельца 19.12: ассистент читает данные здоровья из БД программы
    // (включая импорт/облако Huawei Health — те же таблицы). null — не
    // подключено (инструмент честно вернёт unavailable).
    private val sleep: ru.myfit.data.SleepRepository? = null,
    private val weight: ru.myfit.data.WeightRepository? = null,
    private val vitals: ru.myfit.data.VitalsRepository? = null,
    private val today: () -> String = { DayBoundary.dayKeyString(LocalDateTime.now()) },
) : ChatToolSource {

    override fun requiresConfirmation(name: String): Boolean = name == TOOL_DIARY_ADD

    /** OpenAI function-calling описания (array `tools`). Android-runtime org.json. */
    override fun definitions(): JSONArray = JSONArray().apply {
        put(function(TOOL_DIARY_DAY,
            "Читать дневник питания за день: итог КБЖУ, список приёмов, остаток до нормы.",
            props(
                "day" to stringProp("дата 'YYYY-MM-DD'; пусто — сегодня"),
            )))
        put(function(TOOL_DIARY_ADD,
            "Подготовить запись приёма пищи в дневник (требует подтверждения пользователя; " +
                "сама запись выполняется только после подтверждения).",
            props(
                "product_name" to stringProp("название продукта"),
                "grams" to numberProp("вес порции в граммах, > 0"),
                "kcal_100g" to numberProp("ккал на 100 г"),
                "protein_100g" to numberProp("белок г/100 г, необязательно"),
                "fat_100g" to numberProp("жир г/100 г, необязательно"),
                "carb_100g" to numberProp("углеводы г/100 г, необязательно"),
                "meal" to enumProp("приём пищи", MEAL_KEYS),
                "day" to stringProp("дата 'YYYY-MM-DD'; пусто — сегодня"),
                "product_ref" to stringProp("ссылка товара (usr:<id> или off:<gtin>), если известна"),
            ),
            required = listOf("product_name", "grams", "kcal_100g"),
        ))
        put(function(TOOL_NORMS,
            "Норма КБЖУ на день из norms_daily: target_kcal, белки/жиры/углеводы, BMR.",
            props("day" to stringProp("дата 'YYYY-MM-DD'; пусто — сегодня"))))
        put(function(TOOL_STEPS,
            "Шаги за последние дни (steps_daily): суточные значения, сумма, среднее.",
            props("days" to numberProp("сколько последних дней, 1..30, по умолчанию 7"))))
        put(function(TOOL_PRODUCT_SEARCH,
            "Поиск товара в локальном каталоге (свои товары и офлайн-срез OFF): " +
                "название, бренд, КБЖУ на 100 г, product_ref.",
            props(
                "query" to stringProp("текст поиска"),
                "limit" to numberProp("максимум результатов, 1..24, по умолчанию 10"),
            ),
            required = listOf("query"),
        ))
        put(function(TOOL_SLEEP,
            "Сон за последние дни (sleep_daily, включая Huawei Health): длительность, " +
                "фазы (глубокий/лёгкий/REM/бодрство), отбой и подъём, источник данных.",
            props(
                "days" to numberProp("сколько последних дней, 1..30, по умолчанию 7"),
            )))
        put(function(TOOL_WEIGHT,
            "Вес (weight_log, включая Huawei Health): последний замер, цель по весу, " +
                "динамика за период, средний темп изменения.",
            props(
                "days" to numberProp("сколько последних дней истории, 1..365, по умолчанию 30"),
            )))
        put(function(TOOL_VITALS,
            "Витальные за дни (vitals_daily, включая Huawei Health): пульс покоя, HRV, " +
                "SpO2, процент жира, VO2max.",
            props(
                "days" to numberProp("сколько последних дней, 1..90, по умолчанию 14"),
            )))
        put(function(TOOL_DIARY_RANGE,
            "Дневник питания за период with по to_day: КБЖУ по дням, суммы, сравнение с нормой ккал.",
            props(
                "from_day" to stringProp("дата 'YYYY-MM-DD' начала"),
                "to_day" to stringProp("дата 'YYYY-MM-DD' конца; пусто — сегодня"),
            ),
            required = listOf("from_day"),
        ))
        put(function(TOOL_RECIPE_REMAINING,
            "Подобрать рецепты ВкусВилла под остаток ккал дня (vkusvill_recipes). " +
                "Если сервис недоступен — вернёт status unavailable.",
            props(
                "query" to stringProp("пожелание к рецепту (например «курица с гречкой»), необязательно"),
                "kcal_remaining" to numberProp("остаток ккал; пусто — посчитать по дневнику и норме"),
            )))
    }

    /** Диспетчер вызовов: имя + аргументы JSON → строка-результат JSON. */
    override suspend fun execute(name: String, argsJson: String): String =
        try {
            val args = JsonLite.parseObject(argsJson.ifBlank { "{}" })
                ?: return errorJson("Аргументы вызова испорчены — повтори запрос.")
            when (name) {
                TOOL_DIARY_DAY -> diaryDay(args)
                TOOL_DIARY_ADD -> diaryAddDraft(args)
                TOOL_NORMS -> norms(args)
                TOOL_STEPS -> steps(args)
                TOOL_PRODUCT_SEARCH -> productSearch(args)
                TOOL_SLEEP -> sleepTool(args)
                TOOL_WEIGHT -> weightTool(args)
                TOOL_VITALS -> vitalsTool(args)
                TOOL_DIARY_RANGE -> diaryRangeTool(args)
                TOOL_RECIPE_REMAINING -> recipeRemaining(args)
                else -> errorJson("Инструмент «$name» неизвестен.")
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            errorJson("Инструмент «$name» не смог ответить: ${error.message ?: "ошибка данных"}")
        }

    /**
     * Итоговое подтверждение черновика mf_diary_add (кнопка «Подтвердить»):
     * проверяет статус черновика, пишет FoodEntry в дневник. Только этот
     * метод выполняет запись; [execute] — нет (ТЗ §7).
     */
    fun commit(pendingJson: String): String =
        try {
            val pending = JsonLite.parseObject(pendingJson)
            if (pending == null ||
                pending["status"] != "pending_confirmation" ||
                pending["tool"] != TOOL_DIARY_ADD
            ) {
                return errorJson("Черновик записи повреждён — подтверждение не принято.")
            }
            val draft = pending["draft"] as? Map<*, *>
                ?: return errorJson("Черновик записи повреждён — подтверждение не принято.")
            val entry = draftEntry(draft)
                ?: return errorJson("В черновике не хватает данных записи.")
            val id = diary.add(entry)
            jsonOf(
                "status" to JsonLite.str("recorded"),
                "id" to id,
                "note" to JsonLite.str(
                    "Записано: ${entry.productName}, ${num(entry.grams)} г " +
                        "(${num(entry.kcal)} ккал).",
                ),
            )
        } catch (error: Throwable) {
            errorJson("Запись не выполнена: ${error.message ?: "ошибка данных"}")
        }

    // ── инструменты ───────────────────────────────────────────────────────────

    private fun diaryDay(args: Map<String, Any?>): String {
        val day = dayArg(args) ?: return errorJson(BAD_DAY)
        val totals = diary.dayTotals(day)
        val norms = profiles.loadNorms(day)
        val entries = diary.entriesForDay(day).take(MAX_ENTRIES_IN_ANSWER)
        val remaining = norms?.let { it.targetKcal - totals.kcal }
        return jsonOf(
            "day" to JsonLite.str(day),
            "kcal" to num(totals.kcal),
            "protein_g" to num(totals.proteinG),
            "fat_g" to num(totals.fatG),
            "carb_g" to num(totals.carbG),
            "target_kcal" to if (norms != null) num(norms.targetKcal) else JsonLite.raw("null"),
            "remaining_kcal" to if (remaining != null) num(remaining) else JsonLite.raw("null"),
            "note" to JsonLite.str(
                if (norms == null) "Норма на этот день не рассчитана — остаток неизвестен."
                else if (remaining!! >= 0) "До конца нормы остаётся ${num(remaining)} ккал."
                else "Норма превышена на ${num(-remaining)} ккал.",
            ),
            "entries" to JsonLite.arr(entries.map { entry ->
                jsonOf(
                    "meal" to JsonLite.str(entry.mealType.labelRu),
                    "product" to JsonLite.str(entry.productName),
                    "grams" to num(entry.grams),
                    "kcal" to num(entry.kcal),
                )
            }),
        )
    }

    /** Черновик mf_diary_add: БЕЗ записи в БД (подтверждение делает commit). */
    private fun diaryAddDraft(args: Map<String, Any?>): String {
        val name = (args["product_name"] as? String)?.trim().orEmpty()
        if (name.isEmpty()) return errorJson("Нужно название продукта.")
        val grams = (args["grams"] as? Number)?.toDouble()
            ?: return errorJson("Нужен вес порции в граммах.")
        if (grams <= 0 || grams > MAX_GRAMS) return errorJson("Вес порции вне разумных пределов.")
        val kcal100 = (args["kcal_100g"] as? Number)?.toDouble()
            ?: return errorJson("Нужна калорийность на 100 г (kcal_100g).")
        if (kcal100 < 0 || kcal100 > 950) return errorJson("Калорийность вне разумных пределов.")
        val day = dayArg(args) ?: return errorJson(BAD_DAY)
        val meal = (args["meal"] as? String)?.let { MealType.fromKey(it) } ?: MealType.SNACK
        val protein100 = (args["protein_100g"] as? Number)?.toDouble() ?: 0.0
        val fat100 = (args["fat_100g"] as? Number)?.toDouble() ?: 0.0
        val carb100 = (args["carb_100g"] as? Number)?.toDouble() ?: 0.0
        val factor = grams / 100.0
        val draft = jsonOf(
            "day" to JsonLite.str(day),
            "meal" to JsonLite.str(meal.dbKey),
            "product_name" to JsonLite.str(name),
            "product_ref" to JsonLite.str(
                (args["product_ref"] as? String)?.takeIf { it.isNotBlank() } ?: "dump:$name",
            ),
            "grams" to num(grams),
            "kcal_100g" to num(kcal100),
            "kcal" to num(kcal100 * factor),
            "protein_g" to num(protein100 * factor),
            "fat_g" to num(fat100 * factor),
            "carb_g" to num(carb100 * factor),
        )
        return jsonOf(
            "status" to JsonLite.str("pending_confirmation"),
            "tool" to JsonLite.str(TOOL_DIARY_ADD),
            "draft" to JsonLite.raw(draft),
            "note" to JsonLite.str(
                "Черновик готов. Приложение попросит пользователя подтвердить " +
                    "запись; пока не подтверждено — в дневнике ничего нет.",
            ),
        )
    }

    private fun norms(args: Map<String, Any?>): String {
        val day = dayArg(args) ?: return errorJson(BAD_DAY)
        val norms = profiles.loadNorms(day) ?: return jsonOf(
            "status" to JsonLite.str("not_found"),
            "day" to JsonLite.str(day),
            "note" to JsonLite.str("Норма на $day не рассчитана. Заполни профиль в Настройках."),
        )
        return jsonOf(
            "day" to JsonLite.str(day),
            "target_kcal" to num(norms.targetKcal),
            "protein_g" to num(norms.proteinG),
            "fat_g" to num(norms.fatG),
            "carb_g" to num(norms.carbG),
            "bmr" to num(norms.bmr),
            "kfa" to num(norms.kfa),
        )
    }

    private fun steps(args: Map<String, Any?>): String {
        val days = ((args["days"] as? Number)?.toInt() ?: DEFAULT_STEP_DAYS).coerceIn(1, MAX_STEP_DAYS)
        val todayKey = dayOrNull(today()) ?: return errorJson(BAD_DAY)
        val fromKey = todayKey.minusDays((days - 1).toLong()).toString()
        val rows = trends.stepsRange(fromKey, todayKey.toString())
        val total = rows.sumOf { it.steps }
        val average = if (rows.isEmpty()) 0 else total / rows.size
        return jsonOf(
            "from" to JsonLite.str(fromKey),
            "to" to JsonLite.str(todayKey.toString()),
            "total_steps" to total,
            "average_steps" to average,
            "note" to JsonLite.str(
                if (rows.isEmpty()) "Шагов за период нет."
                else "Шагов всего $total, в среднем $average в день (${rows.size} дн. с данными).",
            ),
            "days" to JsonLite.arr(rows.takeLast(MAX_ENTRIES_IN_ANSWER).map { row ->
                jsonOf(
                    "day" to JsonLite.str(row.day),
                    "steps" to row.steps,
                    "source" to JsonLite.str(row.source),
                )
            }),
        )
    }

    /** Окно «последние N дней» с корректным зажимом. */
    private fun recentWindow(days: Int, maxDays: Int, defaultDays: Int): Pair<String, String>? {
        val d = (if (days <= 0) defaultDays else days).coerceIn(1, maxDays)
        val todayKey = dayOrNull(today()) ?: return null
        return todayKey.minusDays((d - 1).toLong()).toString() to todayKey.toString()
    }

    private fun unavailable(what: String): String = jsonOf(
        "status" to JsonLite.str("unavailable"),
        "note" to JsonLite.str("Данные $what не подключены — импортируйте архив " +
            "Huawei Health или включите синхронизацию здоровья."),
    )

    private fun sleepTool(args: Map<String, Any?>): String {
        val repo = sleep ?: return unavailable("сна")
        val (fromKey, toKey) = recentWindow(
            (args["days"] as? Number)?.toInt() ?: -1, MAX_HEALTH_DAYS, DEFAULT_HEALTH_DAYS,
        ) ?: return errorJson(BAD_DAY)
        val rows = repo.range(fromKey, toKey)
        val avg = if (rows.isEmpty()) 0 else rows.sumOf { it.durationMin } / rows.size
        return jsonOf(
            "from" to JsonLite.str(fromKey),
            "to" to JsonLite.str(toKey),
            "average_duration_min" to avg,
            "note" to JsonLite.str(
                if (rows.isEmpty()) "Данных о сне за период нет."
                else "Средняя длительность ${avg / 60} ч ${avg % 60} мин (${rows.size} дн. с данными).",
            ),
            "days" to JsonLite.arr(rows.takeLast(MAX_ENTRIES_IN_ANSWER).map { row ->
                jsonOf(
                    "day" to JsonLite.str(row.day),
                    "duration_min" to row.durationMin,
                    "deep_min" to (row.deepMin?.let { "$it" } ?: "null"),
                    "light_min" to (row.lightMin?.let { "$it" } ?: "null"),
                    "rem_min" to (row.remMin?.let { "$it" } ?: "null"),
                    "awake_min" to (row.awakeMin?.let { "$it" } ?: "null"),
                    "bed_time" to (row.bedTime?.let { JsonLite.str(it) } ?: "null"),
                    "wake_time" to (row.wakeTime?.let { JsonLite.str(it) } ?: "null"),
                    "source" to JsonLite.str(row.source),
                )
            }),
        )
    }

    private fun weightTool(args: Map<String, Any?>): String {
        val repo = weight ?: return unavailable("веса")
        val days = ((args["days"] as? Number)?.toInt() ?: DEFAULT_WEIGHT_DAYS).coerceIn(1, MAX_WEIGHT_DAYS)
        val todayKey = dayOrNull(today()) ?: return errorJson(BAD_DAY)
        val fromKey = todayKey.minusDays((days - 1).toLong()).toString()
        val rows = repo.all().filter { it.day >= fromKey && it.day <= todayKey.toString() }
        val latest = repo.latest()
        val goal = repo.goalWeightKg()
        val delta = if (rows.size >= 2) rows.last().weightKg - rows.first().weightKg else null
        return jsonOf(
            "latest_kg" to (latest?.let { num(it.weightKg) } ?: "null"),
            "latest_day" to (latest?.let { JsonLite.str(it.day) } ?: "null"),
            "goal_kg" to (goal?.let { num(it) } ?: "null"),
            "period_delta_kg" to (delta?.let { num(it) } ?: "null"),
            "note" to JsonLite.str(
                if (latest == null) "Записей о весе нет."
                else "Последний замер ${num(latest.weightKg)} кг (${latest.day})" +
                    (goal?.let { ", цель ${num(it)} кг" } ?: "") +
                    (delta?.let { ", за период ${if (it > 0) "+" else ""}${num(it)} кг" } ?: "") +
                    ".",
            ),
            "days" to JsonLite.arr(rows.takeLast(MAX_ENTRIES_IN_ANSWER).map { row ->
                jsonOf(
                    "day" to JsonLite.str(row.day),
                    "weight_kg" to num(row.weightKg),
                    "source" to JsonLite.str(row.source),
                )
            }),
        )
    }

    private fun vitalsTool(args: Map<String, Any?>): String {
        val repo = vitals ?: return unavailable("витальных метрик")
        val (fromKey, toKey) = recentWindow(
            (args["days"] as? Number)?.toInt() ?: -1, MAX_HEALTH_DAYS, DEFAULT_VITALS_DAYS,
        ) ?: return errorJson(BAD_DAY)
        val rows = repo.range(fromKey, toKey)
        return jsonOf(
            "from" to JsonLite.str(fromKey),
            "to" to JsonLite.str(toKey),
            "note" to JsonLite.str(
                if (rows.isEmpty()) "Витальных метрик за период нет."
                else "Метрик за период: ${rows.size} дн.",
            ),
            "days" to JsonLite.arr(rows.takeLast(MAX_ENTRIES_IN_ANSWER).map { row ->
                jsonOf(
                    "day" to JsonLite.str(row.day),
                    "resting_hr" to (row.restingHr?.let { "$it" } ?: "null"),
                    "hrv_ms" to (row.hrvMs?.let { num(it) } ?: "null"),
                    "spo2_avg" to (row.spo2Avg?.let { num(it) } ?: "null"),
                    "body_fat_pct" to (row.bodyFatPct?.let { num(it) } ?: "null"),
                    "vo2max" to (row.vo2Max?.let { num(it) } ?: "null"),
                    "source" to JsonLite.str(row.source),
                )
            }),
        )
    }

    private fun diaryRangeTool(args: Map<String, Any?>): String {
        val fromKey = dayOrNull((args["from_day"] as? String).orEmpty())
            ?: return errorJson("Нужна дата начала from_day 'YYYY-MM-DD'.")
        val toKey = (args["to_day"] as? String)?.trim().takeUnless { it.isNullOrEmpty() }
            ?.let { dayOrNull(it) } ?: dayOrNull(today()) ?: return errorJson(BAD_DAY)
        if (toKey < fromKey) return errorJson("Дата конца раньше даты начала.")
        val rows = trends.nutritionRange(fromKey.toString(), toKey.toString())
        val norms = trends.normTargetsRange(fromKey.toString(), toKey.toString())
        val totalKcal = rows.sumOf { it.kcal }
        val overDays = rows.count { row ->
            val norm = norms[row.day]
            norm != null && row.kcal > norm
        }
        return jsonOf(
            "from" to JsonLite.str(fromKey.toString()),
            "to" to JsonLite.str(toKey.toString()),
            "total_kcal" to num(totalKcal),
            "days_with_entries" to rows.size,
            "days_over_norm" to overDays,
            "note" to JsonLite.str(
                if (rows.isEmpty()) "Записей дневника за период нет."
                else "Всего ${num(totalKcal)} ккал за ${rows.size} дн. с записями; " +
                    "норма превышена в ${overDays} дн.",
            ),
            "days" to JsonLite.arr(rows.takeLast(MAX_ENTRIES_IN_ANSWER).map { row ->
                jsonOf(
                    "day" to JsonLite.str(row.day),
                    "kcal" to num(row.kcal),
                    "protein_g" to num(row.proteinG),
                    "fat_g" to num(row.fatG),
                    "carb_g" to num(row.carbG),
                    "norm_kcal" to (norms[row.day]?.let { num(it) } ?: "null"),
                )
            }),
        )
    }

    private fun productSearch(args: Map<String, Any?>): String {
        val query = (args["query"] as? String)?.trim().orEmpty()
        if (query.isEmpty()) return errorJson("Нужен текст поиска.")
        val limit = ((args["limit"] as? Number)?.toInt() ?: DEFAULT_SEARCH_LIMIT).coerceIn(1, 24)
        val clean = query.replace("%", "").replace("_", "")
        // LIKE в SQLite регистронезависим только для ASCII («творог» не ловит
        // «Творог») — канон UserProductsRepository.list: регистра-варианты как
        // SQL-предфильтр + точный contains(ignoreCase) в Kotlin.
        val patterns = listOf(
            clean.lowercase(),
            clean.replaceFirstChar { it.uppercaseChar() },
            clean.uppercase(),
        ).map { "%$it%" }.distinct()
        val where = patterns.joinToString(" OR ") { "name LIKE ?" }
        val filter: (String) -> Boolean = { it.contains(clean, ignoreCase = true) }
        // Каскад как в CatalogRepository.searchLocal: сначала «свои» товары.
        val userRows = gateway.query(
            """
            SELECT id, name, brand, kcal_100g, protein_100g, fat_100g, carb_100g
            FROM user_products WHERE $where
            ORDER BY name COLLATE NOCASE LIMIT ?
            """.trimIndent(),
            patterns + listOf(limit * VARIANTS_SLACK),
        ).filter { filter(it[1] as String) }
            .take(limit)
            .map { row ->
            jsonOf(
                "name" to JsonLite.str(row[1] as String),
                "brand" to ((row[2] as String?)?.let { JsonLite.str(it) } ?: JsonLite.raw("null")),
                "kcal_100g" to num((row[3] as Number).toDouble()),
                "protein_100g" to num((row[4] as Number?)?.toDouble() ?: 0.0),
                "fat_100g" to num((row[5] as Number?)?.toDouble() ?: 0.0),
                "carb_100g" to num((row[6] as Number?)?.toDouble() ?: 0.0),
                // product_ref для food_entries (ТЗ §4.2/§4.3): usr:<id>.
                "product_ref" to JsonLite.str("usr:${(row[0] as Number).toLong()}"),
            )
        }
        val remaining = (limit - userRows.size).coerceAtLeast(0)
        val catalogRows = if (remaining == 0) emptyList() else gateway.query(
            """
            SELECT source, gtin, name, brand, kcal_100g, protein_100g, fat_100g, carb_100g
            FROM products WHERE $where
            ORDER BY name COLLATE NOCASE LIMIT ?
            """.trimIndent(),
            patterns + listOf(remaining * VARIANTS_SLACK),
        ).filter { filter(it[2] as String) }
            .take(remaining)
            .map { row ->
            val source = row[0] as String
            val gtin = row[1] as String?
            val name = row[2] as String
            jsonOf(
                "name" to JsonLite.str(name),
                "brand" to ((row[3] as String?)?.let { JsonLite.str(it) } ?: JsonLite.raw("null")),
                "kcal_100g" to num((row[4] as Number).toDouble()),
                "protein_100g" to num((row[5] as Number?)?.toDouble() ?: 0.0),
                "fat_100g" to num((row[6] as Number?)?.toDouble() ?: 0.0),
                "carb_100g" to num((row[7] as Number?)?.toDouble() ?: 0.0),
                "product_ref" to JsonLite.str(
                    gtin?.let { "$source:$it" } ?: "dump:$name",
                ),
            )
        }
        val hits = userRows + catalogRows
        if (hits.isEmpty()) return jsonOf(
            "status" to JsonLite.str("not_found"),
            "query" to JsonLite.str(query),
            "note" to JsonLite.str("В локальном каталоге ничего не нашлось."),
        )
        return jsonOf(
            "query" to JsonLite.str(query),
            "found" to hits.size,
            "products" to JsonLite.arr(hits),
        )
    }

    private suspend fun recipeRemaining(args: Map<String, Any?>): String {
        val bridge = recipes ?: return jsonOf(
            "status" to JsonLite.str("unavailable"),
            "note" to JsonLite.str(
                "Рецепты недоступны: сервер ВкусВилла выключен или его список " +
                    "инструментов не обновлён (кнопка «Проверить» в разделе MCP-серверы).",
            ),
        )
        val query = (args["query"] as? String)?.trim().orEmpty()
        val remaining = (args["kcal_remaining"] as? Number)?.toDouble() ?: remainingKcalToday()
            ?: return errorJson("Не знаю остаток ккал: норма на сегодня не рассчитана.")
        return try {
            bridge(query, remaining.toInt().coerceAtLeast(0))
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            errorJson("Рецепты не загрузились: ${error.message ?: "сервер недоступен"}")
        }
    }

    /** Остаток ккал «сегодня»: норма минус съеденное (ниже нуля не опускаем). */
    private fun remainingKcalToday(): Double? {
        val day = today().also { dayOrNull(it) ?: return null }
        val norms = profiles.loadNorms(day) ?: return null
        val eaten = diary.dayTotals(day).kcal
        return (norms.targetKcal - eaten).coerceAtLeast(0.0)
    }

    private fun draftEntry(draft: Map<*, *>): FoodEntry? {
        val name = (draft["product_name"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val grams = (draft["grams"] as? Number)?.toDouble()?.takeIf { it > 0 } ?: return null
        val kcal = (draft["kcal"] as? Number)?.toDouble() ?: return null
        val day = (draft["day"] as? String)?.let { dayOrNull(it)?.toString() } ?: return null
        return FoodEntry(
            day = day,
            mealType = (draft["meal"] as? String)?.let { MealType.fromKey(it) } ?: MealType.SNACK,
            productRef = (draft["product_ref"] as? String)?.takeIf { it.isNotBlank() }
                ?: "dump:$name",
            productName = name,
            grams = grams,
            kcal = kcal,
            proteinG = (draft["protein_g"] as? Number)?.toDouble() ?: 0.0,
            fatG = (draft["fat_g"] as? Number)?.toDouble() ?: 0.0,
            carbG = (draft["carb_g"] as? Number)?.toDouble() ?: 0.0,
            createdAt = System.currentTimeMillis(),
        )
    }

    /**
     * Явная дата аргумента строго проверяется; отсутствие/пустота — «сегодня».
     * Битая явная дата — null (вызывающий отдаёт BAD_DAY, а не молча «сегодня»).
     */
    private fun dayArg(args: Map<String, Any?>): String? {
        val raw = (args["day"] as? String)?.trim().orEmpty()
        if (raw.isEmpty()) return dayOrNull(today())?.toString()
        return dayOrNull(raw)?.toString()
    }

    private fun dayOrNull(raw: String): LocalDate? =
        runCatching { LocalDate.parse(raw) }.getOrElse {
            if (it is DateTimeParseException) null else throw it
        }

    companion object {
        const val TOOL_DIARY_DAY = "mf_diary_day"
        const val TOOL_DIARY_ADD = "mf_diary_add"
        const val TOOL_NORMS = "mf_norms"
        const val TOOL_STEPS = "mf_steps"
        const val TOOL_PRODUCT_SEARCH = "mf_product_search"
        const val TOOL_RECIPE_REMAINING = "mf_recipe_calories_remaining"
        // Правка владельца 19.12: чтение данных здоровья (Huawei в тех же таблицах).
        const val TOOL_SLEEP = "mf_sleep"
        const val TOOL_WEIGHT = "mf_weight"
        const val TOOL_VITALS = "mf_vitals"
        const val TOOL_DIARY_RANGE = "mf_diary_range"

        /** Все имена реестра (проверка «известен ли инструмент»). */
        val TOOL_NAMES = setOf(
            TOOL_DIARY_DAY, TOOL_DIARY_ADD, TOOL_NORMS, TOOL_STEPS,
            TOOL_PRODUCT_SEARCH, TOOL_RECIPE_REMAINING,
            TOOL_SLEEP, TOOL_WEIGHT, TOOL_VITALS, TOOL_DIARY_RANGE,
        )

        private val MEAL_KEYS = MealType.entries.map { it.dbKey }
        private const val MAX_ENTRIES_IN_ANSWER = 40
        private const val MAX_GRAMS = 5_000.0
        private const val DEFAULT_STEP_DAYS = 7
        private const val MAX_STEP_DAYS = 30
        // Правка 19.12: окна read-инструментов здоровья (сон/витальные/вес).
        private const val DEFAULT_HEALTH_DAYS = 7
        private const val DEFAULT_VITALS_DAYS = 14
        private const val MAX_HEALTH_DAYS = 30
        private const val DEFAULT_WEIGHT_DAYS = 30
        private const val MAX_WEIGHT_DAYS = 365
        private const val DEFAULT_SEARCH_LIMIT = 10
        private const val VARIANTS_SLACK = 3
        private const val BAD_DAY = "Нужна дата в формате 'YYYY-MM-DD'."

        private fun errorJson(note: String): String = jsonOf(
            "status" to JsonLite.str("error"),
            "note" to JsonLite.str(note),
        )

        /** Число в JSON без хвостовых нулей (150.0 → "150", 0.5 → "0.5"). */
        internal fun num(value: Double): String =
            if (value == value.toLong().toDouble()) value.toLong().toString()
            else value.toString()

        // ── описания tools (org.json — только runtime Android, JVM-тесты их не зовут) ──

        private fun function(
            name: String,
            description: String,
            parameters: JSONObject,
            required: List<String> = emptyList(),
        ): JSONObject {
            if (required.isNotEmpty()) {
                parameters.put("required", JSONArray(required))
            }
            return JSONObject()
                .put("type", "function")
                .put(
                    "function",
                    JSONObject()
                        .put("name", name)
                        .put("description", description)
                        .put("parameters", parameters),
                )
        }

        private fun props(vararg fields: Pair<String, JSONObject>): JSONObject {
            val properties = JSONObject()
            fields.forEach { (key, schema) -> properties.put(key, schema) }
            return JSONObject().put("type", "object").put("properties", properties)
        }

        private fun stringProp(description: String): JSONObject =
            JSONObject().put("type", "string").put("description", description)

        private fun numberProp(description: String): JSONObject =
            JSONObject().put("type", "number").put("description", description)

        private fun enumProp(description: String, values: List<String>): JSONObject =
            JSONObject()
                .put("type", "string")
                .put("description", description)
                .put("enum", JSONArray(values))
    }
}

// ── JSON: сборка (без org.json — JVM-тесты) + мини-парсер аргументов ─────────

/** `jsonOf("a" to JsonLite.str("x"), "b" to 1)` — объект по готовым фрагментам. */
internal fun jsonOf(vararg fields: Pair<String, Any>): String =
    fields.joinToString(prefix = "{", postfix = "}") { (key, value) ->
        JsonLite.esc(key) + ":" + value.toString() // Number/Boolean → toString, остальное — JSON-фрагмент
    }

/**
 * Мини-JSON (объекты/массивы/строки/числа/true/false/null) для разбора
 * аргументов tool-вызовов и черновиков: org.json на JVM-тестах — заглушки
 * android.jar, поэтому диспетчеру хватает этого парсера (глубина любая,
 * строки с экранированием). Парсит строго: мусор → null.
 */
internal object JsonLite {

    fun parseObject(text: String): Map<String, Any?>? =
        try {
            (parse(text, intArrayOf(0)) as? Map<*, *>)?.let { src ->
                buildMap { src.forEach { (k, v) -> if (k is String) put(k, v) } }
            }
        } catch (_: Bail) {
            null
        }

    /** JSON-фрагменты. */
    fun str(value: String): String = esc(value)
    fun raw(json: String): String = json
    fun arr(items: List<String>): String = items.joinToString(prefix = "[", postfix = "]")

    fun esc(value: String): String {
        val sb = StringBuilder(value.length + 8).append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
            }
        }
        return sb.append('"').toString()
    }

    private class Bail : RuntimeException()

    private fun parse(text: String, pos: IntArray): Any? {
        skipWs(text, pos)
        val value = readValue(text, pos)
        skipWs(text, pos)
        if (pos[0] != text.length) throw Bail()
        return value
    }

    private fun readValue(text: String, pos: IntArray): Any? {
        skipWs(text, pos)
        if (pos[0] >= text.length) throw Bail()
        return when (text[pos[0]]) {
            '{' -> readObject(text, pos)
            '[' -> readArray(text, pos)
            '"' -> readString(text, pos)
            't' -> expect(text, pos, "true", true)
            'f' -> expect(text, pos, "false", false)
            'n' -> expect(text, pos, "null", null)
            else -> readNumber(text, pos)
        }
    }

    private fun readObject(text: String, pos: IntArray): Map<String, Any?> {
        pos[0]++ // {
        val result = LinkedHashMap<String, Any?>()
        skipWs(text, pos)
        if (pos[0] < text.length && text[pos[0]] == '}') {
            pos[0]++
            return result
        }
        while (true) {
            skipWs(text, pos)
            val key = readString(text, pos)
            skipWs(text, pos)
            if (pos[0] >= text.length || text[pos[0]] != ':') throw Bail()
            pos[0]++
            result[key] = readValue(text, pos)
            skipWs(text, pos)
            if (pos[0] >= text.length) throw Bail()
            when (text[pos[0]]) {
                ',' -> pos[0]++
                '}' -> { pos[0]++; return result }
                else -> throw Bail()
            }
        }
    }

    private fun readArray(text: String, pos: IntArray): List<Any?> {
        pos[0]++ // [
        val result = mutableListOf<Any?>()
        skipWs(text, pos)
        if (pos[0] < text.length && text[pos[0]] == ']') {
            pos[0]++
            return result
        }
        while (true) {
            result += readValue(text, pos)
            skipWs(text, pos)
            if (pos[0] >= text.length) throw Bail()
            when (text[pos[0]]) {
                ',' -> pos[0]++
                ']' -> { pos[0]++; return result }
                else -> throw Bail()
            }
        }
    }

    private fun readString(text: String, pos: IntArray): String {
        if (pos[0] >= text.length || text[pos[0]] != '"') throw Bail()
        pos[0]++
        val sb = StringBuilder()
        while (pos[0] < text.length) {
            val ch = text[pos[0]]
            if (ch == '"') {
                pos[0]++
                return sb.toString()
            }
            if (ch == '\\') {
                pos[0]++
                if (pos[0] >= text.length) throw Bail()
                when (val esc = text[pos[0]]) {
                    '"', '\\', '/' -> sb.append(esc)
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('')
                    'u' -> {
                        if (pos[0] + 4 >= text.length) throw Bail()
                        val hex = text.substring(pos[0] + 1, pos[0] + 5)
                        val code = hex.toIntOrNull(16) ?: throw Bail()
                        sb.append(code.toChar())
                        pos[0] += 4
                    }
                    else -> throw Bail()
                }
                pos[0]++
            } else {
                sb.append(ch)
                pos[0]++
            }
        }
        throw Bail()
    }

    private fun readNumber(text: String, pos: IntArray): Double {
        val start = pos[0]
        while (pos[0] < text.length && text[pos[0]].let { it in "0123456789+-.eE" }) pos[0]++
        val raw = text.substring(start, pos[0])
        return raw.toDoubleOrNull() ?: throw Bail()
    }

    private fun <T> expect(text: String, pos: IntArray, literal: String, value: T): T {
        if (!text.startsWith(literal, pos[0])) throw Bail()
        pos[0] += literal.length
        return value
    }

    private fun skipWs(text: String, pos: IntArray) {
        while (pos[0] < text.length && text[pos[0]].isWhitespace()) pos[0]++
    }
}
