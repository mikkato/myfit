package ru.myfit

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.myfit.aichat.AssistantEmptyScreen
import ru.myfit.catalog.MissQueue
import ru.myfit.catalog.ui.CatalogLookupScreen
import ru.myfit.catalog.ui.CatalogViewModel
import ru.myfit.catalog.ui.ManualProductForm
import ru.myfit.catalog.ui.ProductCardSheet
import ru.myfit.diary.DiaryScreen
import ru.myfit.inference.LlmEndpointRepository
import ru.myfit.health.sensor.StepCounterService
import ru.myfit.model.DayBoundary
import ru.myfit.model.MealType
import ru.myfit.model.MyFitFlags
import ru.myfit.model.Norms
import ru.myfit.model.Profile
import ru.myfit.nutrition.DayTotals
import ru.myfit.scanner.ScannerScreen
import ru.myfit.settings.ProfileFormScreen
import ru.myfit.settings.NormsCard
import ru.myfit.settings.SettingsScreen
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfIcons
import ru.myfit.ui.MfOverlayScreen
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import java.time.LocalDateTime

/**
 * Корневой экран (UI-DOC §3.0 FROZEN): NavigationBar Дневник | Ассистент |
 * [скан-FAB] | Настройки + аватар Профиля в TopAppBar Дневника — без
 * androidx.navigation (заморожено ТЗ §3.2). Профиль и MISS-очередь — оверлеи
 * по Saver-флагам [Overlays]. Нормы end-to-end: ProfileRepository →
 * NormsCalculator → norms_daily (targetKcal кольца — не константа); ключ дня —
 * DayBoundary (сутки 04:00).
 */

private enum class Tab(val label: String, val icon: ImageVector) {
    DIARY("Дневник", MfIcons.Diary),
    ASSISTANT("Ассистент", MfIcons.Assistant),
    SETTINGS("Настройки", MfIcons.Settings),
}

private val TabSaver: Saver<Int, Int> = Saver(save = { it }, restore = { it })

/**
 * Ключ «сегодня» для Дневника — сутки 04:00 (DayBoundary, ТЗ §5.1 п.0), а не
 * LocalDate.now(): поздний ужин в 01:30 принадлежит вчерашнему дню.
 * Вынесено в чистый объект ради host-теста (AppContainer-график не поднимается на JVM).
 */
object DiaryDayKey {
    fun keyAt(now: LocalDateTime): String = DayBoundary.dayKeyString(now)
}

