package ru.myfit.catalog

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 429 от OFF: экспоненциальный backoff обязателен (ТЗ §6.4), ретраим выше слоя. */
class OffRateLimited(val retryAfterSec: Int?) :
    IOException("Open Food Facts ограничил частоту запросов (429)")

/** Прочие сетевые сбои OFF (тексты — пользователю, только по-русски). */
class OffNetworkError(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Мини-интерфейс транспорта OFF для подмены в host-тестах (без сети). */
interface OffHttpLike {
    fun getProduct(barcode: String, fields: String): OffHttp.Result
}

/**
 * Мини-версия транспорта донора core/inference/HttpTransport (ТЗ §6.4):
 * GET поверх HttpURLConnection с обязательным User-Agent
 * `myfit-android/0.1 (https://github.com/mikkato/myfit) scan` — без UA OFF
 * троттлит/отдаёт 503. TLS-политика системы (cleartext запрещён манифестом),
 * стандартные редиректы, ключей нет — авторизация read-слою не нужна.
 */
object OffHttp : OffHttpLike {

    const val USER_AGENT = "myfit-android/0.1 (https://github.com/mikkato/myfit) scan"

    const val HOST_WORLD = "world.openfoodfacts.org"
    /** RU-зеркало — фолбэк-домен (net/in-зеркала таймаутят, retry по зеркалам). */
    const val HOST_RU = "ru.openfoodfacts.org"

    private const val CONNECT_MS = 15_000
    private const val READ_MS = 20_000
    private const val MAX_BODY = 400_000

    data class Result(val status: Int, val body: String)

    /**
     * GET c world-домена; сетевой сбой/5xx → повтор на ru-зеркале (ТЗ §5.3 п.2).
     * 429 → [OffRateLimited] (backoff делает вызывающий слой). Прочие 4xx —
     * возвращаются как есть, не ретраим.
     */
    override fun getProduct(barcode: String, fields: String): Result =
        getProductFrom("https://$HOST_WORLD/api/v2/product/$barcode.json?fields=$fields")

    fun getProductFrom(url: String): Result =
        try {
            val first = get(url)
            if (first.status in 500..599) mirrorRetry(url, first) else first
        } catch (e: OffRateLimited) {
            throw e
        } catch (e: IOException) {
            mirrorRetry(url, null)
        }

    private fun mirrorRetry(originalUrl: String, first: Result?): Result {
        val mirror = originalUrl.replace(HOST_WORLD, HOST_RU)
        if (mirror == originalUrl) {
            first?.let { return it }
            throw OffNetworkError("Open Food Facts недоступен")
        }
        return try {
            get(mirror)
        } catch (e: OffRateLimited) {
            throw e
        } catch (e: IOException) {
            first?.let { return it }
            throw OffNetworkError("Open Food Facts недоступен (world и зеркало ru)", e)
        }
    }

    private fun get(url: String): Result {
        val connection = try {
            (URL(url).openConnection() as HttpURLConnection)
        } catch (e: IOException) {
            throw OffNetworkError("сеть недоступна", e)
        }
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_MS
            connection.readTimeout = READ_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Accept", "application/json")
            val status = connection.responseCode
            if (status == 429) {
                val retry = connection.getHeaderField("Retry-After")?.trim()?.toIntOrNull()
                throw OffRateLimited(retry)
            }
            val stream = if (status in 200..299) connection.inputStream
            else connection.errorStream ?: connection.inputStream
            val body = stream?.bufferedReader()?.use { reader ->
                val cap = CharArray(MAX_BODY)
                var read = 0
                while (read < MAX_BODY) {
                    val step = reader.read(cap, read, MAX_BODY - read)
                    if (step < 0) break
                    read += step
                }
                String(cap, 0, read)
            }.orEmpty()
            return Result(status, body)
        } catch (e: OffRateLimited) {
            throw e
        } catch (e: IOException) {
            throw OffNetworkError("сеть недоступна", e)
        } finally {
            runCatching { connection.disconnect() }
        }
    }
}
