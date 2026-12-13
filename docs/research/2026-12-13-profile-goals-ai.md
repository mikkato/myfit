# Исследование: целевые параметры профиля + рекомендации ИИ (запрос владельца 13.12)

Дата: 2026-12-13. Запрос (вербатим): «В настройки профиля пользователь добавь
установку целевых параметров (вес, калорийность рациона, затраты энергии) с
отображением рекомендуемых моделью ИИ по параметрам профиля.»

Доктрина-рамка: BYO-LLM — рекомендации обязаны СЧИТАТЬСЯ детерминированно на
устройстве (NormsCalculator), ИИ только комментирует/уточняет по кнопке;
офлайн-фолбэк обязателен (прецедент сухого режима отчётов, ТЗ §7.1).

## 1. Таблица «есть / нет» по трём целевым параметрам

| Цель | Схема БД | Модель | Чтение | Запись / редактор | Итог |
|---|---|---|---|---|---|
| Целевой вес | ЕСТЬ: `profiles.goal_weight_kg REAL` — MyFitSchemaV01.kt:200 | НЕТ в `Profile` (core/model/Profile.kt:154-180 — колонки нет) | ЕСТЬ: `WeightRepository.goalWeightKg()` — WeightRepository.kt:92-94 (только чтение) | НЕТ: ProfileFormScreen не имеет поля; save() колонку не трогает (ProfileRepository.kt:92-97 — AS IS) | Колонка есть, UI-редактор и маппинг в модель — нет |
| Целевая калорийность рациона | ЧАСТИЧНО: `kcal_delta_pct` (MyFitSchemaV01.kt:208) + `target_kcal_override` (MyFitSchemaV01.kt:210); отдельной «цели по ккал» нет | ЕСТЬ вычисляемая: `Norms.targetKcal` (Profile.kt:186) + `Profile.targetKcalOverride` (Profile.kt:166) | ЕСТЬ: ProfileRepository.loadNorms/upsertNorms (ProfileRepository.kt:167/185), norms_daily (MyFitSchemaV01.kt:241-249) | ЧАСТИЧНО: поле «Коррекция нормы, %» в форме (ProfileFormScreen.kt:234-240); override редактируется НЕ в анкете (редакторы M3/M5, ProfileFormScreen.kt:66) | Дельта в % есть; явная цель «Х ккал/день» как редактируемая величина — нет |
| Целевые затраты энергии | НЕТ колонки цели. Сырьё есть: `steps_daily.active_kcal` (MyFitSchemaV01.kt:152), КФА-шкала | НЕТ | КФА-фактор в профиле (ActivityLevel, Profile.kt:58-64) | НЕТ | Полностью отсутствует (ни схемы, ни модели, ни UI) |

Ключевой факт: целевой вес — «сирота»: схема и все потребители (график веса
MainScreen.kt:249-262, отчёт goal_progress GoalCollector.kt:15-17, плато-баннер)
его читают, но НИ ОДИН путь записи в приложении не существует (grep
`goal_weight_kg` по main-коду: только чтение + тестовые UPDATE
WeightRepositoryTest.kt:151). Запрос владельца закрывает ровно эту дыру.

## 2. Что считает NormsCalculator сейчас (точные формулы, якоря)

Файл `core/nutrition/src/main/kotlin/ru/myfit/nutrition/Norms.kt`:

- Mifflin-St Jeor: `10W + 6.25H − 5A + 5/−161` — Norms.kt:24-25 (PMID 15883556).
- Harris-Benedict revised (Roza & Shizgal 1984): Norms.kt:30-35.
- Katch-McArdle: `370 + 21.6·LBM`, `LBM = W·(1−BF/100)` — Norms.kt:44-48;
  включается в режиме AUTO только при `body_fat_pct != null` **и**
  `bf_source == MANUAL` (гейт C-1: фото-оценка Кэтч не включает) — Norms.kt:93-106.
- КФА — замороженная пенташкала 1.4/1.55/1.7/2.0/2.4 — Norms.kt:51-55 +
  ActivityLevel (Profile.kt:58-64).
- **TDEE/поддержка**: `maint = bmr × kfa` — Norms.kt:123 (отдельным полем не
  хранится; восстановим из `norms_daily.bmr × norms_daily.kfa`).
