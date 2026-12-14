package ru.myfit.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.myfit.model.ThemeCatalog
import ru.myfit.model.ThemeMode
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.glassCard

/**
 * Таб «Настройки» (ТЗ §9.1.3, UI-DOC §3.5): единый скролл-список групп.
 * M3-волна: группа «Активность» с тумблером «Считать шаги» (runtime-запрос
 * ACTIVITY_RECOGNITION — колбэк [onStepsToggle] в :app) и «Данные» с MISS-очередью;
 * M5-1: строка «LLM-эндпоинты» (оверлей LlmEndpointsScreen, :app).
 *
 * §1.8 «стекло и воздух» (вставка декабря 2026): группы лежат на стеклянных
 * подложках (glassCard) вместо строк на фоне; вертикальные паддинги групп s5.
 * Пак ui2_* (декабрь 2026): у всех строк ведущие глифы по смыслу; хвостовой
 * chevron «i» убран (галф-стрелки в паке нет — Cleaner без неё).
 */
@Composable
fun SettingsScreen(
    stepsEnabled: Boolean,
    onStepsToggle: (Boolean) -> Unit,
    onOpenMissQueue: () -> Unit,
    missQueueCount: Int,
    onOpenProfile: () -> Unit,
    onOpenMyProducts: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenHuaweiImport: () -> Unit = {},
    onOpenTrends: () -> Unit = {},
    onOpenReports: () -> Unit = {},
    onOpenSync: () -> Unit = {},
    // A-M4 «Напоминания» (ТЗ §4.15, UI-DOC §8.6): состояние строк поставляет
    // :app (ReminderStore), тумблер/время — обратно колбэками (там же
    // ReminderStore.set + ReminderScheduler.schedule). feature:settings не
    // зависит от :core:health — строки приходят как ReminderRowUi.
    dinnerReminder: ReminderRowUi = ReminderRowUi(false, "21:30"),
    weighInReminder: ReminderRowUi = ReminderRowUi(false, "08:00"),
    // A-M4 D3 (AMENDMENTS-V1.3 §C-3): мягкие ритуалы — вода 15:00, движение 18:00.
    waterReminder: ReminderRowUi = ReminderRowUi(false, "15:00"),
    workoutReminder: ReminderRowUi = ReminderRowUi(false, "18:00"),
    onDinnerToggle: (Boolean) -> Unit = {},
    onWeighInToggle: (Boolean) -> Unit = {},
    onWaterToggle: (Boolean) -> Unit = {},
    onWorkoutToggle: (Boolean) -> Unit = {},
    onDinnerTime: (String) -> Unit = {},
    onWeighInTime: (String) -> Unit = {},
    onWaterTime: (String) -> Unit = {},
    onWorkoutTime: (String) -> Unit = {},
    // §C-5 POST_NOTIFICATIONS: колбэк при включении ЛЮБОГО тумблера напоминания
    // (первый запрос — здесь, не в онбординге). Сам системный запрос делает
    // :app-родитель (launcher); тумблер при неотданном разрешении всё равно
    // включает логику (уведомления молча не покажутся до гранта).
    onRequestNotifications: () -> Unit = {},
    // M4-B Health Connect (ТЗ §6.1 Tier hc): строка «Здоровье (Health Connect)»
    // в «Активности», только если HC доступен на устройстве (:app поставляет
    // статус; запрос разрешений — launcher в :app, feature не знает про HC).
    hcAvailable: Boolean = false,
    hcGranted: Boolean = false,
    onRequestHcPermissions: () -> Unit = {},
    // Бюджет ИИ (research token-budget ux §1.1): строка-оверлей в группе
    // «ИИ-ассистент»; :app поставляет подпись расхода, тап открывает оверлей.
    aiBudgetSubtitle: String? = null,
    onOpenAiBudget: () -> Unit = {},
    // M5-1 (ТЗ §9.1.5 п.5): «LLM-эндпоинты» — оверлей LlmEndpointsScreen (:app).
    llmEndpointsSubtitle: String? = null,
    onOpenLlmEndpoints: () -> Unit = {},
    // M5: «Логи» (отладочное логирование) — оверлей LogScreen (:app); строка в
    // группе «Данные». Пустой путь закрыт, когда логгер не инициализирован.
    onOpenLogs: () -> Unit = {},
    /** Тап «О программе» — :app открывает оверлей AboutScreen. */
    onOpenAbout: () -> Unit = {},
    // Правка 13.12: ручное оформление — режим (null = системный) + тема из
    // каталога Omarchy (null = классическая палитра myfit). Сторы в :app
    // (AppThemeState), здесь только controlled-строки.
    themeMode: ThemeMode? = null,
    themeId: String? = null,
    onThemeMode: (ThemeMode?) -> Unit = {},
    onThemeId: (String?) -> Unit = {},
    // M5 «О программе»: чекер обновлений + системная информация (:app поставляет;
    // null — блок «Обновление»/«Система» скрыт, как в превью-режиме AboutScreen).
    aboutVersionName: String = "",
    updateChecker: ru.myfit.update.UpdateChecker? = null,
    downloadApk: ru.myfit.settings.DownloadApk? = null,
    onInstallApk: (ru.myfit.update.DownloadedFile) -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    deviceInfo: DeviceInfo? = null,
    aboutDbVersion: Int? = null,
    aboutThemeLabel: String? = null,
    aboutStepsSourceLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    var dinnerTimeDialog by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    var weighInTimeDialog by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    var waterTimeDialog by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    var workoutTimeDialog by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    // Липкий заголовок (очередь handoff 14.12): «Настройки» вне скролла —
    // группы скроллятся под ним; фон заголовка — тон экрана (без бордера).
    Column(modifier = modifier.fillMaxSize()) {
        Text(
            "Настройки",
            style = MfText.titleLarge,
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(palette.background))
                .padding(horizontal = MfSpace.s4, vertical = MfSpace.s4),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MfSpace.s4)
                // Под плавающим FAB/навбаром (та же норма, что DiaryScreen).
                .padding(bottom = MfSize.scrollBottomFab),
            verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
        // §1.8 «воздух»: паддинги групп s5 (внутри стеклянной подложки).
        SettingsGroup {
            Text("Профиль", style = MfText.titleMedium, modifier = Modifier.padding(bottom = MfSpace.s1))
            SettingsRow(
                title = "Профиль и нормы",
                subtitle = "Пол, возраст, рост, активность, цель",
                glyph = MfGlyph.profile,
                onClick = onOpenProfile,
            )
        }

        // Правка 13.12: оформление — режим + палитра Omarchy (своими именами).
        SettingsGroup {
            Text("Оформление", style = MfText.titleMedium, modifier = Modifier.padding(bottom = MfSpace.s1))
            ThemeModeChips(mode = themeMode, onSelect = onThemeMode)
            ThemeSwatches(selectedId = themeId, onSelect = onThemeId)
            Text(
                "Палитры — из каталога Omarchy (MIT); текстовые контрасты " +
                    "каждой темы проверены WCAG AA.",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }

        SettingsGroup {
            Text("Активность", style = MfText.titleMedium, modifier = Modifier.padding(bottom = MfSpace.s1))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MfSize.rowListMin),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    SettingsLeadingIcon(MfGlyph.steps)
                    Column(Modifier.weight(1f)) {
                        Text("Считать шаги", style = MfText.bodyLarge)
                        Text(
                            "Фоновый счётчик на сенсоре устройства",
                            style = MfText.bodySmall,
                            color = Color(palette.onSurfaceVariant),
                        )
                    }
                }
                Switch(checked = stepsEnabled, onCheckedChange = onStepsToggle)
            }
            // M4-B (ТЗ §6.1): Tier hc доступен только там, где стоит Health
            // Connect (Pixel/Android 14+); на Huawei строка скрыта совсем.
            if (hcAvailable) {
                SettingsRow(
                    title = "Health Connect",
                    subtitle = if (hcGranted) "Доступ к шагам и весу выдан" else "Разрешить доступ к шагам и весу",
                    glyph = MfGlyph.heart,
                    onClick = onRequestHcPermissions,
                )
            }
        }

        // A-M4 «Напоминания» (ТЗ §4.15, UI-DOC §8.6) — после «Активности»:
        // тумблер + time-chip (тап — диалог HH/ММ), формулировки нейтральные.
        // §C-5: включение любого тумблера дёргает [onRequestNotifications]
        // (первый запрос POST_NOTIFICATIONS делает :app-родитель).
        SettingsGroup {
            Text("Напоминания", style = MfText.titleMedium, modifier = Modifier.padding(bottom = MfSpace.s1))
            ReminderLine(
                title = "Записать ужин",
                row = dinnerReminder,
                onToggle = { want ->
                    if (want) onRequestNotifications()
                    onDinnerToggle(want)
                },
                onTimeTap = { dinnerTimeDialog = true },
            )
            ReminderLine(
                title = "Взвеситься",
                row = weighInReminder,
                onToggle = { want ->
                    if (want) onRequestNotifications()
                    onWeighInToggle(want)
                },
                onTimeTap = { weighInTimeDialog = true },
            )
            // §C-3 мягкие ритуалы (тихий канал, без давления).
            ReminderLine(
                title = "Выпить воды",
                row = waterReminder,
                glyph = MfGlyph.drop,
                onToggle = { want ->
                    if (want) onRequestNotifications()
                    onWaterToggle(want)
                },
                onTimeTap = { waterTimeDialog = true },
            )
            ReminderLine(
                title = "Сделать перерыв на движение",
                row = workoutReminder,
                glyph = MfGlyph.run,
                onToggle = { want ->
                    if (want) onRequestNotifications()
                    onWorkoutToggle(want)
                },
                onTimeTap = { workoutTimeDialog = true },
            )
            Text(
                "Напоминания работают без интернета.",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }

        SettingsGroup {
            Text("Данные", style = MfText.titleMedium, modifier = Modifier.padding(bottom = MfSpace.s1))
            SettingsRow(
                title = "Незаполненные коды",
                subtitle = if (missQueueCount > 0) "В очереди: $missQueueCount" else "Очередь пуста",
                glyph = MfGlyph.barcode,
                onClick = onOpenMissQueue,
            )
            // M3 «Данные» (ТЗ §9.1.5): свои товары и резервная копия — оверлеи (:app).
            SettingsRow(
                title = "Мои товары",
                subtitle = "Свои карточки и переопределения справочных данных",
                glyph = MfGlyph.plate,
                onClick = onOpenMyProducts,
            )
            SettingsRow(
                title = "Резервная копия",
                subtitle = "Экспорт и импорт данных в JSON-файл",
                glyph = MfGlyph.chip,
                onClick = onOpenBackup,
            )
            // M5: отладочный журнал (кольцевой файл-логгер) — лента, фильтры,
            // копирование/экспорт; строка видна всегда (пустой лог = пустой экран).
            SettingsRow(
                title = "Логи",
                subtitle = "Отладочный журнал, копирование и экспорт",
                glyph = MfGlyph.barchart,
                onClick = onOpenLogs,
            )
            // A-M4 (ТЗ §6.2 Tier 1): GDPR-ZIP выгрузка Huawei Health.
            SettingsRow(
                title = "Импорт из Huawei Health",
                subtitle = "Шаги и вес из ZIP-выгрузки приложения Huawei",
                glyph = MfGlyph.watch,
                onClick = onOpenHuaweiImport,
            )
            // Графики динамики (CHARTS-DESIGN §5): оверлей «Динамика» (:app).
            SettingsRow(
                title = "Динамика",
                subtitle = "Графики шагов, питания, сна и здоровья",
                glyph = MfGlyph.linechart,
                onClick = onOpenTrends,
            )
            // Генеративные отчёты (REPORTS-DESIGN §5): оверлей «Отчёты» (:app).
            SettingsRow(
                title = "Отчёты",
                subtitle = "Недельные и месячные отчёты с ИИ-анализом",
                glyph = MfGlyph.sparkles,
                onClick = onOpenReports,
            )
            // Синхронизация Yandex.Disk (SYNC-DESIGN S-12): оверлей «Синхронизация» (:app).
            SettingsRow(
                title = "Синхронизация",
                subtitle = "Резервные копии на Яндекс Диске, вход через Yandex ID",
                glyph = MfGlyph.cloudsync,
                onClick = onOpenSync,
            )
        }

        SettingsGroup {
            Text("ИИ-ассистент", style = MfText.titleMedium, modifier = Modifier.padding(bottom = MfSpace.s1))
            // M5-1 (ТЗ §9.1.5 п.5): CRUD эндпоинтов + probe — оверлей (:app).
            SettingsRow(
                title = "Модели ИИ",
                subtitle = llmEndpointsSubtitle
                    ?: "Адрес, ключ и модель ассистента, проверка соединения",
                glyph = MfGlyph.chip,
                onClick = onOpenLlmEndpoints,
            )
            // Бюджет токенов ИИ (research token-budget 13.12): оверлей «Бюджет ИИ» (:app).
            SettingsRow(
                title = "Бюджет ИИ",
                subtitle = aiBudgetSubtitle
                    ?: "Месячный лимит токенов и расход",
                glyph = MfGlyph.target,
                onClick = onOpenAiBudget,
            )
        }

        // «О программе» — отдельная стеклянная карточка; тап открывает
        // полноэкранный оверлей (:app) с версиями/обновлением/системой.
        SettingsGroup {
            SettingsRow(
                title = "О программе",
                subtitle = "Версия " + aboutVersionName.ifBlank { "0.1.0" },
                glyph = MfGlyph.help,
                onClick = onOpenAbout,
            )
        }
        Spacer(Modifier.height(MfSpace.s6))
    }

    if (dinnerTimeDialog) {
        ReminderTimeDialog(
            initial = dinnerReminder.timeLocal,
            onDismiss = { dinnerTimeDialog = false },
            onPick = {
                onDinnerTime(it)
                dinnerTimeDialog = false
            },
        )
    }
    if (weighInTimeDialog) {
        ReminderTimeDialog(
            initial = weighInReminder.timeLocal,
            onDismiss = { weighInTimeDialog = false },
            onPick = {
                onWeighInTime(it)
                weighInTimeDialog = false
            },
        )
    }
    if (waterTimeDialog) {
        ReminderTimeDialog(
            initial = waterReminder.timeLocal,
            onDismiss = { waterTimeDialog = false },
            onPick = {
                onWaterTime(it)
                waterTimeDialog = false
            },
        )
    }
    if (workoutTimeDialog) {
        ReminderTimeDialog(
            initial = workoutReminder.timeLocal,
            onDismiss = { workoutTimeDialog = false },
            onPick = {
                onWorkoutTime(it)
                workoutTimeDialog = false
            },
        )
    }
    } // Column — корень «Настроек» (заголовок + скролл), правка 14.12
}

