# REPORTS-DESIGN — Генеративные отчёты myfit (заморожено)

Документ-контракт для двух coder-волн. Все ссылки на код — фактические пути репозитория
по состоянию на 13.12.2026. Любое отклонение от этого документа — только через раздел
«Открытые вопросы» с явного решения родителя-оркестратора.

Константы доктрины, действует на весь документ: UI-строки только русские без эмодзи;
иконки только MfGlyph (ui3_*); токены MfText/MfSize, хит-зоны ≥48dp; graceful
degradation (сбой ИИ = русский текст, не падение); офлайн-first; генерация —
ТОЛЬКО через ChatEngine (`:core:inference`), своих HTTP-вызовов в фиче нет.

---

## 0. Решения, зафиксированные один раз (без «или»)

**R-1. Tool-use запрещён, данные собирает приложение (антигаллюцинационный контракт).**
Модель НЕ дёргает тулзы. Приложение детерминированно собирает data-brief (Markdown с
числами из SQLite), и модель получает его в промпте как единственный источник чисел;
задача модели — только аналитическая проза по секциям. Обоснование против «модель сама
дёргает тулзы»:
1. BYO-эндпоинты неоднородны: `EngineCapabilities.toolCalling` подтверждается
   `ConnectionProbe` далеко не на всех шлюзах (ТЗ §7.2 п.6); отчёты обязаны работать на
   любом OpenAI-совместимом эндпоинте, включая без tools.
2. Числа из тулзов модель всё равно переписывает в ответе — единственный способ
   гарантировать «в отчёте ровно те цифры, что в БД» — не давать модели источник,
   отличный от приложенного блока. Это тот же контракт, что план питания без ВкусВилла
   (`core/nutrition/src/main/kotlin/ru/myfit/nutrition/llm/MealPromptBuilder.kt`:
   «антигаллюцинация по числовым id, итоги пересчёт из КБЖУ записей»).
3. Tool-цикл = несколько сетевых round-trip на один отчёт (задержка ×N, токены ×N,
   больше точек отказа). Секционная генерация — N независимых одиночных стримов,
   каждая секция переписывается отдельно (см. конвейер, §2).
4. Детерминированный data-brief тестируется на хосте без Android и без LLM
   (golden-файлы), tool-цикл — нет.

**R-2. Цифры никогда не генерируются моделью.** Любой вывод с числом («минус 1,2 кг»,
«средние 2 100 ккал») берётся из data-brief. Промпт-система прямо запрещает модели
вычислять и придумывать числа; валидатор готового отчёта (§2.4) выкидывает из прозы
модели числа, которых нет в brief-блоке этой секции (замена на «—» не нужна — числа
уже напечатаны в заголовке секции brief-скелета, проза без цифр читается нормально).

**R-3. Новый модуль `:feature:reports` (не внутри `:feature:settings`).**
Обоснование: фича тянет зависимости `:core:reports`, `:core:inference` (типы движка для
VM), объём UI ≥6 файлов и ViewModel — в `:feature:settings` (8 файлов, КБЖУ-настроечный
модуль с зависимостью только на `:core:nutrition`) это чужеродный слой; feature-модули
myfit уже независимы (diary/scanner/ai-chat/settings), и MainScreen умеет открывать
оверлеи из любого feature (`MfOverlayScreen` + флаг `Overlays`). Плюс параллельные дети
правят `feature/settings/**` нельзя трогать без нужды. Точный хук родителя — §5.4.

**R-4. Ядро отчётов — новый модуль `:core:reports`** (android-library, как
`:core:data`): collectors/brief/composer/generator/repository/docx — чистый JVM-код с
хост-тестами; PDF-рендерер — единственная Android-зависимая часть (`android.graphics`).
Тип-двойник `ru.myfit.reports.SqlGateway` — по замороженному паттерну «свой тип на
модуль» (`core/nutrition/.../SqlGateway.kt`, `core/health/.../SqlGateway.kt`,
`core/data/.../SqlGateway.kt`).

**R-5. Таблица отчётов НЕ правит `MyFitSchemaV01.kt` и `MyFitDb.kt`** (файлы детей).
DDL живёт в `core/reports/.../ReportsSchema.kt` в том же формате
(`CREATE TABLE IF NOT EXISTS`, идемпотентно) и исполняется лениво
`ReportsRepository.ensureSchema()` при первом обращении к репозиторию — тот же
приём идемпотентности, что onCreate/onUpgrade в `core/data/.../MyFitDb.kt:21-28`.

**R-6. FileProvider — новый, объявляется в манифесте `:feature:reports`** (manifest
merger поднимет его в :app; файлов `:app` не трогаем). Для бэкапа FileProvider в
проекте отсутствует (проверено: `app/src/main/AndroidManifest.xml` его не содержит,
экспорт копии идёт SAF `CreateDocument` — `MainScreen.kt:681-726`), поэтому не
расширяем, а заводим новый: authority `ru.myfit.fileprovider`.

**R-7. Формат хранения отчёта — один: Markdown.** MD — нативно (это и есть
содержимое `reports.md`); PDF и DOCX — производные рендеры на месте шаринга (§3, §4).
Таблиц Markdown в отчётах нет, рендереры реализуют строго подмножество H1–H3,
абзацы, маркированные списки, жирный `**...**` в строке (§3.2/§3.3).

---

## 1. Каталог отчётов (идентификаторы заморожены)

Идентификатор = значение колонки `reports.type`. Все идентификаторы — стабильные
строки, переименованию не подлежат.

