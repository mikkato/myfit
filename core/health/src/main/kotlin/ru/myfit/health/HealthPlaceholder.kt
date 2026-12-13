package ru.myfit.health

/**
 * Заглушка M1 (ТЗ §12/M4): здесь появятся StepSource + реализации
 * (HealthConnectSource, HuaweiSensorSource, GdprZipImporter, ManualSource)
 * и HealthRepository с лестницей приоритетов §6.2. Интерфейс заморожен ТЗ §3.3:
 * `interface StepSource { suspend fun todaySteps(): StepReading; val id: String; val available: Boolean }`.
 */
object HealthPlaceholder {
    const val MILESTONE = "M4"
}
