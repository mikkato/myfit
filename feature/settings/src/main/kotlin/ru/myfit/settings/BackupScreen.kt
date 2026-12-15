package ru.myfit.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.ui.FormSection
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate
import ru.myfit.ui.glassCard
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Имя файла по умолчанию: myfit-backup-ГГГГ-ММ-ДД.json (ТЗ §9.1.5). */
fun myfitBackupFileName(today: LocalDate = LocalDate.now()): String =
    "myfit-backup-" + today.format(DateTimeFormatter.ISO_LOCAL_DATE) + ".json"

/** Имя файла OMH-выгрузки: myfit-omh-export-ГГГГ-ММ-ДД.zip (DATA-SOURCES §3.1). */
fun myfitOmhFileName(today: LocalDate = LocalDate.now()): String =
    "myfit-omh-export-" + today.format(DateTimeFormatter.ISO_LOCAL_DATE) + ".zip"

/** Русские подписи таблиц в итоговой плашке импорта (тот же порядок, что в файле). */
private val IMPORT_TABLE_LABELS = listOf(
    "profiles" to "профиль",
    "products" to "справочник товаров",
    "user_products" to "мои товары",
    "food_entries" to "записи дневника",
    "weight_log" to "вес",
    "steps_daily" to "шаги",
    "norms_daily" to "нормы",
    "mf_reminders" to "напоминания",
)

/**
 * «Импорт/экспорт» (ТЗ §9.1.5/A-M1, UI-DOC §8.5, Настройки → Данные): два
 * SAF-запроса — ACTION_CREATE_DOCUMENT (`application/json`, предзаполненное
 * имя myfit-backup-ГГГГ-ММ-ДД.json) и ACTION_OPEN_DOCUMENT. Экран чистый:
 * чтение/запись URI и вызов BackupExportImport делает :app; здесь только
 * выбор URI, плашки-предупреждения и счётчики импортированных строк.
 */
@Composable
fun BackupScreen(
    /** Выбран файл для записи (ACTION_CREATE_DOCUMENT). */
    onExportTo: (Uri) -> Unit,
    /** Выбран файл для чтения (ACTION_OPEN_DOCUMENT). */
    onImportFrom: (Uri) -> Unit,
    /** Сообщение после последней операции (по-русски): «N таблиц сохранено…» / ошибка. */
    statusMessage: String? = null,
    /** Счётчики импортированных строк по таблицам (после успешного импорта). */
    importCounts: Map<String, Int>? = null,
    /** true — на устройстве уже есть заполненный профиль (плашка «канон»). */
    profileExists: Boolean = false,
    /** Выбран ZIP для OMH-выгрузки (ACTION_CREATE_DOCUMENT); null — кнопки нет. */
    onExportOmhTo: ((Uri) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(onExportTo) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(onImportFrom) }

    val omhLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> if (uri != null) onExportOmhTo?.invoke(uri) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = MfSpace.s4)
            .padding(bottom = MfSize.scrollBottomFab),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        Text(
            "Резервная копия — один JSON-файл: дневник, вес, шаги, вода, сон и " +
                "витальные, нормы, мои товары и профиль. Справочные товары " +
                "включаются, OFF-дамп — нет.",
            style = MfText.bodyMedium,
            color = Color(palette.onSurfaceVariant),
        )

        FormSection("Экспорт") {
            Button(
                onClick = { exportLauncher.launch(myfitBackupFileName()) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MfSize.btnLargeHit),
            ) { Text("Экспорт в файл") }
        }

        FormSection("Импорт") {
            OutlinedButton(
                onClick = { importLauncher.launch(arrayOf("application/json")) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MfSize.btnLargeHit),
            ) { Text("Импорт из файла") }
        }

        // OMH-выгрузка (DATA-SOURCES §3.1, exit-стратегия): шаг «OMH-кнопка в
        // UI» из хвоста ROADMAP. ZIP уже собирает OmhExporter в :app.
        if (onExportOmhTo != null) {
            FormSection("OMH-выгрузка") {
                OutlinedButton(
                    onClick = { omhLauncher.launch(myfitOmhFileName()) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.btnLargeHit),
                ) { Text("Выгрузить измерения (ZIP)") }
                Text(
                    "Шаги, вес и КБЖУ в формате OMH/IEEE 1752.1 " +
                        "(CSV и JSONL) — для переноса в другие системы.",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
        }

        // Плашка ТЗ §5.5-5: секреты в файл не попадают — их вводить заново.
        MfWarnPlate(
            "API-ключи, пароли и токены не экспортируются — введите их заново " +
                "после восстановления.",
        )
        if (profileExists) {
            MfWarnPlate(
                "Это устройство станет основным (канон) — данные будут слиты " +
                    "по правилам импорта: последняя копия побеждает.",
            )
        }

        importCounts?.let { counts ->
            val total = counts.values.sum()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassCard()
                    .padding(MfSpace.s4),
                verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
            ) {
                Text(
                    "Импортировано строк: $total",
                    style = MfText.titleMedium,
                    color = Color(palette.onSurface),
                )
                IMPORT_TABLE_LABELS.forEach { (table, label) ->
                    val n = counts[table] ?: 0
                    if (n > 0) {
                        Text(
                            "$label — $n",
                            style = MfText.numberSmall,
                            color = Color(palette.onSurfaceVariant),
                        )
                    }
                }
            }
        }

        statusMessage?.let {
            // Аудит 14.12 (волна 2): статус — плашкой, а не голым текстом;
            // ошибка — роль ERROR, успех — нейтральная подложка (паттерн HuaweiImport).
            val isError = it.startsWith("Не удалось") || it.contains("не получился")
            if (isError) {
                MfWarnPlate(it, kind = MfPlateKind.ERROR)
            } else {
                Text(
                    it,
                    style = MfText.bodyMedium,
                    color = Color(palette.onSurface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(palette.surfaceContainer), MfRadius.shapeSm)
                        .padding(MfSpace.s3),
                )
            }
        }

        Spacer(Modifier.height(MfSpace.s6))
    }
}