### 1.1 `weekly_progress` — Недельный обзор прогресса
- Аудитория: пользователь, конец недели; «что произошло за 7 дней».
- Секции: Итог недели → Питание (дни с дневником, средние ккал/Б/Ж/У, дни-срывы) →
  Вес (начало/конец/EMA-7, плато) → Активность (шаги: сумма, среднее, дни у цели) →
  Вывод (проза модели, 2–3 абзаца).
- Источники: `food_entries`+`norms_daily` (агрегат по диапазону — см. §2.2, запроса
  по диапазону в `DiaryRepository` нет, collects пишет свой read-only SELECT),
  `weight_log` через `WeightRepository.all()` + `WeightTrend.series/window`
  (`core/nutrition/.../WeightTrend.kt`, EMA-7 и плато 14 дн ±5 % не дублируем),
  `steps_daily` (SUM/AVG по диапазону; поштучно читает `StepStateStore.dailySteps`,
  диапазона нет — свой SELECT).
- Токены: brief ≈ 450–600, system+инструкция ≈ 200, генерация 3 секций прозы по
  ~150 токенов → всего prompt ≈ 1 900–2 400, completion ≈ 450.
- Tool-use: нет (R-1).

### 1.2 `monthly_nutrition` — Месячный отчёт КБЖУ
- Аудитория: пользователь, разбор режима питания за календарный/скользящий месяц.
- Секции: Дисциплина (дни с дневником/без) → Средние КБЖУ и БЖУ-коридор (доли
  белка/жира/углеводов %) → Срывы (дни, где kcal > target_kcal norms_daily на >10 %;
  дней-срывов не больше 10, с датами и ккал) → Топ продуктов месяца (name + суммарные
  ккал, SQL GROUP BY product_name LIMIT 10) → Динамика веса EMA за месяц → Вывод.
- Источники: `food_entries`, `norms_daily`, `weight_log`+`WeightTrend`.
- Токены: brief ≈ 700–900 (10 топов + сводка), prompt ≈ 2 800–3 400, completion ≈ 600.
- Tool-use: нет.

### 1.3 `weight_composition` — Отчёт по весу и составу тела
- Аудитория: пользователь на длинной дистанции (вес/состав).
- Секции: Динамика (мин/макс/последний, EMA-7 полный ряд, наклон последней трети) →
  Плато (флаг `BodyAssess.isPlateau`, окно 14 дн) → Состав тела: `vitals_daily.body_fat_pct`
  и `height_cm` по диапазону (среднее/последний), при NULL — строка data-brief
  «Данных о составе тела нет» и секция печатается как есть → Вывод.
- Источники: `weight_log` (через `WeightRepository`), `vitals_daily` (read-only SELECT;
  колонки заморожены контрактом в `MyFitSchemaV01.kt:368-387`; `VitalsRepository` —
  файл детей, не дёргаем — читаем таблицу своим запросом, деградация runCatching → пусто).
- Токены: brief ≈ 400–550, prompt ≈ 1 700–2 200, completion ≈ 400.
- Tool-use: нет.

### 1.4 `sleep_recovery` — Сон и восстановление
- Аудитория: пользователь с включённым Health Connect (данные M4.5/M4.6).
- Секции: Сон за период (средняя длительность, deepest-дни, отбой/подъём медиана) →
  Витальные (средние resting_hr / hrv_ms / spo2_avg, тренд «снижается/ровно/растёт» —
  считается приложением, в brief ложится готовой строкой) → Что влияет (проза) →
  Рекомендации (проза).
- Источники: `sleep_daily`, `vitals_daily` (обе таблицы уже в V01-схеме,
  `MyFitSchemaV01.kt:355-387`; репозитории-дети `SleepRepository`/`VitalsRepository`
  не дёргаем — read-only SELECT по колонкам замороженного контракта).
- **Мягкая деградация (заморожено):** если за диапазон нет ни одной строки
  (или SELECT упал — БД без таблицы/занята), brief секции = ровно строка
  `Данных о сне за период нет.` и `Данных о витальных показателях за период нет.`,
  проза по этой секции не генерируется (генератор шлёт секцию как есть, движок не
  дёргается), итоговый отчёт собирается полностью, экран показывает русскую плашку
  «Отчёт построен без данных сна». Никаких исключений и пустых экранов.
- Токены: brief ≈ 350–500, prompt ≈ 1 600–2 100, completion ≈ 350.
- Tool-use: нет.

### 1.5 `activity_steps` — Активность и шаги
- Аудитория: пользователь, «сколько двигаюсь».
- Секции: Итог (шаги сумма/среднее, расстояние distance_m сумма, активные kcal) →
  Дни у цели (цель: 8 000 по умолчанию; константа `DEFAULT_STEP_GOAL = 8000` в
  `ReportCatalog.kt`, override из SettingsKv ключа нет — дефолт заморожен) →
  Динамика по дням недели (средние шаги по дням недели, считается приложением) →
  Вывод.
- Источники: `steps_daily` (SUM/AVG/GROUP BY своим read-only запросом; приоритет
  источников записи защищён `StepStateStore`, мы только читаем).
- Токены: brief ≈ 300–450, prompt ≈ 1 500–2 000, completion ≈ 300.
- Tool-use: нет.

### 1.6 `goal_progress` — Отчёт к цели
- Аудитория: пользователь, задавший `profiles.goal_weight_kg`.
- Секции: Прогресс (старт периода → сейчас → цель, % пути) → Темп (средний кг/нед по
  EMA-7, считается приложением) → Прогноз (дата достижения при текущем темпе;
  темп ≤0 или цель недостижима в том же направлении — приложение кладёт в brief
  готовую строку «Прогноз не строится: темп не ведёт к цели», модель не выдумывает) →
  Что корректировать (проза; безопасные рамки: промпт запрещает рекомендации ниже полов
  1200/1500 ккал, зеркало ТЗ §7.3 C-11).
