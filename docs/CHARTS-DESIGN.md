# CHARTS-DESIGN — Граф-слой и экран «Динамика» myfit (заморожено)

Дата: 2026-12-13. Статус: контракт заморожен; волны реализации — §8.
Основания: `docs/research/2026-12-13-charts-data.md` (инвентарь рядов),
`docs/research/2026-12-13-charts-render.md` (вердикт по отрисовке),
`docs/research/2026-12-13-charts-ux.md` (P0-набор и догмы). Дефолты владельца
приняты: ярлык из Дневника — да; чип 365 — да (недельная агрегация);
warn-правило RHR — +6 уд/мин к 30-дневной медиане три дня подряд.
Стиль-доктрина: токены Mf* (`core/ui`), ноль новых библиотек, только русские
строки, хит >= 48dp, без Material-иконок, навбар заморожен.

---

## 0. Решения, зафиксированные один раз (без «или»)

**C-1. Свой тонкий слой на Compose Canvas, никаких библиотек графиков.**
Прямое следствие вердикта charts-render.md §3: «(a)+(d) — собственный тонкий
слой с backend-абстракцией, без библиотек». Сверка цитат с фактами репо:
- Vico 3.4.0 — `compose-android-3.4.0.aar` ~1.06 МБ AAR плюс версионные
  съезды (kotlin-stdlib 2.4.21, JetBrains-Compose 1.12.2 против compose-BOM
  проекта) — неприемлемо при pagefile 1455 МБ;
- ComposeCharts 1.0.0 — ~387 КБ, но один мейнтейнер, слабый тап-интерактив,
  стиль «в их рамках»;
- MPAndroidChart / Parkball — отклонены в исследовании (View-мир / заброшен).
Свой код — 0 Б прироста зависимостей, палитра `LocalMfPalette` ложится
напрямую (доказано `feature/settings/WeightScreen.kt:148-232`).

**C-2. Новый модуль `:core:charts`, ядро — чистый JVM-код.**
Каталог `core/charts/src/{main,test}/kotlin/ru/myfit/charts` создан,
`settings.gradle.kts` уже содержит `include(":core:charts")` — волне остаётся
`build.gradle.kts`. Разделение «чистое ядро + Android-рендер изолированно» —
прецедент `core/reports/render/PdfReportRenderer.kt` (чистая JVM-пагинация +
Android-отрисовка в том же модуле). В `:core:charts`: спецификации,
математика (MA7, недельная агрегация, bin-по-дате, дыры, warn), геометрия,
интерфейс `ChartCanvas` — без единого импорта Android/Compose; Compose-слой
(`MfChart`, `MfRangeChips`, `DrawScopePainter`) и будущий PNG-бэкенд — те же
пакеты-поддерево `charts.compose` / `charts.render`. `core/ui` остаётся
про токены/тексты/оверлеи — геометрия графиков туда не кладётся
(charts-render.md §4).

**C-3. Backend-абстракция `ChartCanvas` — два рисовальщика, одна геометрия.**
Экранный `DrawScopePainter` (Compose) и `AndroidCanvasPainter`
(android.graphics; PNG в отчёты, wave-2, §7). Текст рисует только вызывающий
слой: на экране — `Text` поверх Canvas (доктрина WeightScreen «холст текст не
рисует»); в PNG — `StaticLayout`-путь PdfReportRenderer. Контракт PNG
заморожен в §7, реализация wave-2.

**C-4. Дыры — никогда нули.** Контракт БД NULL != 0 (charts-data.md §1:
`SleepRepository`, `VitalsDay`; у шагов отсутствие строки). `ChartPoint.value`
обязан быть nullable; линия разрывается на null, столбец — пустой слот.
Никакой интерполяции (anti-goal UX §5).

**C-5. Сырьё + MA7 всегда, без переключателя** (UX §3.3): сырой ряд
приглушённый (столбцы onSurfaceVariant 60 % / линия 1dp), MA7 — выразительная
линия primary 2dp; легенда — текстом (доступность §8.7, прецедент легенды
WeightScreen:87-92).

**C-6. Диапазон — унифицированные чипы 7 | 30 | 90 | 365, значение общее для
экрана, хранится в SettingsKv** (ключ §10.2). На 365 — автоматическая
недельная агрегация (столбцы — средние за неделю, линии — MA7 без точек).
WeightScreen мигрирует на те же чипы в wave-2 (§6) — консистентность дешевле
«умного» набора.

**C-7. Экран «Динамика» — оверлей из Настроек (паттерн `reportsOpen` /
`huaweiImportOpen`) + ярлыки из Дневника; таб невозможен (навбар заморожен).**
Одна метрика на экране, сегмент-контрол Шаги | Питание | Сон | Здоровье,
<= 2 графиков на экран (hero 168dp + mini 96dp), лестницы нет (UX §4.2).

**C-8. `WeightScreen` не переписывается силовым образом.** Миграция —
отдельным шагом wave-2 по parity-чеклисту §6 (прямая директива
charts-render.md §3: «WeightScreen не переписываем силовым образом — мигрируем
… когда модуль догонит его функциональность»). До миграции WeightChart
не трогаем.

