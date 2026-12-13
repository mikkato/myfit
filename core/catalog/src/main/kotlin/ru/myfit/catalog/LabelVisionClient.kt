package ru.myfit.catalog

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.myfit.inference.EndpointConfig
import ru.myfit.inference.InferenceError
import ru.myfit.inference.RemoteChatClient
import ru.myfit.inference.WireMessage
import ru.myfit.scanner.LabelCaptureOutcome
import ru.myfit.scanner.LabelCaptureResult
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Отправка кадра этикетки на vision-эндпоинт пользователя (ТЗ §5.4):
 * JPEG q80, даунскейл до 1280 px по длинной стороне (если файл > 1.5 МБ),
 * base64 data-URI в `content[].image_url.url`, temp=0, json_mode, один
 * активный запрос, авто-повтор один раз при HTTP 413 («сильнее сжать»,
 * §5.4 п.4b) и один повтор с ужесточающим напоминанием при полном провале
 * парсинга (§5.4 п.3).
 *
 * ОТКЛОНЕНИЕ (фиксирует ТЗ-стык): транспорт идёт напрямую через
 * [RemoteChatClient] (тот же путь, что vision-этап `ConnectionProbe`), а не
 * через `ChatEngine.stream` — движковый `ChatRequest` одноразовых
 * мультимодальных запросов не несёт (изображения в историю попадают только
 * плейсхолдерами, §4.12), а дублировать image-wire в чужом модуле нельзя.
 * `capabilities.vision` читается из того же [EndpointConfig], что и движок;
 * вход в экран закрывается по [needsVisionReasonRu] (пре-фильтр §5.4 п.2).
 *
 * Кадр живёт только в границах одного запроса: в БД/историю не пишется
 * (сохранение фото в files/label_photos — решение вызывающего кода после
 * подтверждённой формы, §5.4 п.5).
 */
class LabelVisionClient(
    private val config: EndpointConfig,
    private val transport: LabelVisionTransport = RemoteChatLabelTransport(config),
    /** Растровый шаг (Bitmap — только устройство); хост-тесты подставляют тождественный. */
    private val encoder: suspend (ByteArray, LabelFrameMath.Plan) -> ByteArray =
        { bytes, plan -> LabelVisionImage.encode(bytes, plan) },
) {

    /** Вход — JPEG-байты снимка (как их отдала камера), выход — типизированный итог. */
    suspend fun recognize(jpegBytes: ByteArray): LabelVisionFlow {
        needsVisionReasonRu(config)?.let { return LabelVisionFlow.Failure(it) }

        var plan = LabelFrameMath.downscalePlan(jpegBytes.size, JPEG_QUALITY)
        var reminder: String? = null
        // 1 основная попытка + 1 повтор при 413 + 1 reminder-повтор при провале парсинга.
        var attemptsLeft = 3
        while (true) {
            if (attemptsLeft <= 0) {
                return LabelVisionFlow.Failure(NETWORK_FAILED_RU)
            }
            attemptsLeft--
            val jpeg = encoder(jpegBytes, plan)
            val dataUrl = DATA_URI_PREFIX + Base64.getEncoder().encodeToString(jpeg)
            val outcome = when (
                val sent = transport.ask(dataUrl, LabelVision.userPrompt(reminder))
            ) {
                is LabelVisionSend.Error -> {
                    if (sent.status == 413 && plan.quality > MIN_QUALITY) {
                        // §5.4 п.4b: авто-повтор на 413 — сильнее сжать и повторить.
                        plan = plan.copy(quality = (plan.quality - 15).coerceAtLeast(MIN_QUALITY))
                        continue
                    }
                    return LabelVisionFlow.Failure(sent.messageRu)
                }
                is LabelVisionSend.Answer -> LabelVision.analyze(sent.text)
            }
            if (outcome is LabelVision.LabelVisionOutcome.Reject && outcome.retryable && reminder == null) {
                // §5.4 п.3: единственный повтор при ПОЛНОМ провале парсинга.
                reminder = LabelVision.REFINE_REMINDER_RU
                continue
            }
            return LabelVisionFlow.Recognized(outcome)
        }
    }

    companion object {
        /** Качество JPEG основной попытки (ТЗ §5.4 п.4b). */
        const val JPEG_QUALITY = 80

        /** Порог «тяжёлого» файла, выше которого нужен даунскейл в 1280 (§5.4 п.4b). */
        const val DOWNSCALE_TRIGGER_BYTES = 1_500_000

        /** Предельно длинная сторона после даунскейла, px (§5.4 п.4b). */
        const val DOWNSCALE_LONGEST_PX = 1280

        /** Нижняя граница качества при авто-повторе на 413. */
        const val MIN_QUALITY = 50

        const val DATA_URI_PREFIX = "data:image/jpeg;base64,"

        /** Нет настроенного эндпоинта (§5.4 п.2 — ручной ввод всегда доступен). */
        const val ENDPOINT_NOT_CONFIGURED_RU =
            "LLM-эндпоинт не настроен — распознавание по фото недоступно"

        const val NETWORK_FAILED_RU = "Распознавание не удалось — проверьте соединение и повторите"

        /**
         * Пре-фильтр §5.4 п.2: причина, по которой вход «Сфотографировать
         * этикетку» должен быть скрыт/задизейблен; null — вход открыт
         * (эндпоинт настроен, probe подтвердил vision).
         */
        fun needsVisionReasonRu(config: EndpointConfig): String? = when {
            !config.configured -> ENDPOINT_NOT_CONFIGURED_RU
            !config.capabilities.probed || !config.capabilities.vision ->
                LabelVision.NEEDS_VISION_RU
            else -> null
        }
    }
}