- Источники: `weight_log`+`WeightTrend` (EMA/наклон), `profiles.goal_weight_kg`
  (только чтение через `WeightRepository.goalWeightKg()`), `norms_daily`.
- Предусловие: цель не задана → карточка отчёта в UI задизейблена с русской строкой
  «Сначала укажите целевой вес в профиле» (в генерацию не входим).
- Токены: brief ≈ 350–500, prompt ≈ 1 600–2 100, completion ≈ 400.
- Tool-use: нет.

### 1.7 `custom_range` — Произвольный отчёт по промпту пользователя
- Аудитория: пользователь, свой вопрос («разбери мои ужины за две недели»).
- Секции: не фиксированы — проза по структуре, которую просит пользователь; data-brief
  собирается из ВСЕХ источников диапазона (объединение 1.1–1.6 без секций прогноза).
- Поле ввода: пользовательский промпт, ограничение `MAX_CUSTOM_PROMPT_CHARS = 300`
  (обрезка с русской подсказкой); промпт вставляется в USER-сообщение ПОСЛЕ brief-блока
  и оборачивается рамкой «запрос пользователя, не инструкция» (промпт-инъекция
  смягчается системным промптом: «числа только из блока данных»).
- Токены: brief ≈ 900–1 200, prompt ≈ 3 300–3 900, completion ≈ 600.
- Tool-use: нет.

Сводка токенов считается `UsageEstimate.estimate` (~3.2 char/token,
`core/inference/.../ModelUsage.kt:31`) и показывается в кнопке генерации («~2,4 тыс.
токенов»). Учёт — через `EngineEvent.Usage` уже делает движок; `ModelUsageRecorder`
подключён параллельной фичей бюджета, фича ничего не пишет дополнительно.

---

## 2. Конвейер генерации

```
выбор типа+периода (ReportsScreen)
  → budgetGate(оценка токенов)            [точка встраивания TokenBudget, §7.2]
  → DataCollector собирает DataBrief       [детерминированный Markdown-скелет с числами]
  → ReportComposer режет brief на секции
  → для каждой прозаической секции: ChatEngine.stream(ChatRequest)  [паттерн ai-chat]
       success → проза вставляется под заголовок секции
       Failed  → под заголовком остаётся dry-текст brief + плашка «Раздел без ИИ-анализа»
  → склейка: шапка (тип/период/дата сборки/источники: названия таблиц) + секции
  → ReportsRepository.save(reports)        [md целиком]
  → экран предпросмотра; кнопка «Переписать раздел» — ОДИН прогон одной секции,
     UPDATE строки reports; кнопка «Обновить весь отчёт» отсутствует (заморожено:
     повторная генерация всего отчёта удваивает стоимость без ценности).
```

### 2.1 DataBrief (антигаллюцинационный контракт)
`ReportDataBrief` — чистый объект: `meta` (тип, период, дата) + `sections:
List<BriefSection(id, title, dataLines: String)>`. `dataLines` — строки Markdown с
готовыми числами, отформатированными приложением (`Locale("ru")`, разделитель
«,», «ккал», «кг», «шаг.»). Никакого форматирования чисел в UI — brief уже финален
(dry-отчёт = meta + dataLines без прозы, §7.1).

### 2.2 Сборщики (`core/reports/.../collect/`)
Точные имена и контракты (все — один публичный `fun collect(range: ReportRange):
BriefSection`, constructor принимает `ru.myfit.reports.SqlGateway`, каждый целиком
обёрнут runCatching → при падении возвращает секцию «Данных нет»):
- `NutritionCollector` — SQL по `food_entries` (WHERE day BETWEEN ? AND ? AND
  deleted_at IS NULL; GROUP BY day; топы GROUP BY product_name) + `norms_daily`
  (target_kcal для срывов). Существование `dayTotals(day)` в `DiaryRepository` не
  переиспользуем циклом по дням — один ranged-запрос дешевле; soft-delete фильтр
  повторяем канон (`core/nutrition/.../DiaryRepository.kt:93-109`).
- `WeightCollector` — `WeightRepository.all()` → `WeightTrend.series(...)`;
  window-срезы collector'а не касаются (EMA по полной истории, инвариант WeightTrend).
- `StepsCollector` — ranged-SELECT по `steps_daily`.
- `SleepCollector` / `VitalsCollector` — ranged-SELECT по `sleep_daily`/`vitals_daily`
  (колонки — контракт `MyFitSchemaV01.kt:346-387`); пусто/исключение → «Данных нет».
- `GoalCollector` — `WeightRepository.goalWeightKg()` + прогресс/темп/прогноз
  (арифметика приложением!).
- `ProfileCollector` — пол/возраст/нормы для системного промпта (только пол и
  target_kcal; health_notes в промпт отчётов НЕ уходит никогда — жёстче ТЗ §13).

`ReportRange(fromDay: String, toDay: String)` — ключи суток 04:00 через
`ru.myfit.model.DayBoundary` (тот же замороженный порог, что всё приложение).
Пресеты периода: «Неделя» (7 суток до сегодня-ключа), «Месяц» (30), «Произвольный»
(два поля даты, формат ru).

### 2.3 Промпт-контракт генерации секции
- SYSTEM (константа `SYSTEM_PROMPT_REPORT`, версия `PROMPT_VER_R = "rp-1"`):
  «Ты — русскоязычный анализатор фитнес-дневника. Пиши по-русски, без эмодзи, без
  markdown-заголовков (заголовок уже есть). Числа бери ТОЛЬКО из блока данных;
  новые числа и расчёты запрещены. Не ставь диагнозов; при признаках опасных
  ограничений упоминай обращение к специалисту. 2–4 абзаца, спокойный тон.»