/** Строка напоминания в UI (feature:settings не зависит от :core:health). */
data class ReminderRowUi(val enabled: Boolean, val timeLocal: String)

/**
 * Строка напоминания (UI-DOC §8.6): rowListMin 56, ведущий bell, switch
 * (хит 48) и time-chip (тап — диалог HH:MM). Клик по времени отдельно от
 * тумблера — оба хита ≥48.
 */
@Composable
fun ReminderLine(
    title: String,
    row: ReminderRowUi,
    onToggle: (Boolean) -> Unit,
    onTimeTap: () -> Unit,
    glyph: Int? = null,
) {
    val palette = LocalMfPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MfSize.rowListMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        SettingsLeadingIcon(glyph ?: MfGlyph.bell)
        Text(title, style = MfText.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(
            onClick = onTimeTap,
            modifier = Modifier.heightIn(min = MfSize.chipHit),
        ) {
            Text(
                row.timeLocal,
                style = MfText.numberSmall,
                color = Color(
                    if (row.enabled) palette.onSecondaryContainer else palette.onSurfaceVariant,
                ),
                modifier = Modifier
                    .background(
                        Color(
                            if (row.enabled) palette.secondaryContainer else palette.surfaceContainer,
                        ),
                        MfRadius.shapeSm,
                    )
                    .padding(horizontal = MfSpace.s3, vertical = MfSpace.s1),
            )
        }
        Switch(checked = row.enabled, onCheckedChange = onToggle)
    }
}

