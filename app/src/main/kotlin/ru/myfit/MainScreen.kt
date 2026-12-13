package ru.myfit

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import ru.myfit.diary.DiaryScreen
import ru.myfit.nutrition.DayTotals
import ru.myfit.settings.ProfileScreen
import ru.myfit.ui.MfIcons
import ru.myfit.ui.MfOverlayScreen
import ru.myfit.ui.MfText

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

        // Оверлеи поверх табов (ТЗ §15): в M1 — только каркас, контент приедет в M2.
        if (overlays.scannerOpen) {
            MfOverlayScreen(onClose = { overlays.scannerOpen = false }, title = "Сканер") {
                Text("Сканер подключается в сборке M2.", style = MfText.bodyLarge)
            }
        }
        val product = overlays.productSheet
        if (product != null) {
            MfOverlayScreen(onClose = { overlays.productSheet = null }, title = "Товар") {
                Text(product, style = MfText.bodyLarge)
            }
        }
        val grams = overlays.gramsSheet
        if (grams != null) {
            MfOverlayScreen(onClose = { overlays.gramsSheet = null }, title = "Граммовка") {
                Text(grams, style = MfText.bodyLarge)
            }
        }
    }
}

private fun todayTotals(container: AppContainer): DayTotals {
    val today = java.time.LocalDate.now().toString() // 'YYYY-MM-DD' локальной даты
    return runCatching { container.diaryRepository.dayTotals(today) }.getOrDefault(DayTotals.Zero)
}