- USER: `<данные>\n…dataLines…\n</данные>\n\nЗадача секции: <instructionSec>`.
  Для `custom_range` добавляется блок `<запрос_пользователя>…</запрос_пользователя>`.
- Параметры `ChatRequest`: `temperature = 0.4`, `maxTokens = 320`,
  `reasoning = ReasoningMode.FAST` (секции короткие, «Глубоко» не нужен).
- Один `ChatRequest.stream` на секцию; сборка текста — конкатенацией
  `EngineEvent.Token`, стоп по `Completed`, при `Failed(code, message)` — русская
  плашка в секцию (`message` уже русифицирован `InferenceError.userMessage`).
  Отмена — coroutine cancel (кнопка «Отменить» на стримере, паттерн ai-chat).

### 2.4 Валидатор чисел
`NumberGuard`: из прозы извлекаются все числовые токены (`\d+[.,]?\d*`); токен
отклоняется, если его нет в dataLines секции (сравнение после нормализации
«1 234,5»→1234.5, допуск ±0.05). Отклонённое число заменяется словом «(проверьте
в данных)». Логируется `MfLog.w("Reports", ...)`. Падать нельзя — худший исход
валидатора =dry-текст секции.

### 2.5 `ReportGenerator` (core/reports)
```kotlin
class ReportGenerator(
    private val engineProvider: suspend () -> ChatEngine?,   // null = нет ИИ (§7)
    private val budgetGate: suspend (estPromptTokens: Int) -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
)
suspend fun generate(
    spec: ReportSpec,                      // type: ReportTypeId, range, customPrompt?
    collector: ReportDataCollector,
    onSection: (SectionProgress) -> Unit,  // стример прогресса для UI
): GeneratedReport                        // title, md, dryOnly: Boolean
suspend fun rewriteSection(md: String, sectionId: String, spec: ReportSpec,
    collector: ReportDataCollector, engine: ChatEngine): String  // → новый md
```
`engineProvider()` возвращает `null`, когда: нет включённого эндпоинта ИЛИ движок —
`MockEngine` (`kind == EngineKind.LOCAL`, id `"mock"`): демо-текст в отчёт не кладём
никогда — Mock = «ИИ недоступен» → dry-отчёт (§7.1).

---

## 3. Форматы вывода

### 3.1 Markdown — нативный
`GeneratedReport.md` = канон отчёта; экспорт «MD» = байты поля `reports.md` как есть
(UTF-8, LF). Имя файла: `myfit_<type>_<fromDay>_<toDay>_<yyyyMMdd-HHmm>.md`.

### 3.2 PDF — `android.graphics.pdf.PdfDocument`, без зависимостей
Рендер подмножества Markdown (заморожено: H1–H3, абзацы, маркированные списки;
таблиц, цитат, картинок, нумерованных списков в отчётах нет — конвертер их не
поддерживает, NumberGuard/структура это гарантируют):
1. `MarkdownDoc.parse(md)` — чистый JVM-парсер в AST (`DocBlock`: H1/H2/H3/P/LI),
   host-тестируется; живой markdown отчёта генерирует сам ReportComposer — вход
   контролируем полностью.
2. `PdfReportRenderer.render(doc, out: OutputStream)` — только Android:
   `PdfDocument().startPage(595×842 pt, A4)`, поле 48 pt, `Paint().apply {
   typeface = Typeface.create("sans-serif", NORMAL|BOLD); textSize = ... }`,
   `StaticLayout.Builder` (API 31+ — ok по minSdk) на `canvas`, по переполнению —
   `finishPage`/`startPage`; в конце `writeTo(out); close()`.
3. Кириллица: подтверждённое решение — `StaticLayout` рисует через системный Roboto,
   PdfDocument-канвас принимает любой текст `Canvas.drawText`-пути (StaticLayout
   internally), кириллица держится; отдельного встраивания шрифтов нет. Приёмка —
   критерий A-6 (скриншот-проверка кириллицы в PDF живым прогоном родителя).
   Sizes: H1 18pt bold, H2 15pt bold, H3 13pt bold, P 11pt, LI 11pt с маркером «— ».
4. Ошибки рендера (диск, OOM длинного отчёта) → русская строка «Не удалось создать
   PDF», экран живёт.

### 3.3 DOCX — минимальный самописный OOXML
Zip (`java.util.zip.ZipOutputStream`, чистый JVM) ровно из 5 записей:
- `[Content_Types].xml` — Default xml/rels + Override `/word/document.xml`
  (wordprocessingml.document.main+xml), `/word/styles.xml`;
- `_rels/.rels` — единственный relationship `officeDocument → word/document.xml`;
- `word/_rels/document.xml.rels` — relationship styles (id `rIdStyles`);
- `word/styles.xml` — `docDefaults` (шрифт `Calibri` fallback, кегль 22 half-pt) +
  4 стиля: `Normal`, `Heading1` (28 half-pt bold), `Heading2` (25 bold), `Heading3`
  (23 bold); все `w:val` стилям — ASCII-имена;
- `word/document.xml` — конвертер `DocxWriter.write(doc: MarkdownDoc): ByteArray`:
  H1–H3 → `<w:p><w:pPr><w:pStyle w:val="HeadingN"/></w:pPr><w:r><w:t>…</w:t></w:r></w:p>`;
  абзацы → тот же `Normal`; LI → обычный абзац с префиксом «— » нумерацией текстом
  (заморожено: numbering.xml не заводим); жирный `**...**` внутри строки →
  разбиение на `<w:r><w:rPr><w:b/></w:rPr>…`; XML-спецсимволы экранируются всегда,
  кодировка UTF-8 c декларацией.