**C-9. Источник цели шагов заморожен: `ChartGoals.STEP_GOAL = 8000` в
`:core:charts`.** Персональной цели в profiles/SettingsKv нет
(charts-data.md п.16); действующая константа —
`core/reports/ReportCatalog.kt:125 DEFAULT_STEP_GOAL = 8000` (комментарий:
«override из SettingsKv не заведён — дефолт заморожен»). `:core:reports` —
модуль детей, не правим; дублирование значения осознанно, сходимость — один
из открытых вопросов §10.3 с дефолтом «не сводим до owner-решения».

**C-10. Читатель данных — новый `TrendRepository` в `:core:data`** (§4), а не
в `:core:charts`: модуль графиков не знает SQL; `:core:data` — канонический
дом читателя (там же `SleepRepository`/`VitalsRepository`/`WeightRepository`
и их `SqlGateway`).

---

## 1. Модули и границы

```
core/charts/                       (android-library; ядро — чистый Kotlin)
  src/main/kotlin/ru/myfit/charts/
    ChartSpec.kt                   модель ряда/спецификации (pure)
    ChartScale.kt                  оси: min/max +/- 8 %, тики (pure)
    TrendMath.kt                   MA7, недельная агрегация, bin-по-дате,
                                   доля дыр (pure)
    ChartWarn.kt                   warn-правила (RHR) (pure)
    ChartGeometry.kt               точки->пиксели, hit-test, бар-/стек-раскладка (pure)
    ChartLayout.kt                 порядок слоёв, области; без Canvas-типов (pure)
    ChartCanvas.kt                 интерфейс рисовальщика (pure)
    ChartGoals.kt                  STEP_GOAL = 8000 (pure)
    compose/MfChart.kt             @Composable рендер + pointerInput
    compose/MfChartState.kt        выбранного дня/подсветка/Saver
    compose/MfRangeChips.kt        чипы 7/30/90/365
    compose/ChartPalette.kt        SeriesStyle -> Color из LocalMfPalette
    compose/DrawScopePainter.kt    backend #1 (ChartCanvas поверх DrawScope)
    render/                        wave-2: AndroidCanvasPainter.kt, ChartPng.kt (§7)
  src/test/kotlin/ru/myfit/charts/ хост-тесты ядра (§9)

core/data/
  TrendRepository.kt               ranged-читатели шагов/питания/норм (§4)

feature/settings/
  TrendsScreen.kt                  экран «Динамика» (оверлей-контент)
  TrendSpecs.kt                    DTO читателя -> ChartSpec (pure-функции, хост-тест)
  WeightScreen.kt                  wave-2: миграция на MfChart (§6)

app/ (только родитель-оркестратор)
  Overlays.kt                      флаг trendsOpen + trendsTab + Saver
  MainScreen.kt                    провод оверлея + загрузка ряда + ярлыки Дневника
  AppContainer.kt                  trendRepository (+ stepStateStore, если ещё нет)
```

Кто что видит:
- `feature:settings` -> `:core:charts` (спецификации, MfChart, MfRangeChips) и
  модели читателя через параметры экрана; экранный код не знает SQL.
- `feature:diary` -> ничего нового, кроме двух тапабельных ярлыков (§5.4);
  `KcalRing` остаётся как есть — RING в спецификациях нужен для будущих
  повторных использований, не для переписывания Дневника.
- `app/MainScreen` — единственный, кто соединяет `AppContainer` (репозитории)
  с экранами (паттерн загрузки веса `MainScreen.kt:221-238`).
- `core:reports` — позже (wave-2+): `ChartPng` из `charts.render` для PNG в
  PDF/DOCX; сейчас не делаем (§7).

Запреты границ: ядро `charts` не импортирует Android/Compose/SQL;
`compose/`-пакет не импортирует репозитории; `feature:diary` не получает
зависимость от графиков (ярлыки — голые колбэки).

---

## 2. Public API (точные сигнатуры)

Пакет `ru.myfit.charts` (чистый Kotlin; `java.time` допустим, как в
`core/nutrition/WeightTrend.kt`).

