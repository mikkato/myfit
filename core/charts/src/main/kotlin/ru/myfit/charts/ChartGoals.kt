package ru.myfit.charts

/**
 * Замороженные цели графиков (CHARTS-DESIGN C-9).
 */
object ChartGoals {
    /**
     * Цель по шагам (C-9; источник — эта константа, reports-копия не правится).
     * Копия замороженной `ReportCatalog.DEFAULT_STEP_GOAL = 8000`
     * (`core/reports/src/main/kotlin/ru/myfit/reports/ReportCatalog.kt:125`);
     * `:core:reports` — модуль детей, дублирование осознано (§10.3, дефолт
     * «не сводим до owner-решения»).
     */
    const val STEP_GOAL = 8000
}
