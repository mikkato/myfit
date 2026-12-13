package ru.myfit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import ru.myfit.catalog.ui.CatalogLookupScreen
import ru.myfit.catalog.ui.CatalogViewModel
import ru.myfit.catalog.ui.ManualProductForm
import ru.myfit.catalog.ui.ProductCardSheet
import ru.myfit.diary.DiaryScreen
import ru.myfit.model.MealType
import ru.myfit.model.MyFitFlags
import ru.myfit.nutrition.DayTotals
import ru.myfit.scanner.ScannerScreen
import ru.myfit.settings.ProfileScreen
import ru.myfit.ui.MfIcons
import ru.myfit.ui.MfOverlayScreen
import ru.myfit.ui.MfText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Корневой экран (ТЗ §3.2/§15): три таба Дневник/Профиль/Настройки + полноэкранные
 * оверлеи по Saver-флагам [Overlays] — без androidx.navigation (заморожено).
 * M1: Diary/Profile живые (данные из контейнера), «Настройки» — заглушка до M3/M5.
 */

private enum class Tab(val label: String, val icon: ImageVector) {
    DIARY("Дневник", MfIcons.Diary),
    PROFILE("Профиль", MfIcons.Profile),
    SETTINGS("Настройки", MfIcons.Settings),
}

private val TabSaver: Saver<Int, Int> = Saver(save = { it }, restore = { it })

@Composable
fun MainScreen(container: AppContainer) {
    var tab by rememberSaveable(stateSaver = TabSaver) { mutableIntStateOf(0) }
    val overlays = rememberSaveable(saver = Overlays.Saver) { Overlays() }
    val scope = rememberCoroutineScope()
    val catalogVm = remember(container) {
        CatalogViewModel(
            catalog = container.catalogRepository,
            missQueue = container.missQueue,
            userProducts = container.userProducts,
            diary = container.diaryRepository,
        )
    }
    var grams by rememberSaveable { mutableStateOf(100) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = { Text(item.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            // Точка входа M2: «+» на Дневнике открывает CatalogLookup (ТЗ §5.3).
            if (Tab.entries[tab] == Tab.DIARY) {
                ExtendedFloatingActionButton(
                    onClick = {
                        overlays.lookupOpen = true
                        overlays.scannerOpen = false
                    },
                    icon = { Icon(MfIcons.Add, contentDescription = null) },
                    text = { Text("Добавить") },
                )
            }
        },
    ) { padding ->
        val content = Modifier.padding(padding)
        when (Tab.entries[tab]) {
            Tab.DIARY -> DiaryScreen(
                totals = todayTotals(container),
                targetKcal = 2000.0,
                modifier = content,
            )
            Tab.PROFILE -> ProfileScreen(
                profile = null, // формы ввода профиля — далее по M1
                norms = null,
                modifier = content,
            )
            Tab.SETTINGS -> Text(
                text = "Настройки: LLM-эндпоинты и MCP-серверы появятся в следующих сборках.",
                style = MfText.bodyLarge,
                modifier = Modifier.padding(16.dp),
            )
        }

        // ── Oверлеи M2 (ТЗ §5.3): сканер → каскад → карточка/MISS/ручная форма ──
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
                    onManualCreate = { overlays.manualOpen = true },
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
                            java.time.LocalDate.now().toString(),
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
            MfOverlayScreen(onClose = { overlays.manualOpen = false }, title = "Вручную") {
                ManualProductForm(onSave = { name, kcal, p, f, u ->
                    val ok = catalogVm.createManual(name, kcal, p, f, u)
                    if (ok) overlays.manualOpen = false
                    ok
                })
            }
        }
    }
}

private fun todayTotals(container: AppContainer): DayTotals {
    val today = java.time.LocalDate.now().toString() // 'YYYY-MM-DD' локальной даты
    return runCatching { container.diaryRepository.dayTotals(today) }.getOrDefault(DayTotals.Zero)
}
