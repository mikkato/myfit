package ru.myfit.health

import android.content.Context

/**
 * Tier hc (Pixel, ТЗ §6.1): шаги через Health Connect
 * `client.aggregate(StepsRecord.COUNT_TOTAL, TimeRangeFilter.between(dayStart, dayEnd))`
 * — ровно один aggregate-вызов на дневной бакет.
 *
 * TODO(M4): подключить `implementation(libs.health.connect)` в build.gradle.kts
 *   (версия 1.1.0 уже заморожена в gradle/libs.versions.toml) и реализовать:
 *   - HealthConnectClient.getSdkStatus(context) в isAvailable (деградация по §2.3);
 *   - permissions-флоу PermissionController.createRequestPermissionResultContract()
 *     + rationale-экран (манифест-проводку делает :app, спецификация — в отчёте кодера);
 *   - dayStart/dayEnd по границе суток 04:00 ([DayKeys]) с ZoneId.systemDefault().
 *   Библиотека намеренно НЕ подключена (указание вехи M4-подготовка).
 */
class HealthConnectSource : StepSource {

    override val sourceId: String = SOURCE_ID

    override suspend fun dailySteps(day: String): Int? =
        // TODO(M4): реальный aggregate-запрос (см. KDoc класса).
        null

    override fun isAvailable(context: Context): Boolean =
        // TODO(M4): HealthConnectClient.getSdkStatus(context) == SDK_STATUS_AVAILABLE.
        false

    companion object {
        const val SOURCE_ID = "hc"
    }
}