```kotlin
/** Точка суточного ряда. value == null — дыра (данных нет), НЕ ноль (C-4). */
data class ChartPoint(val day: String, val value: Double?)

/** Стиль серии; маппинг в Color — только через ChartPalette (Compose-слой). */
enum class SeriesStyle { PRIMARY, STEPS_ACCENT, OUTLINE, DIM, PROTEIN, FAT, CARBS, WARN }

enum class ChartKind { LINE, BAR, STACKED_BAR, RING }

data class ChartSeries(
    val id: String,
    val label: String,                    // подпись легенды («факт», «MA7», «глубокий»)
    val points: List<ChartPoint>,
    val style: SeriesStyle,
    val dashed: Boolean = false,          // EMA/ghost — пунктир [8f, 6f] (WeightScreen-манера)
    val showDots: Boolean = false,        // точки r=3dp на линии (вес)
    val stackGroup: String? = null,       // ключ стек-группы для STACKED_BAR (стадии сна)
)

data class PointMarker(val day: String, val label: String?)  // warn-аннотация

data class LegendEntry(val label: String, val style: SeriesStyle, val dashed: Boolean)

data class ChartSpec(
    val kind: ChartKind,
    val series: List<ChartSeries>,
    val fromDay: String,                  // окно показа включительно ('YYYY-MM-DD')
    val toDay: String,
    val goalValue: Double? = null,        // горизонталь цели (шаги 8000, вес)
    val goalLabel: String = "цель",
    val stepLine: Boolean = false,        // ступенчатая линия нормы (ккал-норма по дням)
    val markers: List<PointMarker> = emptyList(),
    val legend: List<LegendEntry> = emptyList(),
    val emptyText: String,                // русское пустое состояние (всегда непустая строка)
    val semanticsLabel: String,           // contentDescription («График шагов»)
)
```

Compose-слой `ru.myfit.charts.compose`:

```kotlin
/** Палитра графика: SeriesStyle -> Color + служебные цвета. Строится ТОЛЬКО
 *  из LocalMfPalette (Int -> Color), литералы запрещены (UI-DOC §6.2 п.1). */
@Immutable
data class ChartPalette(
    val primary: Color, val stepsAccent: Color, val outline: Color,
    val grid: Color, val dim: Color, val warnBg: Color, val warnText: Color,
    val protein: Color, val fat: Color, val carbs: Color,
    val emptyText: Color, val surface: Color,
) {
    companion object {
        @Composable fun remember(): ChartPalette   // читает LocalMfPalette.current
    }
    fun color(style: SeriesStyle): Color           // маппинг enumerated, без веток в рендере
}

@Stable
class MfChartState internal constructor() {
    /** День, выбранный тапом (подсветка + подпись значения). null — нет выбора. */
    var selectedDay: String? by mutableStateOf(null)
    internal var pressedFraction: Float? by mutableStateOf(null)
    companion object {
        val Saver: Saver<MfChartState, Any>        // selectedDay через mapSaver
    }
}

@Composable fun rememberMfChartState(): MfChartState

@Composable
fun MfChart(
    spec: ChartSpec,
    modifier: Modifier = Modifier,
    state: MfChartState = rememberMfChartState(),
    onDayTap: ((String) -> Unit)? = null,   // null — интерактив выключен
    height: Dp = MfSize.ringD,              // hero 168dp; mini вызывают с 96.dp
) {
    // remember(spec) { ChartLayout.of(...) }; Canvas { DrawScopePainter };
    // pointerInput — ближайший бин по x (бинарный поиск в ChartGeometry);
    // подписи осей/легенда — Text поверх Box ( холст текст не рисует );
    // empty (валидация < 3 точек — §3.5) рисуется НЕ здесь, а экраном-хозяином.
}

/** Чипы диапазона: 7 | 30 | 90 | 365. Визуал chipVisual 32 в хите chipHit 48,
 *  pill, selected — secondaryContainer (RangeChip из WeightScreen:123-141,
 *  обобщённый). Значение хранит вызывающий (SettingsKv, §10.2). */
object MfRange { val DAYS = listOf(7, 30, 90, 365); val DEFAULT = 30 }

@Composable
fun MfRangeChips(
    selectedDays: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
)
```

Переиспользование для веса (wave-2, лежит в `feature/settings`, чтобы
`:core:charts` не знал про `core:nutrition`):

```kotlin
/** Парити-адаптер WeightTrend.Series -> ChartSpec (линия факта primary+точки,
 *  EMA пунктиром STEPS_ACCENT, goalValue = goalKg; §6 чек-лист). */
fun weightChartSpec(series: WeightTrend.Series): ChartSpec
```

---

## 3. Математика рядов (`ru.myfit.charts`, чистые функции, host-тесты)

