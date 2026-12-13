package ru.myfit.scanner

import android.Manifest
import android.graphics.Bitmap
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.ui.viewinterop.AndroidView
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfIcons
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * Полноэкранный сканер штрихкодов (порт 1:1 ScannerScreen из MyAssist, ADR-003,
 * ТЗ §3.2/§5.1): CameraX Preview+ImageAnalysis → decodeImageProxy на потоке
 * scanner-decode → подтверждение двумя идентичными детектами в последовательных
 * кадрах → стоп-кадр, свип, через RESULT_HOLD_MS — [onDecoded].
 *
 * Отличие от донора (ТЗ §5.1 п.1): в myfit onDecoded ведёт не в чат, а в
 * CatalogLookup-оверлей — экран этого не знает, он просто отдаёт ScanHit
 * вызывающему (хост-экран нормализует GTIN и открывает карточку).
 * Замены: MaIcons/MaText → MfIcons/MfText (ТЗ §3.2).
 */
@Composable
fun ScannerScreen(
    onClose: () -> Unit,
    onDecoded: (ScanHit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var cameraGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED)
    }
    var denied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraGranted = granted
        denied = !granted
    }
    LaunchedEffect(Unit) { if (!cameraGranted) permissionLauncher.launch(Manifest.permission.CAMERA) }

    BackHandler(onBack = onClose)

    Surface(modifier = modifier.fillMaxSize(), color = Color.Black) {
        if (!cameraGranted) {
            PermissionGate(denied = denied, onRequest = {
                denied = false
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }, onClose = onClose)
        } else {
            ScannerCamera(onClose = onClose, onDecoded = onDecoded)
        }
    }
}

@Composable
private fun PermissionGate(denied: Boolean, onRequest: () -> Unit, onClose: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(MfSpace.s6),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // ui2_barcode вместо Material-сканера: белая форма на чёрном фоне
        // permission-gate — tint белый.
        MfGlyph(
            glyph = MfGlyph.barcode, desc = "Сканирование",
            size = MfSpace.s6, tint = Color.White,
        )
        Spacer(Modifier.height(MfSpace.s4))
        Text(
            if (denied) "Камера недоступна без разрешения" else "Сканеру нужен доступ к камере",
            color = Color.White, style = MfText.titleLarge,
        )
        Spacer(Modifier.height(MfSpace.s2))
        Text(
            "Распознавание работает полностью на устройстве, кадр никуда не отправляется.",
            color = Color.White.copy(alpha = 0.7f), style = MfText.bodySmall,
        )
        Spacer(Modifier.height(MfSpace.s6))
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s3)) {
            Button(
                onClick = onRequest,
                modifier = Modifier.heightIn(min = MfSize.btnLargeHit),
            ) { Text("Разрешить") }
            Button(
                onClick = onClose,
                colors = ButtonDefaults.outlinedButtonColors(),
                modifier = Modifier.heightIn(min = MfSize.btnLargeHit),
            ) {
                Text("Закрыть", color = Color.White)
            }
        }
    }
}

