package ru.myfit.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.myfit.ui.FormSection
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfBadge
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate
import ru.myfit.ui.glassCard
import ru.myfit.update.DownloadProgress
import ru.myfit.update.DownloadTexts
import ru.myfit.update.DownloadedFile
import ru.myfit.update.PublishedDateFormat
import ru.myfit.update.UpdateCheckResult
import ru.myfit.update.UpdateChecker

/**
 * Экран «О программе»: версия, проверка обновлений (GitHub Releases через
 * чистый [UpdateChecker] — сеть вводит :app), скачивание APK с линейным
 * прогрессом (бар-паттерн MacroBarRow из Дневника) и установкой по колбэку,
 * блок «Система» (строки готовит :app) и сворачиваемые лицензии.
 *
 * Android-зависимостей экран не знает: скачивание — суспенд-колбэк
 * [downloadApk] (реализация :app — ApkDownloader), установка — [onInstall],
 * ссылки — [onOpenUrl]. [checker] == null полностью скрывает блок обновлений
 * (превью/тесты без сети). Все тексты — русские.
 */

/** Строки системной информации для блока «Система» (готовит :app из Build/Settings). */
data class DeviceInfo(
    /** Модель устройства (Build.MODEL). */
    val model: String,
    /** Производитель (Build.BRAND). */
    val brand: String,
    /** Версия Android («14»). */
    val androidVersion: String,
    /** API-уровень (Build.VERSION.SDK_INT). */
    val sdkInt: Int,
    /** Сборка (Build.DISPLAY или ID). */
    val build: String,
    /** Оперативная память, байты; null — не передали. */
    val totalRamBytes: Long?,
)

/**
 * Скачка APK: прогресс — в [onProgress], итог — возвращаемое состояние
 * ([DownloadProgress.Verified]/[Failed]). Реализация :app — coroutine поверх
 * HttpURLConnection (ApkDownloader); размер из релиза помогает сверить файл,
 * если сервер молчит про Content-Length.
 */
typealias DownloadApk = suspend (
    url: String,
    expectedSizeBytes: Long,
    onProgress: (DownloadProgress) -> Unit,
) -> DownloadProgress