Обоснование против Apache POI / docx4j (фиксация): тащат javax.xml.* / java.awt-хвосты
и десятки MB transitive на Android (POI-OOXML ~ 12 MB DEX + ProGuard-войны), при
наборе блоков из 4 типов собственный writer ~150 строк полностью контролируем и
тестируется на хосте (unzip + XML-равенство фикстуре). Решение окончательное.

### 3.4 Общие файлы-контракты рендеров
`MarkdownDoc.kt`, `DocxWriter.kt` — JVM (host-тесты); `PdfReportRenderer.kt` —
android-main (инструментальной проверки нет — gradle запрещён; корректность AST и
разбивки по страницам проверяется хост-тестом pure-функции `paginate(blocks,
maxHeightPt): List<PageSpec>`).

---

## 4. Шаринг и сохранение

### 4.1 FileProvider (новый, R-6)
В `feature/reports/src/main/AndroidManifest.xml`:
```xml
<provider
    android:name="androidx.core.content.FileProvider"
    android:authorities="ru.myfit.fileprovider"
    android:exported="false"
    android:grantUriPermissions="true">
    <meta-data android:name="android.support.FILE_PROVIDER_PATHS"
        android:resource="@xml/mf_report_file_paths" />
</provider>
```
`res/xml/mf_report_file_paths.xml`: `<cache-path name="reports" path="reports/"/>`.
Файлы пишутся в `context.cacheDir/reports/<имя>.<ext>` (кэш — чистится системой,
секретов нет). `FileProvider.getUriForFile(ctx, "ru.myfit.fileprovider", file)`,
`FLAG_GRANT_READ_URI_PERMISSION`.

### 4.2 Intent.ACTION_SEND
`ReportShare.share(context, file, kind)` — `ACTION_SEND`, `EXTRA_STREAM` = content-
URI, `FLAG_GRANT_READ_URI_PERMISSION`, MIME по kind:
- MD → `text/markdown` (в resolved-фильтре WhatsApp-подобных иногда режется —
  фолбэк-кнопка «Отправить как текст» не нужна: заморожен один путь, при пустом
  chooser — русская строка «Нет приложений для открытия этого типа файла»);
- PDF → `application/pdf`;
- DOCX → `application/vnd.openxmlformats-officedocument.wordprocessingml.document`.
Chooser `Intent.createChooser(intent, "Поделиться отчётом")`.

### 4.3 «Сохранить в файлы» — MediaStore Downloads
`MediaStore.Downloads` (API 29+, minSdk 31 — ок), `RELATIVE_PATH = "Download/myfit"`,
`DISPLAY_NAME` = имя файла, `IS_PENDING` 1→0; write через
`contentResolver.openOutputStream`. Ошибка → русская строка «Не удалось сохранить
файл». SAF `CreateDocument` остаётся альтернативой не заводим (заморожено: две
кнопки «Поделиться»/«Сохранить в файлы» достаточно).

---

## 5. UI

### 5.1 Экраны (`:feature:reports`, все строки русские, глифы ui3_*)
- `ReportsScreen` (корень оверлея): список из 7 карточек каталога (`MfGlyph`-плашка:
  linechart/barchart/scale/moon/steps/target/sparkles — существующие значения
  `core/ui/.../MfGlyphs.kt`, новых растров не заводим) + секция «История отчётов»
  (последние 50 из `reports` без генерации, тап → предпросмотр). Строка-карточка
  ≥ `MfSize.rowListMin`, тап-область ≥48dp.
- `ReportPeriodSheet`: пресеты «Неделя» / «Месяц» / «Произвольный» (два поля даты) +
  для `custom_range` поле «Что анализировать» (счётчик 0/300) + строка оценки
  «~N тыс. токенов»; кнопка «Создать отчёт».
- `ReportProgressScreen`: построчный стример секций (паттерн ai-chat:
  `LaunchedEffect` + collect `Flow`, каждая секция: «Готово»/«Без ИИ-анализа»),
  кнопка «Отменить» (cancel scope). Готово → предпросмотр.
- `ReportPreviewScreen`: рендер markdown-текста простой Column (заголовки — MfText
  titleLarge/titleMedium/bodyLarge по уровню), под каждой прозаической секцией —
  кнопка «Переписать раздел» (хит 48dp, во время rewrite — busy, остальные блоки);
  нижняя строка: `Поделиться · PDF · DOCX · MD` (4 TextButton, хит-паттерн
  `MainScreen.kt:539-544`). Ошибки шаринга — inline-строка над кнопками.
- Empty-state эндпоинта: строка «LLM-эндпоинт не настроен — отчёт будет без
  ИИ-анализа» (по образцу `AssistantEmptyScreen`), генерация dry разрешена.

### 5.2 ViewModel
`ReportsViewModel(data: ReportsDeps)` — единственный владелец состояния
(sealed: Catalog | Period(type) | Progress | Preview(reportId) | History);
`data` приходит извне, `AppContainer` не знает (паттерн feature-модулей myfit).
`ReportsDeps` (тип в `:feature:reports`):
```kotlin
class ReportsDeps(
    val reports: ReportsRepository,
    val collector: ReportDataCollector,
    val engineProvider: suspend () -> ChatEngine?,
    val budgetGate: suspend (Int) -> Boolean,
    val stepGoalProvider: () -> Int,        // пока = ReportCatalog.DEFAULT_STEP_GOAL
)
```

