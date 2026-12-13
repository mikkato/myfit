# Слой отрисовки графиков для myfit: свой Canvas-слой vs библиотеки

Дата: 2026-12-13. Статус: исследование завершено, вердикт ниже.
Факты о версиях/размерах проверены живыми запросами к repo1.maven.org (POM/module-метаданные,
Content-Length AAR) и поиском Maven Central 2026-12-13; где проверка невозможна — помечено.

## 0. Рамка задачи

Новый универсальный граф-модуль: линии, столбцы, стековые столбцы (БЖУ), кольцевой прогресс,
области-диапазоны цели, точки-маркеры, разреженные данные/пустые состояния, тап по дню /
ховер-подсветка. Объём: десятки месяцев истории, ≤ ~1000 точек на ряд (для Compose-Canvas —
тривиально; один Path из 1000 сегментов рисуется на CPU за доли кадра, при необходимости —
даунсэмплинг по окну).

Жёсткие ограничения владельца:
- офлайн, Huawei HarmonyOS без GMS → никаких транзитивных зависимостей от Play Services;
- минимальный APK (pagefile 1455 МБ — тяжелые либы опасны уже на этапе сборки);
- авторский дизайн: токены Mf*, палитра `LocalMfPalette` (Int-цвета), Material-иконки запрещены;
- прецедент: график веса рисован вручную на `Canvas` в `feature/settings/WeightScreen.kt`
  (чипы 30/90, линия факта 2dp, EMA-пунктир, горизонталь цели, плато-баннер, сетка, подписи
  текстом поверх холста — холст текст не рисует);
- PNG-экспорт: график должен детерминированно отдаваться в PDF (`PdfAndroidRenderer` через
  `android.graphics.pdf.PdfDocument` + `android.graphics.Canvas`) и в DOCX как PNG.

## 1. Кандидаты: проверенные факты

### (a) Свой тонкий слой на androidx.compose.foundation.Canvas
- Нулевая новая зависимость (Compose уже в апке). ~2–4 тыс. строк своего кода.
- Полный контроль стиля: цвета прямо из `LocalMfPalette` (Int → `Color(...)`), толщины/радиусы
  из Mf-токенов — как в WeightScreen.
- Ровно тот же чистый код геометрии/раскладки можно прогонять через `android.graphics.Paint`
  в PdfDocument/Bitmap-пути отчётов — детерминированный PNG без Compose-рантайма.

### (b) Vico (com.patrykandpatrick.vico) — проверено 2026-12-13
- Актуальная версия: **3.4.0** (Maven Central, mvnrepository: релиз 2026-11-29; latest-metadata
  `compose` = 3.4.0-next.2). Активно развивается, Apache-2.0, ~3k+ звёзд, самый зрелый из Compose-чартов.
- Артефакт `compose-vs` в 3.x **исчез** — Vico 3 переписан в KMP; для Android это
  `compose-android` (или просто `compose`). Старый View-слой `core` застыл на 2.5.2 (легаси-ветка).
- Зависимости `compose-android:3.4.0` (проверено по Gradle Module Metadata): androidx.annotation,
  org.jetbrains.compose.{foundation,runtime,ui}:1.12.2, kotlinx-coroutines-core, kotlin-stdlib 2.4.21.
  **Play Services — нет** ✅. Но: тянет JetBrains-Compose BOM-линейку (1.12.2) и kotlin-stdlib 2.4.21 —
  риск версионных съездов с собственным compose-BOM проекта; `compose-m3`-обёртка тянет
  org.jetbrains.compose.material3:material3:1.9.0 (поверх androidx material3 проекта — лишний дубль-слой).
- Размер: `compose-android-3.4.0.aar` = **1 109 431 Б (~1.06 МБcompressed, ~2–3 МБ dex/распакованный)**.
- API: CartesianChartHost + ChartModelProducer + measure/guideline/incrementality — мощно, но
  «чужая вселенная»: оси/сетка/тултипы кастомизируются через их Measurer/Guideline-интерфейсы,
  авторский стиль Mf* придётся подпихивать в их расшиertions; кольцевого прогресса и стеков БЖУ
  «как в дизайне» из коробки нет (есть pie/ring, но вид под ТЗ всё равно пилить своим `ChartRenderer`).