@Composable
private fun ScannerCamera(onClose: () -> Unit, onDecoded: (ScanHit) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var latest by remember { mutableStateOf<ScanHit?>(null) }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    var bound by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    // Preview и analysis получают ОДИН ResolutionSelector: их FOV совпадает
    // с точностью до центрального кропа, и нормализованные координаты
    // повёрнутого analysis-кадра корректно переносятся в превью.
    val resolutionSelector = remember {
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()
    }
    val analysis = remember(resolutionSelector) {
        ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
    }
    // Тяжёлый декод zxing — на отдельном одно-поточном исполнителе, а не на
    // main: раньше каждый кадр блокировал UI-поток (рывки превью). Флаг
    // in-flight не даёт накопить очередь, если декод медленнее потока кадров
    // (дополняет KEEP_ONLY_LATEST: лишние прокси закрываются сразу).
    val decodeExecutor = remember {
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "scanner-decode").apply { isDaemon = true }
        }
    }
    val decodeInFlight = remember { AtomicBoolean(false) }
    val mainExecutor: Executor = remember(context) { ContextCompat.getMainExecutor(context) }
    // Подтверждённый код: новые кадры игнорируются, начинается стоп-кадр-сценарий.
    var frozen by remember { mutableStateOf<ScanHit?>(null) }
    // Стоп-кадр превью («фото штрихкода»), снимается в момент подтверждения.
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    // Полоска добежала — показываем распознанное значение.
    var resultShown by remember { mutableStateOf(false) }
    // Подтверждение детекта: одна и та же строка два кадра подряд (zxing шумит
    // на одиночных ложных срабатываниях).
    var lastCandidate by remember { mutableStateOf<String?>(null) }

    DisposableEffect(decodeExecutor) {
        onDispose { decodeExecutor.shutdownNow() }
    }

    DisposableEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        onDispose {
            if (bound) runCatching { future.get().unbindAll() }
        }
    }

    LaunchedEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        runCatching {
            withContext(Dispatchers.Default) { waitFor(future) }
            val provider = future.get()
            val preview = Preview.Builder()
                .setResolutionSelector(resolutionSelector)
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }
            // Колбэк analyzer приходит на main, но делает только дешёвую
            // проверку; декод и закрытие прокси — на decodeExecutor,
            // публикация состояния — обратно на main (Compose state не
            // трогается с фонового потока).
            analysis.setAnalyzer(mainExecutor) { proxy: ImageProxy ->
                if (frozen != null || !decodeInFlight.compareAndSet(false, true)) {
                    proxy.close()
                    return@setAnalyzer
                }
                decodeExecutor.execute {
                    val outcome = runCatching {
                        val rot = ((proxy.imageInfo.rotationDegrees % 360) + 360) % 360
                        val displayW = if (rot == 90 || rot == 270) proxy.height else proxy.width
                        val displayH = if (rot == 90 || rot == 270) proxy.width else proxy.height
                        val aspect =
                            if (displayW > 0 && displayH > 0) displayW.toFloat() / displayH else null
                        aspect to decodeImageProxy(proxy)
                    }
                    proxy.close()
                    decodeInFlight.set(false)
                    val hits = outcome.getOrElse { null to emptyList() }.second
                    val hit = hits.firstOrNull()
                    mainExecutor.execute {
                        if (frozen != null) return@execute
                        if (hit != null) {
                            // Два одинаковых детекта подряд = «это точно он»:
                            // снимаем стоп-кадр и запускаем сценарий без участия
                            // пользователя (порт просьбы 05.12.2026).
                            if (lastCandidate == hit.text) {
                                shot = runCatching { previewView.bitmap }.getOrNull()
                                frozen = hit
                                latest = null
                            } else {
                                lastCandidate = hit.text
                                latest = hit
                            }
                        } else {
                            latest = null
                            lastCandidate = null
                        }
                    }
                }
            }
            provider.unbindAll()
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                analysis,
            )
            bound = true
        }.onFailure { cameraError = "Камера недоступна: " + (it.message ?: "сбой") }
    }

    // Сценарий подтверждения: полоска пробежала (resultShown) -> показать значение
    // и через короткую паузу закрыть экран с результатом.
    LaunchedEffect(resultShown) {
        val f = frozen
        if (f != null && resultShown) {
            delay(RESULT_HOLD_MS)
            onDecoded(f)
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        // Стоп-кадр поверх превью с однократным пробегом полоски: подтверждён
        // код -> «фото» -> линия со шлейфом -> результат.
        shot?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (!resultShown) {
                SweepOnce(onDone = { resultShown = true })
            }
        }
        cameraError?.let { err ->
            Text(
                err, color = Color.White, style = MfText.bodySmall,
                modifier = Modifier.align(Alignment.Center).padding(MfSpace.s6),
            )
        }
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).safeDrawingPadding()
                // Подсказка не должна уходить под FAB навбара, нависающий над
                // областью контента (правка аудита 13.12: fabSize/2 вылезает
                // поверх экрана сканера).
                .padding(bottom = MfSize.fabSize / 2 + MfSpace.s4),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = when {
                    // Результат уходит хосту (CatalogLookup-оверлей) — здесь статус.
                    resultShown -> "Распознано — ищу товар"
                    frozen != null -> "Распознаю…"
                    else -> "Наведите камеру на штрихкод"
                },
                color = Color.White, style = MfText.bodySmall,
            )
            Spacer(Modifier.height(MfSpace.s4))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MfSpace.s12),
            ) {
                // Хит-зона 48 (MfSize.hitMin), визуал круга 44 — порт донора.
                IconButton(onClick = onClose, modifier = Modifier.size(MfSpace.s12)) {
                    Box(
                        Modifier.size(MfSpace.s10).clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Оставлено Material: креста «Закрыть» в паке ui2_* нет
                        Icon(MfIcons.Close, "Закрыть", tint = Color.White)
                    }
                }
            }
        }
        // Верхняя панель подсказки формата.
        latest?.let { hit ->
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(MfSpace.s3),
                modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding()
                    .padding(top = MfSpace.s3, start = MfSpace.s6, end = MfSpace.s6),
            ) {
                Text(
                    hit.text.take(80) + if (hit.text.length > 80) "…" else "",
                    color = Color.White, style = MfText.bodySmall,
                    modifier = Modifier.padding(horizontal = MfSpace.s4, vertical = MfSpace.s2),
                )
            }
        }
    }
}

