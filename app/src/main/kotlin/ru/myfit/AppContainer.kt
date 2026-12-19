package ru.myfit

import android.app.Application
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import ru.myfit.catalog.CatalogRepository
import ru.myfit.catalog.CatalogSeedImporter
import ru.myfit.catalog.MissQueue
import ru.myfit.catalog.RecentProducts
import ru.myfit.catalog.UserProductsRepo
import ru.myfit.catalog.vv.VvCatalog
import ru.myfit.catalog.vv.VvToolCall
import ru.myfit.data.MissQueueRepository
import ru.myfit.data.MyFitDb
import ru.myfit.data.ProfileRepository
import ru.myfit.data.SettingsKv
import ru.myfit.data.UserProductsRepository
import ru.myfit.data.WeightRepository
import ru.myfit.health.AndroidSqlGateway as HealthSqlGateway
import ru.myfit.health.AndroidHealthConnectGateway
import ru.myfit.health.HealthConnectPermissions
import ru.myfit.health.HealthConnectSource
import ru.myfit.health.HuaweiHealthZipImporter
import ru.myfit.health.WeightToHealthConnectWriter
import ru.myfit.health.ReminderKind
import ru.myfit.health.ReminderScheduler
import ru.myfit.health.ReminderStore
import ru.myfit.health.sensor.StepCounterSensorSource
import ru.myfit.health.sensor.StepCounterService
import ru.myfit.mcp.McpClient
import ru.myfit.mcp.McpRepository
import ru.myfit.mcp.TokenBucketRateLimiter
import ru.myfit.model.DayBoundary
import ru.myfit.model.Norms
import ru.myfit.model.ageYears
import ru.myfit.nutrition.AndroidSqlGateway
import ru.myfit.nutrition.DiaryRepository
import ru.myfit.nutrition.NormsCalculator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/**
 * Ручная DI без Hilt/Koin (заморожено ТЗ §3.2, образец AgentApp донора):
 * один composition root с lazy-синглтонами. Секретов здесь нет — SecretCipher
 * дёргается per-request из слоёв, которым он нужен (M3/M5).
 *
 * M3-волна: profileRepository + нормы end-to-end ([refreshTodayNorms]),
 * установка companion-зависимостей health (StepCounterService.dependencies,
 * ReminderWorker.gatewayProvider/notifier через [ReminderWiring]) и предзаполнение
 * MCP-пресетов в [boot] (первый старт контейнера).
 */
class AppContainer(private val app: Application) {

    /** Фоновые задачи контейнера (HC-запись веса, опрос шагов) — не падают вместе с экраном. */
    private val containerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val db: MyFitDb by lazy { MyFitDb(app) }

    val settings: SettingsKv by lazy { SettingsKv(app) }

    /** Выбор оформления (тема + режим) — реактивный, см. [AppThemeState]. */
    val themeState: AppThemeState by lazy { AppThemeState(settings) }

    val normsCalculator: NormsCalculator by lazy { NormsCalculator() }

    val diaryRepository: DiaryRepository by lazy {
        DiaryRepository(AndroidSqlGateway(db.writableDatabase))
    }

    // M2: каталог (каскад user_products→products→off_cache→OFF) + MISS-очередь.
    private val gateway by lazy { AndroidSqlGateway(db.writableDatabase) }

    val catalogRepository: CatalogRepository by lazy { CatalogRepository(gateway) }

    val missQueue: MissQueue by lazy { MissQueue(gateway) }

    val userProducts: UserProductsRepo by lazy { UserProductsRepo(gateway) }

    /** Недавние продукты из дневника для подсказок поиска (поправки 17.12). */
    val recentProducts: RecentProducts by lazy { RecentProducts(gateway) }

    // Встроенный каталог ~500 продуктов (поправка владельца 17.12): JSON из
    // assets/catalog/* импортируются однократно на версию CATALOG_SEED_VERSION
    // (ключ settings catalog_seed_version), в фоновом потоке при старте.
    // Идемпотентно: импортёр UPSERT'ит по gtin. Пустые assets — тихий no-op.
    fun ensureCatalogSeed() {
        val doneKey = "catalog_seed_version"
        if (settings.getString(doneKey, "") == CATALOG_SEED_VERSION) return
        containerScope.launch(Dispatchers.IO) {
            runCatching {
                val files = app.assets.list("catalog").orEmpty().filter { it.endsWith(".json") }
                if (files.isEmpty()) return@runCatching
                val importer = CatalogSeedImporter(gateway)
                for (f in files.sorted()) {
                    app.assets.open("catalog/$f").use { importer.importJson(it) }
                }
                settings.putString(doneKey, CATALOG_SEED_VERSION)
            }
        }
    }

    // M3: профиль-синглтон (norms_daily через него же; SqlGateway :core:data —
    // отдельный тип-двойник, адаптер ниже, паттерн «свой тип на модуль»).
    private val dataGateway: ru.myfit.data.SqlGateway by lazy {
        DataSqlGateway(db.writableDatabase)
    }