- **targetKcal**: `maint × (1 + kcal_delta_pct/100)`, диапазон дельты −25..+20;
  `target_kcal_override` перекрывает полностью — Norms.kt:120-132.
- РПП-пол: computed ниже 1200 (Ж)/1500 (М) поднимается до пола +
  `needsFloorWarning` — Norms.kt:126-131, канон констант KcalFloor.kt:13-14,
  замороженная русская строка отказа KcalFloor.kt:17-18.
- Сплит Б/Ж/У 30/30/40 % ккал — MacroSplit Norms.kt:58-69.
- Дефолтная дельта цели LOSS −15 / MAINTAIN 0 / GAIN +10 — Norms.kt:145-149
  (дубль в ProfileFormLogic.kt — ProfileFormScreen.kt:504-508).
- Возраст: `ageYears(birthDate, today)` — Profile.kt:200-206.

Вывод для фичи: «рекомендуемые моделью ИИ» значения **уже полностью
детерминированы** для калорийности (targetKcal) и затраченной энергии
(maint = bmr×kfa; активные затраты — из steps_daily.active_kcal). ИИ нужен
только как комментарий/уточнение (например, безопасный темп движения к
целевому весу), и его вывод обязан проходить те же гейты, что локальный расчёт
(пол KcalFloor, диапазон дельты).

## 3. Нормы и целевой вес: контур записи/чтения

- Анкета → `ProfileRepository.save()` (ProfileRepository.kt:98-160):
  upsert id=1 по 24 колонкам; колонки вне Profile-модели (goal_weight_kg,
  train_*, problem_zones) в запросе не участвуют — SQLite сохраняет их AS IS
  (комментарий ProfileRepository.kt:92-97; тест не-затирания
  ProfileRepositoryTest.kt:136-141). Значит запись цели веса требует либо
  расширения save(), либо отдельного UPDATE-метода (как тестовый
  `UPDATE profiles SET goal_weight_kg=? WHERE id=1`).
- `norms_daily` PK=day; пересчёт при правках профиля — **только на реальные
  сутки** (комментарий ProfileRepository.kt:162-166; М4.7): MainScreen.kt:189-200
  `LaunchedEffect(todayKey, profileRev)` → `refreshTodayNorms()` вызывается
  только `if (todayKey == realToday)` (MainScreen.kt:197), исторический день
  читает сохранённую строку. Триггер пересчёта — `profileRev++` в
  `onSaved = { profileRev++ }` (MainScreen.kt:698).
- `AppContainer.refreshTodayNorms()`: профиль+последний вес → compute → upsert
  на сегодня; null если профиль/вес не заполнены (AppContainer.kt:352-358).
- weight_log: UNIQUE(day,source), CHECK 20..400 кг, диалог 0,1..300 (
  WeightRepository.kt:39-61, 117-124); разбор ввода с русской ошибкой —
  `WeightTrend.parseKg` (WeightTrend.kt:87-91); EMA/плато/точка цели —
  WeightTrend.series (WeightTrend.kt:46-63).

## 4. ИИ-контур: как дёргать модель «по кнопке» один раз

- Интерфейс: `ChatEngine.stream(ChatRequest): Flow<EngineEvent>` —
  ChatEngine.kt:24-39; события Token/Completed/Failed — EngineTypes.kt:68-90;
  `ChatRequest(messages, systemPrompt, temperature, maxTokens, reasoning)` —
  EngineTypes.kt:58-65.
- jsonMode: способность есть и пробится — `EngineCapabilities.jsonMode`
  (ChatEngine.kt:13), ConnectionProbe.kt:18/231; wire —
  `response_format: {"type":"json_object"}` (RemoteChatClient.kt:220-222) и
  расширенный overlay `ChatRequestBuilder` (json_schema-поля,
  ChatRequestBuilder.kt:6-33 — «произвольные доп. поля — overlay»).
- Паттерн ReportGenerator (core/reports/ReportGenerator.kt):
  - `engineProvider: suspend () -> ChatEngine?` + `budgetGate: suspend
    (Int) -> Boolean` — ReportGenerator.kt:26-29; false/нет движка → сухой
    результат без единого сетевого вызова (ReportGenerator.kt:43-53);
  - отсечение мок-движка `asRealEngine()` (kind REMOTE && id != "mock") —
    ReportGenerator.kt:192-193;
  - один stream на единицу работы, Failed/blank → null → dry-ветка —
    ReportGenerator.kt:120-140;
  - NumberGuard.sanitize — чужие числа из прозы вычищаются (ReportGenerator.kt:138-139)
    — тот же принцип нужен для ИИ-рекомендаций: модель не порождает числа,
    обязанные считаться локально.