- PNG в PdfDocument: Vico 3 умеет рисовать в произвольный `DrawScope` (Compose-рендерер), но
  «offscreen в PdfDocument.Canvas» — это городить Composition-в-Bitmap; не natивно.
- Интерактив (скролл/зум/выделение) — есть из коробки (это главный плюс библиотеки).

### (c1) ComposeCharts (ehsannarmani/bytebeats) — проверено
- `io.github.ehsannarmani:compose-charts` **1.0.0** (2026-07-21), Apache-2.0, KMP.
  AAR-android = **396 636 Б (~387 КБ)**. Один мейнтейнер, личный GitHub-namespace, доков мало,
  до 1.0 три года жил на 0.x. Интерактив-выборки/тапа слабые, стиль — свои дефолты.
- Прежний bytebeats/compose-charts 0.2.1 — заброшен (Compose 1.6.7/Kotlin 1.9.24).

### (c2) MikePhilChart / MPAndroidChart — отклонён без глубокой проверки
- AndroidView-обёртка над View-миром: свой lifecycle, свои темы, тяжёлый (~1 МБ+), рисует своим
  Canvas-кодом вне Compose-декларативщины; PNG-экспорт — через захват View. Матча с Mf*-токенами
  нет. Противоречит «минимальный APK» и «обозримость роем».

### (c3) Parkball — отклонён
- Не найден на Maven Central (в кэше `~/.gradle/caches/modules-2/files-2.1` ни vico, ни chart-*
  нет). По задокументированным знаниям: публиковался через JitPack, давно не развивается,
  минимальное сообщество. Риск заброшенности максимальный. *(не проверено живьём — статус помечен)*.

## 2. Таблица сравнения

| Критерий | (a) свой Canvas | (b) Vico 3.4.0 | (c1) ComposeCharts 1.0.0 | (c2) MPAndroidChart | (d) гибрид |
|---|---|---|---|---|---|
| Лицензия | — | Apache-2.0 | Apache-2.0 | Apache-2.0 | — |
| Прирост APK | 0 Б (свой код ~50–80 КБ dex) | ~1.1 МБ AAR + stdlib 2.4.21/BOM-съезд | ~387 КБ AAR | ~1 МБ+ + View-мир | 0 Б |
| Play Services / GMS | нет ✅ | нет ✅ (проверено по POM) | нет | нет | нет ✅ |
| Офлайн/Huawei | ✅ | ✅ | ✅ | ✅ | ✅ |
| Авторский стиль Mf* | 100% | через их расширения, трение | ограниченно | почти нет | 100% |
| Типы: линия/столбец/стек/кольцо/область/маркеры | всё самим (~2–4k строк) | линия/столбец/свеча из коробки; кольцо/стек БЖУ — свой renderer | линия/столбец/пончик; тап-выбор слабый | много, но View-стиль | всё самим, по одному разу |
| Интерактив (тап/скролл/pinch) | самим (pointerInput, ~1–2 дня на тип) | **лучший из коробки** | базовый | хороший, View | самим |
| PNG в PDF/DOCX (PdfDocument.Canvas) | natивно (общая геометрия + android.graphics) | нет (Composition-в-Bitmap — извращение) | нет | через захват View | **нативная цель** |
| Риск заброшенности | 0 | низкий (активен, 3.4.0 ноя-2026) | средний (1 мейнтейнер) | высокий | 0 |
| Обозримость роем | **свой код, дети правят** | чужая API-вселенная | чужая, доки тонкие | чужая + View | свой код |
| Производительность 1000 точек | ✅ (с remember/graphicsLayer) | ✅ | ✅ | ✅ | ✅ |

## 3. ВЕРДИКТ: (a)+(d) — собственный тонкий слой с backend-абстракцией, без библиотек

Обоснование (по весу критериев владельца):
1. **APK и сборочная память** — единственные кандидаты с нулевым приростом — свой слой. Vico даёт
   ~1.1 МБ AAR плюс версионные съезды (kotlin-stdlib 2.4.21, JetBrains-Compose 1.12.2 против
   нашего compose-BOM) — на машине с pagefile 1455 МБ этот риск оплачивается каждой сборкой.
