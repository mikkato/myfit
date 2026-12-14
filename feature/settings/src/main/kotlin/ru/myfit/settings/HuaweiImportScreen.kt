package ru.myfit.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate
import ru.myfit.ui.glassCard

/**
 * Отчёт импорта Huawei Health (зеркало HuaweiHealthZipImporter.ImportReport,
 * без зависимости feature → core:health: поля те же, маппит :app).
 */
data class HuaweiImportSummary(
    val stepDays: Int,
    val weightDays: Int,
    val recognizedFiles: List<String>,
    val unrecognized: List<String>,
    /** Русские пометки импорта (÷100 калории, пропущенный .xls, битые файлы). */
    val warnings: List<String> = emptyList(),
    /** Краткая строка суточных метрик (сон/жир/SpO2) — сколько суток дополнено. */
    val metricsLine: String? = null,
)

/**
 * «Импорт из Huawei Health» (ТЗ §6.2 Tier 1, A-M4): выбор ZIP-выгрузки
 * (SAF OPEN_DOCUMENT) → фоновый импорт делает вызывающий (:app,
 * HuaweiHealthZipImporter), здесь — кнопка, статус и отчёт: счётчики дней
 * шагов/веса, распознанные файлы и список «не распознано» (ТЗ — показать
 * списком). Ошибки — русские строки [statusMessage], без сырых исключений.
 */
@Composable
fun HuaweiImportScreen(
    /** ZIP выбран (ACTION_OPEN_DOCUMENT) — импорт запускает вызывающий;
     *  второй параметр — пароль AES-дампа (Huawei присылает его письмом), null/пусто — без пароля. */
    onPickZip: (Uri, String?) -> Unit,
    /** Идёт фоновый импорт — кнопка заблокирована, статус «Импорт…». */
    busy: Boolean,
    /** Русский статус/ошибка последней операции (null — ещё не запускали). */
    statusMessage: String? = null,
    /** Отчёт успешного импорта (null — импорта ещё не было). */
    report: HuaweiImportSummary? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    var password by rememberSaveable { mutableStateOf("") }

    val zipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { onPickZip(it, password.trim().ifEmpty { null }) } }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = MfSpace.s4)
            .padding(bottom = MfSize.scrollBottomFab),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        Text(
            "Выберите ZIP-архив полной выгрузки данных Huawei Health " +
                "(в приложении Huawei: «Настройки конфиденциальности» → " +
                "«Запрос данных»). Шаги и вес импортируются в дневник; " +
                "записи, внесённые вручную, не перезаписываются.",
            style = MfText.bodyMedium,
            color = Color(palette.onSurfaceVariant),
        )
        // Пароль AES-дампа: Huawei присылает его письмом со ссылкой на выгрузку.
        androidx.compose.material3.OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Пароль архива (если прислан письмом)") },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.hitMin),
        )
        Button(
            onClick = { zipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
            enabled = !busy,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.btnLargeHit),
        ) {
            Text(if (busy) "Идёт импорт…" else "Выбрать файл выгрузки")
        }
        if (statusMessage != null) {
            val isError = report == null && !busy
            // Аудит 14.12 (волна 2): ошибка — общий MfWarnPlate(ERROR); успех —
            // прежняя нейтральная подложка.
            if (isError) {
                MfWarnPlate(statusMessage, kind = MfPlateKind.ERROR)
            } else {
                Text(
                    statusMessage,
                    style = MfText.bodyMedium,
                    color = Color(palette.onSurface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(palette.surfaceContainer), MfRadius.shapeSm)
                        .padding(MfSpace.s3),
                )
            }
        }
        report?.let { r ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassCard()
                    .padding(MfSpace.s3),
                verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
            ) {
                Text("Импорт завершён", style = MfText.titleMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Дней шагов", style = MfText.bodyMedium)
                    Text("${r.stepDays}", style = MfText.numberTable)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Дней веса", style = MfText.bodyMedium)
                    Text("${r.weightDays}", style = MfText.numberTable)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Распознано файлов", style = MfText.bodyMedium)
                    Text("${r.recognizedFiles.size}", style = MfText.numberTable)
                }
                r.metricsLine?.let { line ->
                    Text(
                        line,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
            }
            if (r.warnings.isNotEmpty()) {
                // Русские пометки импорта (калории ÷100, пропущенная .xls-сводка).
                r.warnings.forEach { w ->
                    Text(
                        w,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
            }
            if (r.unrecognized.isNotEmpty()) {
                // ТЗ §6.2 Tier 1: непарсящиеся файлы показываем списком.
                Text(
                    "Не распознано файлов: ${r.unrecognized.size}",
                    style = MfText.titleMedium,
                    color = Color(palette.bannerWarnText),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(palette.bannerWarnBg), MfRadius.shapeSm)
                        .padding(MfSpace.s3),
                )
                r.unrecognized.forEach { name ->
                    Text(
                        name,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
            }
        }
        Spacer(Modifier.height(MfSpace.s6))
    }
}
