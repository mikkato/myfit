package ru.myfit.sync

import kotlinx.coroutines.delay
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Элемент листинга/меты Диска (research §2 response-objects): `md5` есть только
 * у файлов, `modified` — ISO8601.
 */
data class DiskItem(
    val name: String,
    val path: String,        // «app:/latest.json»
    val isFolder: Boolean,
    val size: Long,
    val md5: String?,        // есть у файлов (research §2 response-objects)
    val modified: String?,   // ISO8601
)

/**
 * Typed-обёртка Yandex.Disk REST API v1 (docs/SYNC-DESIGN.md §2.3, research §2).
 * Заголовок строго `Authorization: OAuth <token>` (тип OAuth, НЕ Bearer —
 * research §1.6). Ретраи: 429/503 — экспоненциальный backoff 2^n ×
 * [backoffBaseMs], максимум 3 (research R8); 401 — один принудительный refresh
 * через [onUnauthorized] и повтор (research §5.5); повторный 401 —
 * SyncAuthException(«Требуется повторный вход», S-9).
 *
 * [tokenProvider] отдаёт актуальный access-токен перед КАЖДЫМ вызовом
 * ( TokenRepository.ensureFreshToken() прод за 24 ч до истечения, §4).
 */
class DiskApi(
    private val transport: DiskTransport,
    private val tokenProvider: suspend () -> String,
    /** Принудительный refresh после 401 (parent заводит TokenRepository::forceRefresh). */
    private val onUnauthorized: suspend () -> String = tokenProvider,
    private val backoffBaseMs: Long = 3_000L,
    private val pollDelayMs: Long = 1_000L,
    private val maxOperationPolls: Int = 30,
) {

    /**
     * PUT /v1/disk/resources?path= — идемпотентность Q1: 201 И 409 считаем
     * успехом (повторный PUT на существующую папку в доке не описан).
     */
    suspend fun ensureFolder(path: String = APP_ROOT) {
        val response = requestAuthed("PUT", "$RESOURCES?path=${enc(path)}", body = ByteArray(0))
        if (response.status !in listOf(201, 200, 409)) {
            throw SyncDiskException(
                SyncJson.errorMessage(
                    response.text(),
                    "Не удалось создать папку на Яндекс Диске",
                ),
            )
        }
    }

    /** GET /v1/disk/resources — содержимое папки (`_embedded.items`). */
    suspend fun list(path: String): List<DiskItem> {
        val response = requestAuthed("GET", "$RESOURCES?path=${enc(path)}")
        if (!response.isSuccess) {
            throw SyncDiskException(
                SyncJson.errorMessage(
                    response.text(),
                    "Не удалось получить список файлов на Яндекс Диске",
                ),
            )
        }
        return SyncJson.diskItems(parseJson(response))
    }

    /** Мета одного ресурса: тот же GET, 404 → null. */
    suspend fun meta(path: String): DiskItem? {
        val response = requestAuthed("GET", "$RESOURCES?path=${enc(path)}")
        if (response.status == 404) return null
        if (!response.isSuccess) {
            throw SyncDiskException(
                SyncJson.errorMessage(
                    response.text(),
                    "Не удалось получить сведения о файле на Яндекс Диске",
                ),
            )
        }
        return SyncJson.diskItem(parseJson(response))
    }

    /**
     * Двухшаговая выгрузка: GET upload?path&overwrite=true → PUT href сырыми
     * байтами (одной операцией, без токена на href — research §2 upload.md;
     * href живёт 30 минут, поэтому запрашиваем непосредственно перед PUT).
     */
    suspend fun upload(path: String, bytes: ByteArray, overwrite: Boolean = true) {
        val hrefResponse = requestAuthed(
            "GET",
            "$RESOURCES/upload?path=${enc(path)}&overwrite=$overwrite",
        )
        if (!hrefResponse.isSuccess) {
            throw SyncDiskException(
                SyncJson.errorMessage(
                    hrefResponse.text(),
                    "Яндекс Диск не дал адрес для загрузки файла",
                ),
            )
        }
        val href = SyncJson.href(parseJson(hrefResponse))
            ?: throw SyncDiskException("Яндекс Диск не вернул адрес загрузки файла")
        // PUT на uploader — сырые байты, заголовка Authorization НЕТ (research §2).
        val putResponse = requestWithBackoff("PUT", href, emptyMap(), bytes)
        if (!putResponse.isSuccess) {
            throw SyncDiskException(
                SyncJson.errorMessage(
                    putResponse.text(),
                    "Не удалось загрузить файл на Яндекс Диск",
                ),
            )
        }
        if (putResponse.status == 202) {
            operationHref(putResponse)?.let { waitForOperation(it) }
        }
    }

    /**
     * Скачивание: GET download?path → GET href (href требует тот же
     * OAuth-токен — research §2 content.md).
     */
    suspend fun download(path: String): ByteArray {
        val hrefResponse = requestAuthed("GET", "$RESOURCES/download?path=${enc(path)}")
        if (!hrefResponse.isSuccess) {
            throw SyncDiskException(
                SyncJson.errorMessage(
                    hrefResponse.text(),
                    "Яндекс Диск не дал адрес для скачивания файла",
                ),
            )
        }
        val href = SyncJson.href(parseJson(hrefResponse))
            ?: throw SyncDiskException("Яндекс Диск не вернул адрес скачивания файла")
        val content = requestAuthed("GET", href)
        if (!content.isSuccess) {
            throw SyncDiskException(
                SyncJson.errorMessage(
                    content.text(),
                    "Не удалось скачать файл с Яндекс Диска",
                ),
            )
        }
        return content.body
    }

    /** DELETE: 204/200 — успех; 202 + operation → поллинг; 404 (уже нет) — тоже успех. */
    suspend fun delete(path: String) {
        val response = requestAuthed("DELETE", "$RESOURCES?path=${enc(path)}")
        if (response.status == 202) {
            operationHref(response)?.let { waitForOperation(it) }
            return
        }
        if (response.status == 204 || response.status == 200 || response.status == 404) return
        throw SyncDiskException(
            SyncJson.errorMessage(
                response.text(),
                "Не удалось удалить файл с Яндекс Диска",
            ),
        )
    }

    /**
     * 202+operation — поллинг ссылки операции (GET, ответ `status:
     * processing|success|failed`) с лимитом [maxOperationPolls]; failed/timeout —
     * SyncDiskException (русская фраза).
     */
    suspend fun waitForOperation(href: String) {
        repeat(maxOperationPolls) {
            val response = requestAuthed("GET", href)
            if (response.isSuccess) {
                when (SyncJson.operationStatus(parseJson(response))) {
                    true -> return
                    false -> throw SyncDiskException(
                        "Яндекс Диск не смог выполнить операцию с файлом",
                    )
                    null -> Unit // processing — крутим дальше
                }
            }
            delay(pollDelayMs)
        }
        throw SyncDiskException("Яндекс Диск не завершил операцию вовремя — попробуйте позже")
    }

    // ── внутреннее ───────────────────────────────────────────────────────────

    /** Запрос с токеном + backoff 429/503 + ровно один рефреш-повтор на 401. */
    private suspend fun requestAuthed(
        method: String,
        url: String,
        body: ByteArray? = null,
    ): SyncResponse {
        var token = tokenProvider()
        var unauthRetried = false
        while (true) {
            val response = requestWithBackoff(
                method,
                url,
                mapOf("Authorization" to "OAuth $token"),
                body,
            )
            when {
                response.status == 401 && !unauthRetried -> {
                    // Один принудительный refresh + повтор (research §5.5).
                    unauthRetried = true
                    token = onUnauthorized()
                }
                response.status == 401 -> throw SyncAuthException(
                    "Требуется повторный вход в Yandex.Disk",
                )
                else -> return response
            }
        }
    }

    /** backoff 429/503: 2^n × [backoffBaseMs], максимум 3 повтора (research R8). */
    private suspend fun requestWithBackoff(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray? = null,
    ): SyncResponse {
        var attempt = 0
        while (true) {
            val response = transport.request(method, url, headers, body)
            if (response.status == 429 || response.status == 503) {
                if (attempt >= MAX_RETRIES) {
                    throw SyncDiskException(
                        "Яндекс Диск отвечает слишком часто — попробуйте позже",
                    )
                }
                delay(backoffBaseMs shl attempt) // 3 с, 6 с, 12 с
                attempt++
                continue
            }
            return response
        }
    }

    private fun parseJson(response: SyncResponse): JSONObject =
        runCatching { JSONObject(response.text()) }.getOrElse {
            throw SyncDiskException("Яндекс Диск вернул некорректный ответ")
        }

    /** Тело 202 может нести `{"operation": {"href": ...}}` — ссылка на операцию. */
    private fun operationHref(response: SyncResponse): String? =
        runCatching {
            parseJson(response).optJSONObject("operation")?.optString("href")
                ?.ifBlank { null }
        }.getOrNull()

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        /** Корень папки приложения (= disk:/Приложения/MyFit/, scope app_folder, S-5). */
        const val APP_ROOT = "app:/"
        private const val RESOURCES = "https://cloud-api.yandex.net/v1/disk/resources"
        private const val MAX_RETRIES = 3

        /**
         * Проверка «боевым» вызовом (правка 19.12): яндовский verify_token в
         * 2026 мёртв (404, проверено живьём), поэтому вставленный токен
         * валидируется реальным GET папки приложения. Возвращает null, если
         * токен принят (404 = папки ещё нет — токен всё равно живой), иначе
         * русскую ошибку. Backoff/рефреш не участвуют — это разовая проверка.
         */
        suspend fun probeToken(transport: DiskTransport, token: String): String? {
            val response = transport.request(
                "GET",
                "$RESOURCES?path=${URLEncoder.encode(APP_ROOT, "UTF-8")}",
                mapOf("Authorization" to "OAuth ${token.trim()}"),
                null,
            )
            return when {
                response.isSuccess || response.status == 404 -> null
                response.status == 401 -> "Яндекс не принял токен — скопируйте " +
                    "access_token целиком из адресной строки (или токен протух)"
                response.status == 403 -> "Токен не подходит для Яндекс Диска — " +
                    "выдайте приложению права на Диск и получите токен заново"
                else -> "Яндекс ответил ошибкой ${response.status} — попробуйте позже"
            }
        }
    }
}