2. **PNG-экспорт в PDF/DOCX — жёсткое требование**, и оно решающее: у библиотек Compose-рендер
   привязан к Composition, детерминированный оффскрин-рендер в `PdfDocument.Canvas`/Bitmap —
   это обходной путь. У своего слоя «общая математика + два рисовальщика» — прямой путь
   (ровно как `PdfReportRenderer` уже разделил чистую JVM-пагинацию и Android-отрисовку —
   прецедент архитектуры в этом же репо).
3. **Авторский стиль** — Vico/ComposeCharts кастомизируются «в их рамках»; Mf*-палитра/токены
   ложатся на свой холст без трения (WeightScreen уже это доказал).
4. **Обозримость роем** — свой код ≈ 3–4 тыс. строк, читаются за присед; чужую библиотеку дети
   не видят и не починят.
5. Интерактив из коробки у Vico — единственный реальный перевес библиотеки, но тап-по-дню/ховер
   на 1000 точках — `pointerInput` + бинарный поиск по x, это сотни строк, не тысячи. Pinch-зум
   откладываем до реальной потребности (окна 30/90/365 чипами, как в WeightScreen, дешевле зума).
6. Vico остаётся «планом Б»: лицензия чистая, проект активен — если интерактив-требования
   вырастут (свободный скролл+пинч по 3 годам), миграция возможна без правовых рисков.

Complementary-решение: **WeightScreen не переписываем силовым образом** — мигрируем на MfChart
отдельным задачным шагом, когда модуль догонит его функциональность (чек-лист parity: чипы
30/90, EMA-пунктир, goal-горизонталь с текстовой подписью, плато-баннер остаётся экранным).

## 4. Архитектура модуля: новый Gradle-модуль `core/charts`

`core/ui` — про токены/тексты/оверлеи; тяжёлая геометрия графиков туда не просится.
Модуль `:core:charts` (чистый Kotlin без Android-зависимостей, кроме опционального android-sourceSet
для PNG-бэкенда — по образцу разделения PdfReportRenderer/PdfAndroidRenderer):

```
core/charts/
  src/main/kotlin/ru/myfit/charts/
    ChartSpec.kt          # модель данных (чистый Kotlin, сериализуем, тестируем на JVM)
    ChartScale.kt         # оси: min/max±pad(8%), тики, «русские» подписи (§ fmtKg-манера)
    ChartGeometry.kt      # ЧИСТАЯ математика: точки→пиксели, попадание тапа→индекс, стек-раскладка
    ChartLayout.kt        # сетка, области-диапазоны, порядок слоёв; никаких Canvas-типов
    render/DrawScopePainter.kt   # backend #1: DrawScope (Compose) — линии/столбцы/дуги/маркеры
    render/AndroidCanvasPainter.kt # backend #2: android.graphics.Canvas — PNG в PDF/DOCX (тот же ChartLayout)
    MfChart.kt            # @Composable MfChart(spec, state, ...) = remember{layout}+Canvas+pointerInput
    MfChartState.kt       # selectedDay, highlight, (позже) viewport
    PngRenderer.kt        # spec→Bitmap/PdfDocument-страница на фикс. размере (детерминированно)
```

Ключевой трюк: рисующий код пишется под минимальный интерфейс `Painter`
(`line/dashLine/path/rect/arc/circle/text-заглушка`), две реализации — `DrawScopePainter`
и `AndroidCanvasPainter`. PNG для отчётов рендерится в `Bitmap`/`PdfDocument` на фиксированном
размере (например 1050×450 px, фон/толщины из токенов) — та же детерминированная картинка,
что и на экране; тесты-золотые файлы — на хосте (Robotium-не нужен: AndroidCanvasPainter
тестируется unit-тестами на Paint-вызовах или baseline-скриншотами на приборе).

## 5. Эскиз public API

