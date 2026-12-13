package ru.myfit.sync

import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Снимок для панели (одним объектом, перерисовка по состоянию, без Flow-библиотек, §2.4). */
data class BackupSyncState(
    val clientConfigured: Boolean,   // BuildConfig.YANDEX_CLIENT_ID != ""
    val authorized: Boolean,         // refresh-токен жив
    val waitingForCode: Boolean,     // браузер открыт, ждём intent (S-3)
    val busy: Boolean,               // идет сеть-операция
    val lastSyncAtMs: Long?,         // SettingsKv yd_last_sync_at
    val lastDirection: String?,      // "push" / "pull" / null
    val error: String?,              // русская строка последней ошибки
    val manualCodeFallback: Boolean, // S-14
)

/** Результат planPull: что найдено на Диске — панель рисует диалог подтверждения (S-7). */
data class PullPlan(
    val remoteJson: String,
    val remoteExportedAtMs: Long,       // exported_at внутри файла
    val remoteNewerThanLocal: Boolean,  // сравнение с yd_last_push_exported_at
)

/** Исход push — конфликт по S-8. */
sealed interface PushOutcome {
    object Uploaded : PushOutcome
    data class Conflict(val remoteMd5: String?, val localKnownMd5: String?) : PushOutcome
}

/**
 * Оркестрация политики §6 поверх [DiskApi]: `app:/latest.json` (всегда
 * overwrite) + месячные снапы `app:/monthly/ГГГГ-ММ.json` (первый push
 * месяца), ротация 12 последних, конфликт push по md5 из листинга (S-8).
 * Экспорт/импорт БД делает вызывающий (:app) — сюда приходит и из неё уходит
 * только строка json (граница §1); авто-pull не бывает никогда (S-7).
 *
 * Порядок push заморожен (§2.4): ensureFolder → листинг `app:/` → конфликт по
 * md5 → месячный снап (если месяца ещё нет) → ротация >12 → upload latest →
 * фиксация `yd_last_push_md5/exported_at/last_sync_at`.
 */