    val profileRepository: ProfileRepository by lazy { ProfileRepository(dataGateway) }

    // M4-A вес (ТЗ §4.7/§3.2): ручной журнал + линия цели из profiles.
    val weightRepository: WeightRepository by lazy { WeightRepository(dataGateway) }

    // M4-B Health Connect (ТЗ §6.1 Tier hc, Pixel): Android-гейтвей за тонким
    // интерфейсом — чистая логка тестится на фейке в :core:health. Все вызовы
    // оборачиваются в runCatching/catch: на Huawei без GMS getOrCreate может
    // бросить — приложение живёт дальше на Tier-0 сенсоре (§2.3).
    val hcGateway: AndroidHealthConnectGateway by lazy { AndroidHealthConnectGateway(app) }

    val healthConnectSource: HealthConnectSource by lazy { HealthConnectSource(hcGateway) }

    /** Доступен ли Health Connect (статус SDK) — тихий false на устройствах без HC. */
    fun healthConnectAvailable(): Boolean = runCatching { healthConnectSource.isAvailable() }.getOrDefault(false)

    /** Выданы ли HC-разрешения myfit (READ_STEPS/WRITE_WEIGHT). */
    suspend fun healthConnectGranted(): Boolean =
        runCatching { HealthConnectPermissions.hasPermissions(hcGateway) }.getOrDefault(false)

    // M4.5 «Все данные телефона» (DATA-SOURCES §4.2): сон/витальные из HC в
    // sleep_daily/vitals_daily. Рефрешер сам себя гейтит (HC недоступен / нет
    // разрешений → 0, исключений наружу нет — §2.3).
    val sleepRepository: ru.myfit.data.SleepRepository by lazy { ru.myfit.data.SleepRepository(dataGateway) }

    val vitalsRepository: ru.myfit.data.VitalsRepository by lazy { ru.myfit.data.VitalsRepository(dataGateway) }
    // Графики динамики (CHARTS-DESIGN §4): read-only ranged-читатель.
    val trendRepository: ru.myfit.data.TrendRepository by lazy { ru.myfit.data.TrendRepository(dataGateway) }

    // Дашборд Дневника 13.12: вода за сутки (water_log).
    val waterRepository: ru.myfit.data.WaterRepository by lazy { ru.myfit.data.WaterRepository(dataGateway) }

    private val hcM45Refresher by lazy {
        ru.myfit.health.HcDailyMetricsRefresher(hcGateway, sleepRepository, vitalsRepository)
    }

    /** Сон + витальные за сегодня/вчера из Health Connect (boot и после granting). */
    fun refreshHcDailyMetrics() {
        containerScope.launch { runCatching { hcM45Refresher.refreshHcDailyMetrics() } }
    }

    // M3 «Данные» (ТЗ §9.1.5/§8.2): CRUD «Мои товаров» и MISS-очередь поверх
    // :core:data (дубль MissQueue см. KDoc MissQueueRepository — TODO родителю
    // там же: свести на один репозиторий).
    val userProductsRepository: UserProductsRepository by lazy { UserProductsRepository(dataGateway) }

    val missQueueRepository: MissQueueRepository by lazy { MissQueueRepository(dataGateway) }

    // M3 ВкусВилл-слой (ТЗ §6.3): VvToolCall поверх McpClient.callTool с
    // токен-бакетом 0.9 rps (закрыт TODO в KDoc VvCatalog). Сервер — включённый
    // пресет ВкусВилла из mcp_servers; сеть/разбор — только через VvCatalog
    // (ошибки наружу не дают русских текстов — VvResult.Fail).
    /** Сырой вызов ВкусВилл-тула (текст envelope tools/call) — для парсеров
     * вне VvCatalog (например ProteinShoppingList). Бросает при выключенном сервере. */
    val vvToolCall: VvToolCall = VvToolCall { tool, args ->
        withContext(Dispatchers.IO) {
            vvRateLimiter.acquire()
            val server = mcpRepository.servers()
                .firstOrNull { it.url == McpRepository.VKUSVILL_URL && it.enabled }
                ?: error("Сервер ВкусВилл выключен или не настроен")
            val client = McpClient(server)
            client.initialize().getOrThrow()
            client.callTool(tool, args).getOrThrow()
        }
    }

    val vvCatalog: VvCatalog by lazy { VvCatalog(vvToolCall) }

    /** Обёртка [vvToolCall] для UI: ошибки наружу не даём (graceful). */
    suspend fun vvToolCallRaw(tool: String, args: Map<String, Any>): String =
        runCatching { vvToolCall.call(tool, org.json.JSONObject(args)) }.getOrDefault("{}")

    /** Токен-бакет ВкусВилла (ТЗ §6.3: 60/мин → 0.9 rps), общий для всех vv-вызовов. */
    private val vvRateLimiter = TokenBucketRateLimiter(permitsPerSecond = 0.9)

    /** data-SqlGateway контейнера (BackupExportImport из :app, ТЗ §9.1.5). */
    fun dataSqlGateway(): ru.myfit.data.SqlGateway = dataGateway