```kotlin
object ChartGoals {
    /** Цель по шагам (C-9; источник — эта константа, reports-копия не правится). */
    const val STEP_GOAL = 8000
}

object TrendMath {
    /** Плотная нарезка окна [fromDay..toDay] по календарю: дни без значения ->
     *  ChartPoint(day, null). Канонический ключ дня 'YYYY-MM-DD' (сутки 04:00,
     *  DayKeys/DayBoundary — одна граница на приложение). */
    fun binByDay(fromDay: String, toDay: String, values: Map<String, Double>): List<ChartPoint>

    /** MA7: скользящее среднее по 7 дням, включая текущий. По null-дням —
     *  пропуск (окно считается по непустым); если в окне < 3 непустых —
     *  null (не выдумываем сглаживание). Выход — тот же набор дней. */
    fun ma7(points: List<ChartPoint>): List<ChartPoint>

    enum class AggMode { AVG }  // единственная мода; сумма не нужна (средние по UX §3.1)

    /** Недельная агрегация для чипа 365:_iso-недели с понедельника;
     *  ключ недели — понедельник; дней без данных в среднее не входят;
     *  неделя целиком без данных -> точка null. */
    fun weeklyAggregate(points: List<ChartPoint>, mode: AggMode = AggMode.AVG): List<ChartPoint>

    /** Доля дыр (0..1) — порог подписи «N дней без данных» (§3.4). */
    fun gapShare(points: List<ChartPoint>): Double

    /** Индексы (в ряду) дней-нарушений RHR: медиана окна 30 дней по непустым,
     *  warn — value >= median + 6.0 три дня подряд; маркер ставится на
     *  ТРЕТИЙ день серии (дефолт владельца принят). */
    fun rhrWarnDays(
        points: List<ChartPoint>, medianWindowDays: Int = 30,
        deltaBpm: Double = 6.0, streak: Int = 3,
    ): List<String>   // дни-маркеры
}

/** Ось Y: min/max по всем значениям+цели, pad = max((max-min)*0.08, minPad);
 *  minPad: 0.5 для веса (WeightScreen:184), 0.0 иначе; для столбцов min
 *  принудительно 0 (верх pad'ится). Формула дословно WeightScreen:178-189 —
 *  parity-тест §9. */
data class ChartYScale(val min: Double, val max: Double) {
    companion object {
        fun of(values: Collection<Double>, goal: Double? = null, minPad: Double = 0.0): ChartYScale
    }
    fun fraction(value: Double): Float    // 0 = низ, 1 = верх (подпись цели вне Canvas)
}
```

Правила отрисовки рядов (заморожено):
- **Линия:** сегмент через null НЕ рисуется — два пути-отрезка (C-4); порога
  «допустимого разрыва» нет, день — атом.
- **Столбцы:** null — пустой слот с фоновой риской `outlineVariant` 1dp по
  центру слота («нет данных»); нулевой шаг (`value = 0.0`) — плоский видимый
  столбец у базовой линии (это реальный ноль).
- **Стек (стадии сна):** порядок снизу вверх — глубокий/лёгкий/REM/бодрство;
  NULL-стадия — штрихованный сегмент заготовки (UX P0.4), не пустое место;
  если все стадии null при известной `durationMin` — один штрихованный блок
  «стадии недоступны».
- **Дыра > 20 % окна** (`gapShare > 0.2`): подпись под осью
  «N дней без данных».
- **Оси:** Y — три подписи `Text` слева (верх/середина/низ, формат по
  метрике: целые без дробей, вес — `fmtKg`-манера с запятой); X — первая и
  последняя дата окна (`d MMM`, ru-локаль, прецедент `WeightScreen:279-282`).
- **MA7 обязателен всегда (C-5); недельная агрегация — только при
  rangeDays = 365** для шагов/ккал/сна; вес/RHR/HRV на 365 — MA7-линия без
  точек.
- **Минимум данных:** точек с значением < 3 — график не рисуется, экран
  показывает русскую заглушку (§5.5).

---

## 4. Читатель данных: `TrendRepository` в `:core:data`

Решение (C-10): читатель живёт в `:core:data` (не в `:core:charts`) —
модуль графиков не знает SQL; в `:core:data` уже живут ranged-репозитории
`SleepRepository.range(fromDay,toDay)` (`SleepRepository.kt:59`) и
`VitalsRepository.range(fromDay,toDay)` (`VitalsRepository.kt:55`) — их НЕ
дублируем, переиспользуем как есть. Шаги (`StepStateStore.dailySteps(day)` —
только по дню, `StepStateStore.kt:67`) и ккал-по-дням (GROUP BY есть только
в замороженном `core/reports/collect/NutritionCollector.kt:120-138`) получают
один общий ranged-читатель здесь:

```kotlin
package ru.myfit.data

/** Общий ranged-читатель суточных рядов для «Динамики» (CHARTS-DESIGN §4).
 *  Только SELECT, без записи. Ключи дней 'YYYY-MM-DD'. */
class TrendRepository(private val gateway: SqlGateway) {

    data class StepsDay(val day: String, val steps: Int, val source: String)
    data class NutritionDay(
        val day: String, val kcal: Double,
        val proteinG: Double, val fatG: Double, val carbG: Double,
    )

    /** Шаги: SELECT day, steps, source FROM steps_daily
     *  WHERE day >= ? AND day <= ? ORDER BY day ASC.
     *  Дней без строки в ответе нет — дыры достраивает TrendMath.binByDay. */
    fun stepsRange(fromDay: String, toDay: String): List<StepsDay>

    /** Ккал/БЖУ по дням: канон soft-delete (deleted_at IS NULL) и GROUP BY
     *  дословно по образцу NutritionCollector.dailyTotals
     *  (core/reports/collect/NutritionCollector.kt:120-138):
     *  SELECT day, COALESCE(SUM(kcal),0), ... FROM food_entries
     *  WHERE day >= ? AND day <= ? AND deleted_at IS NULL
     *  GROUP BY day ORDER BY day ASC.
     *  Дней без дневника в ответе нет — дыра, а не ноль (C-4; в отличие от
     *  dayTotals одного дня Дневника, где 0 легитимен как «ел 0»). */
    fun nutritionRange(fromDay: String, toDay: String): List<NutritionDay>

    /** Ступенчатая линия нормы: SELECT day, target_kcal FROM norms_daily
     *  WHERE day >= ? AND day <= ? ORDER BY day ASC -> Map<day, kcal>. */
    fun normTargetsRange(fromDay: String, toDay: String): Map<String, Double>
}
```