/**
 * Диалог выбора времени напоминания (HH:MM, ТЗ §4.15): два числовых поля,
 * валидация 00–23 / 00–59, русская ошибка при мусоре. Готовый 'HH:MM' —
 * [onPick] (ReminderStore.set принимает только валидный формат).
 */
@Composable
fun ReminderTimeDialog(
    initial: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val parts = initial.split(":")
    var hh by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(parts.getOrNull(0) ?: "08")
    }
    var mm by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(parts.getOrNull(1) ?: "00")
    }
    var showError by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    val palette = LocalMfPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Время напоминания", style = MfText.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
                ) {
                    androidx.compose.material3.OutlinedTextField(
                        value = hh,
                        onValueChange = { hh = it },
                        label = { Text("Часы") },
                        singleLine = true,
                        isError = showError,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                        ),
                        modifier = Modifier.width(MfSize.inputTimeField),
                    )
                    Text(":", style = MfText.titleLarge)
                    androidx.compose.material3.OutlinedTextField(
                        value = mm,
                        onValueChange = { mm = it },
                        label = { Text("Минуты") },
                        singleLine = true,
                        isError = showError,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                        ),
                        modifier = Modifier.width(MfSize.inputTimeField),
                    )
                }
                if (showError) {
                    Text(
                        "Часы 0–23, минуты 0–59",
                        style = MfText.bodySmall,
                        color = Color(palette.bannerErrText),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val h = hh.trim().toIntOrNull()
                val m = mm.trim().toIntOrNull()
                if (h == null || m == null || h !in 0..23 || m !in 0..59) {
                    showError = true
                } else {
                    onPick("%02d:%02d".format(h, m))
                }
            }) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