```kotlin
// ===== модель (чистый Kotlin, без Compose) =====
data class ChartSpec(
    val kind: ChartKind,                      // LINE, BAR, STACKED_BAR, RING, ...
    val series: List<ChartSeries>,
    val x: AxisSpec = AxisSpec.Time,          // подписи по дням/неделям/месяцам
    val y: AxisSpec = AxisSpec.Auto,          // min/max±8% pad, как WeightScreen
    val bands: List<TargetBand> = emptyList(),// область-диапазон цели (from/to/colorKey)
    val markers: List<PointMarker> = emptyList(),
    val emptyMessage: String? = null,         // «Замеров пока нет…» — пустое состояние
    val density: DensityPreset = DensityPreset.Compact, // высоты/толщины из Mf-токенов
)

data class ChartSeries(
    val id: String,
    val points: List<ChartPoint>,             // (day: LocalDate, value: Double, sparse ok)
    val styleKey: StyleKey,                   // PRIMARY/STEPS_ACCENT/OUTLINE/… → LocalMfPalette
    val dashed: Boolean = false,              // EMA-пунктир
    val showDots: Boolean = false,
    val stack: String? = null,                // ключ группы для STACKED_BAR (БЖУ)
)

enum class ChartKind { LINE, BAR, STACKED_BAR, RING }
data class TargetBand(val from: Double, val to: Double, val styleKey: StyleKey)
data class PointMarker(val day: LocalDate, val value: Double, val label: String?)

// ===== рантайм-состояние =====
class MfChartState { var selectedDay: LocalDate?; var highlightFraction: Float?; ... }
@Composable fun rememberMfChartState(): MfChartState

// ===== композабл =====
@Composable
fun MfChart(
    spec: ChartSpec,
    modifier: Modifier = Modifier,
    state: MfChartState = rememberMfChartState(),
    onDayTap: ((LocalDate) -> Unit)? = null,   // хит = ближайшая точка (бин.поиск по x)
    height: Dp = MfSize.ringD,
) {
    // colors помпаются из LocalMfPalette; геометрия remember(spec);
    // рисование — DrawScopePainter поверх ChartLayout; текст подписей — Text поверх Box
    // (холст текст не рисует — доктрина WeightScreen), ховер-подсветка — вертикальный штрих.
}

// ===== экспорт для отчётов (тот же ChartLayout, другой backend) =====
object ChartPng {
    fun renderToCanvas(spec: ChartSpec, canvas: android.graphics.Canvas, wPx: Int, hPx: Int)
    fun renderToPng(spec: ChartSpec, wPx: Int, hPx: Int): ByteArray // PNG bytes для DOCX
}
```

Пустое состояние и плато-баннер остаются на экране-владельце (как сейчас), MfChart рисует
только холст — тот же контракт чистоты, что у WeightScreen (series поставляет вызывающий).

## 6. Риски и mitigation
- Объём своей кода (3–4k строк) → режем скоуп: v1 = LINE/BAR/STACKED_BAR/RING + bands + tap;
  pinch-zoom и свободный скролл — нет (окна чипами), пока не запрошено.
- Расползание стиля с WeightScreen → parity-тест «тот же график двумя путями» при миграции.
- Тесты: ChartGeometry/ChartScale — чистые JVM-тесты (тысячи точек, даунсэмплинг, hit-test);
  рендер — золотые PNG по `renderToPng` (детерминизм бэкенда #2 = и есть гарантия PNG-отчётов).

## Источники
- repo1.maven.org: vico `compose`/`compose-m3`/`compose-android` 3.4.0 POM+module (зависимости),
  Content-Length AAR; `core` metadata = 2.5.2; ehsannarmani compose-charts 1.0.0 metadata+AAR size.
- mvnrepository / central.sonatype: даты релизов (vico 3.4.0 — 2026-11-29; compose-charts 1.0.0 — 2026-07-21).
- Код репо: feature/settings/WeightScreen.kt, core/reports/render/PdfReportRenderer.kt,
  gradle/libs.versions.toml (чарт-библиотек нет), ~/.gradle/caches (чарт-библиотек нет).
- Parkball: живьём не проверялся (Maven Central отсутствует) — вывод по документированным знаниям.
