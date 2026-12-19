package ru.myfit.catalog

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Вторая ступень онлайн-каскада по коду: название по штрих-коду из внешних
 * справочников, где КБЖУ нет вовсе (правка владельца 19.12: «последовательный
 * поиск по всем доступным источникам, и только при отсутствии кода — ручной
 * ввод»). Название без КБЖУ в дневник не пишем — оно подставляется в ручную
 * форму, пользователю остаётся указать калорийность.
 */
interface NameByCodeSource {
    /** Русское имя источника для UI («Ищем в …»). */
    val titleRu: String

    /** Название товара по нормализованному коду; null — источник не знает. */
    fun nameByCode(code: String): String?
}

/** Мини-транспорт barcode-list.ru (тот же HttpURLConnection-канон, §11.1). */
interface BarcodeListHttpLike {
    fun get(url: String): OffHttp.Result
}

/**
 * barcode-list.ru — народная RU-база «код → наименование» (исследование
 * 19.12: живой JSON-API «код→КБЖУ» в РФ без УКЭП/подписки не существует;
 * этот источник даёт название даже для СТМ сетей, КБЖУ — никогда). Формат —
 * HTML формы поиска; парсится первая строка таблицы определений (рейтинг по
 * числу голосов пользователей уже учтён сортировкой сайта).
 */
object BarcodeListRu : NameByCodeSource {

    override val titleRu: String = "barcode-list.ru"

    /** Сайт отдаёт контент только «браузерному» UA (проверено curl 19.12). */
    const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36 myfit-android"

    // «Поиск.htm» в percent-encoding (кириллица в пути).
    const val SEARCH_URL_PREFIX =
        "https://barcode-list.ru/barcode/RU/%D0%9F%D0%BE%D0%B8%D1%81%D0%BA.htm?barcode="

    private const val CONNECT_MS = 10_000
    private const val READ_MS = 15_000
    private const val MAX_BODY = 200_000

    private val http: BarcodeListHttpLike = object : BarcodeListHttpLike {
        override fun get(url: String): OffHttp.Result {
            val connection = try {
                (URL(url).openConnection() as HttpURLConnection)
            } catch (e: IOException) {
                throw OffNetworkError("barcode-list.ru недоступен", e)
            }
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = CONNECT_MS
                connection.readTimeout = READ_MS
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", USER_AGENT)
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream
                else connection.errorStream ?: connection.inputStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                    val cap = CharArray(MAX_BODY)
                    var read = 0
                    while (read < MAX_BODY) {
                        val step = reader.read(cap, read, MAX_BODY - read)
                        if (step < 0) break
                        read += step
                    }
                    String(cap, 0, read)
                }.orEmpty()
                return OffHttp.Result(status, body)
            } catch (e: IOException) {
                throw OffNetworkError("barcode-list.ru недоступен", e)
            } finally {
                runCatching { connection.disconnect() }
            }
        }
    }

    override fun nameByCode(code: String): String? {
        val digits = code.filter { it.isDigit() }
        if (digits.length < 8) return null
        val res = try {
            http.get(SEARCH_URL_PREFIX + digits)
        } catch (_: IOException) {
            return null // второй источник не должен рвать каскад — просто «не знает»
        }
        if (res.status != 200) return null
        return parseName(res.body)
    }

    /**
     * Из HTML страницы поиска — первое «Наименование» из таблицы определений
     * (randomBarcodes). Пустая страница/нет таблицы → null. Числовые ячейки
     * (повтор кода в строке) пропускаются.
     */
    internal fun parseName(html: String): String? {
        val tableStart = html.indexOf("randomBarcodes")
        if (tableStart < 0) return null
        val table = html.substring(tableStart)
        // Ячейки вида <td style="text-align: left;"> ТЕКСТ</td>: вторая колонка
        // строки — штрих-код (цифры, отбрасываем), третья — наименование.
        val cell = Regex("<td\\s+style=\"text-align:\\s*left;\">\\s*([^<]+?)\\s*</td>",
            RegexOption.IGNORE_CASE)
        for (match in cell.findAll(table)) {
            val text = decodeEntities(match.groupValues[1]).trim()
            if (text.isEmpty()) continue
            if (text.all { it.isDigit() || it.isWhitespace() }) continue
            return text
        }
        return null
    }

    private fun decodeEntities(s: String): String = s
        .replace("&quot;", "\"").replace("&#039;", "'").replace("&#39;", "'")
        .replace("&laquo;", "«").replace("&raquo;", "»")
        .replace("&amp;", "&").replace("&nbsp;", " ")
}