/** Итог работы клиента: конфигурационный/сетевой отказ — отдельно от итога разбора. */
sealed interface LabelVisionFlow {
    /** Разбор сделан (Ok/Poor/Reject из [LabelVision]). */
    data class Recognized(val outcome: LabelVision.LabelVisionOutcome) : LabelVisionFlow
    /** Кадр даже не ушёл (нет эндпоинта/vision) или сеть/413 исчерпаны. */
    data class Failure(val reasonRu: String) : LabelVisionFlow
}

/**
 * Проводка [LabelVisionClient] → контракта экрана съёмки (тип lives в
 * `feature/scanner`, у которого нет и не может быть зависимости от
 * :core:catalog — cycle: catalog уже зависит от scanner). Родитель собирает:
 * `LabelCameraScreen(recognize = { bytes -> LabelVisionClient(cfg).recognize(bytes).toLabelCaptureOutcome() })`.
 */
fun LabelVisionFlow.toLabelCaptureOutcome(): LabelCaptureOutcome = when (this) {
    is LabelVisionFlow.Failure -> LabelCaptureOutcome.Failed(reasonRu)
    is LabelVisionFlow.Recognized -> when (val o = outcome) {
        is LabelVision.LabelVisionOutcome.Ok -> LabelCaptureOutcome.Recognized(o.nutrition.toCaptureResult(emptyList()))
        is LabelVision.LabelVisionOutcome.Poor ->
            LabelCaptureOutcome.Recognized(o.nutrition.toCaptureResult(o.gateWarningsRu))
        is LabelVision.LabelVisionOutcome.Reject -> LabelCaptureOutcome.Rejected(o.reasonRu)
    }
}

private fun LabelVision.LabelNutrition.toCaptureResult(
    gateWarnings: List<String>,
): LabelCaptureResult = LabelCaptureResult(
    name = name,
    brand = brand,
    servingSizeG = servingSizeG,
    kcalPer100g = kcalPer100g,
    proteinG = proteinG,
    fatG = fatG,
    carbsG = carbsG,
    sugarsG = sugarsG,
    saturatedFatG = saturatedFatG,
    confidence = confidence,
    suspectFields = suspectFields.map { it.name }.toSet(),
    gateWarningsRu = gateWarnings,
    rawJson = rawJson,
)

