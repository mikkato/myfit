package ru.myfit

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.myfit.aichat.AssistantEmptyScreen
import ru.myfit.aichat.ChatScreen
import ru.myfit.catalog.MissQueue
import ru.myfit.catalog.toLabelCaptureOutcome
import ru.myfit.catalog.ui.CatalogLookupScreen
import ru.myfit.catalog.ui.CatalogViewModel
import ru.myfit.catalog.ui.ManualProductForm
import ru.myfit.catalog.ui.ProductCardSheet
import ru.myfit.catalog.vv.errorOrNull
import ru.myfit.catalog.vv.valueOrNull
import ru.myfit.data.BackupExportImport
import ru.myfit.data.ProfileGoals
import ru.myfit.data.asGoalsKv
import ru.myfit.diary.AnalogItem
import ru.myfit.diary.AnalogsSheet
import ru.myfit.diary.DiaryScreen
import ru.myfit.diary.RationOverlay
import ru.myfit.diary.WeighInDialog
import ru.myfit.health.ReminderKind
import ru.myfit.inference.LlmEndpointRepository
import ru.myfit.settings.SyncAuthState
import ru.myfit.settings.BodyAssessSection
import ru.myfit.settings.ProteinShoppingCard
import ru.myfit.settings.SyncPullPlanUi
import ru.myfit.settings.SyncScreen
import ru.myfit.settings.AiBudgetScreen
import ru.myfit.reports.ReportSpec
import ru.myfit.reports.ReportSummary
import ru.myfit.reports.SavedReport
import ru.myfit.reports.SectionProgress
import ru.myfit.reports.StoredReport
import ru.myfit.reports.ui.ReportExportFormat
import ru.myfit.reports.ui.ReportsScreen
import ru.myfit.reports.ui.ReportsStage
import ru.myfit.health.sensor.StepCounterService
import ru.myfit.model.DayBoundary
import ru.myfit.model.MealType
import ru.myfit.model.MyFitFlags
import ru.myfit.model.Norms
import ru.myfit.model.Nutriments
import ru.myfit.model.Product
import ru.myfit.model.Profile
import ru.myfit.nutrition.BodyAssess
import ru.myfit.nutrition.DayTotals
import ru.myfit.nutrition.WeightTrend
import ru.myfit.scanner.ScannerScreen
import ru.myfit.settings.BackupScreen
import ru.myfit.settings.HuaweiImportScreen
import ru.myfit.settings.HuaweiImportSummary
import ru.myfit.settings.MyProductRowUi
import ru.myfit.settings.MyProductsScreen
import ru.myfit.settings.ProfileFormScreen
import ru.myfit.settings.NormsCard
import ru.myfit.settings.ReminderRowUi
import ru.myfit.settings.SettingsScreen
import ru.myfit.settings.TrendsScreen
import ru.myfit.settings.WeightScreen
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfOverlayScreen
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate
import ru.myfit.ui.glassIconPlaque
import java.time.LocalDateTime

/**
 * Корневой экран (UI-DOC §3.0 FROZEN): NavigationBar Дневник | Ассистент |
 * [скан-FAB] | Настройки + аватар Профиля в TopAppBar Дневника — без
 * androidx.navigation (заморожено ТЗ §3.2). Профиль и MISS-очередь — оверлеи
 * по Saver-флагам [Overlays]. Нормы end-to-end: ProfileRepository →
 * NormsCalculator → norms_daily (targetKcal кольца — не константа); ключ дня —
 * DayBoundary (сутки 04:00).
 */

// Пак ui3_* (декабрь 2026): табы и FAB — векторные монохромные глифы через
// MfGlyph (Icon тонирует ролью темы, §1.1); пиксель-арт myfit_ui_* из
// интерфейса убраны. Плашки glassIconPlaque сохранены (§1.8).
// Структура навигации (§3.0 FROZEN) не меняется.
private enum class Tab(val label: String, val glyph: Int, val glyphActive: Int) {
    // Duum 13.12 (docs/research/2026-12-13-icon-style-research.md §4.1):
    // неактивный таб — outline ui3_*, активный — filled ui3f_*.
    DIARY("Дневник", MfGlyph.diary, MfGlyph.diaryFilled),
    ASSISTANT("Ассистент", MfGlyph.chat, MfGlyph.chatFilled),
    SETTINGS("Настройки", MfGlyph.gear, MfGlyph.gearFilled),
}

private val TabSaver: Saver<Int, Int> = Saver(save = { it }, restore = { it })

/**
 * Ключ «сегодня» для Дневника — сутки 04:00 (DayBoundary, ТЗ §5.1 п.0), а не
 * LocalDate.now(): поздний ужин в 01:30 принадлежит вчерашнему дню.
 * Вынесено в чистый объект ради host-теста (AppContainer-график не поднимается на JVM).
 */
object DiaryDayKey {
    fun keyAt(now: LocalDateTime): String = DayBoundary.dayKeyString(now)

    /** Подпись дня по-русски («13 декабря 2026») для топ-бара Дневника. */
    fun dateLabelRu(dayKey: String): String {
        val date = runCatching { java.time.LocalDate.parse(dayKey) }
            .getOrElse { java.time.LocalDate.now() }
        return date.format(
            java.time.format.DateTimeFormatter.ofPattern(
                "d MMMM yyyy",
                java.util.Locale.forLanguageTag("ru"),
            ),
        )
    }
}