@Composable
fun MainScreen(
    container: AppContainer,
    openDiaryOnStart: Boolean = false,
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
        )
    }
    var grams by rememberSaveable { mutableStateOf(100) }

    // ── Данные дня: ключ «сегодня» от DayBoundary (сутки 04:00, ТЗ §5.1 п.0) ──
    val todayKey = remember { DiaryDayKey.keyAt(LocalDateTime.now()) }
    var totals by remember { mutableStateOf(DayTotals.Zero) }
    var norms by remember { mutableStateOf<Norms?>(null) }
    var profile by remember { mutableStateOf<Profile?>(null) }
    var profileRev by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(todayKey, profileRev) {
        withContext(Dispatchers.IO) {
            totals = runCatching { container.diaryRepository.dayTotals(todayKey) }
                .getOrDefault(DayTotals.Zero)
            profile = runCatching { container.profileRepository.load() }.getOrNull()
            // Нормы end-to-end: пересчёт по профилю+весу с upsert norms_daily;
            // без профиля/веса — последняя сохранённая строка (или empty-state).
            norms = container.refreshTodayNorms()
                ?: runCatching { container.profileRepository.loadNorms(todayKey) }.getOrNull()
        }
    }
    LaunchedEffect(openDiaryOnStart) {
        if (openDiaryOnStart) {
            tab = Tab.DIARY.ordinal
            overlays.profileOpen = false
            onDiaryStartConsumed()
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
    var missItems by remember { mutableStateOf<List<MissQueue.MissItem>?>(null) }
    var lastWeightKg by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(overlays.missQueueOpen, overlays.manualOpen, profileRev) {
        lastWeightKg = withContext(Dispatchers.IO) {
            container.lastWeightKg()
        }
        if (!overlays.manualOpen) {
            missItems = withContext(Dispatchers.IO) {
                runCatching { container.missQueue.unfilled() }.getOrDefault(emptyList())
            }
        }
    }
    val endpointsConfigured = remember {
        runCatching {
            LlmEndpointRepository(container.nutritionSqlGateway()).enabledEndpoints().isNotEmpty()
        }.getOrDefault(false)
    }

    Scaffold(
        topBar = {
            if (Tab.entries[tab] == Tab.DIARY && !overlays.profileOpen) {
                DiaryTopBar(onOpenProfile = { overlays.profileOpen = true })
            }
        },
        bottomBar = {
            ScanFabNavigationBar(
                tab = tab,
                onSelect = { index -> tab = index },
                onScan = {
                    overlays.lookupOpen = false
                    overlays.scannerOpen = MyFitFlags.SCANNER_ENABLED
                },
            )
        },
    ) { padding ->
        val content = Modifier.padding(padding)
        when (Tab.entries[tab]) {
            Tab.DIARY -> DiaryScreen(
                totals = totals,
                targetKcal = norms?.targetKcal ?: 0.0,
                modifier = content,
                onAddMeal = {
                    overlays.lookupOpen = true
                    overlays.scannerOpen = false
                },
            )
            Tab.ASSISTANT -> AssistantEmptyScreen(
                endpointConfigured = endpointsConfigured,
                onOpenSettings = { tab = Tab.SETTINGS.ordinal },
                modifier = content,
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
                modifier = content,
            )
        }

        // ── Оверлей Профиля (аватар TopAppBar / строка Настроек, §3.0/§3.2) ──
        if (overlays.profileOpen) {
            MfOverlayScreen(onClose = { overlays.profileOpen = false }, title = "Профиль") {
                ProfileFormScreen(
                    initial = profile,
                    lastWeightKg = lastWeightKg,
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
                )
            }
        }
        catalogVm.cardProduct?.let { product ->
            MfOverlayScreen(onClose = catalogVm::closeCard, title = "Граммовка") {
                ProductCardSheet(
                    name = product.name,
                    brand = product.brand,
                    nutriments = product.nutriments,
                    grams = grams,
                    onGramsChange = { grams = it },
                    meal = MealType.guessByHour(java.time.LocalTime.now().hour),
                    sessionAdded = catalogVm.sessionAdded,
                    onAdd = { g ->
                        catalogVm.addToDiary(
                            product, g,
                            MealType.guessByHour(java.time.LocalTime.now().hour),
                            // Сутки 04:00 (ТЗ §5.1 п.0), не LocalDate.now():
                            DayBoundary.dayKeyString(LocalDateTime.now()),
                        )
                    },
                    onScanMore = {
                        catalogVm.closeCard()
                        overlays.scannerOpen = MyFitFlags.SCANNER_ENABLED
                    },
                )
            }
        }
        if (overlays.manualOpen) {
            MfOverlayScreen(onClose = {
                overlays.manualOpen = false
                overlays.missFillCode = null
            }, title = "Вручную") {
                ManualProductForm(onSave = { name, kcal, p, f, u ->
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
    }
}

/** TopAppBar Дневника (UI-DOC §3.1): заголовок + аватар 40/хит 48 → Профиль. */
@Composable
private fun DiaryTopBar(onOpenProfile: () -> Unit) {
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
            Text(
                java.time.LocalDate.now()
                    .format(
                        java.time.format.DateTimeFormatter.ofPattern(
                            "d MMMM yyyy",
                            java.util.Locale.forLanguageTag("ru"),
                        ),
                    ),
                style = MfText.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onOpenProfile, modifier = Modifier.size(MfSize.avatarHit)) {
                Surface(
                    shape = CircleShape,
                    color = Color(palette.primaryContainer),
                    modifier = Modifier.size(MfSize.avatarSize),
                ) {
                    Icon(
                        MfIcons.Profile,
                        contentDescription = "Профиль",
                        tint = Color(palette.onPrimaryContainer),
                        modifier = Modifier.padding(MfSpace.s2),
                    )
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
                NavigationBarItem(
                    selected = tab == index,
                    onClick = { onSelect(index) },
                    icon = { Icon(item.icon, contentDescription = item.label) },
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
            Icon(MfIcons.Scan, contentDescription = "Сканировать штрихкод")
        }
    }
}
