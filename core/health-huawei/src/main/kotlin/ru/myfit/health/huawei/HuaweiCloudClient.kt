package ru.myfit.health.huawei

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Чтение данных аккаунта Huawei Health само-ротирующейся парой токенов
 * (порт спайка ~/hw-re/spike/hwlib/client.py, проверен живьём).
 *
 * Особенности протокола, разложенные здесь:
 *  - HTTP 200 с resultCode 1005 = «не авторизован» — вердикт всегда в теле;
 *  - 1002/1004 — пару ротировало приложение: ротируем и повторяем ОДИН раз;
 *  - 20010004 — x-huid от прежнего входа: забываем uid, повторяем без него;
 *  - *ByTime/getHealthData отвечают 1001 на окно > 10 дней — режем окна;
 *  - даты дней на проводе — YYYYMMDD (int), границы — epoch ms в ts.
 */
class HuaweiCloudClient(
    private val transport: HuaweiTransport,
    private val auth: HuaweiAuthClient,
    private val repository: HuaweiTokenRepository,
) {
    private var tokens: HuaweiTokens? = repository.load()

    private companion object {
        val DAY_FMT: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE // YYYYMMDD
    }

    /** Вход выполнен (живой refresh в хранилище). */
    fun isAuthorized(): Boolean = repository.isAuthorized()

    /**
     * Выгрузка за последние [days] суток: активность (шаги/дистанция/ккал),
     * витальные+сон, взвешивания с весов. Всё — суточными картами по 'YYYY-MM-DD';
     * ошибки сети/авторизации бросаются русскими [HuaweiCloudException].
     */
    suspend fun fetchDays(days: Int): HuaweiPull {
        val t = requireNotNull(tokens) { "Huawei: вход не выполнен" }
        val today = LocalDate.now()
        val start = today.minusDays((days - 1).coerceAtLeast(0).toLong())
        val startInt = start.format(DAY_FMT).toLong()
        val endInt = today.format(DAY_FMT).toLong()

        val activity = parseSportsStat(
            post(HuaweiConst.PATH_SPORTS_STAT, JSONObject()
                .put("startTime", startInt).put("endTime", endInt).put("dataSource", 2)),
        )
        val health = parseHealthStat(
            post(HuaweiConst.PATH_HEALTH_STAT, JSONObject()
                .put("startTime", startInt).put("endTime", endInt)
                .put("types", JSONArray(HuaweiConst.HEALTH_TYPES))
                .put("deviceCode", 0).put("dataSource", 2)),
        )
        val weighIns = HuaweiWeighIn.parse(
            byTimeWindows(start, today).flatMap { (a, b) ->
                post(HuaweiConst.PATH_HEALTH_DATA, JSONObject()
                    .put("startTime", a).put("endTime", b)
                    .put("type", HuaweiConst.WEIGHT_TYPE)
                    .put("queryType", 1).put("dataType", 2))
                    .records()
            }.distinctBy { it.optLongOr("recordId", 0L) to it.optLongOr("startTime", 0L) },
        )
        return HuaweiPull(activity, health, weighIns)
    }

    /** Список записей getHealthData: все массивы вложенного data-объекта. */
    private fun JSONObject.records(): List<JSONObject> {
        val data = optJSONObject("data") ?: return emptyList()
        val out = mutableListOf<JSONObject>()
        for (key in data.keys()) {
            val arr = data.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let(out::add)
            }
        }
        return out
    }

    /** Окна ≤10 дней (getHealthData на большем отвечает 1001). */
    private fun byTimeWindows(start: LocalDate, end: LocalDate): List<Pair<Long, Long>> {
        val out = mutableListOf<Pair<Long, Long>>()
        var cursor = start
        while (!cursor.isAfter(end)) {
            val stop = minOf(cursor.plusDays(HuaweiConst.WINDOW_DAYS - 1L), end)
            out += cursor.format(DAY_FMT).toLong() to stop.format(DAY_FMT).toLong()
            cursor = stop.plusDays(1)
        }
        return out
    }

    // ── транспорт с ротацией ─────────────────────────────────────────────────

    private suspend fun post(path: String, extra: JSONObject): JSONObject {
        var t = requireNotNull(tokens) { "Huawei: вход не выполнен" }
        if (t.needsRotation(System.currentTimeMillis())) t = rotate(t)
        var answer = send(t, path, extra)
        var code = HuaweiAuthClient.resultCode(answer)
        if (code != null && code.toInt() in HuaweiConst.AUTH_FAILED_CODES) {
            // Пару ротировало приложение — один раз ротируем и повторяем.
            t = rotate(t)
            answer = send(t, path, extra)
            code = HuaweiAuthClient.resultCode(answer)
        }
        if (code == HuaweiConst.BAD_HUID_CODE.toLong() && t.uid != null) {
            // x-huid от прежнего входа: забываем и повторяем без него.
            t = t.copy(uid = null)
            repository.save(t)
            tokens = t
            answer = send(t, path, extra)
            code = HuaweiAuthClient.resultCode(answer)
        }
        HuaweiAuthClient.ensureOk(answer, "Huawei: облако отклонило запрос")
        return answer
    }

    private suspend fun send(t: HuaweiTokens, path: String, extra: JSONObject): JSONObject {
        val body = JSONObject()
            .put("token", t.accessToken)
            .put("tokenType", HuaweiConst.TOKEN_TYPE)
            .put("appId", HuaweiConst.APP_ID)
            .put("ts", System.currentTimeMillis())
            .put("source", 1)
            .apply {
                // Выдуманное устройство роняет запрос сильнее, чем отсутствующее:
                // siteId шлём только если его выдал вход.
                t.siteId?.let { put("siteId", it) }
                // org.json (Android) не имеет putAll(JSONObject) — переносим ключи.
                for (key in extra.keys()) put(key, extra.get(key))
            }
        val headers = buildMap {
            put("Authorization", "Bearer ${t.accessToken}")
            put("x-token", t.accessToken)
            put("x-token-type", HuaweiConst.TOKEN_TYPE.toString())
            if (!t.uid.isNullOrBlank()) put("x-huid", t.uid!!)
            put("x-version", HuaweiConst.APP_VERSION)
        }
        val response = transport.post(
            "${HuaweiConst.APP_HOSTS[0]}$path", headers, body.toString(),
        )
        return runCatching { JSONObject(response.body) }.getOrNull()
            ?: throw HuaweiCloudException("Huawei: ответ облака не разобран")
    }

    private suspend fun rotate(current: HuaweiTokens): HuaweiTokens {
        val fresh = try {
            auth.refresh(current)
        } catch (error: HuaweiAuthException) {
            throw error
        }
        repository.save(fresh)
        tokens = fresh
        return fresh
    }
}

/** Результат одной выгрузки: суточные карты по 'YYYY-MM-DD' + взвешивания. */
data class HuaweiPull(
    val activity: Map<String, HuaweiActivityDay>,
    val health: Map<String, HuaweiHealthDay>,
    val weighIns: List<HuaweiWeighIn>,
)