Не дублируется: `sleep_daily` — `SleepRepository.range`; `vitals_daily` —
`VitalsRepository.range`; вес — `WeightRepository.all()` + `WeightTrend`
(EMA по полной истории, окно — `WeightTrend.window`). SQL питания
технически повторяет запрос collector'а — сознательно: `:core:reports` —
модуль детей (файлы заморожены, REPORTS-DESIGN §9), схема V01 финальна,
расхождение невозможно. DTO -> `ChartSpec` маппинг — чистые функции
`feature/settings/TrendSpecs.kt` (хост-тестуемые), не в читателе.

---

## 5. Экран «Динамика»

### 5.1 Вход оверлеем (паттерн `reportsOpen`/`huaweiImportOpen`)

- `app/src/main/kotlin/ru/myfit/Overlays.kt` (правит родитель):
  `var trendsOpen by mutableStateOf(false)` и
  `var trendsTab by mutableStateOf(0)` (0=Шаги,1=Питание,2=Сон,3=Здоровье),
  обе — в `Saver.save`/`Saver.restore` (строки `"trendsOpen"`, `"trendsTab"`).
- `feature/settings/SettingsScreen.kt` (родитель): параметр
  `onOpenTrends: () -> Unit` + `SettingsRow(title = "Динамика", subtitle =
  "Шаги, вес, сон и пульс за 7–365 дней", glyph = MfGlyph.linechart)` в
  группу «Данные» (после «Импорт из Huawei Health», образец
  `SettingsScreen.kt:186-191`).
- `app/src/main/kotlin/ru/myfit/MainScreen.kt` (родитель): блок
  `if (overlays.trendsOpen) { MfOverlayScreen(onClose = ..., title =
  "Динамика") { TrendsScreen(...) } }` — копия блока `weightOpen`
  (`MainScreen.kt:783-784`); загрузка ряда — `LaunchedEffect(overlays.trendsOpen,
  trendsTab, trendRangeDays)` c `withContext(Dispatchers.IO)` и
  `runCatching` (паттерн `MainScreen.kt:221-238`).

### 5.2 Компоновка (UX §4.2, один экран <= 2 графиков)

```
MfOverlayScreen «Динамика»
 [Шаги] [Питание] [Сон] [Здоровье]        — TrendTabs (приватный, визуал
                                            чипа: 32 визуал / 48 хит, pill,
                                            selected secondaryContainer)
 [ 7 ] [ 30 ] [ 90 ] [ 365 ]              — MfRangeChips (общий на вкладки)
 MfChart hero, height = MfSize.ringD (168), glassCard md12
 легенда bodySmall текстом (C-5)
 итог окна titleMedium цифрами («в среднем 7 940 · цель достигнута 4 из 7»)
 [mini-карточка 96dp — только Питание (стековые % БЖУ) и Сон (доля
  глубокого+REM); на Шагах/Здоровье mini нет]
```

Вкладки (P0-графики): **Шаги** — BAR столбцы (в цели — PRIMARY, недобор —
DIM; не красный) + горизонталь цели 8000 + MA7 PRIMARY; **Питание** — BAR
факт ккал + ступенчатая линия нормы (`stepLine = true`, `norms_daily`
разрежен: линия только по дням с нормой) + MA7; **Сон** — STACKED_BAR стадий
+ линия суммарной длительности; **Здоровье** — hero LINE RHR + HRV: ОДИН
график с нормированными осями (каждая серия в своей scale, подписи Y — для
RHR; HRV-диапазон — текстом в легенде; UX-«или две мини-карточки» закрыто в
§10.1 дефолтом) + warn-маркеры `rhrWarnDays`; ниже — строка-плитка
«Вес ->» (открывает существующий `weightOpen`, `WeightScreen` не трогаем) и
числовые плитки %жира/VO2max (число + дельта за 90 дней, без графика).

### 5.3 Состояния (все строки русские, доктрина)

- загрузка: `LaunchedEffect` не завершился — «Загружаем данные…»
  (`MfText.bodyMedium`, onSurfaceVariant);
- пусто/мало: < 3 точек с значением в окне — hero не рисуется; «Данных пока
  мало — график появится после 3 дней записей» + подсказка источника
  («шаги появятся после синхронизации часов или телефона»);
- пустой экран целиком (всё пусто): глиф `MfGlyph.linechart` размера
  `MfIcon.heroEmpty` + «Динамика начнётся, как только появятся данные»;
- ошибка БД (`runCatching` провалился): плашка `bannerErrBg`/`bannerErrText`
  «Не удалось прочитать данные. Закройте экран и откройте снова.»;
- дыры: подпись «N дней без данных» (§3).