/** Результат одного обращения к эндпоинту (шов для хост-фейков). */
sealed interface LabelVisionSend {
    data class Answer(val text: String) : LabelVisionSend
    data class Error(val status: Int, val messageRu: String) : LabelVisionSend
}

/** Шов транспорта: один extraction-запрос с data-URI картинки (temp=0, json_mode). */
interface LabelVisionTransport {
    suspend fun ask(imageDataUrl: String, userPrompt: String): LabelVisionSend
}

/** Боевой транспорт поверх [RemoteChatClient] (тот же путь, что vision-проба). */
class RemoteChatLabelTransport(private val config: EndpointConfig) : LabelVisionTransport {
    override suspend fun ask(imageDataUrl: String, userPrompt: String): LabelVisionSend =
        try {
            val outcome = RemoteChatClient(config).chat(
                messages = listOf(
                    WireMessage.system(LabelVision.SYSTEM_PROMPT_RU),
                    WireMessage.userWithImages(userPrompt, listOf(imageDataUrl)),
                ),
                maxTokens = RESPONSE_MAX_TOKENS,
                temperature = LabelVision.TEMPERATURE,
                responseFormatJson = true,
            )
            LabelVisionSend.Answer(outcome.content)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: InferenceError.Server) {
            LabelVisionSend.Error(error.status, "Эндпоинт ответил ошибкой ${error.status}")
        } catch (error: InferenceError) {
            LabelVisionSend.Error(0, error.userMessage)
        }

    companion object {
        /** Extraction-ответ короткий: schema-объект, не простыня. */
        const val RESPONSE_MAX_TOKENS = 1024
    }
}

/**
 * Пиксельная математика кадра — чистый Kotlin, хост-тестируется целиком
 * (прецедент VisionProbeSpec: математика отдельно от Bitmap-растра).
 */
object LabelFrameMath {

    /** План кодирования: качество JPEG + целевая длинная сторона (null — без изменения). */
    data class Plan(val quality: Int, val longestSidePx: Int?)

    /**
     * §5.4 п.4b: JPEG q80; даунскейл до 1280 px по длинной стороне, если
     * файл > 1.5 МБ. Файл легче порога — сторона не меняется.
     */
    fun downscalePlan(byteSize: Int, quality: Int = LabelVisionClient.JPEG_QUALITY): Plan =
        if (byteSize > LabelVisionClient.DOWNSCALE_TRIGGER_BYTES) {
            Plan(quality, LabelVisionClient.DOWNSCALE_LONGEST_PX)
        } else {
            Plan(quality, null)
        }

    /**
     * Целевой размер с сохранением пропорций: длинная сторона → longest
     * (только уменьшение, никогда не растягиваем); стороны ≥1 px.
     */
    fun targetSize(width: Int, height: Int, longestSidePx: Int?): Pair<Int, Int> {
        if (longestSidePx == null || width <= 0 || height <= 0) {
            return max(width, 1) to max(height, 1)
        }
        val longest = max(width, height)
        if (longest <= longestSidePx) return width to height
        val scale = longestSidePx.toDouble() / longest
        val w = (width * scale).roundToInt().coerceAtLeast(1)
        val h = (height * scale).roundToInt().coerceAtLeast(1)
        return w to h
    }