    // M3: health-лестница (Tier 0 сенсор + напоминания WorkManager, ТЗ §6.2/§4.15).
    private val healthGateway: ru.myfit.health.SqlGateway by lazy {
        HealthSqlGateway(db.writableDatabase)
    }

    val mcpRepository: McpRepository by lazy { McpRepository(gateway) }

    /** nutrition-SqlGateway контейнера (llm_endpoints и т.п. из :app, М3). */
    fun nutritionSqlGateway(): ru.myfit.nutrition.SqlGateway = gateway

    // ── Генеративные отчёты (REPORTS-DESIGN §5.4): реестр lazies ────────────
    // reports-гейт — та же БД через тип-двойник модуля (:app-адаптер внизу).
    private val reportsGateway: ru.myfit.reports.SqlGateway by lazy {
        ReportsSqlGateway(db.writableDatabase)
    }

    val reportsRepository: ru.myfit.reports.ReportsRepository by lazy {
        ru.myfit.reports.ReportsRepository(reportsGateway)
    }

    /** Сбор data-brief: data/nutrition-гейты collectors — одна БД (§5.4 п.4). */
    val reportDataCollector: ru.myfit.reports.ReportDataCollector by lazy {
        ru.myfit.reports.ReportDataCollector(data = reportsGateway, nutrition = reportsGateway)
    }

    /** Генератор отчётов (§2): движок — лениво при генерации; бюджет открыт (ROADMAP п.5). */
    val reportGenerator: ru.myfit.reports.ReportGenerator by lazy {
        ru.myfit.reports.ReportGenerator(engineProvider = { reportsEngine() })
    }

    // ── Синхронизация Yandex.Disk (SYNC-DESIGN §8-Р7): sync-граф ────────────
    /** OAuth-редирект myfit://oauth: MainActivity кладёт URI, панель забирает one-shot. */
    val oauthRedirectUri = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    fun offerOAuthRedirect(uri: String) {
        if (uri.startsWith("myfit://oauth")) oauthRedirectUri.value = uri
    }

    /** KV панели синхронизации (yd_* ключи) — открыт для :app-проводки состояния. */
    val syncKv: ru.myfit.sync.SyncKv by lazy {
        object : ru.myfit.sync.SyncKv {
            override fun getString(key: String, default: String?): String? =
                settings.getString(key, default)

            override fun putString(key: String, value: String?) = settings.putString(key, value)
            override fun getLong(key: String, default: Long): Long = settings.getLong(key, default)
            override fun putLong(key: String, value: Long) = settings.putLong(key, value)
            override fun remove(key: String) = settings.remove(key)
        }
    }

    /** Тот же SecretCipher/Keystore, что LLM-ключи (урок P1-2 — не SharedPreferences). */
    private val syncSecrets: ru.myfit.sync.SyncSecretStore by lazy {
        object : ru.myfit.sync.SyncSecretStore {
            override fun encode(plaintext: String): String? = ru.myfit.data.SecretCipher.encode(plaintext)
            override fun decode(stored: String): String? = ru.myfit.data.SecretCipher.decode(stored)
            override fun mask(plaintext: String): String = ru.myfit.data.SecretCipher.mask(plaintext)
        }
    }

    val syncTransport: ru.myfit.sync.DiskTransport by lazy { ru.myfit.sync.HttpsDiskTransport() }

    /** ClientID, введённый пользователем (Настройки → Синхронизация), шифром. */
    val syncClientIdStore: ru.myfit.sync.ClientIdStore by lazy {
        ru.myfit.sync.ClientIdStore(syncKv, syncSecrets)
    }

    /**
     * Рабочий ClientID: пользовательский (правка 18.12) иначе сборочный
     * BuildConfig.YANDEX_CLIENT_ID. Дёргается на каждый запрос Яндекса —
     * смена клиента в UI действует сразу.
     */
    fun syncClientId(): String =
        syncClientIdStore.clientId() ?: BuildConfig.YANDEX_CLIENT_ID

    val syncOAuth: ru.myfit.sync.YandexOAuthClient by lazy {
        ru.myfit.sync.YandexOAuthClient(syncTransport, clientId = { syncClientId() })
    }

    val syncTokens: ru.myfit.sync.TokenRepository by lazy {
        ru.myfit.sync.TokenRepository(syncKv, syncSecrets, syncOAuth).also {
            it.ensureDevice()
            if (it.deviceName().isBlank()) it.setDeviceName(android.os.Build.MODEL)
        }
    }

    val syncDisk: ru.myfit.sync.DiskApi by lazy {
        ru.myfit.sync.DiskApi(
            transport = syncTransport,
            tokenProvider = { syncTokens.ensureFreshToken() },
            onUnauthorized = { syncTokens.forceRefresh() },
        )
    }

    val syncEngine: ru.myfit.sync.SyncEngine by lazy {
        ru.myfit.sync.SyncEngine(syncDisk, syncTokens, syncKv)
    }