@Composable
fun MainScreen(
    container: AppContainer,
    openDiaryOnStart: Boolean = false,
    openWeighInOnStart: Boolean = false,
    onDiaryStartConsumed: () -> Unit = {},
) {
    var tab by rememberSaveable(stateSaver = TabSaver) { mutableIntStateOf(0) }
    val overlays = rememberSaveable(saver = Overlays.Saver) { Overlays() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val catalogVm = remember(container) {
        CatalogViewModel(
            catalog = container.catalogRepository,
            missQueue = container.missQueue,
            userProducts = container.userProducts,
            diary = container.diaryRepository,
            // Недавние из дневника под строкой поиска (поправки 17.12).
            recent = container.recentProducts,
        )
    }
    var grams by rememberSaveable { mutableStateOf(100) }
    // Поправки владельца 17.12: приём пищи, выбранный в сетке «Приёмы пищи»,
    // доезжает до карточки граммовки — запись пишется на него, а не на
    // guessByHour (имя enum MealType; null — сброс, поведение как раньше).
    var pendingMeal by rememberSaveable { mutableStateOf<String?>(null) }

    // M3 «Аналог по КБЖУ» (ТЗ §6.3 VK-2): состояние загрузки/выдачи для
    // карточки дня (только vv-товары; чистые — analogDelta/AnalogsSheet).
    var analogItems by remember { mutableStateOf<List<AnalogItem>>(emptyList()) }
    var analogsBusy by remember { mutableStateOf(false) }
    var analogsShown by remember { mutableStateOf(false) }
    var analogsError by remember { mutableStateOf<String?>(null) }

    // ── Данные дня: ключ «сегодня» от DayBoundary (сутки 04:00, ТЗ §5.1 п.0).
    // М4.7 «Обзор прошлых дней»: selectedDay=null → сегодня; тап по дате в
    // топ-баре открывает календарь, «Сегодня» возвращает (ввод не теряется —
    // все записи пишутся сразу в БД на выбранный день). ──────────────────────
    val realToday = remember { DiaryDayKey.keyAt(LocalDateTime.now()) }
    var selectedDay by rememberSaveable { mutableStateOf<String?>(null) }
    val todayKey = selectedDay ?: realToday
    // Поправки владельца 17.12: свайп по дате в топ-баре — ±1 день. Новый
    // ключ = LocalDate.parse(текущий).plusDays(±1); «сегодня» → selectedDay=
    // null (кнопка «Сегодня» и BackHandler не ломаются), иначе — строка ключа.
    fun shiftDay(deltaDays: Long) {
        val next = runCatching {
            java.time.LocalDate.parse(todayKey).plusDays(deltaDays).toString()
        }.getOrNull() ?: return
        selectedDay = if (next == realToday) null else next
    }
    var totals by remember { mutableStateOf(DayTotals.Zero) }
    var norms by remember { mutableStateOf<Norms?>(null) }
    var profile by remember { mutableStateOf<Profile?>(null) }
    var profileRev by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(todayKey, profileRev) {
        withContext(Dispatchers.IO) {
            totals = runCatching { container.diaryRepository.dayTotals(todayKey) }
                .getOrDefault(DayTotals.Zero)
            profile = runCatching { container.profileRepository.load() }.getOrNull()
            // Нормы end-to-end: пересчёт по профилю+весу с upsert norms_daily —
            // только на РЕАЛЬНОЕ сегодня (исторический день не переписываем);
            // для просматриваемого дня — сохранённая строка норм того дня.
            val baseNorms = (if (todayKey == realToday) container.refreshTodayNorms() else null)
                ?: runCatching { container.profileRepository.loadNorms(todayKey) }.getOrNull()
            // VK-5: NEAT-надбавка к норме от шагов ПРОСМАТРИВАЕМОГО дня
            // (кап ±10 %, пол РПП — внутри NeatAdapter; weight = последний вес).
            norms = if (baseNorms != null) {
                val stepsToday = runCatching {
                    container.trendRepository.stepsRange(todayKey, todayKey).firstOrNull()?.steps
                }.getOrNull()
                val w = runCatching { container.lastWeightKg() }.getOrNull()
                val sx = profile?.sex
                if (w != null && sx != null) {
                    ru.myfit.nutrition.NeatAdapter.adjust(baseNorms, stepsToday, w, sx)
                } else {
                    baseNorms
                }
            } else {
                null
            }
        }
    }
    // AMENDMENTS-V1.3 A-3 «нагрузка»: шаги ПРОСМАТРИВАЕМОГО дня одним днём
    // (steps_daily через trendRepository, тем же LaunchedEffect-ключом, что
    // данные дня — дублей загрузки нет). null = день — дыра (нет строк
    // hc/sensor/zip/manual): чип не показывается, ноль не выдумываем
    // (research §3, C-4).
    var stepsOfDay by remember {
        mutableStateOf<ru.myfit.data.TrendRepository.StepsDay?>(null)
    }
    var stepsRev by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(todayKey, stepsRev) {
        stepsOfDay = withContext(Dispatchers.IO) {
            runCatching {
                container.trendRepository.stepsRange(todayKey, todayKey).firstOrNull()
            }.getOrNull()
        }
    }
    // Дашборд Дневника 13.12 (образец владельца): неделя шагов, вода, ккал по
    // приёмам пищи, пульс покоя — одним днём/неделей, тем же ключом дня.
    var dashWeekSteps by remember { mutableStateOf<List<Pair<String, Int?>>>(emptyList()) }
    var dashWaterMl by remember { mutableStateOf<Int?>(null) }
    var dashMealTotals by remember {
        mutableStateOf<Map<ru.myfit.model.MealType, Double>>(emptyMap())
    }
    var dashRestingHr by remember { mutableStateOf<Int?>(null) }
    var dashRev by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(todayKey, dashRev) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val from = java.time.LocalDate.parse(todayKey).minusDays(6).toString()
                val byDay = container.trendRepository.stepsRange(from, todayKey)
                    .associate { it.day to it.steps }
                val week = (0L..6L).map { off ->
                    val d = java.time.LocalDate.parse(todayKey).minusDays(6 - off).toString()
                    d to byDay[d]
                }
                DashboardDayData(
                    weekSteps = week,
                    waterMl = container.waterRepository.mlFor(todayKey),
                    mealTotals = container.diaryRepository.mealTotalsByType(todayKey),
                    restingHr = container.vitalsRepository.forDay(todayKey)?.restingHr,
                )
            }.getOrNull()
        }
        if (loaded != null) {
            dashWeekSteps = loaded.weekSteps
            dashWaterMl = loaded.waterMl
            dashMealTotals = loaded.mealTotals
            dashRestingHr = loaded.restingHr
        }
    }
    LaunchedEffect(openDiaryOnStart) {
        if (openDiaryOnStart) {
            tab = Tab.DIARY.ordinal
            overlays.profileOpen = false
            onDiaryStartConsumed()
        }
    }
    // M4-A: тап уведомления «Взвеситесь» → Дневник + диалог «Взвеситься».
    LaunchedEffect(openWeighInOnStart) {
        if (openWeighInOnStart) {
            tab = Tab.DIARY.ordinal
            overlays.profileOpen = false
            overlays.weighInOpen = true
        }
    }

    // ── Фото профиля: съёмка/файл через стандартные диалоги, хранение в
    // filesDir/avatar.png (AvatarStore). Ошибки — русская строка-тост статусом,
    // сырые исключения в UI не показываются. ──────────────────────────────────
    var avatar by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var avatarRev by rememberSaveable { mutableIntStateOf(0) }
    var avatarError by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(avatarRev) {
        avatar = withContext(Dispatchers.IO) { runCatching { AvatarStore.load(context) }.getOrNull() }
    }
    // Файл-приёмник TakePicture живёт в кэше, отдаётся камере через FileProvider.
    var cameraTarget by remember { mutableStateOf<Uri?>(null) }
    fun applyAvatar(uri: Uri?) {
        if (uri == null) return
        scope.launch(Dispatchers.IO) {
            val res = runCatching { AvatarStore.setFromUri(context, uri) }
            withContext(Dispatchers.Main) {
                if (res.isSuccess) { avatarError = null; avatarRev++ } else {
                    avatarError = "Не удалось установить фото — файл повреждён или недоступен."
                }
            }
        }
    }
    val takePhotoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { saved -> if (saved) applyAvatar(cameraTarget) }
    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri -> applyAvatar(uri) }

    // ── §B «Цели профиля»: предзаполнение + ИИ-уточнение (одно запрос-уточнение) ─
    var goalPrefill by remember { mutableStateOf<Double?>(null) }
    var goalsPrefillKcal by remember { mutableStateOf<Int?>(null) }
    var goalsPrefillBurn by remember { mutableStateOf<Int?>(null) }
    var goalAiNote by remember { mutableStateOf<String?>(null) }
    var goalAiRunning by remember { mutableStateOf(false) }
    LaunchedEffect(overlays.profileOpen) {
        if (!overlays.profileOpen) return@LaunchedEffect
        val (wKg, kcal, burn) = withContext(Dispatchers.IO) {
            Triple(
                runCatching { container.profileRepository.loadGoalWeightKg() }.getOrNull(),
                runCatching { ru.myfit.data.ProfileGoals(container.settings.asGoalsKv()).targetKcal() }.getOrNull(),
                runCatching { ru.myfit.data.ProfileGoals(container.settings.asGoalsKv()).targetBurnKcal() }.getOrNull(),
            )
        }
        goalPrefill = wKg
        goalsPrefillKcal = kcal
        goalsPrefillBurn = burn
        // ИИ-уточнение: один запрос, если профиль и вес есть и эндпоинт настроен.
        val weightNow = withContext(Dispatchers.IO) { runCatching { container.lastWeightKg() }.getOrNull() }
        val p = profile
        if (p != null && weightNow != null && !goalAiRunning) {
            goalAiRunning = true
            goalAiNote = null
            val note = withContext(Dispatchers.IO) {
                runCatching {
                    val engine = container.reportsEngine() ?: return@runCatching null
                    val age = ru.myfit.model.ageYears(
                        p.birthDate, DayBoundary.todayKey(LocalDateTime.now()).toString(),
                    )
                    val local = ru.myfit.nutrition.GoalSuggestion.suggest(
                        profile = p, weightKg = weightNow, ageYears = age,
                        targetWeightKg = goalPrefill, stepsActiveKcal = null,
                    )
                    val request = ru.myfit.inference.ChatRequest(
                        messages = listOf(
                            ru.myfit.inference.ChatMessage(
                                role = ru.myfit.inference.Role.USER,
                                content = "Профиль: ${p.sex}, ${age} лет, ${p.heightCm} см, " +
                                    "вес ${weightNow} кг, целевой вес ${goalPrefill ?: "не задан"} кг. " +
                                    "Локальный расчёт: поддержание ${local.maintainKcal} ккал, " +
                                    "цель рациона ${local.targetKcal} ккал, затраты ${local.burnKcal} ккал. " +
                                    "Дай короткий (до 3 предложений) комментарий по-русски об этих целях " +
                                    "для здорового взрослого; числа менять не нужно.",
                            ),
                        ),
                        maxTokens = 220,
                    )
                    val sb = StringBuilder()
                    engine.stream(request).collect { ev ->
                        if (ev is ru.myfit.inference.EngineEvent.Token) sb.append(ev.text)
                    }
                    sb.toString().trim().takeIf { it.isNotBlank() && it.length < 700 }
                }.getOrNull()
            }
            goalAiNote = note
            goalAiRunning = false
        }
    }

    // ── M4-A «Вес»: журнал/график (оверлей) и напоминания (Настройки) ────────
    var weightRev by rememberSaveable { mutableIntStateOf(0) }
    var weightEntries by remember { mutableStateOf<List<WeightTrend.Entry>>(emptyList()) }
    var goalWeightKg by remember { mutableStateOf<Double?>(null) }
    var weightRangeDays by rememberSaveable { mutableIntStateOf(WeightTrend.RANGE_30) }
    // M5 §6.3 VK-3: недельный дефицит белка + позиции ВкусВилла (лениво,
    // только при открытом оверлее «Вес»; MCP-вызовы — в фоновом потоке).
    var proteinWeekDeficit by remember {
        mutableStateOf<ru.myfit.nutrition.ProteinShoppingList.WeekDeficit?>(null)
    }
    var proteinPortions by remember {
        mutableStateOf<List<ru.myfit.nutrition.ProteinShoppingList.Portion>>(emptyList())
    }
    var proteinLoading by remember { mutableStateOf(false) }
    var vvAvailable by remember { mutableStateOf(false) }
    LaunchedEffect(overlays.weightOpen, weightRev, profileRev) {
        if (!overlays.weightOpen) return@LaunchedEffect
        vvAvailable = withContext(Dispatchers.IO) {
            runCatching {
                container.mcpRepository.servers()
                    .any { it.url == ru.myfit.mcp.McpRepository.VKUSVILL_URL && it.enabled }
            }.getOrDefault(false)
        }
        val normG = norms?.proteinG ?: 0.0
        val from = java.time.LocalDate.parse(realToday).minusDays(6).toString()
        val days = withContext(Dispatchers.IO) {
            runCatching {
                val start = java.time.LocalDate.parse(from)
                (0L..6L).map { off ->
                    val key = start.plusDays(off).toString()
                    ru.myfit.nutrition.ProteinShoppingList.DayProtein(
                        day = key,
                        proteinG = container.diaryRepository.dayTotals(key).proteinG,
                    )
                }
            }.getOrDefault(emptyList())
        }
        proteinWeekDeficit = ru.myfit.nutrition.ProteinShoppingList
            .weeklyDeficit(normG, days).takeUnless { it.daysWithData == 0 }
        if (vvAvailable && proteinWeekDeficit != null && !proteinWeekDeficit!!.closed) {
            proteinLoading = true
            val items = withContext(Dispatchers.IO) {
                runCatching {
                    ru.myfit.nutrition.ProteinShoppingList.searchRequests().flatMap { req ->
                        val env = container.vvToolCallRaw(req.tool, req.args)
                        ru.myfit.nutrition.ProteinShoppingList.parseItems(env)
                    }
                }.getOrDefault(emptyList())
            }
            proteinPortions = ru.myfit.nutrition.ProteinShoppingList
                .portionPlan(proteinWeekDeficit!!.deficitG, items)
            proteinLoading = false
        } else {
            proteinPortions = emptyList()
        }
    }
    LaunchedEffect(overlays.weightOpen, weightRev) {
        if (overlays.weightOpen) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    container.weightRepository.all().map {
                        WeightTrend.Entry(it.id, it.day, it.weightKg, it.source, it.createdAt)
                    } to runCatching { container.weightRepository.goalWeightKg() }.getOrNull()
                }.getOrDefault(emptyList<WeightTrend.Entry>() to null)
            }
            weightEntries = loaded.first
            goalWeightKg = loaded.second
        }
    }
    val weightSeriesFull = remember(weightEntries, goalWeightKg, weightRev) {
        WeightTrend.series(weightEntries, goalWeightKg)
    }
    val weightSeries = remember(weightSeriesFull, weightRangeDays, realToday) {
        WeightTrend.window(weightSeriesFull, weightRangeDays, realToday)
    }

    // ── «Дневной рацион» / «ИИ-анализ рациона» (поправки владельца 17.12): ──
    // список записей дня грузится только при открытом оверлее (своим rev —
    // после правки/удаления перечитываем); кэш последнего ответа ИИ живёт в
    // rememberSaveable, запуск генерации — строго по кнопке оверлея.
    var rationEntries by remember {
        mutableStateOf<List<ru.myfit.model.FoodEntry>>(emptyList())
    }
    var rationRev by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(overlays.rationOpen, overlays.aiAnalysisOpen, todayKey, rationRev) {
        // Записи дня нужны обоим оверлеям: список — «Рациону», признак «есть ли
        // что анализировать» — кнопке «ИИ-анализа» (сам промпт тянет список
        // заново на IO в момент запуска).
        if (overlays.rationOpen || overlays.aiAnalysisOpen) {
            rationEntries = withContext(Dispatchers.IO) {
                runCatching { container.diaryRepository.entriesForDay(todayKey) }
                    .getOrDefault(emptyList())
            }
        }
    }
    var rationAiAnswer by rememberSaveable { mutableStateOf<String?>(null) }
    var rationAiRunning by remember { mutableStateOf(false) }
    var rationAiError by remember { mutableStateOf<String?>(null) }
    /** Запуск ИИ-разбора по кнопке оверлея (повторный тап = перегенерация). */
    fun runRationAnalysis() {
        if (rationAiRunning) return
        rationAiRunning = true
        rationAiError = null
        // Снимки стейта для IO-ветки: compose-стейт читаем на Main заранее.
        val p = profile
        val n = norms
        val dayTotals = totals
        val goalKg = goalWeightKg
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val engine = container.reportsEngine()
                        ?: error("ИИ недоступен — настройте LLM-эндпоинт в Настройках")
                    val entries = runCatching {
                        container.diaryRepository.entriesForDay(todayKey)
                    }.getOrDefault(emptyList())
                    require(entries.isNotEmpty()) {
                        "Записей за день нет — нечего анализировать."
                    }
                    val weightNow = runCatching { container.lastWeightKg() }.getOrNull()
                    val age = p?.birthDate?.let { b ->
                        runCatching { ru.myfit.model.ageYears(b, realToday) }.getOrNull()
                    }
                    val mealLines = entries
                        .groupBy { it.mealType.labelRu }
                        .entries
                        .flatMap { (meal, rows) ->
                            rows.map { e ->
                                "- $meal: ${e.productName} — ${e.grams.toInt()} г, " +
                                    "${e.kcal.toInt()} ккал"
                            }
                        }
                        .take(40)
                        .joinToString(System.lineSeparator())
                    val stepsLine = runCatching {
                        container.trendRepository.stepsRange(todayKey, todayKey)
                            .firstOrNull()?.steps
                    }.getOrNull()
                    val userPrompt = buildString {
                        appendLine("Дата: $todayKey.")
                        if (p != null) {
                            appendLine(
                                "Профиль: ${p.sex}, ${age ?: "?"} лет, ${p.heightCm} см, " +
                                    "вес ${weightNow ?: "?"} кг, " +
                                    "целевой вес ${goalKg ?: "не задан"} кг.",
                            )
                        }
                        if (n != null) {
                            appendLine(
                                "Нормы дня: ${n.targetKcal.toInt()} ккал, " +
                                    "Б ${n.proteinG.toInt()} г, Ж ${n.fatG.toInt()} г, " +
                                    "У ${n.carbG.toInt()} г.",
                            )
                        }
                        appendLine(
                            "Факт дня: ${dayTotals.kcal.toInt()} ккал, " +
                                "Б ${dayTotals.proteinG.toInt()} г, " +
                                "Ж ${dayTotals.fatG.toInt()} г, У ${dayTotals.carbG.toInt()} г.",
                        )
                        if (stepsLine != null) appendLine("Шаги дня: $stepsLine.")
                        appendLine("Записи дня:")
                        append(mealLines)
                    }
                    val request = ru.myfit.inference.ChatRequest(
                        systemPrompt = RationAnalysisPrompt.systemRu,
                        messages = listOf(
                            ru.myfit.inference.ChatMessage(
                                role = ru.myfit.inference.Role.USER,
                                content = userPrompt,
                            ),
                        ),
                        maxTokens = 900,
                    )
                    val sb = StringBuilder()
                    engine.stream(request).collect { ev ->
                        if (ev is ru.myfit.inference.EngineEvent.Token) {
                            sb.append(ev.text)
                            // Живой поток: снимок текста — на Main по мере токенов.
                            val snapshot = sb.toString()
                            scope.launch(Dispatchers.Main) { rationAiAnswer = snapshot }
                        }
                    }
                    sb.toString().trim()
                }
            }
            rationAiRunning = false
            outcome.fold(
                onSuccess = { answer -> rationAiAnswer = answer },
                // error(...)/require внутри — русские строки, показываем как есть.
                onFailure = { err ->
                    rationAiError = err.message
                        ?: "Анализ не получился. Попробуйте ещё раз."
                },
            )
        }
    }

    // ── Настройки: шаги (FGS-сенсор) + MISS-очередь + LLM-эндпоинты ──────────
    var stepsEnabled by remember {
        mutableStateOf(container.settings.getBool(AppContainer.KEY_STEPS_ENABLED, false))
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        stepsEnabled = granted
        container.settings.putBool(AppContainer.KEY_STEPS_ENABLED, granted)
        if (granted) {
            StepCounterService.ensureChannel(context)
            StepCounterService.start(context)
        }
    }
    // §C-5: POST_NOTIFICATIONS — запрос при первом включении тумблера напоминания.
    val notificationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* отказ — тумблеры живые, подсказка в строках Настроек не нужна v1 */ }
    var missItems by remember { mutableStateOf<List<MissQueue.MissItem>?>(null) }
    // M4-B Health Connect (:app-проводка ТЗ §6.1): статус + запрос разрешений
    // контрактом из :core:health; после granting — опрос шагов hc за сегодня.
    var hcAvailable by remember { mutableStateOf(false) }
    var hcGranted by remember { mutableStateOf(false) }
    val hcPermissionLauncher = rememberLauncherForActivityResult(
        ru.myfit.health.HealthConnectPermissions.requestContract(),
    ) { _ ->
        scope.launch {
            hcGranted = withContext(Dispatchers.IO) { container.healthConnectGranted() }
        }
        container.refreshHcStepsToday()
        // M4.5: те же granting-разрешения открывают сон/витальные — тянем их сразу.
        container.refreshHcDailyMetrics()
    }
    LaunchedEffect(Unit) {
        hcAvailable = withContext(Dispatchers.IO) { container.healthConnectAvailable() }
        if (hcAvailable) {
            hcGranted = withContext(Dispatchers.IO) { container.healthConnectGranted() }
        }
    }
    var lastWeightKg by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(overlays.missQueueOpen, overlays.manualOpen, overlays.weightOpen, weightRev, profileRev) {
        lastWeightKg = withContext(Dispatchers.IO) {
            container.lastWeightKg()
        }
        if (!overlays.manualOpen) {
            missItems = withContext(Dispatchers.IO) {
                runCatching { container.missQueue.unfilled() }.getOrDefault(emptyList())
            }
        }
    }
    // M5: список перечитывается (endpointsRev) после сохранения эндпоинта —
    // строка «LLM-эндпоинты» и чат-таб видят добавленную модель сразу.
    var endpointsRev by rememberSaveable { mutableIntStateOf(0) }
    val endpointsConfigured = remember(endpointsRev) {
        runCatching {
            LlmEndpointRepository(container.nutritionSqlGateway()).enabledEndpoints().isNotEmpty()
        }.getOrDefault(false)
    }

    // M5 «чат»: движок перечитывается при входе в таб Ассистента (эндпоинт
    // мог измениться в Настройках между входами).
    var chatEngine by remember { mutableStateOf<ru.myfit.inference.ChatEngine?>(null) }
    // Поправка 18.12: лента/ввод чата переживают уход с таба (безусловные табы
    // без потери состояния).
    val chatScreenCache = remember { ru.myfit.aichat.ChatScreenCache() }
    LaunchedEffect(tab, endpointsRev) {
        if (tab != Tab.ASSISTANT.ordinal) return@LaunchedEffect
        chatEngine = withContext(Dispatchers.IO) {
            runCatching { container.chatEngine() }.getOrNull()
        }
    }
    val chatToolRegistry = remember {
        ru.myfit.MyFitToolRegistry(
            diary = container.diaryRepository,
            profiles = container.profileRepository,
            trends = container.trendRepository,
            gateway = container.nutritionSqlGateway(),
            // Правка владельца 19.12: ассистент читает сон/вес/витальные
            // (таблицы общие с импортом и облаком Huawei Health).
            sleep = container.sleepRepository,
            weight = container.weightRepository,
            vitals = container.vitalsRepository,
        )
    }

    // M5 «фото этикетки»: снимок → vision → форма правки → запись в Дневник.
    var labelCaptureError by remember { mutableStateOf<String?>(null) }

    // M5 «О программе»: системная информация (снимок один раз) + подпись темы.
    val aboutDeviceInfo = remember {
        val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE)
            as? android.app.ActivityManager
        val mem = android.app.ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mem)
        ru.myfit.settings.DeviceInfo(
            model = android.os.Build.MODEL,
            brand = android.os.Build.BRAND,
            androidVersion = android.os.Build.VERSION.RELEASE,
            sdkInt = android.os.Build.VERSION.SDK_INT,
            build = android.os.Build.DISPLAY ?: android.os.Build.ID,
            totalRamBytes = if (mem.totalMem > 0L) mem.totalMem else null,
        )
    }
    // Подпись текущей темы для «О программе» (правка 13.12: режим + Omarchy-тема).
    val themeState = container.themeState
    val aboutThemeLabel = themeState.label()

    // M5 «Визуальная оценка тела»: кадры в cache/body_photos (вне БД),
    // гейт — capabilities.vision включённого эндпоинта (последний снимок).
    val bodyPhotoFiles = remember {
        BodyAssess.PhotoKind.entries.associateWith {
            java.io.File(context.cacheDir, "body_photos/" + it.dbKey + ".jpg")
        }
    }
    var bodyPhotoRev by rememberSaveable { mutableIntStateOf(0) }
    var bodyAssessState by remember {
        mutableStateOf<ru.myfit.nutrition.BodyAssess.AssessOutcome?>(null)
    }
    var bodyAssessRunning by remember { mutableStateOf(false) }
    var bodyVisionAvailable by remember { mutableStateOf(false) }
    var bodyPhotoCameraTarget by remember { mutableStateOf<BodyAssess.PhotoKind?>(null) }
    var bodyPhotoPickTarget by remember { mutableStateOf<BodyAssess.PhotoKind?>(null) }
    LaunchedEffect(overlays.weightOpen, endpointsRev) {
        bodyVisionAvailable = withContext(Dispatchers.IO) {
            runCatching {
                LlmEndpointRepository(container.nutritionSqlGateway())
                    .enabledEndpoints().firstOrNull()?.capabilities()?.vision == true
            }.getOrDefault(false)
        }
    }
    val bodyCameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { ok ->
        val kind = bodyPhotoCameraTarget
        bodyPhotoCameraTarget = null
        if (ok && kind != null) bodyPhotoRev++
    }
    val bodyPickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        val kind = bodyPhotoPickTarget
        bodyPhotoPickTarget = null
        if (uri != null && kind != null) {
            val file = bodyPhotoFiles.getValue(kind)
            scope.launch(Dispatchers.IO) {
                runCatching {
                    file.parentFile?.mkdirs()
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                withContext(Dispatchers.Main) { bodyPhotoRev++ }
            }
        }
    }

    // ── Бюджет ИИ (research token-budget 13.12) ──────────────────────────────
    // Снимок состояния для оверлея «Бюджет ИИ» и строки Настроек; перечитывается
    // при открытии оверлея и после сохранения лимита (budgetRev).
    var aiBudgetTokens by remember { mutableStateOf(0L) }
    var aiBudgetUsed by remember { mutableStateOf(0L) }
    var aiBudgetByOrigin by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var aiBudgetRev by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(overlays.aiBudgetOpen, aiBudgetRev, tab) {
        // Снимок нужен и строке Настроек (тап ещё не открыл оверлей) — читаем
        // при входе в таб «Настройки» и при каждом открытии/сохранении оверлея.
        if (tab != Tab.SETTINGS.ordinal && !overlays.aiBudgetOpen) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                aiBudgetTokens = container.settings.getLong(AppContainer.KEY_AI_BUDGET_TOKENS, 0L)
                val period = ru.myfit.inference.AiBudget.periodKeyOf(System.currentTimeMillis())
                aiBudgetUsed = container.aiUsageStore.usedInPeriod(period)
                aiBudgetByOrigin = container.aiUsageStore.periodSumByOrigin(period)
            }
        }
    }
    // Баннер 80 % (ux FROZEN 2): при старте приложения один раз в сутки
    // (дедуп ai_warn_shown_on в SettingsKv) — плашка над контентом Дневника
    // на сессию. Ступень 95/100 баннером 80 не перекрывается — показываем
    // и при больших ступенях (констатация, без паники).
    var aiWarnBanner by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching {
                val budget = container.settings.getLong(AppContainer.KEY_AI_BUDGET_TOKENS, 0L)
                if (budget <= 0L) return@runCatching
                val warnPct = container.settings.getInt(
                    AppContainer.KEY_AI_BUDGET_WARN_PCT,
                    ru.myfit.inference.AiBudget.DEFAULT_WARN_PCT,
                )
                val used = container.aiUsageStore.usedCurrentPeriod()
                if (used * 100L < budget * warnPct) return@runCatching
                val today = java.time.LocalDate.now().toString()
                if (container.settings.getString(AppContainer.KEY_AI_WARN_SHOWN_ON, null) == today) {
                    return@runCatching
                }
                val percent = ((used * 100L) / budget).toInt()
                aiWarnBanner = "Использовано $percent % месячного бюджета ИИ. " +
                    "Полный расход и лимит — в Настройках."
                container.settings.putString(AppContainer.KEY_AI_WARN_SHOWN_ON, today)
            }
        }
    }

    // ── M3 «Мои товары» (Настройки → Данные, ТЗ §9.1.5/§8.2) ─────────────────
    var myProductsQuery by rememberSaveable { mutableStateOf("") }
    var myProductsRows by remember { mutableStateOf<List<MyProductRowUi>>(emptyList()) }
    var myProductsRev by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(overlays.myProductsOpen, myProductsQuery, myProductsRev) {
        if (overlays.myProductsOpen) {
            myProductsRows = withContext(Dispatchers.IO) {
                runCatching {
                    container.userProductsRepository.list(myProductsQuery).map { p ->
                        // override-правило §8.2: свой товар с gtin перекрывает справочный.
                        val overridesCatalog = p.gtin != null && runCatching {
                            container.nutritionSqlGateway()
                                .query("SELECT 1 FROM products WHERE gtin=? LIMIT 1", listOf(p.gtin))
                                .isNotEmpty()
                        }.getOrDefault(false)
                        MyProductRowUi(
                            id = p.id,
                            name = p.name,
                            kcal100g = p.kcal100g,
                            brand = p.brand,
                            hasOverride = overridesCatalog,
                            pushPending = p.offPushStatus == "pending",
                        )
                    }
                }.getOrDefault(emptyList())
            }
        }
    }

    // ── M3 «Резервная копия» (Настройки → Данные, ТЗ §9.1.5/A-M1) ────────────
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var backupImportCounts by remember { mutableStateOf<Map<String, Int>?>(null) }
    var backupProfileExists by remember { mutableStateOf(false) }
    LaunchedEffect(overlays.backupOpen) {
        if (overlays.backupOpen) {
            backupProfileExists = withContext(Dispatchers.IO) {
                runCatching { container.profileRepository.load() != null }.getOrDefault(false)
            }
        }
    }

    // ── M4-A «Напоминания» (Настройки, ТЗ §4.15): состояние из ReminderStore ──
    var dinnerReminder by remember { mutableStateOf(ReminderRowUi(false, ReminderKind.DINNER_LOG.defaultTime)) }
    var weighInReminder by remember { mutableStateOf(ReminderRowUi(false, ReminderKind.WEIGH_IN.defaultTime)) }
    // AMENDMENTS-V1.3 §C-3: ритуальные напоминания о воде и движении.
    var waterReminder by remember { mutableStateOf(ReminderRowUi(false, ReminderKind.WATER_LOG.defaultTime)) }
    var workoutReminder by remember { mutableStateOf(ReminderRowUi(false, ReminderKind.WORKOUT_LOG.defaultTime)) }
    var remindersRev by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(tab, remindersRev) {
        if (tab == Tab.SETTINGS.ordinal) {
            val (dinner, weighIn) = withContext(Dispatchers.IO) {
                container.reminderState(ReminderKind.DINNER_LOG) to
                    container.reminderState(ReminderKind.WEIGH_IN)
            }
            dinnerReminder = ReminderRowUi(dinner.first, dinner.second)
            weighInReminder = ReminderRowUi(weighIn.first, weighIn.second)
            val (water, workout) = withContext(Dispatchers.IO) {
                container.reminderState(ReminderKind.WATER_LOG) to
                    container.reminderState(ReminderKind.WORKOUT_LOG)
            }
            waterReminder = ReminderRowUi(water.first, water.second)
            workoutReminder = ReminderRowUi(workout.first, workout.second)
        }
    }

    // ── M4-A «Импорт из Huawei Health» (Настройки → Данные, ТЗ §6.2 Tier 1) ──
    var huaweiBusy by remember { mutableStateOf(false) }
    var huaweiStatus by remember { mutableStateOf<String?>(null) }
    var huaweiReport by remember { mutableStateOf<HuaweiImportSummary?>(null) }
    // «Huawei Health» (облако аккаунта, 19.12): состояние оверлея — над when(tab),
    // переживает смену таба и поворот (паттерн holder).
    var huaweiCloudBusy by remember { mutableStateOf(false) }
    var huaweiCloudError by remember { mutableStateOf<String?>(null) }
    var huaweiCloudStatus by remember { mutableStateOf<String?>(null) }

    // ── Графики динамики (CHARTS-DESIGN §5): оверлей «Динамика», читатель
    // грузится по открытию/смене вкладки/диапазона; диапазон — SettingsKv. ────
    var trendsTab by rememberSaveable { mutableIntStateOf(0) }
    var trendRangeDays by rememberSaveable {
        mutableIntStateOf(container.settings.getInt("trend_range_days", 30))
    }
    var trendsLoading by remember { mutableStateOf(false) }
    var trendsError by remember { mutableStateOf<String?>(null) }
    var trendSteps by remember { mutableStateOf<List<ru.myfit.data.TrendRepository.StepsDay>>(emptyList()) }
    var trendNutrition by remember { mutableStateOf<List<ru.myfit.data.TrendRepository.NutritionDay>>(emptyList()) }
    var trendNorms by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var trendSleep by remember { mutableStateOf<List<ru.myfit.data.SleepDay>>(emptyList()) }
    var trendVitals by remember { mutableStateOf<List<ru.myfit.data.VitalsDay>>(emptyList()) }
    LaunchedEffect(overlays.trendsOpen, trendsTab, trendRangeDays) {
        if (!overlays.trendsOpen) return@LaunchedEffect
        trendsLoading = true
        trendsError = null
        val toDay = realToday
        val fromDay = java.time.LocalDate.parse(realToday)
            .minusDays((trendRangeDays - 1).coerceAtLeast(0).toLong()).toString()
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                when (trendsTab) {
                    0 -> trendSteps = container.trendRepository.stepsRange(fromDay, toDay)
                    1 -> {
                        trendNutrition = container.trendRepository.nutritionRange(fromDay, toDay)
                        trendNorms = container.trendRepository.normTargetsRange(fromDay, toDay)
                    }
                    2 -> trendSleep = container.sleepRepository.range(fromDay, toDay)
                    else -> trendVitals = container.vitalsRepository.range(fromDay, toDay)
                }
            }
        }
        if (ok.isFailure) trendsError = "Не удалось загрузить данные графиков."
        trendsLoading = false
    }

    // ── «Данные» (правка владельца 19.12): все загруженные данные здоровья ──
    var huaweiDataSteps by remember { mutableStateOf<List<ru.myfit.data.TrendRepository.StepsDay>>(emptyList()) }
    var huaweiDataSleep by remember { mutableStateOf<List<ru.myfit.data.SleepDay>>(emptyList()) }
    var huaweiDataWeight by remember { mutableStateOf<List<ru.myfit.data.WeightEntry>>(emptyList()) }
    var huaweiDataVitals by remember { mutableStateOf<List<ru.myfit.data.VitalsDay>>(emptyList()) }
    var huaweiDataLoading by remember { mutableStateOf(false) }
    var huaweiDataError by remember { mutableStateOf<String?>(null) }
    var huaweiDataAiAnswer by remember { mutableStateOf<String?>(null) }
    var huaweiDataAiRunning by remember { mutableStateOf(false) }
    var huaweiDataAiError by remember { mutableStateOf<String?>(null) }
    val huaweiDataHasRows =
        huaweiDataSteps.isNotEmpty() || huaweiDataSleep.isNotEmpty() ||
            huaweiDataWeight.isNotEmpty() || huaweiDataVitals.isNotEmpty()
    LaunchedEffect(overlays.huaweiDataOpen) {
        if (!overlays.huaweiDataOpen) return@LaunchedEffect
        huaweiDataLoading = true
        huaweiDataError = null
        val toDay = realToday
        val fromDay = java.time.LocalDate.parse(realToday).minusDays(364).toString()
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                huaweiDataSteps = container.trendRepository.stepsRange(fromDay, toDay)
                huaweiDataSleep = container.sleepRepository.range(fromDay, toDay)
                huaweiDataWeight = container.weightRepository.all()
                huaweiDataVitals = container.vitalsRepository.range(fromDay, toDay)
            }
        }
        if (ok.isFailure) huaweiDataError = "Не удалось загрузить данные."
        huaweiDataLoading = false
    }

    /** Анализ ИИ страницы «Данные» — движок/поток как runRationAnalysis. */
    fun runHuaweiDataAnalysis() {
        if (huaweiDataAiRunning) return
        huaweiDataAiRunning = true
        huaweiDataAiError = null
        val steps = huaweiDataSteps
        val sleep = huaweiDataSleep
        val weight = huaweiDataWeight
        val vitals = huaweiDataVitals
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val engine = container.reportsEngine()
                        ?: error("ИИ недоступен — настройте LLM-эндпоинт в Настройках")
                    val userPrompt = buildString {
                        appendLine("Данные здоровья пользователя за последний год " +
                            "(из приложения MyFit, источник — Huawei Health / телефон / вручную).")
                        appendLine("Шаги (день, шагов):")
                        steps.takeLast(60).forEach { appendLine("- ${it.day}: ${it.steps}") }
                        appendLine("Сон (день, длительность мин, глубокий/REM мин):")
                        sleep.takeLast(60).forEach {
                            appendLine("- ${it.day}: ${it.durationMin}" +
                                (it.deepMin?.let { d -> ", глуб $d" } ?: "") +
                                (it.remMin?.let { r -> ", REM $r" } ?: ""))
                        }
                        appendLine("Вес (день, кг):")
                        weight.takeLast(60).forEach { appendLine("- ${it.day}: ${it.weightKg}") }
                        appendLine("Витальные (день, пульс покоя, HRV мс, SpO2 %, жир %):")
                        vitals.takeLast(60).forEach {
                            appendLine("- ${it.day}: ${it.restingHr ?: "-"}, ${it.hrvMs ?: "-"}, " +
                                "${it.spo2Avg ?: "-"}, ${it.bodyFatPct ?: "-"}")
                        }
                    }
                    val request = ru.myfit.inference.ChatRequest(
                        systemPrompt = "Ты — внимательный спортивный аналитик. Дай структурированный " +
                            "разбор данных здоровья по-русски: ОБЩАЯ КАРТИНА, ШАГИ/АКТИВНОСТЬ, СОН, " +
                            "ВЕС, ВОССТАНОВЛЕНИЕ (пульс/HRV), ВЫВОДЫ, РЕКОМЕНДАЦИИ (маркированные " +
                            "списки -). Не выдумывай числа, которых нет в данных.",
                        messages = listOf(
                            ru.myfit.inference.ChatMessage(
                                role = ru.myfit.inference.Role.USER,
                                content = userPrompt,
                            ),
                        ),
                        maxTokens = 1000,
                    )
                    val sb = StringBuilder()
                    engine.stream(request).collect { ev ->
                        if (ev is ru.myfit.inference.EngineEvent.Token) {
                            sb.append(ev.text)
                            val snapshot = sb.toString()
                            scope.launch(Dispatchers.Main) { huaweiDataAiAnswer = snapshot }
                        }
                    }
                    sb.toString().trim()
                }
            }
            huaweiDataAiRunning = false
            outcome.fold(
                onSuccess = { answer -> huaweiDataAiAnswer = answer },
                onFailure = { err ->
                    huaweiDataAiError = err.message ?: "Анализ не получился. Попробуйте ещё раз."
                },
            )
        }
    }

    // ── Генеративные отчёты (REPORTS-DESIGN §5.4): оверлей «Отчёты»,
    // stage-машина в :app (экран :feature:reports безContext-чистый). ────────
    var reportsStage by remember {
        mutableStateOf<ReportsStage>(ReportsStage.Catalog)
    }
    var reportsSummaries by remember { mutableStateOf<List<ReportSummary>>(emptyList()) }
    var reportEvents by remember { mutableStateOf<List<SectionProgress>>(emptyList()) }
    var reportGenerating by remember { mutableStateOf(false) }
    var reportBusy by remember { mutableStateOf(false) }
    var reportGenerationJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // «Лимит токенов исчерпан» — из очереди «бюджет токенов» (ROADMAP п.5);
    // пока гейт открыт (budgetGate = { true }), плашка не появляется.
    var reportBudgetWarning by remember { mutableStateOf<String?>(null) }
    var reportExportError by remember { mutableStateOf<String?>(null) }
    var reportsError by remember { mutableStateOf<String?>(null) }
    // Открытый отчёт переживает поворот: в Saver — только id, md перечитаем.
    val reportPreviewId = rememberSaveable { mutableStateOf<Long?>(null) }

    // ── Синхронизация Yandex.Disk (SYNC-DESIGN §5/§8): оверлей «Синхронизация»,
    // панель :feature:settings безContext-чистая, сеть — здесь на IO. ─────────
    var syncBusy by remember { mutableStateOf(false) }
    var syncStatus by remember { mutableStateOf<String?>(null) }
    var syncError by remember { mutableStateOf<String?>(null) }
    var syncAuthorized by remember { mutableStateOf(false) }
    var syncWaiting by remember { mutableStateOf(false) }
    var syncLastSyncAt by remember { mutableStateOf<String?>(null) }
    // План pull: UI-модель панели + скачанный json (подтверждение применяет его).
    var syncPullPlan by remember { mutableStateOf<SyncPullPlanUi?>(null) }
    var syncPullJson by remember { mutableStateOf<String?>(null) }

    fun syncRefreshState() {
        syncAuthorized = container.syncTokens.isAuthorized()
        syncWaiting = container.syncTokens.pkcePending() != null
        val lastMs = container.syncKv.getLong("yd_last_sync_at", 0L)
        syncLastSyncAt = if (lastMs > 0L) {
            java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.forLanguageTag("ru"))
                .format(java.util.Date(lastMs))
        } else null
    }
    LaunchedEffect(overlays.syncOpen) {
        if (overlays.syncOpen) syncRefreshState()
    }
    LaunchedEffect(overlays.reportsOpen) {
        if (!overlays.reportsOpen) return@LaunchedEffect
        reportsSummaries = withContext(Dispatchers.IO) {
            runCatching { container.reportsRepository.history() }.getOrDefault(emptyList())
        }
        reportPreviewId.value?.let { id ->
            val loaded = withContext(Dispatchers.IO) {
                runCatching { container.reportsRepository.get(id) }.getOrNull()
            }
            if (loaded != null) reportsStage = ReportsStage.Preview(loaded)
        }
    }

    /**
     * Правка владельца 19.12 — главный путь: вставленный готовый токен.
     * Проверка «боевым» GET папки приложения (verify_token Яндекса мёртв):
     * принят → сохраняем как external-токен и чистим незавершённый PKCE;
     * отказ → русская ошибка, старое состояние не трогаем.
     */
    fun syncApplyToken(token: String) {
        if (token.isBlank()) return
        syncBusy = true
        syncError = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    ru.myfit.sync.DiskApi.probeToken(container.syncTransport, token)
                        ?.let { error(it) } // русская строка → SyncDiskException
                    container.syncTokens.saveExternalToken(token)
                    // OAuth-граф с другим токеном больше не нужен.
                    container.syncTokens.clearPkcePending()
                }
            }
            syncBusy = false
            if (outcome.isFailure) {
                syncError = outcome.exceptionOrNull()?.message
                    ?: "Токен не подошёл. Проверьте и повторите."
            }
            syncRefreshState()
        }
    }

    // Возврат OAuth-редиректа (myfit://oauth, §5.2): две формы.
    // a) code&state — классика PKCE: обмен кода на токены;
    // b) implicit (#access_token=…) — токен из адресной строки приходит сам,
    //    принимаем его тем же путём, что вставку вручную (правка 19.12: без
    //    этой ветки «Разрешить» в браузере выглядел как «авторизация не работает»).
    LaunchedEffect(Unit) {
        container.oauthRedirectUri.collect { uriStr ->
            if (uriStr == null) return@collect
            container.oauthRedirectUri.value = null
            val pending = container.syncTokens.pkcePending()
            val uri = android.net.Uri.parse(uriStr)
            val code = uri.getQueryParameter("code")
            val state = uri.getQueryParameter("state")
            val error = uri.getQueryParameter("error")
            val implicitToken = uri.fragment
                ?.split('&')
                ?.firstOrNull { it.startsWith("access_token=") }
                ?.removePrefix("access_token=")
                ?.takeIf { it.isNotBlank() }
            if (implicitToken != null) {
                syncApplyToken(implicitToken)
                return@collect
            }
            syncBusy = true
            syncError = null
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    require(code != null && pending != null && state == pending.state) {
                        if (error != null) "Яндекс отклонил вход. Попробуйте ещё раз."
                        else "Ссылка входа устарела. Начните вход заново."
                    }
                    val bundle = container.syncOAuth.exchangeCode(code, pending.codeVerifier)
                    container.syncTokens.saveTokens(bundle)
                    container.syncTokens.clearPkcePending()
                }
            }
            syncBusy = false
            if (outcome.isFailure) {
                syncError = outcome.exceptionOrNull()?.message
                    ?: "Не удалось завершить вход. Попробуйте ещё раз."
            }
            syncRefreshState()
        }
    }

    fun syncLogin() {
        val pending = ru.myfit.sync.PkcePending(
            codeVerifier = ru.myfit.sync.Pkce.newCodeVerifier(),
            state = ru.myfit.sync.Pkce.newState(),
            startedAtMs = System.currentTimeMillis(),
        )
        container.syncTokens.savePkcePending(pending)
        val url = container.syncOAuth.buildAuthUrl(
            pending, container.syncTokens.deviceId().orEmpty(),
            container.syncTokens.deviceName(),
        )
        runCatching {
            context.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)),
            )
        }.onFailure { syncError = "Не удалось открыть браузер для входа." }
        syncRefreshState()
    }

    fun syncManualCode(code: String) {
        val pending = container.syncTokens.pkcePending()
        if (pending == null || code.isBlank()) return
        syncBusy = true
        syncError = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val bundle = container.syncOAuth.exchangeCode(code, pending.codeVerifier)
                    container.syncTokens.saveTokens(bundle)
                    container.syncTokens.clearPkcePending()
                }
            }
            syncBusy = false
            if (outcome.isFailure) {
                syncError = outcome.exceptionOrNull()?.message
                    ?: "Код не подошёл. Проверьте и повторите."
            }
            syncRefreshState()
        }
    }

    fun syncPush() {
        syncBusy = true
        syncError = null
        syncStatus = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val json = BackupExportImport.exportJson(container.dataSqlGateway())
                    container.syncEngine.push(json)
                }
            }
            syncBusy = false
            when {
                outcome.isFailure -> syncError = "Не удалось выгрузить на Диск. Попробуйте ещё раз."
                outcome.getOrNull() is ru.myfit.sync.PushOutcome.Conflict ->
                    syncError = "На Диске есть более свежая копия другого устройства. " +
                        "Загрузите её или выгрузите повторно с перезаписью."
                else -> syncStatus = "Копия выгружена на Диск."
            }
            syncRefreshState()
        }
    }

    fun syncPlanPull() {
        syncBusy = true
        syncError = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { runCatching { container.syncEngine.planPull() } }
            syncBusy = false
            val plan = outcome.getOrNull()
            if (plan == null) {
                syncError = "Не удалось получить копию с Диска. Попробуйте ещё раз."
            } else {
                val fmt = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.forLanguageTag("ru"))
                val local = container.syncEngine.lastLocalSnapshot()
                syncPullJson = plan.remoteJson
                syncPullPlan = SyncPullPlanUi(
                    remoteExportedAtLabel = fmt.format(java.util.Date(plan.remoteExportedAtMs)),
                    localLabel = if (local.second != null && local.first > 0L) fmt.format(java.util.Date(local.first)) else null,
                    newerRemote = plan.remoteNewerThanLocal,
                )
            }
        }
    }

    fun syncApplyPull() {
        val json = syncPullJson ?: return
        syncBusy = true
        syncError = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    BackupExportImport.import(container.dataSqlGateway(), json)
                    container.syncEngine.recordPulled(json)
                }
            }
            syncBusy = false
            syncPullPlan = null
            syncPullJson = null
            if (outcome.isFailure) {
                syncError = "Копия с Диска не применилась. Данные на устройстве не изменены."
            } else {
                syncStatus = "Копия с Диска загружена и слита."
            }
            syncRefreshState()
        }
    }

    fun syncLogout() {
        syncBusy = true
        scope.launch {
            val token = withContext(Dispatchers.IO) {
                runCatching { container.syncTokens.ensureFreshToken() }.getOrNull()
            }
            if (token != null) {
                withContext(Dispatchers.IO) { runCatching { container.syncOAuth.revoke(token) } }
            }
            container.syncTokens.logout()
            syncBusy = false
            syncStatus = null
            syncError = null
            syncRefreshState()
        }
    }

    fun startReportGeneration(spec: ReportSpec) {
        reportGenerationJob?.cancel()
        reportEvents = emptyList()
        reportGenerating = true
        reportBusy = true
        reportsError = null
        reportBudgetWarning = null
        reportsStage = ReportsStage.Progress(events = emptyList(), generating = true)
        reportGenerationJob = scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    container.reportGenerator.generate(
                        spec = spec,
                        collector = container.reportDataCollector,
                    ) { progress ->
                        // Колбэк генератора из IO — в Compose-стейт через Dispatchers.Main;
                        // события живут прямо в stage.Progress (экран их рендерит).
                        scope.launch(Dispatchers.Main) {
                            reportEvents = reportEvents + progress
                            reportsStage = ReportsStage.Progress(reportEvents, true)
                        }
                    }
                }
            }
            reportGenerating = false
            reportBusy = false
            val generated = outcome.getOrNull()
            if (generated != null) {
                val id = withContext(Dispatchers.IO) {
                    runCatching {
                        container.reportsRepository.save(
                            SavedReport(
                                type = spec.type.id,
                                periodStart = spec.range.fromDay,
                                periodEnd = spec.range.toDay,
                                createdAt = System.currentTimeMillis(),
                                title = generated.title,
                                dry = generated.dryOnly,
                                md = generated.md,
                            ),
                        )
                    }.getOrDefault(0L)
                }
                reportPreviewId.value = id.takeIf { it > 0 }
                reportsSummaries = withContext(Dispatchers.IO) {
                    runCatching { container.reportsRepository.history() }.getOrDefault(emptyList())
                }
                reportsStage = ReportsStage.Preview(
                    StoredReport(
                        id = id, type = spec.type.id, periodStart = spec.range.fromDay,
                        periodEnd = spec.range.toDay, createdAt = System.currentTimeMillis(),
                        title = generated.title, dry = generated.dryOnly, md = generated.md,
                    ),
                )
            } else {
                reportsError = "Не удалось построить отчёт. Попробуйте ещё раз."
                reportsStage = ReportsStage.Catalog
            }
        }
    }

    // ── М4.7 глобальный «назад» (свайп системы): предыдущий оверлей/экран ────
    // 1) закрыть верхний оверлей (цепочка в OverlaysState.closeTopmostScreen);
    // 2) не главный таб → Дневник;
    // 3) смотрим прошлый день → возврат на сегодня (ввод в БД — не теряется);
    // 4) главный экран → запрос подтверждения выхода.
    var exitConfirm by remember { mutableStateOf(false) }
    // Поправка владельца 18.12: табы нижнего тулбара переключаются БЕЗУСЛОВНО
    // (подтверждение выхода из оверлея убрано); оверлеи закрываются при
    // переключении, ввод сохраняется (query — в catalogVm, граммовка/приём —
    // saveable, чат — ChatScreenCache).
    androidx.activity.compose.BackHandler(enabled = !exitConfirm) {
        when {
            overlays.closeTopmostScreen() -> Unit
            tab != Tab.DIARY.ordinal -> tab = Tab.DIARY.ordinal
            selectedDay != null -> selectedDay = null
            else -> exitConfirm = true
        }
    }
    if (exitConfirm) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { exitConfirm = false }) {
            Surface(
                // Аудит 14.12 (волна 2): литерал 20.dp → токен MfRadius.lg.
                shape = ru.myfit.ui.MfRadius.shapeLg,
                color = Color(LocalMfPalette.current.surface),
            ) {
                Column(modifier = Modifier.padding(MfSpace.s4)) {
                    Text("Выйти из MyFit?", style = MfText.titleMedium)
                    Text(
                        "Данные сохранены в приложении. Фоновый счётчик шагов продолжит работу.",
                        style = MfText.bodyMedium,
                        color = Color(LocalMfPalette.current.onSurfaceVariant),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End,
                    ) {
                        TextButton(
                            onClick = { exitConfirm = false },
                            modifier = Modifier.heightIn(min = MfSize.hitMin),
                        ) {
                            Text("Отмена", color = Color(LocalMfPalette.current.primary))
                        }
                        TextButton(
                            onClick = {
                                exitConfirm = false
                                (context as? android.app.Activity)?.finish()
                            },
                            modifier = Modifier.heightIn(min = MfSize.hitMin),
                        ) {
                            Text("Выйти", color = Color(LocalMfPalette.current.primary))
                        }
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            if (Tab.entries[tab] == Tab.DIARY && !overlays.profileOpen) {
                DiaryTopBar(
                    onOpenProfile = { overlays.profileOpen = true },
                    avatar = avatar,
                    dayKey = todayKey,
                    isToday = todayKey == realToday,
                    onPickDay = { overlays.datePickerOpen = true },
                    onBackToToday = { selectedDay = null },
                    // Поправки владельца 17.12: свайп по дате — ±1 день.
                    onShiftDay = ::shiftDay,
                )
            }
        },
        bottomBar = {
            ScanFabNavigationBar(
                tab = tab,
                onSelect = { index ->
                    // Поправка владельца 18.12: переход по любому табу
                    // безусловный; открытый оверлей закрываем цепочкой —
                    // состояние ввода при этом не теряется.
                    while (overlays.closeTopmostScreen()) { }
                    tab = index
                },
                onScan = {
                    overlays.lookupOpen = false
                    overlays.scannerOpen = MyFitFlags.SCANNER_ENABLED
                },
                onOpenHuawei = {
                    // Тот же безусловный переход, что у табов: открытый оверлей
                    // закрываем цепочкой, свой — оставляем (переоткрывается).
                    while (overlays.closeTopmostScreen()) { }
                    overlays.huaweiCloudOpen = true
                },
                huaweiActive = overlays.huaweiCloudOpen,
            )
        },
    ) { padding ->
        val content = Modifier.padding(padding)
        when (Tab.entries[tab]) {
            Tab.DIARY -> DiaryScreen(
                totals = totals,
                targetKcal = norms?.targetKcal ?: 0.0,
                displayName = profile?.name,
                distanceM = stepsOfDay?.distanceM,
                activeKcal = stepsOfDay?.activeKcal,
                restingHr = dashRestingHr,
                weekSteps = dashWeekSteps,
                waterMl = dashWaterMl,
                onAddWater = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { container.waterRepository.addMl(todayKey, 250) }
                        }
                        dashWaterMl = (dashWaterMl ?: 0) + 250
                    }
                },
                // Правка 14.12 (вода): минус-тап −250 мл (пол — 0, делает сам
                // репозиторий MAX(0,...)) и долгий тап — точный объём суток.
                onRemoveWater = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { container.waterRepository.addMl(todayKey, -250) }
                        }
                        dashWaterMl = ((dashWaterMl ?: 0) - 250).coerceAtLeast(0)
                    }
                },
                onSetWaterMl = { ml ->
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { container.waterRepository.setMl(todayKey, ml) }
                        }
                        dashWaterMl = ml.coerceAtLeast(0)
                    }
                },
                mealTotals = dashMealTotals,
                modifier = content,
                onAddMeal = { meal ->
                    // Поправки владельца 17.12: выбранный приём пищи доезжает
                    // до карточки граммовки (pendingMeal — имя enum).
                    pendingMeal = meal.name
                    overlays.lookupOpen = true
                    overlays.scannerOpen = false
                },
                // Поправки владельца 17.12: входы «Дневной рацион» и
                // «ИИ-анализ рациона» (карточки под «Динамикой»).
                onOpenRation = { overlays.rationOpen = true },
                onOpenAiAnalysis = { overlays.aiAnalysisOpen = true },
                lastWeightKg = lastWeightKg,
                onWeighIn = { overlays.weighInOpen = true },
                onOpenTrends = { overlays.trendsOpen = true },
                onOpenWeight = { overlays.weightOpen = true },
                // AMENDMENTS-V1.3 A: нормы Б/Ж/У целиком (раньше в Дневник
                // обрезалось только targetKcal) + шаги дня для чипа «нагрузка»
                // + карточки доступа Скан/Подбор (остальные — существующие
                // onWeighIn/onOpenTrends).
                targetProteinG = norms?.proteinG ?: 0.0,
                targetFatG = norms?.fatG ?: 0.0,
                targetCarbG = norms?.carbG ?: 0.0,
                stepsOfDay = stepsOfDay?.steps,
                stepsSource = stepsOfDay?.source,
                onScan = {
                    // Правка 17.12: вход не из сетки «Приёмы пищи» — приём не наследуем.
                    pendingMeal = null
                    overlays.lookupOpen = false
                    overlays.scannerOpen = MyFitFlags.SCANNER_ENABLED
                },
                onLookup = {
                    pendingMeal = null
                    overlays.lookupOpen = true
                    overlays.scannerOpen = false
                },
                // Баннер 80 % бюджета ИИ (ux FROZEN 2): над контентом Дневника,
                // на сессию, дедуп 1/сутки в :app-логике выше.
                topBanner = if (aiWarnBanner != null) {
                    @Composable {
                        MfWarnPlate(
                            aiWarnBanner.orEmpty(),
                            kind = MfPlateKind.WARN,
                            modifier = Modifier.padding(bottom = MfSpace.s2),
                        )
                    }
                } else {
                    null
                },
            )
            Tab.ASSISTANT -> ChatScreen(
                engine = chatEngine,
                onOpenSettings = { tab = Tab.SETTINGS.ordinal },
                modifier = content,
                toolSource = chatToolRegistry,
                // ТЗ §7.3: запись в дневник — только после тапа «Подтвердить».
                onConfirmWrite = { pendingJson ->
                    withContext(Dispatchers.IO) {
                        chatToolRegistry.commit(pendingJson)
                    }.also {
                        profileRev++
                        dashRev++
                    }
                },
                onRecheckEndpoint = { endpointsRev++ },
                cache = chatScreenCache,
            )
            Tab.SETTINGS -> SettingsScreen(
                stepsEnabled = stepsEnabled,
                onStepsToggle = { want ->
                    if (!want) {
                        stepsEnabled = false
                        container.settings.putBool(AppContainer.KEY_STEPS_ENABLED, false)
                        StepCounterService.stop(context)
                    } else if (ContextCompat.checkSelfPermission(
                            context, Manifest.permission.ACTIVITY_RECOGNITION,
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        stepsEnabled = true
                        container.settings.putBool(AppContainer.KEY_STEPS_ENABLED, true)
                        StepCounterService.ensureChannel(context)
                        StepCounterService.start(context)
                    } else {
                        permissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                    }
                },
                onOpenMissQueue = { overlays.missQueueOpen = true },
                missQueueCount = missItems?.size ?: 0,
                onOpenProfile = { overlays.profileOpen = true },
                onOpenMyProducts = { overlays.myProductsOpen = true },
                onOpenBackup = { overlays.backupOpen = true },
                onOpenHuaweiImport = { overlays.huaweiImportOpen = true },
                onOpenTrends = { overlays.trendsOpen = true },
                onOpenReports = { overlays.reportsOpen = true },
                onOpenSync = { overlays.syncOpen = true },
                hcAvailable = hcAvailable,
                hcGranted = hcGranted,
                onRequestHcPermissions = {
                    hcPermissionLauncher.launch(ru.myfit.health.HealthConnectPermissions.permissions)
                },
                dinnerReminder = dinnerReminder,
                weighInReminder = weighInReminder,
                onDinnerToggle = { want ->
                    container.setReminder(ReminderKind.DINNER_LOG, want, dinnerReminder.timeLocal)
                    dinnerReminder = dinnerReminder.copy(enabled = want)
                },
                onWeighInToggle = { want ->
                    container.setReminder(ReminderKind.WEIGH_IN, want, weighInReminder.timeLocal)
                    weighInReminder = weighInReminder.copy(enabled = want)
                },
                onDinnerTime = { hhmm ->
                    container.setReminder(ReminderKind.DINNER_LOG, dinnerReminder.enabled, hhmm)
                    dinnerReminder = dinnerReminder.copy(timeLocal = hhmm)
                },
                onWeighInTime = { hhmm ->
                    container.setReminder(ReminderKind.WEIGH_IN, weighInReminder.enabled, hhmm)
                    weighInReminder = weighInReminder.copy(timeLocal = hhmm)
                },
                // §C-3/C-5: ритуалы вода/движение + запрос POST_NOTIFICATIONS при включении.
                waterReminder = waterReminder,
                workoutReminder = workoutReminder,
                onWaterToggle = { want ->
                    container.setReminder(ReminderKind.WATER_LOG, want, waterReminder.timeLocal)
                    waterReminder = waterReminder.copy(enabled = want)
                },
                onWorkoutToggle = { want ->
                    container.setReminder(ReminderKind.WORKOUT_LOG, want, workoutReminder.timeLocal)
                    workoutReminder = workoutReminder.copy(enabled = want)
                },
                onWaterTime = { hhmm ->
                    container.setReminder(ReminderKind.WATER_LOG, waterReminder.enabled, hhmm)
                    waterReminder = waterReminder.copy(timeLocal = hhmm)
                },
                onWorkoutTime = { hhmm ->
                    container.setReminder(ReminderKind.WORKOUT_LOG, workoutReminder.enabled, hhmm)
                    workoutReminder = workoutReminder.copy(timeLocal = hhmm)
                },
                onRequestNotifications = {
                    notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
                // Бюджет ИИ: подпись строки «Лимит не задан» / «184 000 из 500 000».
                aiBudgetSubtitle = if (aiBudgetTokens > 0L) {
                    "${ru.myfit.diary.DiaryScreenLogic.formatIntRu(aiBudgetUsed.toInt())} из " +
                        ru.myfit.diary.DiaryScreenLogic.formatIntRu(aiBudgetTokens.toInt()) +
                        " токенов за месяц"
                } else {
                    "Лимит не задан"
                },
                onOpenAiBudget = { overlays.aiBudgetOpen = true },
                // ── M5 ───────────────────────────────────────────────────────
                llmEndpointsSubtitle = if (endpointsConfigured) {
                    "Настроено — ассистент и распознавание активны"
                } else {
                    "Ни одного подключённого эндпоинта"
                },
                onOpenLlmEndpoints = { overlays.llmEndpointsOpen = true },
                onOpenLogs = { overlays.logsOpen = true },
                onOpenAbout = { overlays.aboutOpen = true },
                // Правка 13.12: оформление — стор темы из контейнера.
                themeMode = themeState.current.mode,
                themeId = themeState.current.themeId,
                onThemeMode = { themeState.setMode(it) },
                onThemeId = { themeState.setThemeId(it) },
                aboutVersionName = BuildConfig.VERSION_NAME,
                updateChecker = container.updateChecker,
                downloadApk = { url, size, onProgress ->
                    ru.myfit.update.ApkDownloader(context).download(url, size, onProgress)
                },
                onInstallApk = { file ->
                    ru.myfit.update.UpdateInstaller.install(context, java.io.File(file.path))
                },
                onOpenUrl = { u ->
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(u),
                            ),
                        )
                    }
                },
                deviceInfo = aboutDeviceInfo,
                aboutDbVersion = ru.myfit.data.MyFitDb.VERSION,
                aboutThemeLabel = aboutThemeLabel,
                aboutStepsSourceLabel = if (stepsEnabled) "Включён (Health Connect / сенсор)" else "Выключен",
                modifier = content,
            )
        }

        // ── Оверлей Профиля (аватар TopAppBar / строка Настроек, §3.0/§3.2) ──
        if (overlays.profileOpen) {
            MfOverlayScreen(onClose = { overlays.profileOpen = false }, title = "Профиль") {
                ProfileFormScreen(
                    initial = profile,
                    lastWeightKg = lastWeightKg,
                    avatar = avatar,
                    avatarError = avatarError,
                    // §B: цели — абсолютные значения; предзаполнение из колонок/Kv.
                    initialGoalWeightKg = goalPrefill,
                    initialGoalKcal = goalsPrefillKcal,
                    initialGoalBurnKcal = goalsPrefillBurn,
                    stepsActiveKcal = null, // steps_daily.active_kcal почти всегда NULL (research); честнее null
                    aiSuggestion = goalAiNote,
                    onApplyAi = { _, _ -> goalAiNote = null },
                    onSaveGoals = { wKg, kcal, burn ->
                        scope.launch(Dispatchers.IO) {
                            runCatching { container.profileRepository.updateGoalWeight(wKg) }
                            ru.myfit.data.ProfileGoals(container.settings.asGoalsKv()).let { g ->
                                g.setTargetKcal(kcal)
                                g.setTargetBurnKcal(burn)
                            }
                            goalPrefill = wKg
                            goalsPrefillKcal = kcal
                            goalsPrefillBurn = burn
                        }
                    },
                    onPickCamera = {
                        val file = AvatarStore.newCameraTarget(context)
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            context, "ru.myfit.fileprovider", file,
                        )
                        cameraTarget = uri
                        takePhotoLauncher.launch(uri)
                    },
                    onPickFile = { pickImageLauncher.launch("image/*") },
                    onClearAvatar = {
                        scope.launch(Dispatchers.IO) {
                            runCatching { AvatarStore.clear(context) }
                            withContext(Dispatchers.Main) { avatarError = null; avatarRev++ }
                        }
                    },
                    onSave = { saved ->
                        scope.launch(Dispatchers.IO) {
                            runCatching { container.profileRepository.save(saved) }
                            val recomputed = container.refreshTodayNorms()
                            withContext(Dispatchers.Main) {
                                profile = saved
                                norms = recomputed
                                    ?: runCatching {
                                        container.profileRepository.loadNorms(todayKey)
                                    }.getOrNull()
                            }
                        }
                    },
                    onSaved = { profileRev++ },
                )
                // Аудит 14.12 (волна 2): зазор между формой и нормами был 0.
                Spacer(Modifier.height(MfSpace.s3))
                NormsCard(norms, profile)
            }
        }

        // ── MISS-очередь: Настройки → Данные (ТЗ §4.14) ───────────────────────
        if (overlays.missQueueOpen) {
            MfOverlayScreen(onClose = { overlays.missQueueOpen = false }, title = "Незаполненные коды") {
                MissQueueScreen(
                    items = missItems.orEmpty(),
                    onPick = { item ->
                        overlays.missFillCode = item.code
                        overlays.manualOpen = true
                    },
                )
            }
        }

        // ── Оверлеи M2 (ТЗ §5.3): сканер → каскад → карточка/MISS/ручная форма ──
        if (overlays.scannerOpen) {
            ScannerScreen(
                onClose = { overlays.scannerOpen = false },
                onDecoded = { hit ->
                    overlays.scannerOpen = false
                    overlays.lookupOpen = true
                    scope.launch { catalogVm.onDecoded(hit.text) }
                },
            )
        }
        if (overlays.lookupOpen && catalogVm.cardProduct == null) {
            MfOverlayScreen(onClose = { overlays.lookupOpen = false }, title = "Подбор товара") {
                CatalogLookupScreen(
                    query = catalogVm.query,
                    onQueryChange = catalogVm::onQueryChange,
                    results = catalogVm.results,
                    missCode = catalogVm.missCode,
                    isOffline = catalogVm.offline,
                    consecutiveMisses = catalogVm.consecutiveMisses,
                    nameHint = catalogVm.missNameHint,
                    nameHintSource = ru.myfit.catalog.BarcodeListRu.titleRu,
                    sessionAdded = catalogVm.sessionAdded,
                    onScanMore = {
                        overlays.lookupOpen = false
                        overlays.scannerOpen = MyFitFlags.SCANNER_ENABLED
                    },
                    onSearch = { scope.launch { catalogVm.search() } },
                    onPick = { catalogVm.openCard(it); grams = it.nutriments.servingG?.toInt()?.coerceIn(0, 500) ?: 100 },
                    onManualCreate = {
                        overlays.missFillCode = null
                        overlays.manualOpen = true
                    },
                    onFillLater = catalogVm::fillLater,
                    // «Состав по названию» (владелец 15.12): рядом с поиском.
                    onCompositionGuess = {
                        overlays.lookupOpen = false
                        overlays.compositionOpen = true
                    },
                    // Хвост handoff M5 п.1: вход «Фото этикетки» — кнопка рядом
                    // со сканером штрихкода (§5.4; камера+vision работали только
                    // из кода). Камера сама запросит CAMERA; оверлей-цепочка
                    // закроет lookup при открытии камеры.
                    onLabelPhoto = {
                        overlays.lookupOpen = false
                        overlays.labelCameraOpen = true
                    },
                )
            }
        }
        catalogVm.cardProduct?.let { product ->
            MfOverlayScreen(onClose = {
                catalogVm.closeCard()
                analogItems = emptyList()
                analogsError = null
            }, title = "Граммовка") {
                ProductCardSheet(
                    modifier = Modifier.weight(1f),
                    name = product.name,
                    brand = product.brand,
                    nutriments = product.nutriments,
                    grams = grams,
                    onGramsChange = { grams = it },
                    // Карточка продукта (поправки 17.12): ГИ/противопоказания/
                    // аллергены из встроенного каталога (product_extra).
                    gi = product.gi,
                    contraindications = product.contraindications,
                    allergens = product.allergens,
                    // Поправки владельца 17.12: приём из сетки «Приёмы пищи»
                    // (pendingMeal) важнее эвристики часа; иначе — guessByHour.
                    meal = pendingMeal?.let { runCatching { MealType.valueOf(it) }.getOrNull() }
                        ?: MealType.guessByHour(java.time.LocalTime.now().hour),
                    sessionAdded = catalogVm.sessionAdded,
                    onAdd = { g ->
                        catalogVm.addToDiary(
                            product, g,
                            // Поправка 17.12: тот же pendingMeal, что в meal-подписи.
                            pendingMeal?.let { runCatching { MealType.valueOf(it) }.getOrNull() }
                                ?: MealType.guessByHour(java.time.LocalTime.now().hour),
                            // М4.7: запись идёт в ПРОСМАТРИВАЕМЫЙ день Дневника
                            // (сутки 04:00 от DayBoundary, ТЗ §5.1 п.0).
                            todayKey,
                        )
                        // Поправка 17.12: приём отработан — сбрасываем, чтобы он
                        // не наследовался в следующую граммовку.
                        pendingMeal = null
                    },
                    onScanMore = {
                        catalogVm.closeCard()
                        overlays.scannerOpen = MyFitFlags.SCANNER_ENABLED
                    },
                )
                // M3 «Аналог по КБЖУ» (ТЗ §6.3 VK-2): только для vv-товаров
                // (product_ref «vv:…»); лист «Аналогов не нашлось»/ошибку
                // печатает сам AnalogsSheet/VvResult (русские тексты).
                val vvRef = runCatching { container.catalogRepository.refFor(product) }
                    .getOrDefault("")
                if (vvRef.startsWith("vv:")) {
                    TextButton(
                        onClick = {
                            val vvId = product.externalId?.toIntOrNull()
                            if (vvId == null || analogsBusy) return@TextButton
                            analogsBusy = true
                            analogsError = null
                            scope.launch(Dispatchers.IO) {
                                val res = container.vvCatalog.analogs(vvId)
                                withContext(Dispatchers.Main) {
                                    analogsBusy = false
                                    analogItems = res.valueOrNull().orEmpty().map { p ->
                                        AnalogItem(
                                            id = p.id,
                                            name = p.name,
                                            kcal100g = p.kcal100g,
                                            protein100g = p.protein100g,
                                            priceRub = p.priceRub,
                                        )
                                    }
                                    analogsError = res.errorOrNull()?.message
                                    analogsShown = true
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MfSize.btnHit),
                    ) {
                        Text(if (analogsBusy) "Ищем аналоги…" else "Аналог по КБЖУ")
                    }
                }
                if (analogsError != null) {
                    // Правка аудита 13.12: ошибка — плашкой, не голым текстом.
                    MfWarnPlate(
                        text = analogsError ?: "",
                        kind = MfPlateKind.ERROR,
                    )
                }
                if (analogsShown && analogsError == null && !analogsBusy) {
                    AnalogsSheet(
                        // Рой 19.12: без веса scroll-карточка выше съедала всю
                        // высоту оверлея — список аналогов рендерился нулевым.
                        modifier = Modifier.weight(1f),
                        currentName = product.name,
                        currentKcal = product.nutriments.kcal100g,
                        currentProtein = product.nutriments.protein100g,
                        candidates = analogItems,
                        onPick = { item ->
                            // Тап аналога = замена товара на том же пути ручного
                            // выбора: карточка открывается заново на аналоге
                            // (добавление — существующий onAdd/addToDiary).
                            analogItems = emptyList()
                            analogsShown = false
                            catalogVm.openCard(
                                Product(
                                    gtin = null,
                                    source = "vv",
                                    externalId = item.id.toString(),
                                    name = item.name,
                                    nutriments = Nutriments(
                                        kcal100g = item.kcal100g ?: 0.0,
                                        protein100g = item.protein100g ?: 0.0,
                                    ),
                                    fetchedAt = System.currentTimeMillis(),
                                ),
                            )
                        },
                    )
                }
            }
        }
        if (overlays.manualOpen) {
            MfOverlayScreen(onClose = {
                overlays.manualOpen = false
                overlays.missFillCode = null
            }, title = "Вручную") {
                ManualProductForm(
                    initialName = catalogVm.missNameHint.orEmpty(),
                    initialNameSource =
                        if (catalogVm.missNameHint != null)
                            ru.myfit.catalog.BarcodeListRu.titleRu else null,
                    onSave = { name, kcal, p, f, u ->
                    val ok = catalogVm.createManual(name, kcal, p, f, u)
                    if (ok) {
                        // Заполнение из MISS-очереди: снимаем код (ТЗ §4.14).
                        overlays.missFillCode?.let { code ->
                            runCatching { container.missQueue.markFilled(code) }
                        }
                        overlays.manualOpen = false
                        overlays.missFillCode = null
                    }
                    ok
                })
            }
        }

        // ── M3 «Мои товары» (Настройки → Данные, ТЗ §9.1.5): список + «+» →
        // ManualProductForm; тап — правка той же формой; копирование/удаление
        // и создание/правка идут через UserProductsRepository (:core:data). ──
        if (overlays.myProductsOpen) {
            MfOverlayScreen(onClose = {
                overlays.myProductsOpen = false
                overlays.myProductsFormOpen = false
                overlays.editProductId = null
            }, title = "Мои товары") {
                MyProductsScreen(
                    items = myProductsRows,
                    query = myProductsQuery,
                    onQueryChange = { myProductsQuery = it },
                    // weight(1f) — список занимает остаток колонки оверлея,
                    // форма создания/правки влезает ниже (иначе fillMaxSize выталкивает её).
                    modifier = Modifier.weight(1f, fill = false),
                    onAdd = {
                        overlays.editProductId = null
                        overlays.myProductsFormOpen = true
                    },
                    onEdit = { row ->
                        overlays.editProductId = row.id
                        overlays.myProductsFormOpen = true
                    },
                    onCopy = { row ->
                        scope.launch(Dispatchers.IO) {
                            runCatching { container.userProductsRepository.duplicate(row.id) }
                            withContext(Dispatchers.Main) { myProductsRev++ }
                        }
                    },
                    onDelete = { row ->
                        scope.launch(Dispatchers.IO) {
                            runCatching { container.userProductsRepository.delete(row.id) }
                            withContext(Dispatchers.Main) { myProductsRev++ }
                        }
                    },
                )
                if (overlays.myProductsFormOpen) {
                    ManualProductForm(onSave = { name, kcal, p, f, u ->
                        if (name.isBlank() || kcal <= 0.0) return@ManualProductForm false
                        val editId = overlays.editProductId
                        // Тот же путь, что catalogVm.createManual: быстрый SQLite
                        // write на main (прецедент MISS-формы в этом экране).
                        val ok = runCatching {
                            if (editId != null) {
                                val prev = container.userProductsRepository.get(editId)
                                    ?: error("Товар не найден")
                                // Правка ручной формой меняет только КБЖУ/имя —
                                // gtin/бренд/порция остаются как были.
                                container.userProductsRepository.update(
                                    id = editId, name = name, kcal100g = kcal,
                                    protein100g = p, fat100g = f, carb100g = u,
                                    gtin = prev.gtin, brand = prev.brand,
                                    servingG = prev.servingG,
                                    portionUnit = prev.portionUnit,
                                    portionG = prev.portionG,
                                )
                            } else {
                                container.userProductsRepository.create(
                                    name = name, kcal100g = kcal,
                                    protein100g = p, fat100g = f, carb100g = u,
                                )
                                Unit
                            }
                        }.isSuccess
                        if (ok) {
                            overlays.myProductsFormOpen = false
                            overlays.editProductId = null
                            myProductsRev++
                        }
                        ok
                    })
                }
            }
        }

        // ── M3 «Резервная копия» (Настройки → Данные, ТЗ §9.1.5/A-M1): SAF-URI
        // выбирает BackupScreen; чтение/запись и BackupExportImport — здесь. ──
        if (overlays.backupOpen) {
            MfOverlayScreen(onClose = { overlays.backupOpen = false }, title = "Резервная копия") {
                BackupScreen(
                    onExportTo = { uri ->
                        scope.launch(Dispatchers.IO) {
                            val msg = runCatching {
                                val json = BackupExportImport.exportJson(container.dataSqlGateway())
                                context.contentResolver.openOutputStream(uri)?.use { out ->
                                    out.write(json.toByteArray(Charsets.UTF_8))
                                } ?: error("Не удалось открыть файл для записи")
                                "Копия сохранена в файл."
                            }.getOrElse { "Не удалось сохранить копию: ${it.message}" }
                            withContext(Dispatchers.Main) {
                                backupImportCounts = null
                                backupStatus = msg
                            }
                        }
                    },
                    onImportFrom = { uri ->
                        scope.launch(Dispatchers.IO) {
                            val result = runCatching {
                                val json = context.contentResolver.openInputStream(uri)
                                    ?.use { it.readBytes().decodeToString() }
                                    ?: error("Не удалось открыть файл")
                                BackupExportImport.import(container.dataSqlGateway(), json).perTable
                            }
                            withContext(Dispatchers.Main) {
                                result.fold(
                                    onSuccess = { counts ->
                                        backupImportCounts = counts
                                        backupStatus = "Импорт завершён."
                                    },
                                    onFailure = {
                                        backupImportCounts = null
                                        backupStatus = "Импорт не получился: ${it.message}"
                                    },
                                )
                            }
                        }
                    },
                    statusMessage = backupStatus,
                    importCounts = backupImportCounts,
                    profileExists = backupProfileExists,
                    // OMH-выгрузка (хвост ROADMAP): ZIP собирает OmhExporter
                    // (DATA-SOURCES §3.1), SAF-URI выбирает BackupScreen.
                    onExportOmhTo = { uri ->
                        scope.launch(Dispatchers.IO) {
                            val msg = runCatching {
                                val exporter = ru.myfit.data.export.OmhExporter(
                                    container.dataSqlGateway(),
                                    java.io.File(context.cacheDir, "omh"),
                                )
                                val zip = exporter.exportZip(since = null)
                                context.contentResolver.openOutputStream(uri)?.use { out ->
                                    zip.inputStream().use { it.copyTo(out) }
                                } ?: error("Не удалось открыть файл для записи")
                                "OMH-выгрузка сохранена в файл."
                            }.getOrElse { "Не удалось сохранить OMH-выгрузку: ${it.message}" }
                            withContext(Dispatchers.Main) {
                                backupImportCounts = null
                                backupStatus = msg
                            }
                        }
                    },
                )
            }
        }

        // ── M4-A «Вес» (ТЗ §3.2/§9.1): график 30/90 + EMA-7 + цель + плато +
        // журнал с удалением; точка входа — строка веса в Дневнике. ──────────
        if (overlays.weightOpen) {
            MfOverlayScreen(onClose = { overlays.weightOpen = false }, title = "Вес") {
                WeightScreen(
                    series = weightSeries,
                    entries = weightEntries.sortedByDescending { it.createdAt },
                    rangeDays = weightRangeDays,
                    onRangeChange = { weightRangeDays = it },
                    onDelete = { e ->
                        scope.launch(Dispatchers.IO) {
                            runCatching { container.weightRepository.delete(e.id) }
                            withContext(Dispatchers.Main) { weightRev++ }
                        }
                    },
                    // M5 §5.5 / §6.3: «Визуальная оценка» + «Список добора белка».
                    tailSection = {
                        val prof = profile
                        BodyAssessSection(
                            heightCm = prof?.heightCm,
                            weightKg = lastWeightKg,
                            ageYears = prof?.let {
                                ru.myfit.model.ageYears(it.birthDate, realToday)
                            },
                            visionAvailable = bodyVisionAvailable,
                            photoUris = remember(bodyPhotoRev) {
                                BodyAssess.PhotoKind.entries.mapNotNull { kind ->
                                    val f = bodyPhotoFiles.getValue(kind)
                                    if (f.exists()) kind to android.net.Uri.fromFile(f).toString() else null
                                }.toMap()
                            },
                            assessing = bodyAssessRunning,
                            outcome = bodyAssessState,
                            existingBfPct = prof?.bodyFatPct,
                            existingBfSource = prof?.bfSource ?: ru.myfit.model.BfSource.MANUAL,
                            onPickPhoto = { kind ->
                                // Камера даёт лучший кадр этикетки/тела, чем галерея-жатие;
                                // при отказе от CAMERA-разрешения — галерея.
                                val file = bodyPhotoFiles.getValue(kind)
                                file.parentFile?.mkdirs()
                                val uri = androidx.core.content.FileProvider.getUriForFile(
                                    context, "ru.myfit.fileprovider", file,
                                )
                                bodyPhotoCameraTarget = kind
                                bodyCameraLauncher.launch(uri)
                            },
                            onDeletePhoto = { kind ->
                                val f = bodyPhotoFiles.getValue(kind)
                                scope.launch(Dispatchers.IO) {
                                    runCatching { f.delete() }
                                    withContext(Dispatchers.Main) { bodyPhotoRev++ }
                                }
                            },
                            onAssess = {
                                bodyAssessRunning = true
                                scope.launch(Dispatchers.IO) {
                                    val outcome = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val repo = LlmEndpointRepository(container.nutritionSqlGateway())
                                            val ep = repo.enabledEndpoints()
                                                .firstOrNull { e -> e.capabilities().vision }
                                            val key = ep?.id?.let { repo.apiKey(it) }
                                            if (ep == null || key.isNullOrBlank()) {
                                                ru.myfit.nutrition.BodyAssess.AssessOutcome.Unparsable(
                                                    "Нужен LLM-эндпоинт с поддержкой фото — добавьте его в Настройках",
                                                )
                                            } else {
                                                val images = BodyAssess.PhotoKind.entries.mapNotNull { kind ->
                                                    val f = bodyPhotoFiles.getValue(kind)
                                                    if (!f.exists()) return@mapNotNull null
                                                    val b64 = android.util.Base64.encodeToString(
                                                        f.readBytes(), android.util.Base64.NO_WRAP,
                                                    )
                                                    "data:image/jpeg;base64," + b64
                                                }
                                                val answer = ru.myfit.inference.RemoteChatClient(
                                                    ru.myfit.inference.EndpointConfig(
                                                        baseUrl = ep.baseUrl, apiKey = key, model = ep.model,
                                                        contextWindow = ep.contextWindow,
                                                    ),
                                                ).chat(
                                                    messages = listOf(
                                                        ru.myfit.inference.WireMessage.system(
                                                            BodyAssess.systemPrompt(),
                                                        ),
                                                        ru.myfit.inference.WireMessage.userWithImages(
                                                            BodyAssess.userPrompt(lastWeightKg, profile?.heightCm),
                                                            images,
                                                        ),
                                                    ),
                                                    maxTokens = 512,
                                                    temperature = 0.0,
                                                    responseFormatJson = true,
                                                )
                                                BodyAssess.parseAssessOutcome(answer.content)
                                            }
                                        }.getOrElse {
                                            ru.myfit.nutrition.BodyAssess.AssessOutcome.Unparsable(
                                                "Оценка не получилась — попробуйте ещё раз",
                                            )
                                        }
                                    }
                                    withContext(Dispatchers.Main) {
                                        bodyAssessState = outcome
                                        bodyAssessRunning = false
                                    }
                                }
                            },
                            onApplyBf = { midpoint, confirmed ->
                                scope.launch(Dispatchers.IO) {
                                    val current = runCatching { container.profileRepository.load() }.getOrNull()
                                        ?: return@launch
                                    if (BodyAssess.bfApplyVerdict(
                                            current.bodyFatPct, current.bfSource, confirmed,
                                        ) != ru.myfit.nutrition.BodyAssess.BfApplyVerdict.ALLOWED
                                    ) {
                                        return@launch
                                    }
                                    runCatching {
                                        container.profileRepository.save(
                                            current.copy(
                                                bodyFatPct = midpoint,
                                                bfSource = ru.myfit.model.BfSource.PHOTO,
                                            ),
                                        )
                                    }
                                    withContext(Dispatchers.Main) { profileRev++ }
                                }
                            },
                        )
                        ProteinShoppingCard(
                            weekDeficit = proteinWeekDeficit,
                            portions = proteinPortions,
                            vvAvailable = vvAvailable,
                            loading = proteinLoading,
                            onOpenInVkusvill = {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse("https://www.vkusvill.ru/"),
                                        ),
                                    )
                                }
                            },
                        )
                    },
                )
            }
        }

        // ── Графики динамики (CHARTS-DESIGN §5): оверлей «Динамика». ────────
        if (overlays.trendsOpen) {
            MfOverlayScreen(onClose = { overlays.trendsOpen = false }, title = "Динамика") {
                val trendTo = realToday
                val trendFrom = java.time.LocalDate.parse(realToday)
                    .minusDays((trendRangeDays - 1).coerceAtLeast(0).toLong()).toString()
                val latestVitals = trendVitals.lastOrNull()
                val window90 = trendVitals.takeLast(90)
                fun deltaOf(selector: (ru.myfit.data.VitalsDay) -> Double?): Double? {
                    val now = latestVitals?.let(selector) ?: return null
                    val old = window90.firstOrNull { selector(it) != null }?.let(selector) ?: return null
                    return now - old
                }
                TrendsScreen(
                    fromDay = trendFrom,
                    toDay = trendTo,
                    stepsRows = trendSteps,
                    nutritionRows = trendNutrition,
                    normTargets = trendNorms,
                    sleepRows = trendSleep,
                    vitalsRows = trendVitals,
                    rangeDays = trendRangeDays,
                    onRange = { days ->
                        trendRangeDays = days
                        container.settings.putInt("trend_range_days", days)
                    },
                    selectedTab = trendsTab,
                    onTab = { trendsTab = it },
                    onDayTap = { /* v1: подсветка внутри MfChart; sheet — волна 2 */ },
                    loading = trendsLoading,
                    errorMessage = trendsError,
                    onOpenWeight = {
                        overlays.trendsOpen = false
                        overlays.weightOpen = true
                    },
                    bodyFatPct = latestVitals?.bodyFatPct,
                    bodyFatPctDelta90 = deltaOf { it.bodyFatPct },
                    vo2Max = latestVitals?.vo2Max,
                    vo2MaxDelta90 = deltaOf { it.vo2Max },
                )
            }
        }

        // ── Синхронизация Yandex.Disk (SYNC-DESIGN §5): оверлей «Синхронизация». ─
        if (overlays.syncOpen) {
            MfOverlayScreen(onClose = { overlays.syncOpen = false }, title = "Синхронизация") {
                SyncScreen(
                    onLogin = { syncLogin() },
                    onCancelLogin = {
                        container.syncTokens.clearPkcePending()
                        syncRefreshState()
                    },
                    onPush = { syncPush() },
                    onConfirmPull = { syncPlanPull() },
                    onPullConfirmed = { syncApplyPull() },
                    onManualCode = { syncManualCode(it) },
                    onLogout = { syncLogout() },
                    onDismissPull = { syncPullPlan = null },
                    authState = when {
                        // Правка 18.12: клиент считается и из настроек приложения,
                        // не только из сборки.
                        container.syncClientId().isBlank() -> SyncAuthState.NotConfigured
                        syncAuthorized -> SyncAuthState.LoggedIn("Яндекс Диск")
                        syncWaiting -> SyncAuthState.WaitingCode
                        else -> SyncAuthState.NotLoggedIn
                    },
                    clientIdMasked = container.syncClientIdStore.masked(),
                    onSaveClient = { cid ->
                        // Смена клиента инвалидирует старый граф: токены и
                        // незавершённый PKCE принадлежат прежнему клиенту.
                        if (container.syncClientIdStore.setClientId(cid)) {
                            container.syncTokens.logout()
                            container.syncTokens.clearPkcePending()
                            syncError = null
                        } else {
                            syncError = "Не удалось сохранить ClientID (хранилище недоступно)."
                        }
                        syncRefreshState()
                    },
                    onApplyToken = { token -> syncApplyToken(token) },
                    // LoggedIn + висящий PKCE = незавершённый перевход («смена Диска»).
                    reloginPending = syncAuthorized && syncWaiting,
                    busy = syncBusy,
                    statusMessage = syncStatus,
                    lastSyncAt = syncLastSyncAt,
                    pullPlan = syncPullPlan,
                    errorLine = syncError,
                )
            }
        }

        // ── M5 «О программе»: версии, обновление (прогресс скачки), система. ─
        if (overlays.aboutOpen) {
            MfOverlayScreen(onClose = { overlays.aboutOpen = false }, title = "О программе") {
                // Аудит 14.12 (волна 2): лишняя обёртка-Column убрана —
                // weight+scroll едут на modifier самого AboutScreen.
                ru.myfit.settings.AboutScreen(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    versionName = BuildConfig.VERSION_NAME,
                    checker = container.updateChecker,
                    downloadApk = { url, size, onProgress ->
                        ru.myfit.update.ApkDownloader(context).download(url, size, onProgress)
                    },
                    onInstall = { file ->
                        ru.myfit.update.UpdateInstaller.install(context, java.io.File(file.path))
                    },
                    onOpenUrl = { u ->
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(u),
                                ),
                            )
                        }
                    },
                    deviceInfo = aboutDeviceInfo,
                    dbVersion = ru.myfit.data.MyFitDb.VERSION,
                    themeLabel = aboutThemeLabel,
                    stepsSourceLabel = if (stepsEnabled) "Включён (Health Connect / сенсор)" else "Выключен",
                )
            }
        }

        // ── M5 «Логи»: оверлей отладочного журнала (Настройки → Данные). ─────
        if (overlays.logsOpen) {
            MfOverlayScreen(onClose = { overlays.logsOpen = false }, title = "Логи") {
                ru.myfit.settings.LogScreen(
                    source = remember {
                        object : ru.myfit.settings.LogSource {
                            override fun readAll(): String = ru.myfit.log.MfDebugLog.readAll()
                            override fun clear() = ru.myfit.log.MfDebugLog.clear()
                            override fun sizeBytes(): Long = ru.myfit.log.MfDebugLog.totalBytes()
                        }
                    },
                    onCopyAll = { text ->
                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                            as? android.content.ClipboardManager
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("myfit-log", text))
                    },
                    onExport = { text ->
                        runCatching {
                            val dir = java.io.File(context.cacheDir, "reports")
                            dir.mkdirs()
                            val f = java.io.File(dir, "myfit-log.txt")
                            f.writeText(text)
                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                context, "ru.myfit.fileprovider", f,
                            )
                            val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                                .setType("text/plain")
                                .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(android.content.Intent.createChooser(send, "Экспорт лога"))
                        }
                    },
                    onClear = { ru.myfit.log.MfDebugLog.clear() },
                )
            }
        }

        // ── M5 «LLM-эндпоинты»: список + форма настройки (probe 5 этапов). ────
        if (overlays.llmEndpointsOpen) {
            MfOverlayScreen(onClose = { overlays.llmEndpointsOpen = false }, title = "Модели ИИ") {
                val endpointRows = remember(endpointsRev) {
                    runCatching {
                        LlmEndpointRepository(container.nutritionSqlGateway()).endpoints().map { ep ->
                            val caps = ep.capabilities()
                            ru.myfit.settings.LlmEndpointRowUi(
                                id = ep.id,
                                baseUrl = ep.baseUrl,
                                model = ep.model,
                                contextWindow = ep.contextWindow,
                                enabled = ep.enabled,
                                apiKeyMasked = ep.apiKeyMasked,
                                lastProbeAt = ep.lastProbeAt,
                                toolCalling = caps.toolCalling,
                            )
                        }
                    }.getOrDefault(emptyList())
                }
                ru.myfit.settings.LlmEndpointsScreen(
                    endpoints = endpointRows,
                    onAdd = { overlays.endpointSetupId = "" },
                    onEdit = { overlays.endpointSetupId = it },
                    onReprobe = { id ->
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                val repo = LlmEndpointRepository(container.nutritionSqlGateway())
                                val ep = repo.endpoints().firstOrNull { e -> e.id == id }
                                    ?: return@runCatching
                                val key = repo.apiKey(id) ?: return@runCatching
                                val report = ru.myfit.inference.ConnectionProbe().run(
                                    ru.myfit.inference.EndpointConfig(
                                        baseUrl = ep.baseUrl, apiKey = key, model = ep.model,
                                        contextWindow = ep.contextWindow,
                                    ),
                                )
                                repo.saveProbeResult(
                                    id = id,
                                    model = report.model,
                                    contextWindow = if (report.contextTokens > 0) report.contextTokens else ep.contextWindow,
                                    capabilitiesJson = report.toJson().toString(),
                                    probeJson = report.toJson().toString(),
                                )
                            }
                            withContext(Dispatchers.Main) { endpointsRev++ }
                        }
                    },
                    onToggle = { id, want ->
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                LlmEndpointRepository(container.nutritionSqlGateway()).setEnabled(id, want)
                            }
                            withContext(Dispatchers.Main) { endpointsRev++ }
                        }
                    },
                    onDelete = { id ->
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                LlmEndpointRepository(container.nutritionSqlGateway()).remove(id)
                            }
                            withContext(Dispatchers.Main) { endpointsRev++ }
                        }
                    },
                )
            }
        }
        overlays.endpointSetupId?.let { editingId ->
            val isNew = editingId.isEmpty()
            val initial = remember(editingId) {
                if (isNew) null else runCatching {
                    LlmEndpointRepository(container.nutritionSqlGateway())
                        .endpoints().firstOrNull { e -> e.id == editingId }
                }.getOrNull()
            }
            MfOverlayScreen(onClose = { overlays.endpointSetupId = null }, title = if (isNew) "Новый эндпоинт" else "Эндпоинт") {
                ru.myfit.settings.EndpointSetupScreen(
                    initialBaseUrl = initial?.baseUrl.orEmpty(),
                    initialModel = initial?.model.orEmpty(),
                    initialContextWindow = initial?.contextWindow
                        ?: ru.myfit.inference.EndpointConfig.DEFAULT_CONTEXT_WINDOW,
                    apiKeyMasked = if (isNew) null else initial?.apiKeyMasked,
                    isNew = isNew,
                    runProbe = { baseUrl, apiKey, model, onStage ->
                        val effectiveKey = apiKey.ifBlank {
                            if (isNew) "" else (initial?.let { src ->
                                runCatching {
                                    LlmEndpointRepository(container.nutritionSqlGateway()).apiKey(src.id)
                                }.getOrNull()
                            }.orEmpty())
                        }
                        val report = ru.myfit.inference.ConnectionProbe().run(
                            ru.myfit.inference.EndpointConfig(
                                baseUrl = baseUrl, apiKey = effectiveKey, model = model,
                                contextWindow = initial?.contextWindow
                                    ?: ru.myfit.inference.EndpointConfig.DEFAULT_CONTEXT_WINDOW,
                            ),
                        ) { stageName -> onStage(stageName) }
                        ru.myfit.settings.ProbeOutcomeUi(
                            ok = report.ok,
                            model = report.model,
                            requestedModel = model,
                            catalog = report.catalog.filter { it.chatCapable }.map {
                                ru.myfit.settings.ProbeModelUi(
                                    id = it.id,
                                    contextTokens = it.inputTokens,
                                    reasoning = it.reasoning,
                                )
                            },
                            toolCalling = report.toolCalling,
                            jsonMode = report.jsonMode,
                            vision = report.vision,
                            stages = report.stages.map { ru.myfit.settings.ProbeStageUi(it.name, it.ok, it.detail) },
                            capabilitiesJson = report.toJson().toString(),
                            probeJson = report.toJson().toString(),
                            error = report.error,
                        )
                    },
                    onSave = { draft ->
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                val repo = LlmEndpointRepository(container.nutritionSqlGateway())
                                val id = if (isNew) {
                                    repo.add(
                                        baseUrl = draft.baseUrl,
                                        apiKeyPlaintext = draft.apiKey,
                                        model = draft.model,
                                        contextWindow = draft.contextWindow,
                                    )
                                } else {
                                    editingId.also { id0 ->
                                        val old = repo.endpoints().firstOrNull { e -> e.id == id0 }
                                        repo.update(
                                            id = id0,
                                            baseUrl = draft.baseUrl,
                                            apiKeyPlaintext = draft.apiKey,
                                            model = draft.model,
                                            contextWindow = draft.contextWindow,
                                            temperature = old?.temperature ?: 0.3,
                                            maxTokens = old?.maxTokens ?: 4096,
                                            enabled = old?.enabled ?: true,
                                        )
                                    }
                                }
                                if (draft.probed) {
                                    repo.saveProbeResult(
                                        id = id,
                                        model = draft.model,
                                        contextWindow = draft.contextWindow,
                                        capabilitiesJson = draft.capabilitiesJson,
                                        probeJson = draft.lastProbeJson,
                                    )
                                }
                            }
                            withContext(Dispatchers.Main) {
                                endpointsRev++
                                overlays.endpointSetupId = null
                            }
                        }
                    },
                )
            }
        }

        // ── M5 §5.4 «Фото этикетки»: съёмка → vision → коррекция → Дневник. ──
        if (overlays.labelCameraOpen) {
            ru.myfit.scanner.LabelCameraScreen(
                onClose = { overlays.labelCameraOpen = false },
                onResult = { outcome ->
                    overlays.labelCameraOpen = false
                    if (outcome is ru.myfit.scanner.LabelCaptureOutcome.Recognized) {
                        val r = outcome.result
                        overlays.labelDraft = ru.myfit.diary.LabelCorrectionDraft(
                            name = r.name.orEmpty(),
                            brand = r.brand.orEmpty(),
                            servingSizeG = r.servingSizeG,
                            kcalPer100g = r.kcalPer100g,
                            proteinG = r.proteinG,
                            fatG = r.fatG,
                            carbG = r.carbsG,
                            sugarsG = r.sugarsG,
                            saturatedFatG = r.saturatedFatG,
                            confidence = r.confidence,
                            suspectFields = r.suspectFields,
                            gateWarningsRu = r.gateWarningsRu,
                            rawJson = r.rawJson,
                        )
                    }
                },
                recognize = { jpeg ->
                    withContext(Dispatchers.IO) {
                        val repo = LlmEndpointRepository(container.nutritionSqlGateway())
                        val ep = repo.enabledEndpoints().firstOrNull { e -> e.capabilities().vision }
                        val key = ep?.id?.let { repo.apiKey(it) }
                        if (ep == null || key.isNullOrBlank()) {
                            ru.myfit.scanner.LabelCaptureOutcome.Failed(
                                "Нужен LLM-эндпоинт с поддержкой фото — добавьте его в Настройках",
                            )
                        } else {
                            ru.myfit.catalog.LabelVisionClient(
                                ru.myfit.inference.EndpointConfig(
                                    baseUrl = ep.baseUrl, apiKey = key, model = ep.model,
                                    contextWindow = ep.contextWindow,
                                ),
                            ).recognize(jpeg).toLabelCaptureOutcome()
                        }
                    }
                },
            )
        }
        overlays.labelDraft?.let { draft ->
            ru.myfit.diary.LabelCorrectionSheet(
                draft = draft,
                defaultMealType = ru.myfit.model.MealType.guessByHour(java.time.LocalTime.now().hour),
                onDismiss = { overlays.labelDraft = null },
                onRetake = {
                    overlays.labelDraft = null
                    overlays.labelCameraOpen = true
                },
                onAdd = { corr ->
                    scope.launch(Dispatchers.IO) {
                        runCatching {
                            val factor = corr.grams / 100.0
                            container.diaryRepository.add(
                                ru.myfit.model.FoodEntry(
                                    day = todayKey,
                                    mealType = corr.mealType,
                                    productRef = "label:" + java.util.UUID.randomUUID(),
                                    productName = corr.name,
                                    grams = corr.grams,
                                    kcal = corr.kcalPer100g * factor,
                                    proteinG = corr.proteinG * factor,
                                    fatG = corr.fatG * factor,
                                    carbG = corr.carbG * factor,
                                    createdAt = System.currentTimeMillis(),
                                ),
                            )
                        }
                        withContext(Dispatchers.Main) {
                            overlays.labelDraft = null
                            profileRev++
                            dashRev++
                        }
                    }
                },
            )
        }

        // ── «Состав по названию» (владелец 15.12): каскад ИИ → подключённые
        // ресурсы (user_products/products + ВкусВилл) → просьба ручного ввода.
        // Запись — по прецеденту label-листов: прямая food_entries (product_ref
        // «ai:<uuid>») и user_products, перечитывание Дневника через dashRev. ──
        if (overlays.compositionOpen) {
            var compositionAiReady by remember { mutableStateOf(true) }
            LaunchedEffect(overlays.compositionOpen) {
                compositionAiReady = withContext(Dispatchers.IO) {
                    runCatching { container.extractionEndpointOrNull() != null }.getOrDefault(false)
                }
            }
            MfOverlayScreen(onClose = { overlays.compositionOpen = false }, title = "Подбор") {
                ru.myfit.catalog.ui.CompositionGuessSheet(
                    aiAvailable = compositionAiReady,
                    onResolve = { query ->
                        withContext(Dispatchers.IO) {
                            // 1) ИИ, если эндпоинт подключён.
                            val cfg = container.extractionEndpointOrNull()
                            if (cfg != null) {
                                when (val flow = ru.myfit.catalog.CompositionGuessClient(cfg).guess(query)) {
                                    is ru.myfit.catalog.GuessFlow.Guessed ->
                                        (flow.outcome as? ru.myfit.catalog.CompositionGuess.Outcome.Ok)?.let { ok ->
                                            return@withContext ru.myfit.catalog.ui.GuessCascade.ByAi(
                                                ru.myfit.catalog.ui.AiGuessUi(
                                                    name = ok.name.ifBlank { query },
                                                    kcal100g = ok.kcal100g,
                                                    protein100g = ok.protein100g,
                                                    fat100g = ok.fat100g,
                                                    carb100g = ok.carb100g,
                                                    warningsRu = ok.warningsRu,
                                                ),
                                            )
                                        }
                                    is ru.myfit.catalog.GuessFlow.Failure -> Unit // → ресурсы
                                }
                            }
                            // 2) Подключённые ресурсы: локальный срез + ВкусВилл.
                            val hits = mutableListOf<ru.myfit.catalog.ui.ResourceHitUi>()
                            runCatching { container.catalogRepository.searchLocal(query, limit = 6) }
                                .getOrDefault(emptyList()).forEach { p ->
                                    hits += ru.myfit.catalog.ui.ResourceHitUi(
                                        name = p.name, brand = p.brand,
                                        kcal100g = p.nutriments.kcal100g,
                                        protein100g = p.nutriments.protein100g,
                                        fat100g = p.nutriments.fat100g,
                                        carb100g = p.nutriments.carb100g,
                                        sourceRu = if (p.source == "usr") "мои товары" else "справочник",
                                    )
                                }
                            if (hits.isEmpty()) {
                                val vv = runCatching { container.vvCatalog.search(query).valueOrNull() }
                                    .getOrNull().orEmpty()
                                vv.forEach { v ->
                                    val kcal = v.kcal100g
                                    if (kcal != null) {
                                        hits += ru.myfit.catalog.ui.ResourceHitUi(
                                            name = v.name, brand = v.brand,
                                            kcal100g = kcal,
                                            protein100g = v.protein100g ?: 0.0,
                                            fat100g = v.fat100g ?: 0.0,
                                            carb100g = v.carb100g ?: 0.0,
                                            sourceRu = "ВкусВилл",
                                        )
                                    }
                                }
                            }
                            if (hits.isNotEmpty()) {
                                ru.myfit.catalog.ui.GuessCascade.ByResources(hits.take(6))
                            } else {
                                // 3) Ничего: просьба ручного ввода (текст — в листе).
                                ru.myfit.catalog.ui.GuessCascade.Nothing("")
                            }
                        }
                    },
                    onAddToDiary = { n, g, k, p, f, u ->
                        runCatching {
                            val factor = g / 100.0
                            container.diaryRepository.add(
                                ru.myfit.model.FoodEntry(
                                    day = todayKey,
                                    mealType = ru.myfit.model.MealType.guessByHour(
                                        java.time.LocalTime.now().hour,
                                    ),
                                    productRef = "ai:" + java.util.UUID.randomUUID(),
                                    productName = n,
                                    grams = g.toDouble(),
                                    kcal = k * factor,
                                    proteinG = p * factor,
                                    fatG = f * factor,
                                    carbG = u * factor,
                                    createdAt = System.currentTimeMillis(),
                                ),
                            )
                            dashRev++
                        }.isSuccess
                    },
                    onSaveProduct = { n, k, p, f, u ->
                        runCatching {
                            container.userProductsRepository.create(
                                name = n, kcal100g = k, protein100g = p, fat100g = f, carb100g = u,
                            )
                            Unit
                        }.isSuccess
                    },
                )
            }
        }

        // ── Бюджет ИИ (research token-budget 13.12): оверлей «Бюджет ИИ». ────
        if (overlays.aiBudgetOpen) {
            MfOverlayScreen(onClose = { overlays.aiBudgetOpen = false }, title = "Бюджет ИИ") {
                val monthRu = ru.myfit.inference.AiBudget.monthLabelRu()
                val resetRu = ru.myfit.inference.AiBudget.dateLabelRu(
                    java.time.YearMonth.now().plusMonths(1).atDay(1).toString(),
                )
                AiBudgetScreen(
                    budgetTokens = aiBudgetTokens,
                    usedTokens = aiBudgetUsed,
                    byOriginLabels = aiBudgetByOrigin.entries
                        .sortedByDescending { it.value }
                        .map { ru.myfit.inference.AiOrigin.labelRu(it.key) to it.value },
                    minRecommendation = ru.myfit.inference.Recommendation.minRecommendation(),
                    monthLabelRu = monthRu,
                    resetLabelRu = resetRu,
                    onSaveBudget = { value ->
                        scope.launch(Dispatchers.IO) {
                            container.settings.putLong(AppContainer.KEY_AI_BUDGET_TOKENS, value)
                        }
                        aiBudgetTokens = value
                        aiBudgetRev++
                    },
                )
            }
        }

        // ── Генеративные отчёты (REPORTS-DESIGN §5.4): оверлей «Отчёты». ─────
        if (overlays.reportsOpen) {
            MfOverlayScreen(onClose = { overlays.reportsOpen = false }, title = "Отчёты") {
                ReportsScreen(
                    stage = reportsStage,
                    summaries = reportsSummaries,
                    onSelectType = { reportsStage = ReportsStage.Period(it) },
                    onGenerate = { spec -> startReportGeneration(spec) },
                    onCancelGeneration = {
                        reportGenerationJob?.cancel()
                        reportsStage = ReportsStage.Catalog
                        reportBusy = false
                        reportGenerating = false
                    },
                    onOpenReport = { id ->
                        scope.launch {
                            val loaded = withContext(Dispatchers.IO) {
                                runCatching { container.reportsRepository.get(id) }.getOrNull()
                            }
                            if (loaded != null) {
                                reportPreviewId.value = id
                                reportsStage = ReportsStage.Preview(loaded)
                            } else {
                                reportsError = "Не удалось открыть отчёт."
                            }
                        }
                    },
                    onSave = { report, format ->
                        reportExportError = ReportFiles.saveToDownloads(context, report, format)
                    },
                    onShare = { report, format ->
                        reportExportError = ReportFiles.share(context, report, format)
                    },
                    onDelete = { id ->
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { container.reportsRepository.delete(id) }
                            }
                            if (reportPreviewId.value == id) {
                                reportPreviewId.value = null
                                reportsStage = ReportsStage.Catalog
                            }
                            reportsSummaries = withContext(Dispatchers.IO) {
                                runCatching { container.reportsRepository.history() }
                                    .getOrDefault(emptyList())
                            }
                        }
                    },
                    onBackToCatalog = {
                        reportPreviewId.value = null
                        reportsStage = ReportsStage.Catalog
                        reportsError = null
                        reportExportError = null
                    },
                    todayKey = realToday,
                    goalWeightSet = goalWeightKg != null,
                    budgetWarning = reportBudgetWarning,
                    aiUnavailable = !endpointsConfigured,
                    formError = reportsError,
                    exportError = reportExportError,
                    busy = reportBusy,
                )
            }
        }

        // ── «Дневной рацион» (поправки владельца 17.12): список записей дня, ──
        // правка граммов с пропорциональным пересчётом КБЖУ (ratio = new/old)
        // и мягкое удаление; после записи — rationRev++ (перечитывание) и
        // dashRev/profileRev (итог дня в дашборде).
        if (overlays.rationOpen) {
            MfOverlayScreen(onClose = { overlays.rationOpen = false }, title = "Дневной рацион") {
                RationOverlay(
                    modifier = Modifier.weight(1f),
                    dayEntries = rationEntries,
                    totals = totals,
                    onEditGrams = { id, newGrams ->
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                val entry = container.diaryRepository
                                    .entriesForDay(todayKey)
                                    .firstOrNull { it.id == id } ?: return@runCatching
                                val ratio = newGrams / entry.grams
                                container.diaryRepository.update(
                                    entry.copy(
                                        grams = newGrams.toDouble(),
                                        kcal = entry.kcal * ratio,
                                        proteinG = entry.proteinG * ratio,
                                        fatG = entry.fatG * ratio,
                                        carbG = entry.carbG * ratio,
                                    ),
                                )
                            }
                            withContext(Dispatchers.Main) {
                                rationRev++
                                profileRev++
                                dashRev++
                            }
                        }
                    },
                    onDelete = { id ->
                        scope.launch(Dispatchers.IO) {
                            runCatching { container.diaryRepository.softDelete(id) }
                            withContext(Dispatchers.Main) {
                                rationRev++
                                profileRev++
                                dashRev++
                            }
                        }
                    },
                )
            }
        }

        // ── «ИИ-анализ рациона» (поправки владельца 17.12): разбор по кнопке, ─
        // кэш ответа в rationAiAnswer, запуск — runRationAnalysis().
        if (overlays.aiAnalysisOpen) {
            MfOverlayScreen(onClose = { overlays.aiAnalysisOpen = false }, title = "ИИ-анализ рациона") {
                RationAnalysisOverlay(
                    state = RationAnalysisState(
                        answer = rationAiAnswer,
                        running = rationAiRunning,
                        error = rationAiError,
                        hasEntries = rationEntries.isNotEmpty() ||
                            totals.kcal > 0.0,
                    ),
                    onRun = { runRationAnalysis() },
                )
            }
        }

        // ── М4.7 «Обзор прошлых дней»: календарь выбора дня (отдельное окно —
        // перехватывает back сам; отмена/выбор закрывают, ввод не теряется) ───
        if (overlays.datePickerOpen) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { overlays.datePickerOpen = false }) {
                DayPickerDialog(
                    selectedDay = selectedDay,
                    todayKey = realToday,
                    onSelect = { key ->
                        selectedDay = if (key == realToday) null else key
                        overlays.datePickerOpen = false
                    },
                    onDismiss = { overlays.datePickerOpen = false },
                )
            }
        }

        // ── M4-A «Взвеситься» (диалог из Дневника и тапа уведомления) ────────
        if (overlays.weighInOpen) {
            WeighInDialog(
                initialKg = lastWeightKg,
                onDismiss = { overlays.weighInOpen = false },
                onSave = { kg ->
                    // М4.7: на просмотре прошлого дня взвешивание пишется на
                    // него (dayOverride); на сегодня — обычным путём (now).
                    val ok = container.saveWeighIn(
                        kg,
                        dayOverride = if (todayKey == realToday) null else todayKey,
                    )
                    if (ok) {
                        lastWeightKg = kg
                        weightRev++
                        // Нормы зависят от веса (NormsCalculator) — пересчёт.
                        scope.launch(Dispatchers.IO) {
                            val recomputed = container.refreshTodayNorms()
                            withContext(Dispatchers.Main) {
                                if (recomputed != null) norms = recomputed
                            }
                        }
                        overlays.weighInOpen = false
                    }
                    ok
                },
            )
        }

        // ── «Huawei Health» (кнопка тулбара левее «Настроек», 19.12): облако ──
        if (overlays.huaweiCloudOpen) {
            MfOverlayScreen(onClose = { overlays.huaweiCloudOpen = false }, title = "Huawei Health") {
                ru.myfit.settings.HuaweiCloudScreen(
                    // Скролл внутри экрана (HuaweiImportScreen-паттерн) — здесь только weight.
                    modifier = Modifier.weight(1f),
                    authorized = container.huaweiTokens.isAuthorized(),
                    busy = huaweiCloudBusy,
                    errorLine = huaweiCloudError,
                    statusLine = huaweiCloudStatus,
                    requestLoginUrl = { container.huaweiLoginUrl() },
                    onRedirect = { url ->
                        // WebView-поток: код валиден → обмен на IO, экран сам
                        // переключится на секцию синхронизации (authorized=true).
                        val accepts = container.huaweiAcceptsRedirect(url)
                        if (accepts) {
                            huaweiCloudBusy = true
                            huaweiCloudError = null
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { container.huaweiExchangeRedirect(url) }
                                }
                                huaweiCloudBusy = false
                                result.onFailure {
                                    huaweiCloudError = it.message
                                        ?: "Не удалось завершить вход в Huawei."
                                }
                            }
                        }
                        accepts
                    },
                    onSync = { days ->
                        huaweiCloudBusy = true
                        huaweiCloudError = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { container.syncHuaweiCloud(days) }
                            }
                            huaweiCloudBusy = false
                            result.fold(
                                onSuccess = { huaweiCloudStatus = it; weightRev++ },
                                onFailure = {
                                    huaweiCloudError = it.message
                                        ?: "Не удалось получить данные из облака Huawei."
                                },
                            )
                        }
                    },
                    onLogout = {
                        container.huaweiTokens.logout()
                        huaweiCloudStatus = null
                        huaweiCloudError = null
                    },
                    onOpenData = { overlays.huaweiDataOpen = true },
                )
            }
        }

        // ── M4-A «Импорт из Huawei Health» (Настройки → Данные, ТЗ §6.2):
        // SAF-ZIP читается на IO, HuaweiHealthZipImporter пишет шаги/вес. ─────
        // «Данные» (правка владельца 19.12): все загруженные данные + анализ ИИ.
        if (overlays.huaweiDataOpen) {
            MfOverlayScreen(onClose = { overlays.huaweiDataOpen = false }, title = "Данные") {
                ru.myfit.settings.HuaweiDataScreen(
                    modifier = Modifier.weight(1f),
                    stepsRows = huaweiDataSteps,
                    sleepRows = huaweiDataSleep,
                    weightRows = huaweiDataWeight,
                    vitalsRows = huaweiDataVitals,
                    loading = huaweiDataLoading,
                    errorMessage = huaweiDataError,
                    selectedTab = overlays.huaweiDataTab,
                    onSelectTab = { overlays.huaweiDataTab = it },
                    aiState = ru.myfit.settings.HuaweiDataAiState(
                        running = huaweiDataAiRunning,
                        // aiUnavailable ловим ошибкой запуска (reportsEngine —
                        // suspend, в композабеле не зовём): «ИИ недоступен…».
                        error = huaweiDataAiError,
                        hasData = huaweiDataHasRows,
                    ),
                    onRunAi = { runHuaweiDataAnalysis() },
                    answerSlot = {
                        val text = huaweiDataAiAnswer ?: if (huaweiDataAiRunning) "…" else null
                        if (text != null) {
                            Text(
                                ru.myfit.aichat.ChatMarkdownLite.render(text),
                                style = MfText.bodyMedium,
                                color = Color(LocalMfPalette.current.onSurface),
                            )
                        }
                    },
                )
            }
        }

        if (overlays.huaweiImportOpen) {
            MfOverlayScreen(onClose = { overlays.huaweiImportOpen = false }, title = "Импорт из Huawei Health") {
                HuaweiImportScreen(
                    busy = huaweiBusy,
                    statusMessage = huaweiStatus,
                    report = huaweiReport,
                    onPickZip = { uri, password ->
                        huaweiBusy = true
                        huaweiStatus = null
                        huaweiReport = null
                        scope.launch(Dispatchers.IO) {
                            val result = runCatching {
                                val input = context.contentResolver.openInputStream(uri)
                                    ?: error("Не удалось открыть файл")
                                input.use { container.importHuaweiZip(it, password) }
                            }
                            withContext(Dispatchers.Main) {
                                huaweiBusy = false
                                result.fold(
                                    onSuccess = { r ->
                                        huaweiReport = HuaweiImportSummary(
                                            stepDays = r.stepDays,
                                            weightDays = r.weightDays,
                                            recognizedFiles = r.recognizedFiles,
                                            unrecognized = r.unrecognized,
                                            warnings = r.warnings,
                                            metricsLine = r.metrics.let { m ->
                                                val parts = buildList {
                                                    if (m.sleepByDay.isNotEmpty()) add("сон: ${m.sleepByDay.size} сут.")
                                                    if (m.bodyFatPctByDay.isNotEmpty()) add("жир: ${m.bodyFatPctByDay.size} сут.")
                                                    if (m.spo2ByDay.isNotEmpty()) add("SpO2: ${m.spo2ByDay.size} сут.")
                                                    if (m.workouts.isNotEmpty()) add("тренировок: ${m.workouts.size}")
                                                }
                                                parts.takeIf { it.isNotEmpty() }
                                                    ?.joinToString(", ", "Метрики архива — ")
                                            },
                                        )
                                        huaweiStatus = if (r.stepDays == 0 && r.weightDays == 0) {
                                            "В архиве не найдено записей шагов или веса."
                                        } else {
                                            "Импорт завершён."
                                        }
                                        weightRev++
                                    },
                                    onFailure = {
                                        huaweiStatus = "Не удалось импортировать архив. " +
                                            "Убедитесь, что это ZIP-файл полной выгрузки Huawei Health."
                                    },
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}

/**
 * TopAppBar Дневника (UI-DOC §3.1): дата дня (тап — календарь) со стрелками
 * смены дня по бокам (правка владельца 17.12: ◀ день назад, ▶ день вперёд —
 * вместо свайпа по заголовку) + аватар 40/хит 48.
 */
@Composable
private fun DiaryTopBar(
    onOpenProfile: () -> Unit,
    /** Фото профиля (AvatarStore): при наличии — круглый аватар вместо глифа. */
    avatar: android.graphics.Bitmap? = null,
    dayKey: String,
    isToday: Boolean,
    onPickDay: () -> Unit,
    onBackToToday: () -> Unit,
    /** Смена дня стрелкой: -1 (назад) / +1 (вперёд), правка 17.12. */
    onShiftDay: (Long) -> Unit,
) {
    val palette = LocalMfPalette.current
    // edge-to-edge: статус-бар прозрачный (enableEdgeToEdge), контент — ПОД ним:
    // отступ по statusBars inset, ниже — строка TopAppBar height topBarH (§3.1).
    Surface(
        color = Color(palette.surface),
        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars),
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(MfSize.topBarH)
                .padding(horizontal = MfSpace.s4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // М4.7: дата = просматриваемый день Дневника (не wall-clock), тап —
            // календарь выбора; справа — «Сегодня» когда смотрим не сегодня.
            // Стрелки по бокам даты (правка 17.12): ◀ −1 день, ▶ +1 день.
            IconButton(
                onClick = { onShiftDay(-1) },
                modifier = Modifier.size(MfSize.hitMin),
            ) {
                MfGlyph(
                    glyph = MfGlyph.chevronLeft,
                    desc = "Предыдущий день",
                    size = MfSize.tabIcon,
                    tint = Color(palette.onSurfaceVariant),
                )
            }
            TextButton(
                onClick = onPickDay,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MfSize.hitMin),
            ) {
                Text(
                    DiaryDayKey.dateLabelRu(dayKey),
                    style = MfText.titleLarge,
                    color = Color(palette.onSurface),
                    maxLines = 1,
                    // Аудит-рой 17.12: с кнопкой «Сегодня» на узких экранах
                    // дата резалась без эллипсиса.
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = { onShiftDay(+1) },
                modifier = Modifier.size(MfSize.hitMin),
            ) {
                MfGlyph(
                    glyph = MfGlyph.chevronRight,
                    desc = "Следующий день",
                    size = MfSize.tabIcon,
                    tint = Color(palette.onSurfaceVariant),
                )
            }
            if (!isToday) {
                TextButton(
                    onClick = onBackToToday,
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) {
                    Text("Сегодня", color = Color(palette.primary))
                }
            }
            IconButton(onClick = onOpenProfile, modifier = Modifier.size(MfSize.avatarHit)) {
                // ui2_profile: круглая плашка + монохромный глиф, tint primary
                // (роль §1.1 — аватар больше не цветной растр).
                Box(
                    modifier = Modifier
                        .size(MfSize.avatarSize)
                        .clip(CircleShape)
                        .background(Color(palette.surfaceContainer)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (avatar != null) {
                        androidx.compose.foundation.Image(
                            bitmap = avatar.asImageBitmap(),
                            contentDescription = "Фото профиля",
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                    } else {
                        // ui3_profile: круглая плашка + монохромный глиф, tint primary
                        // (роль §1.1 — аватар больше не цветной растр).
                        MfGlyph(
                            glyph = MfGlyph.profile,
                            desc = "Профиль",
                            size = MfSize.tabIcon,
                            tint = Color(palette.primary),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Навбар §3.0 (FROZEN): Дневник | Ассистент | [скан-FAB 56] | Настройки —
 * FAB-сканер 56 в центре поверх панели (центр на линии границы); порядок
 * слева направо заморожен.
 */
@Composable
private fun ScanFabNavigationBar(
    tab: Int,
    onSelect: (Int) -> Unit,
    onScan: () -> Unit,
    /** Кнопка «Huawei Health» (правка владельца 19.12): строго левее «Настроек». */
    onOpenHuawei: () -> Unit,
    huaweiActive: Boolean,
) {
    val palette = LocalMfPalette.current
    Box(modifier = Modifier.fillMaxWidth()) {
        NavigationBar(
            containerColor = Color(palette.surface),
            // home-indicator жёст-бара — ПОД панелью (80 + inset), не по FAB (§3.0).
            windowInsets = WindowInsets.navigationBars,
            // Резерв сверху fabSize/2: FAB «парит» над панелью (центр круга на
            // верхней границе панели) целиком внутри слота bottomBar.
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(top = MfSize.fabSize / 2),
        ) {
            Tab.entries.forEachIndexed { index, item ->
                // Правка владельца 19.12: кнопка «Huawei Health» — строго левее
                // «Настроек» (табы §3.0 FROZEN не трогаем: это кнопка-оверлей,
                // не четвёртый таб). Тот же NavigationBarItem, что у табов:
                // подпись «Huawei Health», глиф 27 на плашке 40, пилюля при
                // активном оверлее — все размеры и оси совпадают с соседями.
                if (index == Tab.SETTINGS.ordinal) {
                    NavigationBarItem(
                        selected = huaweiActive,
                        onClick = onOpenHuawei,
                        icon = {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .glassIconPlaque(plaque = 40.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                MfGlyph(
                                    glyph = MfGlyph.watch,
                                    desc = "Huawei Health",
                                    size = MfSize.tabIcon,
                                    tint = Color(
                                        if (huaweiActive) palette.onSecondaryContainer
                                        else palette.onSurfaceVariant,
                                    ),
                                )
                            }
                        },
                        label = {
                            Text("Huawei Health", maxLines = 1,
                                overflow = TextOverflow.Ellipsis, softWrap = false)
                        },
                    )
                }
                NavigationBarItem(
                    selected = tab == index,
                    onClick = { onSelect(index) },
                    // §1.8: оригинальная пиктограмма 27dp (в диапазоне 26–28)
                    // на стеклянной плашке 40dp; хит ≥48 обеспечивает сам
                    // NavigationBarItem (§5.2). SYMMETRIC — растр без
                    // искажений, tint нет (цветной пак автора).
                    icon = {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .glassIconPlaque(plaque = 40.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            // ui3-глиф 27dp на плашке; активный — filled-двойник
                            // ui3f_* (дуум) в роли пилюли onSecondaryContainer,
                            // неактивный — outline в onSurfaceVariant.
                            MfGlyph(
                                glyph = if (tab == index) item.glyphActive else item.glyph,
                                desc = item.label,
                                size = MfSize.tabIcon,
                                tint = Color(
                                    if (tab == index) palette.onSecondaryContainer
                                    else palette.onSurfaceVariant,
                                ),
                            )
                        }
                    },
                    label = { Text(item.label) },
                )
                // §3.0 FROZEN: порядок «Дневник | Ассистент | [скан-FAB] |
                // Настройки» — FAB отдельный центральный слот bar: пустой
                // weight-слот шириной 2 шага (бар = 5 шагов, центр 2.5 шага —
                // ровно под FAB; край слота в 41dp от центра > радиуса 28dp),
                // чтобы круг 56 не закрывал подпись «Ассистент» и pill таба.
                if (index == Tab.ASSISTANT.ordinal) {
                    Spacer(Modifier.weight(2f))
                }
            }
        }
        // §3.0 FROZEN: FAB 56 по центру bar: без смещения круг стоит центром на
        // верхней границе панели (верхняя половина — над баром, нижняя — в
        // зарезервированной полосе), подпись «Ассистент» читается целиком.
        FloatingActionButton(
            onClick = onScan,
            shape = CircleShape,
            containerColor = Color(palette.primaryContainer),
            contentColor = Color(palette.onPrimaryContainer),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(MfSize.fabSize),
        ) {
            // ui2_barcode 27dp на стеклянной плашке, tint onPrimaryContainer
            // (роль содержимого FAB).
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .glassIconPlaque(plaque = 40.dp),
                contentAlignment = Alignment.Center,
            ) {
                MfGlyph(
                    glyph = MfGlyph.barcode,
                    desc = "Сканировать штрихкод",
                    size = MfSize.tabIcon,
                    tint = Color(palette.onPrimaryContainer),
                )
            }
        }
    }
}

/** Снимок данных дашборда Дневника за день (одна IO-загрузка на смену дня). */
private data class DashboardDayData(
    val weekSteps: List<Pair<String, Int?>>,
    val waterMl: Int,
    val mealTotals: Map<ru.myfit.model.MealType, Double>,
    val restingHr: Int?,
)
