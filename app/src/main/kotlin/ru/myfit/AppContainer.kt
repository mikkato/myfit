package ru.myfit

import android.app.Application
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import ru.myfit.catalog.CatalogRepository
import ru.myfit.catalog.MissQueue
import ru.myfit.catalog.UserProductsRepo
import ru.myfit.catalog.vv.VvCatalog
import ru.myfit.catalog.vv.VvToolCall
import ru.myfit.data.MissQueueRepository
import ru.myfit.data.MyFitDb
import ru.myfit.data.ProfileRepository
import ru.myfit.data.SettingsKv
import ru.myfit.data.UserProductsRepository
import ru.myfit.health.AndroidSqlGateway as HealthSqlGateway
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
import kotlinx.coroutines.Dispatchers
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

    val db: MyFitDb by lazy { MyFitDb(app) }

    val settings: SettingsKv by lazy { SettingsKv(app) }

    val normsCalculator: NormsCalculator by lazy { NormsCalculator() }

    val diaryRepository: DiaryRepository by lazy {
        DiaryRepository(AndroidSqlGateway(db.writableDatabase))
    }

    // M2: каталог (каскад user_products→products→off_cache→OFF) + MISS-очередь.
    private val gateway by lazy { AndroidSqlGateway(db.writableDatabase) }

    val catalogRepository: CatalogRepository by lazy { CatalogRepository(gateway) }

    val missQueue: MissQueue by lazy { MissQueue(gateway) }

    val userProducts: UserProductsRepo by lazy { UserProductsRepo(gateway) }

    // M3: профиль-синглтон (norms_daily через него же; SqlGateway :core:data —
    // отдельный тип-двойник, адаптер ниже, паттерн «свой тип на модуль»).
    private val dataGateway: ru.myfit.data.SqlGateway by lazy {
        DataSqlGateway(db.writableDatabase)
    }

    val profileRepository: ProfileRepository by lazy { ProfileRepository(dataGateway) }

    // M3 «Данные» (ТЗ §9.1.5/§8.2): CRUD «Мои товаров» и MISS-очередь поверх
    // :core:data (дубль MissQueue см. KDoc MissQueueRepository — TODO родителю
    // там же: свести на один репозиторий).
    val userProductsRepository: UserProductsRepository by lazy { UserProductsRepository(dataGateway) }

    val missQueueRepository: MissQueueRepository by lazy { MissQueueRepository(dataGateway) }

    // M3 ВкусВилл-слой (ТЗ §6.3): VvToolCall поверх McpClient.callTool с
    // токен-бакетом 0.9 rps (закрыт TODO в KDoc VvCatalog). Сервер — включённый
    // пресет ВкусВилла из mcp_servers; сеть/разбор — только через VvCatalog
    // (ошибки наружу не дают русских текстов — VvResult.Fail).
    val vvCatalog: VvCatalog by lazy {
        VvCatalog(
            VvToolCall { tool, args ->
                withContext(Dispatchers.IO) {
                    vvRateLimiter.acquire()
                    val server = mcpRepository.servers()
                        .firstOrNull { it.url == McpRepository.VKUSVILL_URL && it.enabled }
                        ?: error("Сервер ВкусВилл выключен или не настроен")
                    val client = McpClient(server)
                    client.initialize().getOrThrow()
                    client.callTool(tool, args).getOrThrow()
                }
            },
        )
    }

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

    /** Последняя запись веса (weight_log, ТЗ §4.7); null — взвешиваний не было. */
    fun lastWeightKg(): Double? =
        runCatching {
            dataGateway.query(
                "SELECT weight_kg FROM weight_log ORDER BY day DESC, id DESC LIMIT 1",
            ).firstOrNull()?.firstOrNull() as? Number
        }.getOrNull()?.toDouble()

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
