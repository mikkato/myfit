package ru.myfit.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayOutputStream
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.launch
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate
import java.util.Locale

/**
 * Экран «Фото этикетки» (ТЗ §5.4 п.1, M5-3): CameraX-стек по образцу
 * `ScannerScreen` (Preview + ImageAnalysis с одним ResolutionSelector,
 * KEEP_ONLY_LATEST, тяжёлая работа вне main), сверху — рамка-гайд для
 * этикетки, снизу — большая кнопка спуска. После спуска кадр показывается
 * предпросмотром, состояние «Думаю…» идёт запрос [recognize] (реализацию
 * даёт родитель — `LabelVisionClient`), затем:
 *  - Recognized/Rejected → [onResult] родителю (он открывает sheet коррекции
 *    или показывает русскую причину);
 *  - Failed → [MfWarnPlate] поверх экрана + «Переснять» (ручной ввод всегда
 *    доступен — решает родитель, здесь только честная плашка).
 *
 * Кадр существует только в границах запроса (§10): нигде не сохраняется,
 * конверт байтов → JPEG q[80] делает приёмник [recognize].
 *
 * [LabelCaptureResult] поля = [ru.myfit.catalog.LabelVision.LabelNutrition]
 * (маппинг `toLabelCaptureOutcome` в :core:catalog) — типы lives в scanner,
 * зависимость catalog→scanner уже есть в сборке, обратной нет.
 */

// ── Контракт результата (чистые типы, без Android/camera) ────────────────────

/** Распознанные значения на 100 г (зеркало LabelVision.LabelNutrition). */
data class LabelCaptureResult(
    val name: String? = null,
    val brand: String? = null,
    val servingSizeG: Double? = null,
    val kcalPer100g: Double? = null,
    val proteinG: Double? = null,
    val fatG: Double? = null,
    val carbsG: Double? = null,
    val sugarsG: Double? = null,
    val saturatedFatG: Double? = null,
    val confidence: Double? = null,
    /** Имена полей enum LabelVision.LabelField, помеченных гейтами. */
    val suspectFields: Set<String> = emptySet(),
    val gateWarningsRu: List<String> = emptyList(),
    val rawJson: String = "",
)

/** Итог распознавания кадра для родителя экрана. */
sealed interface LabelCaptureOutcome {
    /** Кадр разобран (Ok или Poor — гейт-предупреждения уже в [LabelCaptureResult.gateWarningsRu]). */
    data class Recognized(val result: LabelCaptureResult) : LabelCaptureOutcome
    /** Модель/гейты отвергли кадр целиком — русская причина (§5.4 C-4). */
    data class Rejected(val reasonRu: String) : LabelCaptureOutcome
    /** Конфигурация/сеть — кадр не уходил или исчерпаны повторы. */
    data class Failed(val reasonRu: String) : LabelCaptureOutcome
}

// ── Экран ─────────────────────────────────────────────────────────────────────

@Composable
fun LabelCameraScreen(
    onClose: () -> Unit,
    onResult: (LabelCaptureOutcome) -> Unit,
    recognize: suspend (ByteArray) -> LabelCaptureOutcome,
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

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        if (!cameraGranted) {
            LabelPermissionGate(denied = denied, onRequest = {
                denied = false
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }, onClose = onClose)
        } else {
            LabelCameraBody(onClose = onClose, onResult = onResult, recognize = recognize)
        }
    }
}

@Composable
private fun LabelPermissionGate(denied: Boolean, onRequest: () -> Unit, onClose: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(MfSpace.s6),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MfGlyph(
            glyph = MfGlyph.camera, desc = "Фото этикетки",
            size = MfSpace.s6, tint = Color.White,
        )
        Spacer(Modifier.height(MfSpace.s4))
        Text(
            if (denied) "Камера недоступна без разрешения" else "Для фото этикетки нужен доступ к камере",
            color = Color.White, style = MfText.titleLarge,
        )
        Spacer(Modifier.height(MfSpace.s2))
        Text(
            "Фото этикетки отправляется вашему LLM-провайдеру; в остальное время кадр никуда не уходит.",
            color = Color.White.copy(alpha = 0.7f), style = MfText.bodySmall,
        )
        Spacer(Modifier.height(MfSpace.s6))
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s3)) {
            TextButton(
                onClick = onRequest,
                modifier = Modifier.heightIn(min = MfSize.btnLargeHit),
            ) { Text("Разрешить", color = Color.White) }
            TextButton(
                onClick = onClose,
                modifier = Modifier.heightIn(min = MfSize.btnLargeHit),
            ) { Text("Закрыть", color = Color.White) }
        }
    }
}

/** Фазы жизненного цикла экрана после спуска. */
private enum class CapturePhase { AIMING, THINKING, DONE }