- Провайдер движка в :app — `AppContainer.reportsEngine()`
  (AppContainer.kt:189-204): первый включённый llm_endpoints + ключ; null →
  офлайн. Для новой фичи переиспользуется как есть.
- Парсинг JSON-ответа: прецедент `MealPlanParser.extractJsonObject`
  (MealPlanParser.kt:174-177 — снимает fence-блоки, org.json) +Reject с
  русской строкой при неразбираемом ответе (MealPlanParser.kt:75-79);
  сборка промпта с json_mode-полями — MealPromptBuilder.jsonModeFields
  (MealPromptBuilder.kt:93-99), оркестратор чистой формы — MealPlanFlow
  (MealPlanFlow.kt:48-101, buildRequest/ingest + гейт пола до сети).
- Профильная сводка для промпта уже есть: `ProfileInsights.summaryForLlm`
  (ProfileInsights.kt:24-51) — пол/возраст/рост/вес/КФА/норма + анкета.
- Русские ошибки сети: типизированные InferenceError (AUTH/TIMEOUT/NETWORK/
  TLS/... с русскими user-строками) — InferenceError.kt:8-57.

## 5. Схемы и миграции

- MyFitSchemaV01 — идемпотентный список CREATE IF NOT EXISTS;
  MyFitDb.onCreate/onUpgrade прогоняют один и тот же список, destructive
  fallback нет (MyFitDb.kt:21-33). Комментарий схемы: «V01 финален (приложение
  не релизилось)» (MyFitSchemaV01.kt:170-171).
- **ALTER TABLE нет нигде** (grep по *.kt — 0 совпадений): прецедента
  ALTER-миграций не существует.
- Прецедент «своей таблицы без правки V01» — ReportsSchema.ensureSchema:
  отдельный object со списком идемпотентного DDL (ReportsSchema.kt:8-25),
  ленивый прогон при первом обращении (ReportsRepository.kt:14-18), чужие
  MyFitSchemaV01/MyFitDb не трогаются (ReportsSchema.kt:4-6).
- Вывод: `goal_weight_kg` уже в V01 — миграция не нужна. Для новых целей
  (ккал/затраты) два пути, оба без ALTER:
  (а) отдельная таблица `profile_goals` (id=1, target_kcal, target_burn_kcal,
  origin, updated_at) по прецеденту ReportsSchema.ensureSchema;
  (б) правка CREATE `profiles` в V01 (безопасно только потому, что приложение
  не релизилось и dev-БД пересоздаются; для уже установленных dev-сборок
  таблица не достроится — CHECK-колонки в существующий CREATE не добавляются).
  Рекомендация — (а), но решение за архитектором (см. открытые вопросы).

## 6. UI: куда встраивать редактор целей

- Профиль открывается оверлеем из TopAppBar/Настроек (MainScreen.kt:662,
  MainScreen.kt:1116 `goalWeightSet` уже прокидывается в форму отчётов);
  редактор — `ProfileFormScreen` (оверлей, MainScreen.kt:698 `onSaved`),
  две секции одной прокручиваемой формы: «Основные» (ProfileFormScreen.kt:186-240)
  и «Анкета v1.2» (ProfileFormScreen.kt:242-322), единая кнопка «Сохранить»
  с валидацией только основных (ProfileFormScreen.kt:324-354), русская строка
  ошибки (ProfileFormScreen.kt:347).
- UI-примитивы для полей: `OutlinedTextField` + чистая сборка/валидация в
  `ProfileFormLogic.buildProfile` (ProfileFormScreen.kt:422-480; возраст/дата —
  BIRTH_RE+LocalDate.parse, рост 100-250, дельта −25..+20), `ChipRow`
  (ProfileFormScreen.kt:361-376), `StepperRow` (ProfileFormScreen.kt:383-409),
  `SettingsRow` для списков Настроек (SettingsScreen.kt:392-397).