    // ── Huawei Health: личное облако (реверс-протокол, декабрь 2026) ────────
    val huaweiTransport: ru.myfit.health.huawei.HuaweiTransport by lazy {
        ru.myfit.health.huawei.HttpsHuaweiTransport()
    }

    /** KV модуля Huawei (hw_* ключи) — тот же SettingsKv, что у синхронизации. */
    private val huaweiKv: ru.myfit.health.huawei.HuaweiKv by lazy {
        object : ru.myfit.health.huawei.HuaweiKv {
            override fun getString(key: String, default: String?): String? =
                settings.getString(key, default)

            override fun putString(key: String, value: String?) = settings.putString(key, value)
            override fun getLong(key: String, default: Long): Long = settings.getLong(key, default)
            override fun putLong(key: String, value: Long) = settings.putLong(key, value)
            override fun remove(key: String) = settings.remove(key)
        }
    }

    /** Те же SecretCipher/Keystore, что токены Яндекса и LLM-ключи (урок P1-2). */
    private val huaweiSecrets: ru.myfit.health.huawei.HuaweiSecretStore by lazy {
        object : ru.myfit.health.huawei.HuaweiSecretStore {
            override fun encode(plaintext: String): String? = ru.myfit.data.SecretCipher.encode(plaintext)
            override fun decode(stored: String): String? = ru.myfit.data.SecretCipher.decode(stored)
        }
    }

    val huaweiAuth: ru.myfit.health.huawei.HuaweiAuthClient by lazy {
        ru.myfit.health.huawei.HuaweiAuthClient(huaweiTransport)
    }

    val huaweiTokens: ru.myfit.health.huawei.HuaweiTokenRepository by lazy {
        ru.myfit.health.huawei.HuaweiTokenRepository(huaweiKv, huaweiSecrets)
    }

    val huaweiCloud: ru.myfit.health.huawei.HuaweiCloudClient by lazy {
        ru.myfit.health.huawei.HuaweiCloudClient(huaweiTransport, huaweiAuth, huaweiTokens)
    }

    /** Страница входа для WebView: PKCE-pending страхуется в KV на случай смерти процесса. */
    fun huaweiLoginUrl(): String? {
        val pending = ru.myfit.health.huawei.HuaweiPending(
            ru.myfit.health.huawei.HuaweiPkce.newCodeVerifier(),
            ru.myfit.health.huawei.HuaweiPkce.newState(),
            System.currentTimeMillis(),
        )
        huaweiTokens.savePending(pending)
        return runCatching { huaweiAuth.buildAuthUrl(pending) }.getOrNull()
    }

    /** Это редирект возврата Huawei с валидным state? (синхронный ответ WebView). */
    fun huaweiAcceptsRedirect(url: String): Boolean {
        val pending = huaweiTokens.pending() ?: return false
        return huaweiAuth.codeFromRedirect(url, pending.state) != null
    }

    /** Обмен перехваченного code на пару токенов (suspend — вызывать на IO). */
    suspend fun huaweiExchangeRedirect(url: String) {
        val pending = huaweiTokens.pending() ?: error("Сессия входа не найдена — начните заново")
        val code = huaweiAuth.codeFromRedirect(url, pending.state)
            ?: error("Код авторизации не найден — начните вход заново")
        val tokens = huaweiAuth.exchangeCode(code, ru.myfit.health.huawei.HuaweiConst.SESSION_HOSTS[0])
        huaweiTokens.save(tokens)
        huaweiTokens.clearPending()
    }

    /**
     * Выгрузка за [days] суток и запись в дневник provenance 'zip' (CHECK-схемы
     * не расширяем; HC-'hc' и ручные строки не перетираем — те же policies,
     * что у importHuaweiZip). Русская строка итога; ошибки — наружу.
     */
    suspend fun syncHuaweiCloud(days: Int): String {
        val pull = huaweiCloud.fetchDays(days)
        val now = System.currentTimeMillis()
        val stepStore = ru.myfit.health.StepStateStore(healthGateway)
        var stepDays = 0
        for ((day, a) in pull.activity) {
            val steps = a.steps ?: continue
            if (stepStore.upsertDaily(day, "zip", steps, a.distanceM, a.kcal, now)) stepDays++
        }
        var weightDays = 0
        for (w in pull.weighIns.groupBy { it.day }.values.mapNotNull { it.maxByOrNull { x -> x.timeMs } }) {
            if (w.weightKg !in 20.0..400.0) continue // CHECK(weight_log.weight_kg)
            dataGateway.exec(
                """
                INSERT INTO weight_log (day, weight_kg, source, created_at)
                VALUES (?, ?, 'zip', ?)
                ON CONFLICT(day, source) DO UPDATE SET weight_kg = excluded.weight_kg,
                                                       created_at = excluded.created_at
                """.trimIndent(),
                listOf(w.day, w.weightKg, now),
            )
            weightDays++
        }
        var sleepDays = 0
        var vitalDays = 0
        for ((day, h) in pull.health) {
            val duration = h.sleepDurationMin
            if (duration != null && duration > 0 || h.sleepAwakeMin != null) {
                if (sleepRepository.forDay(day) == null) {
                    sleepRepository.upsert(
                        ru.myfit.data.SleepDay(
                            day,
                            duration ?: 0L,
                            h.sleepDeepMin, h.sleepLightMin, h.sleepRemMin, h.sleepAwakeMin,
                            null, null, "zip",
                        ),
                    )
                    sleepDays++
                }
            }
            val rhr = h.restingHr ?: continue
            val old = vitalsRepository.forDay(day)
            if (old != null && old.source == "hc" && old.restingHr != null) continue
            vitalsRepository.upsert(
                ru.myfit.data.VitalsDay(
                    day,
                    restingHr = old?.restingHr ?: rhr,
                    hrvMs = old?.hrvMs,
                    spo2Avg = old?.spo2Avg,
                    bodyFatPct = old?.bodyFatPct ?: pull.weighIns
                        .lastOrNull { it.day == day }?.bodyFatPct,
                    vo2Max = old?.vo2Max,
                    heightCm = old?.heightCm,
                    source = if (old?.source == "hc") "hc" else "zip",
                ),
            )
            vitalDays++
        }
        val parts = buildList {
            if (stepDays > 0) add("шаги: $stepDays дн.")
            if (weightDays > 0) add("вес: $weightDays дн.")
            if (sleepDays > 0) add("сон: $sleepDays дн.")
            if (vitalDays > 0) add("пульс: $vitalDays дн.")
        }
        return if (parts.isEmpty()) {
            "В облаке за этот период данных нет."
        } else {
            "Загружено — ${parts.joinToString(", ")}."
        }
    }