/** Стеклянная подложка группы Настроек (§1.8): паддинги s5, радиус карточки md. */
@Composable
private fun SettingsGroup(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // Правка аудита 13.12: зазор между группами держит только
            // verticalArrangement корневой Column (s3) — padding здесь
            // удваивал отступ.
            .glassCard()
            .padding(MfSpace.s5),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
        content = content,
    )
}

/** Строка списка Настроек (UI-DOC §3.5): rowListMin 56, заголовок + подпись, chevron-иконка. */
@Composable
fun SettingsRow(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    glyph: Int? = null,
) {
    val palette = LocalMfPalette.current
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.rowListMin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (glyph != null) SettingsLeadingIcon(glyph)
            Column(Modifier.weight(1f)) {
                Text(title, style = MfText.bodyLarge)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
            }
        }
    }
}

/** Ведущий ui2-глиф строки (§1.6): 24dp в хите 48, tint onSurfaceVariant. */
@Composable
private fun SettingsLeadingIcon(glyph: Int) {
    val palette = LocalMfPalette.current
    Box(
        modifier = Modifier.size(MfSize.hitMin),
        contentAlignment = Alignment.Center,
    ) {
        MfGlyph(
            glyph = glyph,
            desc = "",
            size = MfIcon.bar,
            tint = Color(palette.onSurfaceVariant),
        )
    }
}
/** Чипы режима оформления (Системная/Светлая/Тёмная/AMOLED). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeModeChips(mode: ThemeMode?, onSelect: (ThemeMode?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
        val entries: List<Pair<String, ThemeMode?>> = listOf(
            "Системная" to null,
            "Светлая" to ThemeMode.LIGHT,
            "Тёмная" to ThemeMode.DARK,
            "AMOLED" to ThemeMode.AMOLED,
        )
        entries.forEach { (label, value) ->
            FilterChip(
                selected = mode == value,
                onClick = { onSelect(value) },
                label = { Text(label) },
            )
        }
    }
}

/**
 * Свотчи Omarchy-тем: круглая плашка фон/акцент + собственное имя темы;
 * первый — «Классическая» (палитра myfit, id = null).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeSwatches(selectedId: String?, onSelect: (String?) -> Unit) {
    val palette = LocalMfPalette.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        val items = listOf<Triple<String, String?, Pair<Int, Int>>>(
            Triple("Классическая", null, palette.background to palette.primary),
        ) + ThemeCatalog.themes.map { Triple(it.name, it.id, it.bg to it.accent) }
        items.forEach { (name, id, sw) ->
            val selected = selectedId == id
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(MfRadius.shapeMd)
                    .clickable { onSelect(id) }
                    .padding(MfSpace.s1)
                    .width(MfSpace.s12),
            ) {
                Box(
                    modifier = Modifier
                        .size(MfSpace.s10)
                        .clip(CircleShape)
                        .background(Color(sw.first))
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = Color(if (selected) palette.primary else palette.outline),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(MfSpace.s4)
                            .clip(CircleShape)
                            .background(Color(sw.second)),
                    )
                }
                Text(
                    name,
                    style = MfText.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = Color(if (selected) palette.primary else palette.onSurfaceVariant),
                )
            }
        }
    }
}