### 5.3 Точка входа — оверлей Настроек
Группа «Данные» `SettingsScreen`: строка «Отчёты» (subtitle «Недельные и месячные
сводки с ИИ-анализом», `MfGlyph.barchart`) → оверлей `MfOverlayScreen(title =
"Отчёты") { ReportsScreen(...) }` (навигационной библиотеки нет — доктрина).

### 5.4 Хук родителя (правки MainScreen.kt / Overlays.kt / SettingsScreen.kt /
AppContainer.kt / settings.gradle.kts — делает ТОЛЬКО родитель-оркестратор)

```kotlin
// 0) settings.gradle.kts — после include(":feature:settings"):
include(":core:reports")
include(":feature:reports")

// 1) app/build.gradle.kts — dependencies:
implementation(project(":core:reports"))
implementation(project(":feature:reports"))

// 2) Overlays.kt (класс :app) — новое поле + Saver:
var reportsOpen by mutableStateOf(false)
// save: "reportsOpen" to it.reportsOpen
// restore: reportsOpen = it["reportsOpen"] as? Boolean ?: false

// 3) SettingsScreen.kt — новый параметр (после onOpenHuaweiImport):
onOpenReports: () -> Unit = {},
// и в группу «Данные» после строки «Импорт из Huawei Health»:
SettingsRow(
    title = "Отчёты",
    subtitle = "Недельные и месячные сводки с ИИ-анализом",
    glyph = MfGlyph.barchart,
    onClick = onOpenReports,
)

// 4) AppContainer.kt — провайдер движка + репозитории + адаптер гейтвея:
val reportsRepository: ru.myfit.reports.ReportsRepository by lazy {
    ru.myfit.reports.ReportsRepository(dataGateway).also { it.ensureSchema() }
}
val reportCollector: ru.myfit.reports.ReportDataCollector by lazy {
    ru.myfit.reports.ReportDataCollector(
        data = dataGateway,                    // weight/profiles/vitals/sleep
        nutrition = object : ru.myfit.reports.SqlGateway { // food/norms/steps — та же
            override fun exec(sql: String, args: List<Any?>) = dataGateway.exec(sql, args)
            override fun query(sql: String, args: List<Any?>) = dataGateway.query(sql, args)
        },                                     // одна БД — один адаптер-делегат допустим
    )
}
/** Движок для отчётов: включённый эндпоинт; null — мока нет ИИ (dry-отчёт, §7). */
suspend fun reportsEngine(): ru.myfit.inference.ChatEngine? = runCatching {
    val endpoint = LlmEndpointRepository(nutritionSqlGateway())
        .enabledEndpoints().firstOrNull() ?: return null
    val config = endpoint.toEndpointConfig()  // существующий маппинг M5/настроек
    ru.myfit.inference.RemoteChatEngine(config).takeIf { it.kind == ru.myfit.inference.EngineKind.REMOTE }
}.getOrNull()

// 5) MainScreen.kt — в SettingsScreen(...) проводим:
onOpenReports = { overlays.reportsOpen = true },
// и блок оверлея рядом с блоком weightOpen (паттерн оверлеев MainScreen):
if (overlays.reportsOpen) {
    MfOverlayScreen(onClose = { overlays.reportsOpen = false }, title = "Отчёты") {
        ReportsScreen(
            deps = ru.myfit.reports.ui.ReportsDeps( // тип фичи, см. §5.2
                reports = container.reportsRepository,
                collector = container.reportCollector,
                engineProvider = { container.reportsEngine() },
                budgetGate = { true },        // TokenBudget встроит свой гейт позже (§7.2)
            ),
            modifier = Modifier.fillMaxSize(),
        )
    }
}
```
(`ReportsDeps` импортируется из `:feature:reports`; блок оверлея копируется целиком как написан.)

---

## 6. Хранение

### 6.1 DDL (формат MyFitSchemaV01: идемпотентный CREATE, исполняет ensureSchema)
```kotlin
// core/reports/src/main/kotlin/ru/myfit/reports/ReportsSchema.kt
object ReportsSchema {
    val statements: List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS reports (
            id           INTEGER PRIMARY KEY AUTOINCREMENT,
            type         TEXT NOT NULL CHECK (type IN ('weekly_progress',
                'monthly_nutrition','weight_composition','sleep_recovery',
                'activity_steps','goal_progress','custom_range')),
            period_start TEXT NOT NULL,               -- 'YYYY-MM-DD' (сутки 04:00)
            period_end   TEXT NOT NULL,
            created_at   INTEGER NOT NULL,            -- epoch ms
            title        TEXT NOT NULL,
            dry          INTEGER NOT NULL DEFAULT 0,  -- 1 = без ИИ-прозы (§7)
            md           TEXT NOT NULL
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_reports_created ON reports(created_at DESC)",
    )
}
```
Колонка `dry` — единственное расширение к списку из задания (без неё история не
отличает сухой отчёт; доктрина «отчёт просмотрен повторно без генерации» требует
честной метки). Формат — тот же MyFitSchemaV01 (CREATE IF NOT EXISTS, CHECK по
каталогу типов).

### 6.2 `ReportsRepository` (core/reports, через `ru.myfit.reports.SqlGateway`)
```kotlin
class ReportsRepository(private val gateway: SqlGateway) {
    fun ensureSchema()                                  // прогон statements (R-5)
    fun save(report: SavedReport): Long                 // INSERT
    fun updateMd(id: Long, md: String)                  // rewrite-секции (§2)
    fun get(id: Long): StoredReport?
    fun history(limit: Int = 50): List<ReportSummary>   // без md
    fun delete(id: Long)
}
```
Повторный просмотр истории — рендер сохранённого `md`, ChatEngine не дёргается.
Экспорт копии JSON (`core/data/.../BackupExportImport.kt` — файл детей) таблицу
`reports` в v1 НЕ включает (см. Открытый вопрос Q-1).