class SyncEngine(
    private val disk: DiskApi,
    private val tokens: TokenRepository,
    private val kv: SyncKv,
    private val nowMs: () -> Long = System::currentTimeMillis,
    /** Часовой пояс имени месячного снапа (тесты фиксируют; прод — systemDefault). */
    private val zone: ZoneId = ZoneId.systemDefault(),
) {

    /**
     * Выгрузка готового json. При чужом изменении `latest.json` на Диске
     * (md5 != yd_last_push_md5, S-8) — [PushOutcome.Conflict] без единого
     * upload; кнопка «Выгрузить своё» из диалога = повтор с
     * [forceOverwrite] = true.
     */
    suspend fun push(json: String, forceOverwrite: Boolean = false): PushOutcome {
        val exportedAtMs = exportedAtOf(json)
        val localBytes = json.toByteArray(Charsets.UTF_8)
        val localMd5 = md5Hex(localBytes)

        disk.ensureFolder(DiskApi.APP_ROOT)
        val listing = disk.list(DiskApi.APP_ROOT)
        val remoteLatest = listing.firstOrNull { !it.isFolder && it.path == LATEST_PATH }
        val lastPushMd5 = kv.getString(TokenRepository.KEY_LAST_PUSH_MD5)

        if (!forceOverwrite && remoteLatest != null &&
            lastPushMd5 != null && remoteLatest.md5 != lastPushMd5
        ) {
            return PushOutcome.Conflict(remoteMd5 = remoteLatest.md5, localKnownMd5 = lastPushMd5)
        }

        // Месячный снап: первого push месяца, которого ещё нет в monthly/ (§6).
        val monthKey = monthKeyOf(exportedAtMs)
        val monthPath = "$MONTHLY_DIR$monthKey.json"
        disk.ensureFolder(MONTHLY_DIR)
        if (disk.list(MONTHLY_DIR).none { !it.isFolder && it.path == monthPath }) {
            disk.upload(monthPath, localBytes, overwrite = true)
            rotateMonthlySnapshots()
        }

        disk.upload(LATEST_PATH, localBytes, overwrite = true)

        kv.putString(TokenRepository.KEY_LAST_PUSH_MD5, localMd5)
        kv.putLong(TokenRepository.KEY_LAST_PUSH_EXPORTED_AT, exportedAtMs)
        kv.putLong(TokenRepository.KEY_LAST_SYNC_AT, nowMs())
        kv.putString(TokenRepository.KEY_LAST_DIRECTION, "push")
        return PushOutcome.Uploaded
    }

    /**
     * Скачал latest.json, распарсил exported_at. НЕ импортирует (S-7):
     * применение — только после диалога подтверждения и [recordPulled].
     */
    suspend fun planPull(): PullPlan {
        val bytes = disk.download(LATEST_PATH)
        val remoteJson = bytes.toString(Charsets.UTF_8)
        val remoteExportedAtMs = exportedAtOf(remoteJson)
        val lastPushExportedAt = kv.getLong(TokenRepository.KEY_LAST_PUSH_EXPORTED_AT, 0L)
        return PullPlan(
            remoteJson = remoteJson,
            remoteExportedAtMs = remoteExportedAtMs,
            remoteNewerThanLocal = remoteExportedAtMs > lastPushExportedAt,
        )
    }

    /**
     * Применяет подтвержденный импорт (:app делает импорт в БД) — сюда только
     * фиксация состояния: yd_last_sync_at, направление (§2.4).
     */
    suspend fun recordPulled(json: String) {
        // Формат уже проверил импорт вызывающего (:app); здесь ровно фиксация
        // состояния (§2.4). Парсим мягко: при exported_at помечаем снимок как
        // локально известный, состояние обновляем при любом раскладе.
        val pulledExportedAt = runCatching { JSONObject(json).optLong("exported_at", -1L) }
            .getOrNull()
        if (pulledExportedAt != null && pulledExportedAt > 0L) {
            kv.putLong(TokenRepository.KEY_LAST_PUSH_EXPORTED_AT, pulledExportedAt)
        }
        kv.putLong(TokenRepository.KEY_LAST_SYNC_AT, nowMs())
        kv.putString(TokenRepository.KEY_LAST_DIRECTION, "pull")
    }

    /** md5 локального latest после push (для детекта S-8): exportedAtMs to md5. */
    fun lastLocalSnapshot(): Pair<Long, String?> {
        val exportedAt = kv.getLong(TokenRepository.KEY_LAST_PUSH_EXPORTED_AT, 0L)
        return exportedAt to kv.getString(TokenRepository.KEY_LAST_PUSH_MD5)
    }

    // ── внутреннее ───────────────────────────────────────────────────────────

    /** Ротация §6: хранить 12 последних месячных (имена ГГГГ-ММ лексикографически = хронологически). */
    private suspend fun rotateMonthlySnapshots() {
        val monthly = disk.list(MONTHLY_DIR).filter { !it.isFolder && it.name.endsWith(".json") }
        if (monthly.size <= MONTHLY_KEEP) return
        monthly.sortedBy { it.name }
            .take(monthly.size - MONTHLY_KEEP)
            .forEach { disk.delete(it.path) }
    }

    private fun exportedAtOf(json: String): Long {
        val exportedAt = runCatching {
            JSONObject(json).optLong("exported_at", -1L)
        }.getOrDefault(-1L)
        if (exportedAt <= 0L) {
            throw SyncDiskException(
                "Файл копии не похож на резервную копию MyFit — нет метки времени выгрузки",
            )
        }
        return exportedAt
    }

    private fun monthKeyOf(exportedAtMs: Long): String =
        MONTH_FORMATTER.format(Instant.ofEpochMilli(exportedAtMs).atZone(zone))

    private fun md5Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    companion object {
        const val LATEST_PATH = "app:/latest.json"
        const val MONTHLY_DIR = "app:/monthly/"

        /** Глубина истории месячных снапов (§6). */
        const val MONTHLY_KEEP = 12

        private val MONTH_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")
    }
}