    /** Публичный чекер обновлений M5 (:core:update; транспорт — реальный HTTP). */
    val updateChecker: ru.myfit.update.UpdateChecker by lazy {
        ru.myfit.update.UpdateChecker(ru.myfit.update.realHttpGetTransport())
    }

    /**
     * Движок для отчётов: первый включённый LLM-эндпоинт (ТЗ §7.1); null —
     * эндпоинтов нет → генератор уходит в сухой режим (§7.1 dry).
     * Обёрнут в [ru.myfit.inference.BudgetedChatEngine] (слой A бюджета —
     * research token-budget §7.1): отчёты идут через тот же контур учёта.
     */
    suspend fun reportsEngine(): ru.myfit.inference.ChatEngine? {
        val engine = remoteEngineOrNull() ?: return null
        return ru.myfit.inference.BudgetedChatEngine(engine, aiBudgetGate)
    }

    // ── Бюджет токенов ИИ (research token-budget 13.12) ──────────────────────
    /**
     * Накопитель обращений к модели (`ai_usage`). Sink навешивается в [boot]:
     * без него семплы ModelUsageRecorder уходят в пустоту (риск R1 вердикта —
     * фича молча считала бы нули).
     */
    val aiUsageStore: ru.myfit.inference.AiUsageStore by lazy {
        ru.myfit.inference.AiUsageStore(gateway)
    }

    /**
     * Гейт бюджета: бюджет/порог — SettingsKv (`ai_budget_tokens` 0 = выключен,
     * `ai_budget_warn_pct` дефолт 80), расход — SUM по текущему периоду из БД
     * (ленивые провайдеры: дешёвый read на каждую проверку, без кэша — single-user).
     */
    val aiBudgetGate: ru.myfit.inference.BudgetGate by lazy {
        ru.myfit.inference.BudgetGate(
            budgetTokens = { settings.getLong(KEY_AI_BUDGET_TOKENS, 0L) },
            usedTokens = { aiUsageStore.usedCurrentPeriod() },
            warnPct = { settings.getInt(KEY_AI_BUDGET_WARN_PCT, ru.myfit.inference.AiBudget.DEFAULT_WARN_PCT) },
        )
    }

    /**
     * Движок чата M5 (и будущих meal_plan-вызовов): composition root собирает
     * RemoteChatEngine с проводкой бюджета (слой B в клиенте) и оборачивает в
     * декоратор слоя A. null — эндпоинтов нет.
     */
    suspend fun chatEngine(): ru.myfit.inference.ChatEngine? {
        val engine = remoteEngineOrNull() ?: return null
        return ru.myfit.inference.BudgetedChatEngine(engine, aiBudgetGate)
    }

    /**
     * Конфиг первого включённого эндпоинта для однократных extraction-вызовов
     * («Состав по названию», 15.12) — тот же путь, что [reportsEngine], но
     * без движка. null — эндпоинтов нет (каскад уходит в ресурсы/ручной ввод).
     */
    suspend fun extractionEndpointOrNull(): ru.myfit.inference.EndpointConfig? {
        val repo = ru.myfit.inference.LlmEndpointRepository(gateway)
        val ep = repo.enabledEndpoints().firstOrNull() ?: return null
        val key = repo.apiKey(ep.id) ?: return null
        return ru.myfit.inference.EndpointConfig(
            baseUrl = ep.baseUrl, apiKey = key, model = ep.model,
            contextWindow = ep.contextWindow,
        )
    }

