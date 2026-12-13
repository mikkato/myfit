package ru.myfit.sync

import org.json.JSONObject

/**
 * Парсеры ответов cloud-api/OAuth (org.json — алиас `json` в libs). Всё
 * толерантно к отсутствующим полям: док Яндекса обещает поля, фикстуры и живые
 * ответы иногда экономят (md5 нет у папок, operation нет при синхронном ответе).
 */
object SyncJson {

    /** Диск: элемент листинга/меты (research §2 response-objects). */
    fun diskItem(json: JSONObject): DiskItem = DiskItem(
        name = json.optString("name", ""),
        path = json.optString("path", ""),
        isFolder = json.optString("type").equals("dir", ignoreCase = true),
        size = json.optLong("size", 0L),
        md5 = json.optString("md5").ifBlank { null },
        modified = json.optString("modified").ifBlank { null },
    )

    /**
     * Листинг папки: `_embedded.items[]` (пагинацию wave-1 не гоняем — в
     * app:/ десятки файлов). Отсутствие `_embedded` = пустая папка.
     */
    fun diskItems(listingJson: JSONObject): List<DiskItem> {
        val embedded = listingJson.optJSONObject("_embedded") ?: return emptyList()
        val items = embedded.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).map { diskItem(items.getJSONObject(it)) }
    }

    /** Ответ upload/download: поле `href` (upload-href живёт 30 минут, research §2). */
    fun href(responseJson: JSONObject): String? =
        responseJson.optString("href").ifBlank { null }

    /**
     * Статус асинхронной операции (`/v1/disk/operations?id=`):
     * success → true, failed → false, processing → null (поллить дальше).
     */
    fun operationStatus(operationJson: JSONObject): Boolean? =
        when (operationJson.optString("status").lowercase()) {
            "success" -> true
            "failed" -> false
            else -> null
        }

    /** Ответ токен-эндпоинта OAuth → пара + момент истечения access (now + expires_in). */
    fun tokenBundle(responseJson: JSONObject, nowMs: Long): TokenBundle {
        val access = responseJson.optString("access_token")
        val refresh = responseJson.optString("refresh_token")
        if (access.isBlank() || refresh.isBlank()) {
            throw SyncAuthException(
                "Яндекс вернул ответ без токена — " +
                    "попробуйте войти в Yandex.Disk заново",
            )
        }
        val expiresInSec = responseJson.optLong("expires_in", 0L)
        return TokenBundle(
            accessToken = access,
            refreshToken = refresh,
            expiresAtMs = nowMs + expiresInSec * 1000L,
        )
    }

    /**
     * Русская деградация ошибки Яндекса: `{"message": "..."}` (cloud-api) или
     * `{"error_description": "..."}` (OAuth) в общий текст; [fallback] — если
     * тело не разбирается или пусто.
     */
    fun errorMessage(body: String?, fallback: String): String {
        val raw = body?.takeIf { it.isNotBlank() } ?: return fallback
        val message = runCatching {
            val json = JSONObject(raw)
            (json.optString("message").ifBlank { null })
                ?: json.optString("error_description").ifBlank { null }
                ?: json.optString("error").ifBlank { null }
        }.getOrNull()
        return if (message.isNullOrBlank()) fallback else "$fallback ($message)"
    }
}