    /**
     * Orientation EXIF → угол поворота (0/90/180/270) минимальным парсером
     * JPEG APP1 (тот же подход, что VisionProbeSpec — чистый Kotlin без
     * androidx.exifinterface): тег 0x0112 в IFD0, little/big-endian.
     * Нет JPEG-маркера/APP1/тега — 0 (не крутим).
     */
    fun exifOrientationDegrees(jpeg: ByteArray): Int {
        if (jpeg.size < 4 || jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte()) return 0
        var i = 2
        while (i + 4 <= jpeg.size) {
            if (jpeg[i] != 0xFF.toByte()) return 0
            val marker = jpeg[i + 1].toInt() and 0xFF
            // SOS (0xDA) — дальше данные кадра, EXIF искать поздно.
            if (marker == 0xDA || marker == 0xD9) return 0
            val len = u16(jpeg, i + 2)
            if (len < 2 || i + 2 + len > jpeg.size) return 0
            if (marker == 0xE1 && startsWith(jpeg, i + 4, byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0))) {
                return orientationDegrees(jpeg, i + 10, jpeg.size)
            }
            i += 2 + len
        }
        return 0
    }

    /** TIFF-заголовок + IFD0 → ориентация в градусах (тег 0x0112, SHORT). */
    private fun orientationDegrees(tiff: ByteArray, ifdStart: Int, limit: Int): Int {
        if (ifdStart + 8 > limit) return 0
        val little = when {
            tiff[ifdStart] == 'I'.code.toByte() && tiff[ifdStart + 1] == 'I'.code.toByte() -> true
            tiff[ifdStart] == 'M'.code.toByte() && tiff[ifdStart + 1] == 'M'.code.toByte() -> false
            else -> return 0
        }
        val ifd0Offset = u32(tiff, ifdStart + 4, little)
        val ifd0 = ifdStart + ifd0Offset
        if (ifd0 + 2 > limit) return 0
        val entries = u16(tiff, ifd0, little)
        var e = ifd0 + 2
        repeat(entries) {
            if (e + 12 > limit) return 0
            val tag = u16(tiff, e, little)
            if (tag == 0x0112) {
                val value = u16(tiff, e + 8, little)
                return when (value) {
                    3 -> 180
                    6 -> 90
                    8 -> 270
                    else -> 0
                }
            }
            e += 12
        }
        return 0
    }

    /** u16 с порядком байт (TIFF-поля — little/big по заголовку, JPEG-длины — big). */
    private fun u16(b: ByteArray, at: Int, little: Boolean = false): Int =
        if (little) (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)
        else ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)

    private fun u32(b: ByteArray, at: Int, little: Boolean): Int {
        val a = (b[at].toInt() and 0xFF)
        val c = (b[at + 1].toInt() and 0xFF)
        val d = (b[at + 2].toInt() and 0xFF)
        val f = (b[at + 3].toInt() and 0xFF)
        return if (little) a or (c shl 8) or (d shl 16) or (f shl 24)
        else (a shl 24) or (c shl 16) or (d shl 8) or f
    }

    private fun startsWith(b: ByteArray, at: Int, prefix: ByteArray): Boolean {
        if (at + prefix.size > b.size) return false
        return prefix.indices.all { b[at + it] == prefix[it] }
    }
}

/**
 * Растровая часть (только устройство, Bitmap — прецедент VisionProbeImage):
 * байты камеры → JPEG по плану [LabelFrameMath].
 */
object LabelVisionImage {

    /**
     * Байты камеры → JPEG по плану: EXIF-поворот, даунскейл, перекодирование
     * в quality плана. Только устройство (BitmapFactory/Bitmap).
     */
    suspend fun encode(cameraJpeg: ByteArray, plan: LabelFrameMath.Plan): ByteArray =
        withContext(Dispatchers.IO) {
            val decoded = BitmapFactory.decodeByteArray(cameraJpeg, 0, cameraJpeg.size)
                ?: throw IllegalArgumentException("кадр не декодируется")
            try {
                val rotated = rotateToExif(decoded, LabelFrameMath.exifOrientationDegrees(cameraJpeg))
                try {
                    val (w, h) = LabelFrameMath.targetSize(rotated.width, rotated.height, plan.longestSidePx)
                    val scaled =
                        if (w == rotated.width && h == rotated.height) rotated
                        else Bitmap.createScaledBitmap(rotated, w, h, true)
                    try {
                        val out = ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, plan.quality, out)
                        out.toByteArray()
                    } finally {
                        if (scaled !== rotated) scaled.recycle()
                    }
                } finally {
                    if (rotated !== decoded) rotated.recycle()
                }
            } finally {
                decoded.recycle()
            }
        }

    /** Поворот растра на угол из EXIF (0 — тот же объект). */
    private fun rotateToExif(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