@Composable
private fun LabelCameraBody(
    onClose: () -> Unit,
    onResult: (LabelCaptureOutcome) -> Unit,
    recognize: suspend (ByteArray) -> LabelCaptureOutcome,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val palette = LocalMfPalette.current
    val scope = rememberCoroutineScope()

    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    // Preview и analysis — ОДИН ResolutionSelector (FOV совпадает, порт ScannerScreen).
    val resolutionSelector = remember {
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()
    }
    // KEEP_ONLY_LATEST нужен, чтобы свежайший кадр всегда лежал в latestFrame:
    // спускаем затвор по последнему прокси, а не по устаревшему.
    val analysis = remember(resolutionSelector) {
        ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
    }
    var bound by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    // Последний живой кадр (YUV-байты + метаданные поворота) — берём в момент спуска.
    val latestFrame = remember { AtomicFrameHolder() }
    var phase by remember { mutableStateOf(CapturePhase.AIMING) }
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        onDispose {
            latestFrame.clear()
            if (bound) runCatching { future.get().unbindAll() }
        }
    }

    LaunchedEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { waitFor(future) }
            val provider = future.get()
            val preview = Preview.Builder()
                .setResolutionSelector(resolutionSelector)
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }
            analysis.setAnalyzer(
                // Тяжёлый NV21-конверт на publish — подальше от main-потока
                // (Preview рендерится в PreviewView, analyzer-тред свой).
                java.util.concurrent.Executors.newSingleThreadExecutor(),
            ) { proxy: ImageProxy ->
                // Дешёвый копир в атомарный слот; тяжёлый JPEG-конверт — по спуску.
                if (!latestFrame.isBusy()) latestFrame.publish(proxy)
                proxy.close()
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

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        // Рамка-гайд для этикетки (пунктир, 4:3 область по центру).
        if (phase == CapturePhase.AIMING && cameraError == null) {
            LabelGuideFrame()
        }

        shot?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Снятая этикетка",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        cameraError?.let { err ->
            MfWarnPlate(
                text = err,
                kind = MfPlateKind.ERROR,
                modifier = Modifier.align(Alignment.Center).padding(MfSpace.s6),
            )
        }

        // Верхняя панель: закрытие + честная строка о приватности.
        Column(
            modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding()
                .padding(top = MfSpace.s3, start = MfSpace.s4, end = MfSpace.s4),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onClose,
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("Закрыть", color = Color.White) }
            }
            Spacer(Modifier.height(MfSpace.s2))
            Text(
                "Фото этикетки отправляется вашему LLM-провайдеру",
                color = Color.White.copy(alpha = 0.7f), style = MfText.bodySmall,
            )
        }

        // Нижняя панель: состояние + действие (фаза-машина).
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).safeDrawingPadding()
                // Над нависающим FAB навбара (правка аудита 13.12, как в сканере).
                .padding(bottom = MfSize.fabSize / 2 + MfSpace.s4),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            error?.let { message ->
                MfWarnPlate(
                    text = message,
                    kind = MfPlateKind.ERROR,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = MfSpace.s4),
                )
                Spacer(Modifier.height(MfSpace.s3))
            }
            when (phase) {
                CapturePhase.AIMING -> {
                    Text(
                        "Впишите этикетку в рамку и снимите",
                        color = Color.White, style = MfText.bodySmall,
                    )
                    Spacer(Modifier.height(MfSpace.s3))
                    ShutterButton(enabled = cameraError == null) {
                        val frame = latestFrame.snapshot()
                        if (frame == null) {
                            error = "Кадр ещё не готов — подождите секунду"
                            return@ShutterButton
                        }
                        error = null
                        shot = frame.toBitmapSafe()
                        phase = CapturePhase.THINKING
                        val jpeg = frame.toJpeg(JPEG_SHOT_QUALITY)
                        scope.launch {
                            val outcome = runCatching { recognize(jpeg) }
                            phase = CapturePhase.DONE
                            outcome.fold(
                                onSuccess = { result ->
                                    if (result is LabelCaptureOutcome.Failed) {
                                        // Ошибку показываем здесь, «Переснять» — тот же спуск.
                                        error = result.reasonRu
                                        shot = null
                                        phase = CapturePhase.AIMING
                                    } else {
                                        onResult(result)
                                    }
                                },
                                onFailure = {
                                    error = "Распознавание не удалось — переснимите"
                                    shot = null
                                    phase = CapturePhase.AIMING
                                },
                            )
                        }
                    }
                }
                CapturePhase.THINKING -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(MfSpace.s6),
                            color = Color(palette.primary),
                            strokeWidth = 3.dp,
                        )
                        Text("Думаю…", color = Color.White, style = MfText.bodyMedium)
                    }
                }
                CapturePhase.DONE -> Unit
            }
        }
    }
}

/** Кнопка спуска: круг 72 dp в хите 56+ (hitMin), порт визуала ScannerScreen. */
@Composable
private fun ShutterButton(enabled: Boolean, onShoot: () -> Unit) {
    Box(
        modifier = Modifier
            .size(MfSize.btnLargeHit + 16.dp)
            .clip(CircleShape)
            .background(if (enabled) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onShoot,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(MfSize.btnLargeHit - 12.dp)
                .clip(CircleShape)
                .background(if (enabled) Color.White else Color.Gray),
        )
    }
}