@Composable
fun AboutScreen(
    versionName: String = "0.1.0",
    /** null — блок «Обновление» скрыт (нет транспорта/превью). */
    checker: UpdateChecker? = null,
    downloadApk: DownloadApk? = null,
    onInstall: (DownloadedFile) -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    deviceInfo: DeviceInfo? = null,
    /** Версия схемы БД myfit; null — строка скрыта. */
    dbVersion: Int? = null,
    /** Русская подпись режима темы («Светлая»/«Тёмная»/«AMOLED»/«Системная»). */
    themeLabel: String? = null,
    /** Русская подпись источника шагов («Health Connect», «Счётчик устройства»…). */
    stepsSourceLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    val scope = rememberCoroutineScope()

    var checkState by remember { mutableStateOf<AboutCheckState>(AboutCheckState.Idle) }
    var downloadState by remember { mutableStateOf<AboutDownloadState>(AboutDownloadState.Idle) }
    var licensesOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            // Вложенный verticalScroll запрещён: блок живёт внутри скролла
            // SettingsScreen (иначе «infinity maximum height constraints»).
            .padding(bottom = MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        // ── Шапка: глинаф + имя + версия ─────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .glassCard()
                .padding(MfSpace.s4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
            Box(
                modifier = Modifier
                    .size(MfSize.fabSize)
                    .clip(MfRadius.shapeSm)
                    .background(Color(palette.surfaceContainer)),
                contentAlignment = Alignment.Center,
            ) {
                MfGlyph(
                    glyph = MfGlyph.chip,
                    desc = "",
                    size = MfIcon.hero,
                    tint = Color(palette.primary),
                )
            }
            Column {
                Text("myfit", style = MfText.titleLarge)
                Text(
                    "Версия $versionName",
                    style = MfText.bodyMedium,
                    color = Color(palette.onSurfaceVariant),
                )
            }
        }

        // ── Обновление ───────────────────────────────────────────────────────
        if (checker != null) {
            FormSection(title = "Обновление") {
                val available = (checkState as? AboutCheckState.Done)
                    ?.result as? UpdateCheckResult.UpdateAvailable
                val downloading = downloadState is AboutDownloadState.InProgress
                val finished = downloadState is AboutDownloadState.Finished

                Button(
                    onClick = {
                        checkState = AboutCheckState.Checking
                        downloadState = AboutDownloadState.Idle
                        scope.launch {
                            val result = checker.check(versionName)
                            checkState = AboutCheckState.Done(result)
                        }
                    },
                    enabled = checkState !is AboutCheckState.Checking && !downloading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.btnHit),
                ) {
                    Text(
                        if (checkState is AboutCheckState.Checking) "Проверяем…" else "Проверить обновление",
                        style = MfText.labelLarge,
                    )
                }
                when (val st = checkState) {
                    is AboutCheckState.Checking -> Text(
                        "Соединение с сервером обновлений…",
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                    is AboutCheckState.Done -> when (val r = st.result) {
                        is UpdateCheckResult.UpToDate -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
                        ) {
                            MfBadge("актуально", palette.goodContainer, palette.onGoodContainer)
                            Text(
                                "Установлена последняя версия",
                                style = MfText.bodySmall,
                                color = Color(palette.onSurfaceVariant),
                            )
                        }
                        is UpdateCheckResult.CheckFailed -> MfWarnPlate(
                            r.reason, kind = MfPlateKind.ERROR,
                        )
                        is UpdateCheckResult.UpdateAvailable -> ReleaseCard(release = r)
                    }
                    AboutCheckState.Idle -> Unit
                }
                // Скачивание: бар (паттерн MacroBarRow) или финал.
                when (val ds = downloadState) {
                    is AboutDownloadState.InProgress -> DownloadBar(ds.progress)
                    is AboutDownloadState.Finished -> when (val d = ds.progress) {
                        is DownloadProgress.Verified -> Button(
                            onClick = { onInstall(d.file) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = MfSize.btnHit),
                        ) { Text("Установить", style = MfText.labelLarge) }
                        is DownloadProgress.Failed -> MfWarnPlate(
                            d.reason, kind = MfPlateKind.ERROR,
                        )
                        else -> Unit
                    }
                    else -> Unit
                }
                if (available != null && !downloading && !finished) {
                    OutlinedButton(
                        onClick = {
                            val dl = downloadApk ?: return@OutlinedButton
                            downloadState = AboutDownloadState.InProgress(DownloadProgress.Queued)
                            scope.launch {
                                val outcome = dl(
                                    available.apkAssetUrl,
                                    available.apkSizeBytes,
                                ) { progress -> downloadState = AboutDownloadState.InProgress(progress) }
                                downloadState = when (outcome) {
                                    is DownloadProgress.Verified, is DownloadProgress.Failed ->
                                        AboutDownloadState.Finished(outcome)
                                    else -> AboutDownloadState.Finished(
                                        DownloadProgress.Failed("Скачивание не удалось"),
                                    )
                                }
                            }
                        },
                        enabled = downloadApk != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MfSize.btnHit),
                    ) {
                        Text(
                            if (downloadApk != null) "Скачать" else "Скачивание недоступно",
                            style = MfText.labelLarge,
                        )
                    }
                }
            }
        }

        // ── Система ──────────────────────────────────────────────────────────
        if (deviceInfo != null || dbVersion != null || themeLabel != null || stepsSourceLabel != null) {
            FormSection(title = "Система") {
                deviceInfo?.let { d ->
                    InfoRow("Устройство", "${d.brand} ${d.model}".trim())
                    InfoRow("Android", "${d.androidVersion} (API ${d.sdkInt})")
                    InfoRow("Сборка", d.build)
                    d.totalRamBytes?.let { ram ->
                        InfoRow("Память", DownloadTexts.formatSizeRu(ram))
                    }
                }
                dbVersion?.let { InfoRow("База данных", "версия $it") }
                themeLabel?.let { InfoRow("Тема", it) }
                stepsSourceLabel?.let { InfoRow("Шаги", it) }
            }
        }

        // ── Лицензии (сворачиваемая секция) — содержательная часть M1 сохранена ──
        FormSection(title = "Лицензии") {
            TextButton(
                onClick = { licensesOpen = !licensesOpen },
                modifier = Modifier.heightIn(min = MfSize.chipHit),
            ) {
                Text(
                    if (licensesOpen) "Свернуть" else "Показать состав и лицензии",
                    style = MfText.labelLarge,
                    color = Color(palette.link),
                )
            }
            if (licensesOpen) {
                Text(
                    "Данные товаров: Open Food Facts (ODbL), ВкусВилл MCP.\n" +
                        "CameraX и zxing-cpp — Apache-2.0. Все данные о здоровье " +
                        "остаются на устройстве.",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
                TextButton(
                    onClick = { onOpenUrl(LICENSES_URL) },
                    modifier = Modifier.heightIn(min = MfSize.chipHit),
                ) {
                    Text("Полный список лицензий", style = MfText.labelLarge, color = Color(palette.link))
                }
            }
        }
    }
}