// Стилизованный скан-луч по стоп-кадру (порт): после подтверждения кода
// показывается «фото» кадра, по нему ОДИН раз сверху вниз пробегает тонкая
// линия со шлейфом послесвечения, затем — результат.
private const val SWEEP_DURATION_MS = 900

/**
 * Цвет скан-луча (кадровая графика камеры, не UI-роль — вне палитры осознанно;
 * палитра :core:model заморожена). TODO: при разморозке палитры завести роль.
 */
const val SCAN_BEAM_ARGB = 0xFF7BE38B.toInt()
const val RESULT_HOLD_MS = 900L
private const val SWEEP_TRAIL_COPIES = 7
private const val SWEEP_TRAIL_GAP_PX = 14f
// Аудит-хвост M5 п.4: толщины луча были литералами в Canvas — именованы
// (значения не менялись: мягкий след / фронтальная линия).
private val BEAM_GLOW_W = 26.dp
private val BEAM_LINE_W = 2.5.dp

/**
 * Однократный пробег полоски: fraction 0..1 с линейной скоростью
 * ([SWEEP_DURATION_MS] мс), по завершении — [onDone]. Шлейф — copies линии с
 * затухающей альфой позади фронта движения.
 */
@Composable
private fun SweepOnce(onDone: () -> Unit) {
    val frac = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        frac.animateTo(1f, tween(SWEEP_DURATION_MS, easing = LinearEasing))
        onDone()
    }
    Canvas(Modifier.fillMaxSize()) {
        val accent = Color(SCAN_BEAM_ARGB)
        val y = size.height * (0.06f + 0.88f * frac.value)
        val inset = size.width * 0.08f
        // Мягкое размытие: широкий полупрозрачный след под линией.
        drawLine(
            color = accent.copy(alpha = 0.10f),
            start = Offset(inset, y),
            end = Offset(size.width - inset, y),
            strokeWidth = BEAM_GLOW_W.toPx(),
            cap = StrokeCap.Round,
        )
        // Послесвечение: линия движется сверху вниз, шлейф — над ней.
        for (i in 1..SWEEP_TRAIL_COPIES) {
            val a = 0.18f * (1f - i.toFloat() / (SWEEP_TRAIL_COPIES + 1))
            drawLine(
                color = accent.copy(alpha = a),
                start = Offset(inset, y - i * SWEEP_TRAIL_GAP_PX),
                end = Offset(size.width - inset, y - i * SWEEP_TRAIL_GAP_PX),
                strokeWidth = (3f - i * 0.25f).coerceAtLeast(1f).dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        drawLine(
            color = accent.copy(alpha = 0.95f),
            start = Offset(inset, y),
            end = Offset(size.width - inset, y),
            strokeWidth = BEAM_LINE_W.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

private suspend fun <T> waitFor(future: Future<T>) {
    while (!future.isDone) kotlinx.coroutines.delay(50)
}