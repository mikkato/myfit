package ru.myfit.update

/**
 * Модель состояния скачивания APK (чистая, без Android): :app доносит её из
 * coroutine-загрузчика на каждый прогресс, экран «О программе» рисует по ней.
 */
sealed class DownloadProgress {

    /** Очередь: решение принято, байты ещё не пошли. */
    data object Queued : DownloadProgress()

    /**
     * Идёт загрузка. [bytesTotal] == -1 — сервер не прислал Content-Length
     * (тогда [percent] == null — честная «неизвестная» строка, без вранья).
     */
    data class Downloading(val bytesDone: Long, val bytesTotal: Long) : DownloadProgress() {

        /** Проценты 0..100 (округление вниз); null — размер неизвестен. */
        val percent: Int?
            get() = if (bytesTotal <= 0L) null else {
                ((bytesDone * 100L) / bytesTotal).toInt().coerceIn(0, 100)
            }
    }

    /** Файл скачан, размер сверен с ожидаемым — готов к установке. */
    data class Verified(val file: DownloadedFile) : DownloadProgress()

    /** Сбой: [reason] — готовая русская причина для плашки. */
    data class Failed(val reason: String) : DownloadProgress()
}

/** Скачанный APK: путь отдаётся экрану как строка (Compose-слой Android не знает). */
data class DownloadedFile(val path: String, val sizeBytes: Long)

/** Русские подписи для UI скачивания (чистые, тестируемые). */
object DownloadTexts {

    /** Неразрывный пробел-разделитель (U+00A0) — паттерн DiaryScreenLogic. */
    const val NBSP = "\u00A0"

    /** Целое с неразрывными разделителями тысяч: 11482 → «11\u00A0482». */
    fun formatIntRu(n: Long): String {
        val neg = n < 0
        val digits = kotlin.math.abs(n).toString()
        val grouped = buildString {
            digits.forEachIndexed { i, c ->
                if (i > 0 && (digits.length - i) % 3 == 0) append(NBSP)
                append(c)
            }
        }
        return if (neg) "-$grouped" else grouped
    }

    /**
     * Байты в мегабайты с десятой долей (1048576-базис): 5_242_880 → «5\u00A0МБ»,
     * 5_767_168 → «5,5\u00A0МБ»; меньше МиБ — килобайты («512\u00A0КБ»).
     */
    fun formatSizeRu(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024L * 1024L) return "${formatIntRu(bytes / 1024L)}${NBSP}КБ"
        val tenthMb = ((bytes * 10 + 512L * 1024L) / (1024L * 1024L))
        val whole = tenthMb / 10
        val frac = tenthMb % 10
        return if (frac == 0L) {
            "${formatIntRu(whole)}${NBSP}МБ"
        } else {
            "${formatIntRu(whole)},$frac${NBSP}МБ"
        }
    }

    /**
     * Подпись строки прогресса: «2,1\u00A0МБ из 5\u00A0МБ · 42\u00A0%»;
     * неизвестный итог — «1,2\u00A0МБ · загрузка…»; статус — «в очереди».
     */
    fun progressLabel(p: DownloadProgress): String = when (p) {
        DownloadProgress.Queued -> "в очереди"
        is DownloadProgress.Downloading -> {
            val done = formatSizeRu(p.bytesDone)
            when {
                p.bytesTotal <= 0L -> "$done${NBSP}·${NBSP}загрузка…"
                else -> {
                    val pct = p.percent ?: 0
                    "$done${NBSP}из${NBSP}${formatSizeRu(p.bytesTotal)}" +
                        "${NBSP}·${NBSP}$pct${NBSP}%"
                }
            }
        }
        is DownloadProgress.Verified -> "файл готов (${formatSizeRu(p.file.sizeBytes)})"
        is DownloadProgress.Failed -> p.reason
    }
}