/** Пунктирная рамка-гайд (область этикетки 3:4 по центру кадра). */
@Composable
private fun LabelGuideFrame() {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width * 0.82f
        val h = w * 4f / 3f
        val left = (size.width - w) / 2f
        val top = (size.height - h) / 2f - size.height * 0.04f
        drawRoundRect(
            color = Color.White.copy(alpha = 0.85f),
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size(w, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(24f, 24f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 14f), 0f),
            ),
        )
    }
}

/**
 * Атомарный слот последнего кадра: publish конвертирует YUV-прокси в NV21
 * байты (ImageProxy неизменяем и закрывается сразу после analyzer — «копию
 * прокси» хранить нельзя) и складывает иммутабельный снапшот; snapshot
 * забирает последний снимок под затвор.
 */
private class AtomicFrameHolder {
    private val lock = Any()

    @Volatile
    private var frame: CapturedFrame? = null
    private val busy = AtomicBoolean(false)

    fun isBusy(): Boolean = busy.get()

    fun publish(proxy: ImageProxy) {
        if (!busy.compareAndSet(false, true)) return
        try {
            val snapshot = CapturedFrame(
                nv21 = yuv420ToNv21(proxy),
                width = proxy.width,
                height = proxy.height,
                rotationDegrees = ((proxy.imageInfo.rotationDegrees % 360) + 360) % 360,
            )
            synchronized(lock) { frame = snapshot }
        } finally {
            busy.set(false)
        }
    }

    fun snapshot(): CapturedFrame? = synchronized(lock) { frame }

    fun clear() {
        synchronized(lock) {
            frame = null
        }
    }
}

/** Копия кадра ImageProxy (JPEG-конверт через YuvImage — тот же путь, что донорский сканер). */
class CapturedFrame internal constructor(
    private val nv21: ByteArray,
    private val width: Int,
    private val height: Int,
    val rotationDegrees: Int,
) {
    /** NV21 (уже собран из YUV_420_888 на publish) → JPEG; растр крутим сами. */
    fun toJpeg(quality: Int): ByteArray {
        val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
        val out = ByteArrayOutputStream()
        yuvImage.compressToJpeg(Rect(0, 0, width, height), quality, out)
        return out.toByteArray()
    }

    /** Предпросмотр спуска (попытка; null — если растр собрать не вышло). */
    fun toBitmapSafe(): Bitmap? = runCatching {
        val jpeg = toJpeg(70)
        val decoded = android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
            ?: return null
        if (rotationDegrees == 0) return decoded
        val matrix = android.graphics.Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        android.graphics.Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    }.getOrNull()
}

/** YUV_420_888 (страницы CameraX) → NV21 (input YuvImage.compressToJpeg). */
private fun yuv420ToNv21(proxy: ImageProxy): ByteArray {
    val width = proxy.width
    val height = proxy.height
    val ySize = width * height
    val nv21 = ByteArray(ySize + ySize / 2)
    val yPlane = proxy.planes[0]
    val uPlane = proxy.planes[1]
    val vPlane = proxy.planes[2]

    yPlane.buffer.rewind()
    copyPlane(yPlane, nv21, 0, width, height, rowStride = yPlane.rowStride, pixelStride = 1)

    // V-plane даёт CR-строки NV21 (VU-чередование); U-строки интерполируются пропуском.
    val uvHeight = height / 2
    val uvWidth = width / 2
    var offset = ySize
    val chromaRow = ByteArray(width)
    for (row in 0 until uvHeight) {
        vPlane.buffer.position(row * vPlane.rowStride)
        uPlane.buffer.position(row * uPlane.rowStride)
        fillChromaRow(vPlane.buffer, chromaRow, vPlane.pixelStride, uvWidth)
        // NV21 порядок V,U,V,U...
        var i = 0
        var x = 0
        while (x < uvWidth) {
            nv21[offset + i] = chromaRow[x]
            val uIndex = x * uPlane.pixelStride
            val uByte = if (uIndex < uPlane.buffer.limit()) {
                val pos = uPlane.buffer.position()
                uPlane.buffer.position(row * uPlane.rowStride + uIndex)
                val b = uPlane.buffer.get()
                uPlane.buffer.position(pos)
                b
            } else 0
            nv21[offset + i + 1] = uByte
            i += 2
            x++
        }
        offset += i
    }
    return nv21
}

private fun copyPlane(
    plane: ImageProxy.PlaneProxy,
    out: ByteArray,
    outOffset: Int,
    width: Int,
    height: Int,
    rowStride: Int,
    pixelStride: Int,
) {
    val buffer = plane.buffer
    var outIndex = outOffset
    for (row in 0 until height) {
        buffer.position(row * rowStride)
        for (col in 0 until width) {
            out[outIndex++] = buffer.get(col * pixelStride)
        }
    }
}

private fun fillChromaRow(
    buffer: java.nio.ByteBuffer,
    rowOut: ByteArray,
    pixelStride: Int,
    uvWidth: Int,
) {
    for (x in 0 until uvWidth) {
        rowOut[x] = buffer.get(x * pixelStride)
    }
}

private const val JPEG_SHOT_QUALITY = 90

private suspend fun waitFor(future: Future<*>) {
    while (!future.isDone) kotlinx.coroutines.delay(50)
}
