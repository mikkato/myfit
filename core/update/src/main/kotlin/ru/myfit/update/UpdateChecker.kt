package ru.myfit.update

import kotlinx.coroutines.CancellationException
import org.json.JSONException
import org.json.JSONObject

/** Результат проверки обновлений: всё три варианта несут русские тексты. */
sealed class UpdateCheckResult {

    /** Есть более новый релиз: 1..N полей уже распарсены из GitHub API. */
    data class UpdateAvailable(
        /** Версия без «v» («1.4.0»). */
        val version: String,
        /** Имя релиза (release.name), при пустом — версия. */
        val title: String,
        /** Текст релиза (release.body, markdown как есть — упрощает экран). */
        val notes: String,
        /** published_at как прислан («2026-12-01T10:00:00Z»); формат в [PublishedDateFormat]. */
        val publishedAt: String,
        /** Прямая ссылка на APK-ассет (browser_download_url). */
        val apkAssetUrl: String,
        /** Размер APK в байтах; -1 — сервер не прислал size. */
        val apkSizeBytes: Long,
    ) : UpdateCheckResult()

    /** Текущая версия актуальна. */
    data object UpToDate : UpdateCheckResult()

    /** Проверка не удалась: [reason] — готовая русская причина для плашки. */
    data class CheckFailed(val reason: String) : UpdateCheckResult()
}

/**
 * Проверка latest-релиза на GitHub Releases (публичный репозиторий mikkato/myfit,
 * без токена). Чистый код: сеть — через параметр [HttpGet], тесты — фейк.
 *
 * Исключения транспорта (нет сети, DNS, таймаут) НЕ выпрыгивают наружу —
 * превращаются в [UpdateCheckResult.CheckFailed]; отменяются корректно
 * ([CancellationException] пробрасывается).
 */
class UpdateChecker(
    private val http: HttpGet,
    private val releaseApiUrl: String = RELEASES_LATEST_URL,
) {

    suspend fun check(currentVersion: String): UpdateCheckResult {
        val reply = try {
            http.get(releaseApiUrl)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            return UpdateCheckResult.CheckFailed(
                "Не удалось связаться с сервером обновлений — проверьте интернет",
            )
        }
        return when {
            reply.status == 404 -> UpdateCheckResult.CheckFailed(
                "Релизы приложения не найдены — проверьте репозиторий позже",
            )
            reply.status == 403 || reply.status == 429 ->
                if (reply.body.contains("rate limit", ignoreCase = true)) {
                    UpdateCheckResult.CheckFailed(
                        "Превышен лимит запросов к GitHub — попробуйте позже",
                    )
                } else {
                    UpdateCheckResult.CheckFailed("Сервер обновлений отклонил запрос")
                }
            reply.status !in 200..299 -> UpdateCheckResult.CheckFailed(
                "Сервер обновлений ответил кодом ${reply.status}",
            )
            else -> parseRelease(reply.body, currentVersion)
        }
    }

    /** Разбор JSON latest-релиза и сравнение с [currentVersion]. */
    private fun parseRelease(body: String, currentVersion: String): UpdateCheckResult {
        val obj = try {
            JSONObject(body)
        } catch (e: JSONException) {
            return UpdateCheckResult.CheckFailed("Сервер прислал некорректные данные о релизе")
        }
        val tag = obj.optString("tag_name").trim()
        if (tag.isEmpty() || SemVer.parse(tag) == null) {
            return UpdateCheckResult.CheckFailed("Сервер прислал некорректные данные о релизе")
        }
        val assets = obj.optJSONArray("assets")
        var apkUrl: String? = null
        var apkSize = -1L
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                val url = asset.optString("browser_download_url").trim()
                if (name.endsWith(".apk", ignoreCase = true) && url.isNotEmpty()) {
                    apkUrl = url
                    apkSize = asset.optLong("size", -1L)
                    break
                }
            }
        }
        if (apkUrl == null) {
            return UpdateCheckResult.CheckFailed("В последнем релизе нет APK-файла")
        }
        if (!SemVer.isUpdate(tag, currentVersion)) return UpdateCheckResult.UpToDate
        val version = SemVer.parse(tag)!!.core
        val name = obj.optString("name").trim()
        return UpdateCheckResult.UpdateAvailable(
            version = version,
            title = if (name.isNotEmpty()) name else version,
            notes = obj.optString("body"),
            publishedAt = obj.optString("published_at").trim(),
            apkAssetUrl = apkUrl,
            apkSizeBytes = apkSize,
        )
    }

    companion object {
        /** API latest-релиза публичного репозитория (без токена). */
        const val RELEASES_LATEST_URL = "https://api.github.com/repos/mikkato/myfit/releases/latest"
    }
}