    /** Голый удалённый движок первого включённого эндпоинта (без обёрток). */
    private suspend fun remoteEngineOrNull(): ru.myfit.inference.RemoteChatEngine? {
        val repo = ru.myfit.inference.LlmEndpointRepository(gateway)
        val ep = repo.enabledEndpoints().firstOrNull() ?: return null
        val key = repo.apiKey(ep.id) ?: return null
        return ru.myfit.inference.RemoteChatEngine(
            ru.myfit.inference.EndpointConfig(
                baseUrl = ep.baseUrl,
                apiKey = key,
                model = ep.model,
                contextWindow = ep.contextWindow,
                temperature = ep.temperature,
                maxTokens = ep.maxTokens,
                capabilities = ep.capabilities(),
            ),
            // Слой B: страховка в клиенте перед post (обходы движка тоже закрыты).
            budgetGate = aiBudgetGate,
        )
    }

    /** Последняя запись веса (weight_log, ТЗ §4.7); null — взвешиваний не было. */
    fun lastWeightKg(): Double? =
        runCatching {
            dataGateway.query(
                "SELECT weight_kg FROM weight_log ORDER BY day DESC, id DESC LIMIT 1",
            ).firstOrNull()?.firstOrNull() as? Number
        }.getOrNull()?.toDouble()

    /**
     * Ручной замер из диалога «Взвеситься» (A-M4): true — записано; false —
     * отказ (вес вне CHECK-диапазона схемы/ввода, БД недоступна) — UI печатает
     * русскую ошибку, сырое исключение наружу не выходит.
     * После локальной записи — best-effort копия в Health Connect (ТЗ §6.1,
     * WRITE_WEIGHT): недоступный/невыданный HC тихо пропускается (§2.3).
     */
    fun saveWeighIn(weightKg: Double, dayOverride: String? = null): Boolean {
        val ok = runCatching { weightRepository.insert(weightKg, day = dayOverride) }.isSuccess
        if (ok) {
            containerScope.launch {
                runCatching { WeightToHealthConnectWriter(hcGateway).writeWeight(weightKg) }
            }
        }
        return ok
    }

    /**
     * Опрос шагов Tier hc за сегодня (M4-B проводка): если HC доступен и
     * разрешения выданы — канонический upsert в steps_daily (источник 'hc',
     * приоритет источника защищён StepStateStore). Ошибки — тихо, деградация.
     */
    fun refreshHcStepsToday() {
        containerScope.launch {
            runCatching {
                if (!healthConnectAvailable()) return@launch
                val now = System.currentTimeMillis()
                val day = ru.myfit.health.DayKeys.dayKey(now)
                val steps = healthConnectSource.dailySteps(day) ?: return@launch
                ru.myfit.health.StepStateStore(HealthSqlGateway(db.writableDatabase))
                    .upsertDaily(day, "hc", steps, null, null, now)
            }
        }
    }

    /**
     * Импорт GDPR-ZIP Huawei Health (ТЗ §6.2 Tier 1, A-M4): потоки читает
     * вызывающий на IO; параметры оценок (рост/вес) — из profiles +
     * последней записи веса, как в StepCounterService. Исключения импорта
     * (битый ZIP/JSON) не перехватывает — их маппит в русскую строку UI-слой.
     */
    fun importHuaweiZip(
        input: java.io.InputStream,
        password: String? = null,
    ): HuaweiHealthZipImporter.ImportReport {
        // M4.6 стык: суточные метрики дампа (сон/жир/SpO2/RHR) пишутся в те же
        // sleep_daily/vitals_daily, provenance 'zip' (HC-рефрешер — 'hc'; HC-агрегат
        // богаче стадийно, поэтому сон из ZIP не перезаписывает HC-строку, а
        // заполняет только отсутствующие). Вода/стресс/HR-усреднения пока без
        // колонок — остаются в ImportReport.metrics для UI.
        val importer = HuaweiHealthZipImporter(
            gateway = healthGateway,
            profile = {
                runCatching { profileRepository.load() }.getOrNull()?.let {
                    HuaweiHealthZipImporter.ImportProfile(it.heightCm, lastWeightKg())
                }
            },
            metricsWriter = ru.myfit.health.HuaweiMetricsWriter { m ->
                runCatching {
                    for ((day, s) in m.sleepByDay) {
                        if (sleepRepository.forDay(day) == null) {
                            val deep = s.deepMin.takeIf { it > 0 }?.toLong()
                            val light = (s.shallowMin + s.napMin).takeIf { it > 0 }?.toLong()
                            val rem = s.remMin.takeIf { it > 0 }?.toLong()
                            val awake = s.awakeMin.takeIf { it > 0 }?.toLong()
                            val duration = (deep ?: 0L) + (light ?: 0L) + (rem ?: 0L)
                            if (duration > 0L || awake != null) {
                                sleepRepository.upsert(
                                    ru.myfit.data.SleepDay(day, duration, deep, light, rem, awake, null, null, "zip"),
                                )
                            }
                        }
                    }
                    val days = buildSet {
                        addAll(m.restingHeartRateByDay.keys)
                        addAll(m.bodyFatPctByDay.keys)
                        addAll(m.spo2ByDay.keys)
                    }
                    for (day in days) {
                        val rhr = m.restingHeartRateByDay[day]
                        val fat = m.bodyFatPctByDay[day]
                        val spo2 = m.spo2ByDay[day]
                        if (rhr == null && fat == null && spo2 == null) continue
                        val old = vitalsRepository.forDay(day)
                        // HC('hc') не перетираем; 'zip' дополняем пустые поля.
                        if (old != null && old.source == "hc" && old.restingHr != null &&
                            fat == null && spo2 == null
                        ) continue
                        vitalsRepository.upsert(
                            ru.myfit.data.VitalsDay(
                                day,
                                restingHr = old?.restingHr ?: rhr?.toInt(),
                                hrvMs = old?.hrvMs,
                                spo2Avg = old?.spo2Avg ?: spo2,
                                bodyFatPct = old?.bodyFatPct ?: fat,
                                vo2Max = old?.vo2Max,
                                heightCm = old?.heightCm,
                                source = if (old?.source == "hc") "hc" else "zip",
                            ),
                        )
                    }
                }
            },
        )
        return importer.import(input, password = password)
    }