/** Карточка найденного релиза: версия, дата по-русски, размер, notes текстом. */
@Composable
private fun ReleaseCard(release: UpdateCheckResult.UpdateAvailable) {
    val palette = LocalMfPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MfRadius.shapeSm)
            .background(Color(palette.surfaceContainer))
            .padding(MfSpace.s3),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
        ) {
            Text("Доступно: ${release.version}", style = MfText.titleSmall, modifier = Modifier.weight(1f))
            if (release.apkSizeBytes > 0L) {
                Text(
                    DownloadTexts.formatSizeRu(release.apkSizeBytes),
                    style = MfText.numberSmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
        }
        PublishedDateFormat.formatRu(release.publishedAt)?.let { date ->
            Text(date, style = MfText.bodySmall, color = Color(palette.onSurfaceVariant))
        }
        val notes = simplifyMarkdown(release.notes)
        if (notes.isNotEmpty()) {
            Spacer(Modifier.height(MfSpace.s1))
            Text(notes, style = MfText.bodySmall)
        }
    }
}

/** Линейный бар скачивания (паттерн MacroBarRow Дневника: трек 6dp + fraction). */
@Composable
private fun DownloadBar(progress: DownloadProgress) {
    val palette = LocalMfPalette.current
    Column(Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                "Загрузка обновления",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
                modifier = Modifier.weight(1f),
            )
            val pct = (progress as? DownloadProgress.Downloading)?.percent
            Text(
                if (pct != null) "$pct%" else "…",
                style = MfText.bodyMedium,
                color = Color(palette.onSurface),
            )
        }
        Text(
            DownloadTexts.progressLabel(progress),
            style = MfText.bodySmall,
            color = Color(palette.onSurfaceVariant),
        )
        Spacer(Modifier.height(MfSpace.s1))
        val fraction = ((progress as? DownloadProgress.Downloading)?.percent ?: 0) / 100f
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(palette.surfaceContainer)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .background(Color(palette.primary)),
            )
        }
    }
}

/** Строка «ключ — значение» блока «Система» (хит-минимум не нужен: не кнопка). */
@Composable
private fun InfoRow(label: String, value: String) {
    val palette = LocalMfPalette.current
    // Значение всегда длиннее метки: иначе weight(1f) у метки схлопывается до
    // ширины одного символа («С/б/к/а» вертикалью на длинных сборках).
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MfSpace.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MfText.bodyMedium,
            color = Color(palette.onSurfaceVariant),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
        Text(
            value,
            style = MfText.bodyMedium,
            modifier = Modifier.weight(1f).padding(start = MfSpace.s3),
        )
    }
}

/** Markdown релиза «упрощённо»: заголовки/жирный убираем, текст остаётся. */
internal fun simplifyMarkdown(md: String): String = md
    .lineSequence()
    .map { line ->
        line.trimStart().removePrefix("#").trimStart().removePrefix("*").trimStart()
            .replace("**", "")
    }
    .joinToString("\n")
    .trim()

private sealed interface AboutCheckState {
    data object Idle : AboutCheckState
    data object Checking : AboutCheckState
    data class Done(val result: UpdateCheckResult) : AboutCheckState
}

private sealed interface AboutDownloadState {
    data object Idle : AboutDownloadState
    data class InProgress(val progress: DownloadProgress) : AboutDownloadState
    data class Finished(val progress: DownloadProgress) : AboutDownloadState
}

private const val LICENSES_URL = "https://github.com/mikkato/myfit/blob/master/LICENSE"