- Рекомендация: третья секция «Цели» той же анкеты (между «Основные» и
  «Анкета»), поля: целевой вес (OutlinedTextField, валидация WeightTrend.parseKg
  0.1..300 + sanity относительно текущего), целевая ккал/день, целевые затраты
  — все nullable, «рекомендует модель» чип-подсказка. Отдельный экран
  оправдан только если секция разрастётся (история целей), для трёх полей —
  нет: единый onSave/профиль-рев пересчёта уже работает.

## 7. Архитектура «локальный расчёт + ИИ-уточнение по кнопке»

```
[Секция «Цели» в ProfileFormScreen]
  целевой вес / ккал / затраты (nullable, с валидацией)
        |
        v  (чистая логика GoalSuggestion — новый object в :core:nutrition,
           host-тестируется, аналог MealPlanFlow)
1. Локальные рекомендации (ВСЕГДА, офлайн):
   targetKcal = NormsCalculator.compute(...)          // Norms.kt:120
   поддержание (TDEE) = bmr × kfa                     // Norms.kt:123
   затраты = TDEE − BMR + steps_daily.active_kcal     // сырьё есть
   безопасный темп к цели веса: дельта −25..+20 % -> ~0.25..0.75 кг/нед
   всё клампится KcalFloor (1200/1500)                // KcalFloor.kt:11-23
2. Кнопка «Уточнить у ИИ» (одна кнопка = один ChatRequest, вне чата):
   engineProvider = AppContainer.reportsEngine()      // AppContainer.kt:189
   engine == null || Mock -> остаёмся на локальных + плашка
     «ИИ недоступен — показан расчёт приложения» (прецедент dry, ReportGenerator.kt:43-53, 192-193)
   prompt: ProfileInsights.summaryForLlm + целевой вес + локальные числа,
     response_format json_object (ChatRequestBuilder.kt:24-33)
   парсер: свой GoalSuggestionParser по прецеденту extractJsonObject
     (MealPlanParser.kt:73-79,174-177); битый JSON -> русская ошибка, локальные
     значения остаются
3. Гейты вывода ИИ: числа ИИ НЕ подставляются в нормы молча — ИИ даёт только
   комментарий + предложения в пределах −25..+20 % и выше KcalFloor, иначе
   отбрасываем (NumberGuard-принцип, ReportGenerator.kt:138-139).
4. Сохранение: цель веса — UPDATE profiles SET goal_weight_kg WHERE id=1
   (отдельный метод репозитория, save() не трогает чужие колонки);
   профильные поля -> ProfileRepository.save -> profileRev++ ->
   пересчёт норм только на реальные сутки (MainScreen.kt:197).
```

Офлайн-фолбэк по построению: локальные рекомендации рисуются до и независимо
от ИИ; сеть — только enrich по нажатию. Русские ошибки: InferenceError.*
(userMessage) + замороженные строки парсера (стиль MealPlanParser.kt:76).

## 8. Риски

1. **Пересчёт норм и М4.7** — любое сохранение целей, влияющее на нормы
   (ккал-цель, дельта), обязано идти через существующий контур
   `profileRev++ → LaunchedEffect(todayKey, profileRev) →
   refreshTodayNorms()` (MainScreen.kt:189-200), который пишет нормы
   **только на реальные сутки** (MainScreen.kt:197). Прямой upsert норм из
   редактора целей переписал бы историю — запрещено (урок М4.7,
   ProfileRepository.kt:162-166).
2. **ИИ как источник чисел** — противоречит R-2 «модель числа не вычисляет»
   (GoalCollector.kt:14-15). ИИ-цифры только в propose-зоне с подтверждением
   пользователем и клампом локальными гейтами.
3. **РПП-гейт C-11** — целевые ккал/темп потери не должны опускаться ниже
   1200/1500 без явного предупреждения; переиспользовать KcalFloor и
   BELOW_FLOOR_MESSAGE_RU, а не новые строки; «один источник констант» —
   делегат NormsFloor, Norms.kt:71-82).
4. **Маппинг модели**: `Profile` не знает goal_weight_kg; расширение модели
   vs отдельный метод репозитория — трогать save() опасно (тест не-затирания
   ProfileRepositoryTest.kt:136-141 фиксирует текущий контракт).
5. **rememberSaveable в анкете** — новые numeric-поля сохранять как String
   (канон heightCm/deltaPct, ProfileFormScreen.kt:90-93), иначе потеря при
   повороте.