    /**
     * Напоминание из Настроек (ТЗ §4.15, A-M4): запись ReminderStore.set +
     * перепостановка ReminderScheduler.schedule (публичный API :core:health,
     * UPDATE идемпотентен; выключенное — cancel внутри schedule).
     */
    fun setReminder(kind: ReminderKind, enabled: Boolean, timeLocal: String?) {
        runCatching {
            val store = ReminderStore(healthGateway)
            // time_local хранит NULL как «дефолт kind» — null передаём как
            // есть (валидация формата — в ReminderStore.set).
            store.set(kind, enabled, timeLocal)
            val row = store.find(kind)
            ReminderScheduler.schedule(app, kind, enabled, row?.timeLocal ?: kind.defaultTime)
        }
    }

    /**
     * Состояние напоминания для Настроек (A-M4): (enabled, 'HH:MM');
     * строки нет/время NULL — выключено + дефолт kind (ensureDefaults в boot
     * создаёт обе строки при первом старте).
     */
    fun reminderState(kind: ReminderKind): Pair<Boolean, String> =
        runCatching { ReminderStore(healthGateway).find(kind) }.getOrNull()
            ?.let { it.enabled to (it.timeLocal ?: kind.defaultTime) }
            ?: (false to kind.defaultTime)

    /**
     * Нормы end-to-end (ТЗ §3.3/§4.8): профиль → NormsCalculator.compute →
     * upsert norms_daily на «сегодня» (сутки 04:00, DayBoundary). null — профиль
     * или вес не заполнены (UI показывает empty-state, константы-заглушки запрещены).
     */
    fun refreshTodayNorms(now: LocalDateTime = LocalDateTime.now()): Norms? {
        val profile = runCatching { profileRepository.load() }.getOrNull() ?: return null
        val weight = lastWeightKg() ?: return null
        val dayKey = DayBoundary.dayKeyString(now)
        val age = ageYears(profile.birthDate, DayBoundary.todayKey(now).toString())
        return runCatching {
            val norms = normsCalculator.compute(profile, weight, age)
            profileRepository.upsertNorms(dayKey, norms)
            norms
        }.getOrNull()
    }