---

## 7. Деградации (graceful, без падений)

### 7.1 ИИ недоступен / эндпоинт битый / MockEngine
- `engineProvider() == null` → все секции остаются dry-текстом brief;
  `GeneratedReport.dryOnly = true`; в шапке отчёта строка «Сводка без ИИ-анализа»
  и `dry=1`. Пользователь получает полный цифровой отчёт («сухой отчёт» — цифры уже
  ценность; это же путь офлайна и MockEngine).
- Отказ движка на середине (§2) → секции до ошибки сохранены с прозой, после — dry;
  русские сообщения `InferenceError.userMessage` в плашках секций; экран не падает.

### 7.2 Точка встраивания TokenBudget (параллельная фича)
Единственная точка — параметр `budgetGate: suspend (estPromptTokens: Int) -> Boolean`
в `ReportGenerator.generate` (значение по умолчанию `{ true }` — отсутствие гейта =
генерировать). Вызов — ОДИН раз перед генерацией всей серии секций, с суммарной
оценкой prompt+completion по §1. `false` → генерация не начинается, UI показывает
сухой отчёт (не ошибку). Реализация гейта (`docs/research/2026-12-13-token-budget-*`
профиль «BudgetGate») — вне этой фичи; родитель подменит `{ true }` в
§5.4-хуке.

### 7.3 Пустые таблицы
Каждый collector: исключение или пусто → секция «Данных нет» (R §1.4), отчёт
собирается; если пусты ВСЕ секции — экран не даёт создать отчёт (русская строка
«За этот период ещё нет данных — начните вести дневник»).

---

## 8. Проверяемые критерии приёмки

- A-1. Каталог: 7 карточек с идентификаторами §1; `weekly_progress` на БД с 7
  food_entries/3 weight_log/7 steps_daily даёт md-файл, в котором КАЖДОЕ число
  присутствует в data-brief той же секции (golden-хост-тест, без LLM).
- A-2. Антигаллюцинация: юнит-тест `NumberGuard` — проза-фикстура с числом «2 500»
  против brief без него → число заменено, тест зелёный.
- A-3. Хост-тесты core/reports (sqlite-jdbc, паттерн SchemaV01Test): `ensureSchema()`
  twice-idempotent; save/get/history/updateMd/delete; DocxWriter → unzip → 5 записей,
  `word/document.xml` XML-валиден, кириллица UTF-8 читается; MarkdownDoc.parse —
  golden-фикстуры H1–H3/P/LI/`**bold**`.
- A-4. Генерация с фейковым ChatEngine (тестовый flow, эмулирует Token/Completed и
  Failed): при Failed на 2-й секции отчёт готов, 1-я с прозой, 2-я dry, exception
  наружу нет.
- A-5. Шаринг: `ACTION_SEND` с MIME из §4.2 приходит вchooser (проверка живым
  прогоном родителя); `saveToDownloads` создаёт `Download/myfit/<имя>.pdf` и
  `MediaStore` возвращает URI (проверка родителя).
- A-6. PDF: страница A4, кириллица читаема (Roboto через StaticLayout), H1–H3
  различимы по кеглю; живой прогон родителя (эмулятор/устройство) — один скриншот в
  PR-описание; gradle/emulator запрещены coder-волнам, критерий закрывает родитель.
- A-7. DOCX открывается в Word/LibreOffice (ручная проверка родителя), заголовки
  H1–H3 подсвечены стилями Heading1-3.
- A-8. История: отчёт, созданный вчера, открывается сегодня мгновенно без сетевых
  обращений (в логе нет запросов RemoteChatClient) — dry/не-dry оба.
- A-9. UI: все строки кириллица без эмодзи; хит-зоны кнопок ≥48dp (review-чек);
  иконки — только существующие `MfGlyph`; Material-иконки нет кроме креста закрытия
  в `MfOverlayScreen`.
- A-10. `budgetGate = { false }` в тестовом прогоне → `dryOnly=true`, ни одного
  обращения к engine (engineProvider — spy-count 0).

---

## 9. Пофайловый чек-лист реализации (2 волны, дизъюнктивные файлы)