### 5.4 Ярлыки из Дневника (решение владельца «да»)

`feature/diary/DiaryScreen.kt` (минимальная врезка волны, колбэки по образцу
`onOpenWeight`):
- параметр `onOpenTrend: (Int) -> Unit = {}` (та же нумерация вкладок, что
  `trendsTab`);
- полоса «Б / Ж / У» (`DiaryScreen.kt:218-222`) — тапабельна целиком
  (хит `MfSize.chipHit` 48) -> `onOpenTrend(1)` (Питание);
- новый `StepsDayRow` сразу под `WeightDayRow` — прецедент-копия
  `WeightDayRow` (`DiaryScreen.kt:311-353`): `MfGlyph.steps`, заголовок
  «Шаги», подпись «N из 8 000» (NULL-день — «Данных за сегодня нет»), тап ->
  `onOpenTrend(0)`; значения поставляет MainScreen
  (`container.stepStateStore.dailySteps(todayKey)`).

### 5.5 Тап по дню v1

Тап/нажатие по hero-графику: ближайший бин по x (бинарный поиск в
`ChartGeometry.hitIndex`) -> вертикальная подсветка `outline` + `Text`-подпись
значения дня у верхней кромки; повторный тап в тот же бин снимает выбор.
Bottom-sheet дня с источником и переходом в Дневник — wave-2 (P1), контракт
колбэка `onDayTap` уже заморожен в §2.

---

## 6. Миграция WeightScreen (wave-2, parity-чеклист)

Старый `WeightChart` (приватный, `WeightScreen.kt:148-232`) заменяется на
`weightChartSpec(...) + MfChart`. Чек-лист «без визуальной регрессии»
(каждый пункт — тест/проверка приёмки):

| # | Инвариант старого | Обеспечивается |
|---|---|---|
| P-1 | масштаб min/max +/- 8 %, pad-floor 0.5 | `ChartYScale.of(..., minPad = 0.5)` (формула идентична WeightScreen:178-189, golden-тест §9) |
| P-2 | линия факта primary 2dp + точки r=3dp | `ChartSeries(style = PRIMARY, showDots = true)` |
| P-3 | EMA-7 stepsAccent 2dp пунктир [8f, 6f] | `dashed = true, style = STEPS_ACCENT`, паттерн штриха константа слоя |
| P-4 | горизонталь цели outline 2dp + подпись «цель» ТЕКСТОМ справа, доля из scale | `goalValue` + `ChartYScale.fraction` + `Text` поверх Box (те же coerce-границы отступа, что WeightScreen:228) |
| P-5 | базовая линия снизу outlineVariant `MfSize.divider` | слой сетки `ChartLayout` |
| P-6 | высота `MfSize.ringD` | параметр `height` по умолчанию |
| P-7 | чипы 30/90 | `MfRangeChips` 7/30/90/365; persisted диапазон веса — тот же ключ `mf_weight_range_days` + миграция 30 по умолчанию |
| P-8 | плато-баннер остаётся ЭКРАННЫМ (не графиком) | `series.plateau` — плашка `bannerWarnBg` в TrendsScreen/WeightScreen (C-2 charts-render) |
| P-9 | семантика `contentDescription = "График веса"` | `ChartSpec.semanticsLabel` |
| P-10 | пустое состояние текстом хозяина | `spec.emptyText` + ветка экрана |

Миграция не меняет сигнатуру `WeightScreen(...)` для MainScreen —
`WeightTrend.series/window` остаются поставщиком ряда.

---

## 7. PNG-рендер для отчётов — только контракт (реализация wave-2, НЕ сейчас)

Тот же трюк, что `PdfReportRenderer`: чистая геометрия общая, рисовальщик
сменный. Замораживаем интерфейсы, реализацию не пишем:

```kotlin
// ru.myfit.charts.ChartCanvas — единственная абстракция рисования (pure):
interface ChartCanvas {
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, widthPx: Float, colorArgb: Int, dash: FloatArray? = null)
    fun path(points: List<Pair<Float, Float>>, widthPx: Float, colorArgb: Int, dash: FloatArray? = null)
    fun filledRect(x: Float, y: Float, w: Float, h: Float, colorArgb: Int, cornerPx: Float = 0f)
    fun filledCircle(cx: Float, cy: Float, rPx: Float, colorArgb: Int)
    fun arc(cx: Float, cy: Float, rPx: Float, startDeg: Float, sweepDeg: Float, widthPx: Float, colorArgb: Int)
    fun hatchRect(x: Float, y: Float, w: Float, h: Float, colorArgb: Int)   // NULL-стадия/дыра
    fun text(s: String, x: Float, y: Float, sizePx: Float, colorArgb: Int)  // DrawScope: no-op
}

// ru.myfit.charts.render (Android, wave-2):
object ChartPng {
    /** Детерминированный рендер в произвольный android.graphics.Canvas
     *  (страница PdfDocument / Bitmap). Фон — palette.surface; текст —
     *  StaticLayout-путь PdfReportRenderer (кириллица). Фикс. размер
     *  отчёта: 1050x450 px. */
    fun renderToCanvas(spec: ChartSpec, canvas: android.graphics.Canvas, wPx: Int, hPx: Int, palette: ru.myfit.model.MyFitPalette)
    fun renderToPng(spec: ChartSpec, wPx: Int, hPx: Int, palette: ru.myfit.model.MyFitPalette): ByteArray  // для DOCX
}
```