    /**
     * Первый старт контейнера (:app MyFitApp.onCreate): companion-зависимости
     * health-модуля + MCP-пресеты. Всё runCatching — boot не роняет приложение.
     */
    fun boot() {
        // Tier-0 сенсор (ТЗ §6.2): профиль для оценок дистанции/ккал — из
        // ProfileRepository + последней записи weight_log.
        StepCounterService.dependencies = {
            StepCounterSensorSource(healthGateway) {
                runCatching { profileRepository.load() }.getOrNull()?.let {
                    StepCounterSensorSource.SensorProfile(it.heightCm, lastWeightKg())
                }
            }
        }
        ReminderWiring.install(app, healthGateway, this)
        // Встроенный каталог (поправки владельца 17.12): фоновый импорт
        // assets/catalog/*.json при первой сборке/смене версии сида.
        ensureCatalogSeed()
        // Отладочное логирование (13.12): кольцевой файл-логгер filesDir/log.
        // Флаг — единственный рубильник: в релизе выключается здесь (или через
        // флаг MyFitFlags), экран «Логи» читает то же кольцо. Инициализация
        // навешивает fan-out на MfLog.sink цепочкой — весь inference-контур
        // (RemoteChatClient/Engine уже зовут MfLog) приходит в файл бесплатно.
        ru.myfit.log.MfDebugLog.init(
            dir = java.io.File(app.filesDir, "log").toPath(),
            enabled = ru.myfit.BuildConfig.DEBUG,
        )
        // Бюджет токенов ИИ (research token-budget §6 п.2 / риск R1): персистентный
        // sink ModelUsageRecorder → ai_usage. Пишет каждый успешный обмен
        // RemoteChatClient; период — локальный 'YYYY-MM' момента записи.
        // Исключения приёмника recorder глотает сам — учёт не роняет чат.
        ru.myfit.inference.ModelUsageRecorder.attach { sample ->
            val now = System.currentTimeMillis()
            aiUsageStore.record(
                ts = now,
                periodKey = ru.myfit.inference.AiBudget.periodKeyOf(now),
                endpointId = null, // endpoint_id = неизвестно (вердикт: NULL легитимен)
                promptTokens = sample.promptTokens,
                completionTokens = sample.completionTokens,
                requestBytes = sample.requestBytes,
                responseBytes = sample.responseBytes,
                promptEstimated = sample.promptEstimated,
                completionEstimated = sample.completionEstimated,
                origin = sample.origin,
            )
        }
        // M4-B: фоновый опрос Tier hc за сегодня (самогейтится доступностью HC —
        // на Huawei без GMS тихий no-op, §2.3).
        runCatching { refreshHcStepsToday() }
        // M4.5: сон/витальные за сегодня-вчера (рефрешер тихий без HC/разрешений).
        runCatching { refreshHcDailyMetrics() }
        // MCP-пресеты (ТЗ §6.3): ВкусВилл/ДаData, идемпотентно по url.
        runCatching { mcpRepository.prefillPresets() }
        // «Считать шаги» было включено до перезапуска — поднимаем сервис, если
        // разрешение ACTIVITY_RECOGNITION уже выдано.
        runCatching {
            if (settings.getBool(KEY_STEPS_ENABLED, false) &&
                StepCounterSensorSource.hasActivityRecognition(app)
            ) {
                StepCounterService.ensureChannel(app)
                StepCounterService.start(app)
            }
        }
    }

    companion object {
        /** Тумблер «Считать шаги» (Настройки → Активность, ТЗ §6.2 Tier 0). */
        const val KEY_STEPS_ENABLED = "steps_enabled"

        // ── Бюджет токенов ИИ (SettingsKv — SP, НЕ БД, ТЗ §4) ────────────────
        /** Месячный лимит токенов; 0 = лимит выключен (расход не ограничен). */
        const val KEY_AI_BUDGET_TOKENS = "ai_budget_tokens"

        /** Порог предупреждения, % (дефолт 80 — industry §2.1 LiteLLM). */
        const val KEY_AI_BUDGET_WARN_PCT = "ai_budget_warn_pct"

        /** Дата 'YYYY-MM-DD' последнего показа баннера 80 % (дедуп 1 раз/сутки). */
        const val KEY_AI_WARN_SHOWN_ON = "ai_warn_shown_on"

        /** Версия встроенного каталога (assets/catalog): смена → реимпорт сида. */
        const val CATALOG_SEED_VERSION = "2026-12-17"
    }
}

/**
 * Android-адаптер `ru.myfit.data.SqlGateway` (тот же паттерн, что
 * :core:nutrition.AndroidSqlGateway — тип-двойник data-модуля живёт в :app,
 * чужие модули не трогаем).
 */
private class DataSqlGateway(private val db: SQLiteDatabase) : ru.myfit.data.SqlGateway {

    override fun exec(sql: String, args: List<Any?>) {
        db.execSQL(sql, args.toTypedArray())
    }

    override fun query(sql: String, args: List<Any?>): List<List<Any?>> =
        db.rawQuery(sql, args.map { it?.toString() }.toTypedArray()).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(List(c.columnCount) { i -> c.typedValue(i) })
                }
            }
        }

    private fun Cursor.typedValue(index: Int): Any? = when (getType(index)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> getLong(index)
        Cursor.FIELD_TYPE_FLOAT -> getDouble(index)
        Cursor.FIELD_TYPE_STRING -> getString(index)
        Cursor.FIELD_TYPE_BLOB -> getBlob(index)
        else -> null
    }
}

/**
 * Android-адаптер `ru.myfit.reports.SqlGateway` (тот же паттерн тип-двойника,
 * что DataSqlGateway/HealthSqlGateway — отчёты читают weight/sleep/vitals/
 * food/norms/steps из одной БД, REPORTS-DESIGN §5.4 п.4).
 */
private class ReportsSqlGateway(private val db: SQLiteDatabase) : ru.myfit.reports.SqlGateway {

    override fun exec(sql: String, args: List<Any?>) {
        db.execSQL(sql, args.toTypedArray())
    }

    override fun query(sql: String, args: List<Any?>): List<List<Any?>> =
        db.rawQuery(sql, args.map { it?.toString() }.toTypedArray()).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(List(c.columnCount) { i -> c.typedValue(i) })
                }
            }
        }

    private fun Cursor.typedValue(index: Int): Any? = when (getType(index)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> getLong(index)
        Cursor.FIELD_TYPE_FLOAT -> getDouble(index)
        Cursor.FIELD_TYPE_STRING -> getString(index)
        Cursor.FIELD_TYPE_BLOB -> getBlob(index)
        else -> null
    }
}