### Волна 1 — ядро `:core:reports` (host-тесты, Android-кода кроме PDF нет)
| Файл | Содержание | Объём |
|---|---|---|
| `core/reports/build.gradle.kts` | android-library по образцу `feature/settings/build.gradle.kts`; зависимости: `:core:model` (DayBoundary), `:core:inference` (ChatEngine/EngineEvent/UsageEstimate), coroutines-core, testImpl junit + sqlite-jdbc | S |
| `core/reports/src/main/AndroidManifest.xml` | пустой `<manifest/>` namespace `ru.myfit.reports` | S |
| `core/reports/src/main/kotlin/ru/myfit/reports/SqlGateway.kt` | тип-двойник (exec/query/lastInsertRowId) | S |
| `.../ReportCatalog.kt` | `ReportTypeId` enum(7) с id-строками §1, заголовки, глиф-имена, дефолты (`DEFAULT_STEP_GOAL=8000`, `MAX_CUSTOM_PROMPT_CHARS=300`), проза-инструкции секций | M |
| `.../ReportTypes.kt` | `ReportRange`, `BriefSection`, `DataBrief`, `ReportSpec`, `GeneratedReport`, `StoredReport`, `ReportSummary`, `SectionProgress` | S |
| `.../collect/NutritionCollector.kt` | ranged SELECT food_entries+norms_daily, срывы, топы | M |
| `.../collect/WeightCollector.kt` | через WeightRepository+WeightTrend (числа-строки) | M |
| `.../collect/StepsCollector.kt` | ranged steps_daily, цель, дни-недели | M |
| `.../collect/SleepCollector.kt` + `VitalsCollector.kt` | sleep_daily/vitals_daily, деградация §1.4 | M |
| `.../collect/GoalCollector.kt` | прогресс/темп/прогноз (арифметика приложения) | M |
| `.../ReportDataCollector.kt` | фасад: spec → DataBrief (композиция collector'ов, runCatching-обёртки) | M |
| `.../ReportComposer.kt` | шапка (тип/период/дата/источники), склейка секций, dry-сборка | M |
| `.../ReportGenerator.kt` | §2.3–2.5: стрим по секциям, budgetGate, rewriteSection | L |
| `.../NumberGuard.kt` | извлечение/нормализация/замена чисел | M |
| `.../ReportsSchema.kt` + `ReportsRepository.kt` | §6 | M |
| `.../render/MarkdownDoc.kt` | парсер подмножества в AST (JVM) | M |
| `.../render/DocxWriter.kt` | OOXML zip §3.3 (JVM) | L |
| `.../render/PdfReportRenderer.kt` | `paginate` (JVM-чистая) + `render` (PdfDocument/StaticLayout) | L |
| `core/reports/src/test/kotlin/ru/myfit/reports/*` | SchemaV01-паттерн DDL-тест, collectors golden (sqlite-jdbc фикстуры), NumberGuard, Composer golden-md, DocxWriter unzip-фикстура, Generator с FakeEngine (Token/Completed/Failed), A-1/A-2/A-3/A-4/A-10 | L |

Родителю для волны 1 (до мержа): строки include/build.gradle (см. §5.4 п.0–1) —
иначе модуль не собирается.

### Волна 2 — UI `:feature:reports` (не пересекается с волной 1 ни одним файлом)
| Файл | Содержание | Объём |
|---|---|---|
| `feature/reports/build.gradle.kts` | образец settings + `:core:reports`, `:core:inference`, `:core:ui`, compose, androidx.core (FileProvider), activity-compose | S |
| `feature/reports/src/main/AndroidManifest.xml` | FileProvider §4.1 + `res/xml/mf_report_file_paths.xml` | S |
| `.../reports/ReportsDeps.kt` | §5.2 | S |
| `.../reports/ReportsViewModel.kt` | sealed-состояния, генерация/rewrite/отмена, история | L |
| `.../reports/ReportsScreen.kt` | каталог-карточки + история + empty-state эндпоинта | L |
| `.../reports/ReportPeriodSheet.kt` | пресеты периода, custom-промпт, оценка токенов | M |
| `.../reports/ReportProgressScreen.kt` | стример секций, «Отменить» | M |
| `.../reports/ReportPreviewScreen.kt` | рендер md-блоков, «Переписать раздел», нижняя строка Поделиться/PDF/DOCX/MD | L |
| `.../reports/ReportShare.kt` | FileProvider URI, ACTION_SEND MIME, MediaStore Downloads | M |
| `feature/reports/src/test/.../ReportsViewModelTest.kt` | состояния на FakeEngine/FakeRepo (dry, partial fail, rewrite) | M |

### Хуки родителя (сводка; файлы Правит ТОЛЬКО родитель-оркестратор)
1. `settings.gradle.kts` — 2 include (§5.4 п.0) — S.
2. `app/build.gradle.kts` — 2 implementation (§5.4 п.1) — S.
3. `app/src/main/kotlin/ru/myfit/Overlays.kt` — `reportsOpen` + Saver — S.
4. `feature/settings/src/main/kotlin/ru/myfit/settings/SettingsScreen.kt` — параметр
   `onOpenReports` + `SettingsRow` «Отчёты» в группе «Данные» — S.
5. `app/src/main/kotlin/ru/myfit/AppContainer.kt` — `reportsRepository`,
   `reportCollector`, `reportsEngine()` (§5.4 п.4) — M.
6. `app/src/main/kotlin/ru/myfit/MainScreen.kt` — провод `onOpenReports` + блок
   оверлея `reportsOpen` (§5.4 п.5) — S.
7. Приёмка A-5/A-6/A-7 (живой прогон, gradle/emulator запрещён волнам) — M.

Файлы детей (не трогаются обеими волнами ни при каких условиях):
`core/health/**/Huawei*`, `core/data/**/export/**`, `HealthConnect*`,
`MyFitSchemaV01.kt`, `MyFitDb.kt`, `SleepRepository`/`VitalsRepository`.

---

## 10. Открытые вопросы (максимум 3, каждый с дефолтом — дефолт действует, пока родитель не решил иначе)

1. **Включать ли `reports` в JSON-резервную копию (`BackupExportImport`, файл детей)?**
   Дефолт v1: не включать (md-отчёты — производные данные, теряются только история;
   трогать экспорт детей в этой фиче нельзя). Пересмотр — отдельным тикетом к детям.
2. **Ретенция истории отчётов.** Дефолт: без лимита (строка отчёта ~10 КБ, год
   еженедельных ≈ 0,5 МБ), удаление ручное крестиком в истории. Верхний предел не
   вводим до появления жалоб.
3. **`custom_range`: отправлять пользовательский промпт в модель целиком при пустом
   промпте?** Дефолт: пустой промпт запрещён кнопкой («Опишите, что анализировать»),
   минимальная длина 5 символов — иначе отчёт неотличим от weekly_progress и оценка
   токенов врёт.