Порядок подключения: после стабилизации MfChart в UI (волна 2+) и только как
потребитель `:core:reports`; REPORTS-DESIGN остаётся в силе — отчёт текстовый
+ ASCII-спарклайны, PNG-графики не встраиваются, пока владелец не запросит.

---

## 8. Волны и файлы-чек-лист (2 волны, дизъюнктивные файлы)

### Волна 1 — слой + читатель + экран (ядро host-тестируется)

| Файл | Задача | Объём |
|---|---|---|
| `core/charts/build.gradle.kts` | android-library по образцу `core/ui/build.gradle.kts`; deps: `:core:model` (MyFitPalette), compose bom/ui/foundation/material3; test: junit | S |
| `core/charts/src/main/AndroidManifest.xml` | пустой `<manifest/>`, namespace `ru.myfit.charts` | S |
| `.../charts/ChartSpec.kt` | модели §2 (ChartPoint nullable, SeriesStyle, ChartKind, ChartSeries, PointMarker, LegendEntry, ChartSpec) | S |
| `.../charts/ChartGoals.kt` | `STEP_GOAL = 8000` + коммент-ссылка на ReportCatalog.kt:125 (C-9) | S |
| `.../charts/ChartScale.kt` | `ChartYScale.of/fraction`, формула WeightScreen:178-189 | S |
| `.../charts/TrendMath.kt` | binByDay, ma7, weeklyAggregate (iso-неделя с понедельника), gapShare | M |
| `.../charts/ChartWarn.kt` | `rhrWarnDays` (медиана 30, +6, серия 3) | S |
| `.../charts/ChartGeometry.kt` | slotX/barRect/stackLayout/hitIndex (бинарный поиск) | M |
| `.../charts/ChartLayout.kt` | порядок слоёв: сетка -> дыры-риски -> бары/стек -> goal -> линии/MA7 -> маркеры; без Canvas-типов | M |
| `.../charts/ChartCanvas.kt` | интерфейс §7 | S |
| `.../charts/compose/ChartPalette.kt` | SeriesStyle -> Color из LocalMfPalette (роль-маппинг §2) | S |
| `.../charts/compose/DrawScopePainter.kt` | backend #1 поверх DrawScope | M |
| `.../charts/compose/MfChartState.kt` | selectedDay + Saver | S |
| `.../charts/compose/MfChart.kt` | композабл §2: layout remember, Canvas, pointerInput, подписи Text, highlight | L |
| `.../charts/compose/MfRangeChips.kt` | чипы 7/30/90/365 (обобщённый RangeChip) | S |
| `core/data/src/main/kotlin/ru/myfit/data/TrendRepository.kt` | §4 (stepsRange/nutritionRange/normTargetsRange) | M |
| `feature/settings/src/main/kotlin/ru/myfit/settings/TrendSpecs.kt` | чистые мапперы DTO -> ChartSpec по вкладкам + строки итогов («в среднем 7 940 · цель достигнута 4 из 7») | M |
| `feature/settings/src/main/kotlin/ru/myfit/settings/TrendsScreen.kt` | экран §5.2–5.3: TrendTabs, MfRangeChips, hero/mini, empty/loading/error по-русски, итог-строка, тап v1 | L |
| `core/charts/src/test/kotlin/ru/myfit/charts/*` | тесты §9 | L |
| `core/data/src/test/kotlin/ru/myfit/data/TrendRepositoryTest.kt` | sqlite-jdbc фикстуры, паттерн `SleepVitalsRepositoryTest.kt` | M |

Родителю для волны 1 (gradle/апповые файлы правит ТОЛЬКО родитель):
1. `core/charts/build.gradle.kts` — если волне запрещён gradle, строку пишет
   родитель; `settings.gradle.kts` уже содержит `include(":core:charts")` —
   проверено, менять нечего.
2. `app/build.gradle.kts` — `implementation(project(":core:charts"))` — S.
3. `feature/settings/build.gradle.kts` — `implementation(project(":core:charts"))`,
   `implementation(project(":core:data"))` — S.
4. `app/src/main/kotlin/ru/myfit/Overlays.kt` — `trendsOpen`/`trendsTab` +
   Saver-строки — S.
5. `app/src/main/kotlin/ru/myfit/AppContainer.kt` — `val trendRepository =
   TrendRepository(dataGateway)`; `stepStateStore` — добавить, если ещё нет
   (grep не показал) — S.
6. `app/src/main/kotlin/ru/myfit/MainScreen.kt` — загрузка ряда, блок
   оверлея, проводы `onOpenTrends`/`onOpenTrend`, todaySteps в Дневник — M.