6. **Бюджет токенов** — budgetGate пока `{ true }` (AppContainer.kt:180-183,
   «бюджет открыт, ROADMAP п.5»); кнопка ИИ-уточнения — ещё одна точка
   встраивания, оценивать через UsageEstimate (ReportGenerator.kt:104-115).
7. **CHECK-схемы**: при выборе пути «правка CREATE profiles в V01» dev-БД со
   старым CREATE не получат колонки (ALTER-прецедента нет) — только новая
   таблица через ensureSchema безопасна для обоих случаев.

## 9. Открытые вопросы архитектору

1. Хранение целей ккал/затрат: новая таблица `profile_goals` по прецеденту
   ReportsSchema.ensureSchema (рекомендация) vs правка CREATE profiles в V01
   (допустимо только пока приложение не релизилось)? Если цели ккал —
   по сути «target_kcal_override», переиспользовать ли существующую колонку
   вместо новой?
2. Целевой вес: добавить `goalWeightKg` в `Profile`-модель и save() (ломает
   контракт «save не трогает чужие колонки», ProfileRepositoryTest.kt:136-141)
   или отдельный `ProfileRepository.saveGoalWeightKg()` (минимальный риск)?
3. «Затраты энергии»: канон целевых затрат — BMR×КФА (полная TDEE-цель) или
   активная составляющая (steps_daily.active_kcal + тренировки)? Первая
   дублирует норму, вторая не имеет расчётной модели для тренировок
   (WorkoutAdvisor есть, но к нормам не привязан).
4. Где живёт GoalSuggestion/GoalSuggestionParser — `:core:nutrition.llm`
   (рядом с MealPlanFlow, та же связка ProfileInsights+KcalFloor) или
   `:core:reports`-подобный новый модуль? :core:nutrition уже зависит от
   моделей и не зависит от сети — первая версия предпочтительнее.
5. ИИ-уточнение — строго ephemeral (не сохранять в ai_messages/BLOB) или
   аудировать как prompt_ver в body_photos? Прецеденты есть оба.
6. Нужно ли после принятия ИИ-предложения показывать подтверждение с
   diff «локальная норма -> новая» перед записью профиля (защита от
   молчаливой смены target_kcal_override)?

## Файлы-якоря (сводно)

- core/nutrition/.../Norms.kt:22-149 — все формулы
- core/model/.../Profile.kt:154-206 — Profile/Norms/ActivityLevel/ageYears
- core/data/.../MyFitSchemaV01.kt:192-249 — profiles (goal_weight_kg:200), norms_daily
- core/data/.../ProfileRepository.kt:48-217 — load/save/loadNorms/upsertNorms
- core/data/.../WeightRepository.kt:92-94 — goalWeightKg (только чтение)
- core/data/.../MyFitDb.kt:21-33 — onCreate/onUpgrade без ALTER
- core/reports/.../ReportsSchema.kt:8-25 + ReportsRepository.kt:14-18 — ensureSchema-паттерн
- core/reports/.../ReportGenerator.kt:26-53,120-140,192-193 — engineProvider/budgetGate/dry
- core/inference/.../ChatEngine.kt:10-39, EngineTypes.kt:58-90 — контур
- core/inference/.../ChatRequestBuilder.kt:21-33, RemoteChatClient.kt:220-222 — json_mode
- core/inference/.../InferenceError.kt:8-57 — русские ошибки
- core/nutrition/llm/MealPlanFlow.kt:48-119, MealPlanParser.kt:73-79,174-177, MealPromptBuilder.kt:93-99 — промпт-контур+парсер
- core/nutrition/.../ProfileInsights.kt:24-51 — сводка для LLM
- core/nutrition/.../KcalFloor.kt:11-38 — РПП-пол
- core/nutrition/.../WeightTrend.kt:46-91 — тренд/парсинг кг
- feature/settings/.../ProfileFormScreen.kt:69-508 — анкета+ProfileFormLogic
- feature/settings/.../SettingsScreen.kt:392-397 — SettingsRow
- app/.../MainScreen.kt:189-200,249-262,662-700 — пересчёт норм/цель веса/оверлей
- app/.../AppContainer.kt:63,180-204,352-358 — NormsCalculator/reportsEngine/refreshTodayNorms