7. `feature/settings/.../SettingsScreen.kt` — строка «Динамика» + параметр — S.
8. `feature/diary/.../DiaryScreen.kt` — тапабельная полоса Б/Ж/У +
   `StepsDayRow` + `onOpenTrend` — M.

Файлы детей не трогаются: `MyFitSchemaV01.kt`, `MyFitDb.kt`, `core/reports/**`
(включая `ReportCatalog.kt`, `NutritionCollector.kt`), `Huawei*`,
`HealthConnect*`, `KcalRing` (кроме строки тапаемости полосы макрос).

### Волна 2 — миграция веса + PNG + P1 (файлы не пересекаются с волной 1)

| Файл | Задача |
|---|---|
| `feature/settings/.../TrendSpecs.kt` (правки) + `WeightScreen.kt` (правки) | §6 parity: `weightChartSpec`, чипы 7/30/90/365, ключ SettingsKv |
| `core/charts/.../render/AndroidCanvasPainter.kt` | backend #2 (android.graphics, StaticLayout-текст) |
| `core/charts/.../render/ChartPng.kt` | §7 контракт -> реализация, фикс. 1050x450 |
| golden-тесты `renderToPng` | детерминизм PNG (байт-в-байт на фикстурах) |
| P1 по UX §6 (отдельные задачи): sheet дня, ghost-сравнение периодов, SpO2 min, стековые % БЖУ mini, аннотации-маркеры | — |

---

## 9. Тесты

Принцип: ядро (`charts` вне пакета `compose/` и `render/`) — чистые хост-JVM
тесты, ноль Android/Compose-импортов (проверяется структурно: тестовый файл
`PureApiTest.kt` прямыми вызовами публичных типов подтверждает, что они
загружаются без Android); Compose-рендер — тонкий слой, тестируется
косвенно (геометрия вынесена в `ChartGeometry`) и на приёмке живым прогоном.

Ядро `core/charts/src/test` (junit, без robolext):
- `TrendMathTest` — ma7: полное окно / с null-окнами / <3 значений -> null;
  weeklyAggregate: неделя с понедельника, частичные недели, полностью пустая
  неделя -> null, 365-дневная фикстура (размеры); binByDay: плотность, дыры,
  граница года; gapShare: 0 / >0.2.
- `ChartScaleTest` — parity-золото: таблица (min,max,goal) ->
  (scale.min, scale.max, fraction) против дословной формулы
  WeightScreen:178-189; pad-floor 0.5 vs 0.0; одиночная точка (нулевой
  размах); fraction(goal) вне данных.
- `ChartWarnTest` — rhrWarnDays: нет ложных при медиане без выброса;
  серия из 3 подряд -> маркер на третьем; 2 подряд -> нет; пропуски NULL не
  прерывают/не продлевают серию (фиксируется: не продлевают).
- `ChartGeometryTest` — hitIndex: 1000 точек, границы бинов, тап за краями;
  bar/stack-раскладка: слоты без значений не сдвигают соседей; 365 недель.
- `PureApiTest` — ChartPoint.value nullable; SeriesStyle исчерпывающ
  (when-полнота компилятора).

`core/data/src/test/.../TrendRepositoryTest.kt` — sqlite-jdbc фикстуры
(паттерн `SleepVitalsRepositoryTest.kt`): шаги — отсутствие строки vs 0;
питание — soft-delete исключён, дыра != 0-день; нормы — частичные дни.

`feature/settings/src/test/.../TrendSpecsTest.kt` — мапперы DTO -> ChartSpec:
столбец-в-цели/недобор, ступенчатая норма, стек-порядок стадий, NULL-стадия
-> штриховка-флаг, итоговые строки (русские форматы с запятой).

Волна 2: golden-PNG `renderToPng` (фикстура-байты в `tests/golden`),
parity-скриншот веса «старый/новый рядом» на приёмке.

---

## 10. Открытые вопросы (каждый с дефолтом — дефолт действует)

1. **RHR/HRV: две оси в одном hero vs две мини-карточки.** Дефолт: ОДИН hero,
   каждая серия в собственной нормировке, подписи Y — RHR, диапазон HRV —
   текстом в легенде. Пересмотр — если владелец скажет «не считывается».
2. **Ключ persisted-диапазона в SettingsKv.** Дефолт: `"trend_range_days"`
   (Int, по умолчанию 30) — один ключ на экран «Динамика»; вес wave-2
   сохраняет существующий `"mf_weight_range_days"` (не мигрируется —
   значение 30/90 остаётся валидным чипом).
3. **Сходимость цели шагов в одну константу.** Дефолт: две константы живут
   (`charts.ChartGoals.STEP_GOAL` и замороженный
   `ReportCatalog.DEFAULT_STEP_GOAL`, обе 8000); сводить через правку
   `:core:reports` нельзя (модуль детей) — при owner-решении о персональной
   цели ключ заводится в SettingsKv и `ChartGoals` становится fallback'ом.

---

Конец документа. Секции: 0–10 (11 разделов). Символов CJK: ноль.
