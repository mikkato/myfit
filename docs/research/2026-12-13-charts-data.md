# Инвентарь поверхности данных для графиков динамики (2026-12-13)

Исследование: какие временные ряды приложение УЖЕ собирает и может отдать для
графиков без нового сбора данных. Только чтение кода; источник истины —
`core/data/.../MyFitSchemaV01.kt` (схема V01 финальна, VERSION=1, без миграций),
репозитории `:core:data`, `:core:health`, `:core:nutrition`, `:core:reports`,
проводка `app/src/main/kotlin/ru/myfit/AppContainer.kt` и `MainScreen.kt`.

Канонический ключ дня во всех таблицах — строка `'YYYY-MM-DD'` с суточным
порогом 04:00 (`core/model/.../DayBoundary.kt`, `core/health/.../DayKeys.kt` —
одно правило на всё приложение).

## 1. Сводная таблица: метрика -> источник -> готовность

| # | Метрика | Таблица (PK/UNIQUE) | Репозиторий / метод | Гранулярность | Provenance | Дыры / NULL | Готовность для графика |
|---|---------|--------------------|--------------------|---------------|-----------|-------------|------------------------|
| 1 | Шаги за день | `steps_daily` (PK `day`, одна строка на день) | `StepStateStore.dailySteps(day): Int?` (`:core:health`); чтение диапазона — только raw-SQL (`StepsCollector.rows`, `SELECT day, steps ... WHERE day BETWEEN ?`) | сутки | `source IN ('hc','sensor','zip','manual')`, приоритет перезаписи `StepPriority.canOverwrite` (hc > manual > zip > sensor) | дня без строки нет вовсе (не NULL, а отсутствие строки); `distance_m`, `active_kcal` nullable (sensor/zip заполняют, hc — null) | готова; нужен ranged-читатель (аналог `SleepRepository.range`) — сейчас range-SELECT есть только в `:core:reports` |
| 2 | Дистанция за день | `steps_daily.distance_m` |см. выше | сутки | sensor/zip — оценка `NeatEstimator.distanceMeters(steps, heightCm)`; hc/manual — NULL | много NULL (hc-путь пишет null) | сырая, только для sensor/zip-дней |
| 3 | Активные ккал за день | `steps_daily.active_kcal` |см. выше | сутки | оценка `NeatEstimator.activeKcal(steps, heightCm, weightKg)`; hc/manual — NULL |см. выше | сырая, оценка арифметикой приложения |
| 4 | Вес | `weight_log` (`UNIQUE(day, source)`) | `WeightRepository.all()/latest()/range(fromMs,toMs)` (`:core:data`) | сутки, до 3 точек/день (по source) | `source IN ('manual','hc','zip')` | дни без взвешиваний — пропуски (нерегулярный ряд) | готова, полностью обкатана (см. п.3) |
| 5 | Потребление ккал/Б/Ж/У за день | `food_entries` (агрегат `SUM ... WHERE deleted_at IS NULL`) | `DiaryRepository.dayTotals(day): DayTotals(kcal, proteinG, fatG, carbG)`; по приёмам — `mealTotals(day): Map<MealType, DayTotals>` (`:core:nutrition`); дневной ряд за период — `NutritionCollector.dailyTotals` (`SELECT day, SUM(kcal), ... GROUP BY`) | сутки (внутри дня — `created_at`, минуты) | soft-delete `deleted_at` исключён из сумм; `batch_id` — группы undo | дни пустого дневника = 0 (не отличие от «не заполнялся») | готова; dayTotals — только один день, для ряда нужен GROUP BY (есть образец в `NutritionCollector`) |
| 6 | Норма расхода (цель ккал, БЖУ-нормы, BMR/KFA) | `norms_daily` (PK `day`) | `ProfileRepository.loadNorms(day): Norms? / upsertNorms(day, norms)` (`:core:data`); расчёт `NormsCalculator.compute(profile, weightKg, ageYears)` (`:core:nutrition/Norms.kt`) | сутки | пишет только `AppContainer.refreshTodayNorms()` — пересчёт «на сегодня» | заполняется с момента установки/пересчётов, исторических дней нет; `protein_g/fat_g/carb_g` nullable | линия цели для ккал-ряда; историческая глубина мала |
| 7 | Сон: длительность + глубокий/лёгкий/REM/бодрствование | `sleep_daily` (PK `day`) | `SleepRepository.forDay/range(fromDay,toDay)/latest(): SleepDay` (`:core:data`) | сутки, минуты | `source`: 'hc' (M4.5), 'zip' (импорт Huawei) | `deep/light/rem/awake` NULL = провайдер не дал стадии (0 = стадии были, но их не было); `bed_time/wake_time` 'HH:mm' nullable | готова, range-API есть |
| 8 | Пульс покоя | `vitals_daily.resting_hr` | `VitalsRepository.range(): VitalsDay` (`:core:data`) | сутки (последняя RestingHeartRate окна 04:00–04:00) | 'hc' / 'zip' (zip: только resting_hr/body_fat/spo2) | NULL = нет разрешения/записей/провайдера; пустые строки не пишутся | готова, range-API есть |
| 9 | HRV (RMSSD) | `vitals_daily.hrv_ms` |см. выше | сутки (средний RMSSD окна) | только 'hc' (zip HRV не парсит) | NULL часто (Huawei Health без разрешения HC отдаёт мало HRV) | готова по API, полнота под вопросом |
| 10 | SpO2 среднесуточное | `vitals_daily.spo2_avg` |см. выше | сутки | 'hc' / 'zip' | NULL по той же схеме | готова |
| 11 | % жира | `vitals_daily.body_fat_pct` |см. выше | сутки (последний BodyFat окна) | 'hc' / 'zip'; параллельно — статичный `profiles.body_fat_pct` (+ `bf_source manual/photo`) и `body_photos.est_body_fat_pct` | NULL; ряд разреженный (замер жира редок) | готова; это жёсткий кандидат на график |
| 12 | VO2max | `vitals_daily.vo2max` |см. выше | сутки (последний Vo2Max окна) | только 'hc' | NULL очень часто (Provider-зависимо; на Huawei apk-only почти наверняка пусто) | готова по API, данных может не быть |
| 13 | Рост | `vitals_daily.height_cm` |см. выше | сутки (snapshot; окно поиска 30 суток, `HEIGHT_LOOKBACK_SECONDS`) | 'hc' | бессмысленен как ряд (константа) | не ряд |
| 14 | Кольцо прогресса ккал (Дневник) | вычисляемое: `food_entries` SUM + `norms_daily.target_kcal` | `KcalRing(consumedKcal, targetKcal, proteinG, fatG, carbG)` в `feature/diary/.../DiaryScreen.kt`; питают `MainScreen` → `DiaryRepository.dayTotals(todayKey)` + `AppContainer.refreshTodayNorms()/loadNorms` | сутки (single-day, не ряд) | — | — | это не временной ряд; ряд для графика = dayTotals(kcal) по дням + target_kcal по дням (п.5+6) |
| 15 | Приёмы пищи за день (count) | `food_entries` COUNT GROUP BY day/meal_type | прямого метода count нет; `mealTotals(day)` даёт непустые приёмы за день | сутки | — | — | выводимо из п.5 без новой схемы; «типичное число приёмов» — только статичный `profiles.meal_freq` (2..6, анкета) |
| 16 | Цель по шагам | константа `ReportCatalog.DEFAULT_STEP_GOAL = 8000` (`:core:reports/ReportCatalog.kt:125`) | `StepsCollector.collect(range, goal)`; комментарий: «override из SettingsKv не заведён — дефолт заморожен» | — | — | В profiles/SettingsKv персональной цели шагов НЕТ (в вопросе предполагалась — её нет) | линия цели для шагов = жёстко 8000 |
| 17 | Фото тела (оценка %жира/BMI-класс) | `body_photos` (`UNIQUE(kind, taken_at)`, kind front/back) | нет репозитория-читателя в коде UI (только схема + экспорт); `est_body_fat_pct`, `assess_json` | момент съёмки (epoch ms) | AI-оценка (`assessed_model`, `confidence`) | функция в cut-листе v1.1 (face/соматип вырезаны), данных скорее всего нет | второстепенный кандидат, читателя нет |

## 2. Детали по полноте и частоте обновления

- `steps_daily`: sensor-путь (`StepCounterSensorSource.applySample`) пишет при
  каждом событии TYPE_STEP_COUNTER (фоновый FGS, `KEY_STEPS_ENABLED` в
  SettingsKv) — текущий день обновляется часто, закрытые дни перезаписываются
  редко. HC-путь `AppContainer.refreshHcStepsToday()` — upsert только
  «сегодня» при boot/появлении. Zip-импорт — разовый задний ретрой за всю
  историю дампа Huawei. Итог: глубина истории = с установки приложения + всё,
  что дал GDPR-ZIP.
- `weight_log`: ручной ввод (UPSERT по UNIQUE(day,'manual') — одна ручная точка
  на день, инвариант EMA), zip-импорт (`source='zip'`, тоже UNIQUE-апсерт),
  запись в HC — только наружу (`WeightToHealthConnectWriter`), чтения веса из HC
  нет. Частота = сколько раз пользователь взвешивается.
- `sleep_daily`/`vitals_daily`: пишет ТОЛЬКО `HcDailyMetricsRefresher` с
  `DAY_COUNT = 2` — сегодня + вчера за один вызов (boot + granting-колбэк).
  Ретро-накопления нет: история растёт на 1 день в сутки работы приложения,
  задним числом заполняется только Huawei-ZIP (sleep + resting_hr/body_fat/spo2;
  hrv/vo2max из zip не берутся). Дыры в календаре = дни без запуска приложения.
- `norms_daily`: upsert только «на сегодня» при пересчёте (открытие Дневника,
  смена профиля/веса). Историческая линия целей разрежена до ненадёжности.
- `food_entries`: детальный ряд по `created_at` (минуты) — можно строить
  внутридневной профиль, но готовые агрегаты только суточные.

## 3. Существующие визуализации (точные файлы)

1. Canvas-график веса (единственный линейный график):
   `feature/settings/src/main/kotlin/ru/myfit/settings/WeightScreen.kt` —
   private `WeightChart(series)`: масштаб min/max ±8 % (пол min 0.5), линия
   факта `primary` 2dp + точки r=3dp, EMA-7 `stepsAccent` 2dp пунктир
   `[8f,6f]`, горизонталь цели `outline` + текстовая подпись «цель» снаружи
   Canvas, линия снизу `outlineVariant`, высота токеном `MfSize.ringD` (168),
   чипы окна 30/90 (`WeightTrend.RANGE_30/RANGE_90`), плато-баннер
   `bannerWarnBg`, семантика `contentDescription = "График веса"`.
2. Кольцо ккал: `feature/diary/src/main/kotlin/ru/myfit/diary/DiaryScreen.kt` —
   `KcalRing` (строки ~104-180): `drawArc` трек + дуга факта
   (`MfSize.ringStroke=14dp`, зоны `kcalGood`<=80 % / `kcalWarning`<=100 % /
   `kcalOver` + внешняя дуга перерасхода `ringOverStroke=4dp`, угол <=330deg),
   под ним полоса Б/Ж/У. Токены: `core/ui/.../MfTokens.kt` (`ringD`,
   `ringStroke`, `ringOverStroke`).
3. Никаких других графиков/спарклайнов/гистограмм в UI нет (grep `drawArc|Canvas|
   drawPath` по app/feature/core/ui дал только эти два места + растровые утилиты
   `VisionProbeImage.kt`/`PopArtIcon.kt`, не графики).

## 4. API скольльзящих средних / сглаживания

`core/nutrition/.../BodyAssess.kt` (объект, чистый Kotlin, host-тесты):
- `fun ema7(weightsByDayAsc: List<Double>): Double?` — EMA-7 по ряду;
- `fun isPlateau(emaTrendAsc, windowDays: Int = 14, relEps: Double = 0.05): Boolean`;
- `fun collapseByDay(points: List<WeightPoint>): List<WeightPoint>` — схлопывание
  дублей одного дня средним;
- `fun emaTrendFromWeightLog(gateway): List<Double>`,
  `isPlateauFromWeightLog(gateway, windowDays=14)` — готовый вход из БД;
- `round1(v)`.

`core/nutrition/.../WeightTrend.kt` (объект) — сборка ряда:
- `data class Entry(id, day, weightKg, source, createdAt)`;
- `data class Series(days, weights, ema, goalKg, plateau)` + `Series.Empty`;
- `fun series(entries: List<Entry>, goalKg: Double?): Series` — collapseByDay +
  EMA по ПОЛНОЙ истории (EMA на префиксах, O(n^2), окно показа не искажает);
- `fun window(series, rangeDays, todayKey): Series` — окно 30/90;
- `fun parseKg(raw): Double?` (0.1..300, запятая).
Переиспользование для других метрик: ema7/collapseByDay generic-по-двойным
значениям, привязка к weight только в именах и в `emaTrendFromWeightLog`.

## 5. Отсутствующие ряды (зафиксировать как «нет»)

- Шаги по часам / почасовая активность: НЕТ. `steps_daily` — только итог суток;
  HC-гейт `totalSteps(start,end)` умеет произвольное окно, но никто часовых
  окон не читает и не хранит.
- Вода: НЕТ временного ряда. `profiles.water_cups` — статичная анкета (0..15
  стаканов); Huawei-ZIP парсит `drinkWater` в `ImportReport.metrics.waterMlByDay`
  (`HuaweiHealthZipImporter.kt:243,403,521`), но в БД НЕ кладётся — ни таблицы,
  ни колонки, ни writers нет. Кандидат: таблица water_daily + writers из
  zip-дампа и HC (`HydrationRecord` в гейт не добавлен).
- HR «обычный» (не пульс покоя), тренировочные сессии, стресс: НЕТ. Huawei-ZIP
  упоминает ключи `{score}/{stressScore}` в комментарии парсера — не парсятся;
  HC-гейт трени/стресс не читает.
- Персональная цель по шагам: НЕТ (заморожена константа 8000, п.16).
- BMR из HC: читался бы (`BasalMetabolicRateRecord`), но vitals_daily по
  замороженному контракту колонок BMR-слота не имеет — явный TODO в
  `HealthConnectGateway.kt:83-85`.

## 6. HC-гейт: что умеет читать и что НЕ ложится в таблицы

`core/health/.../HealthConnectGateway.kt` (suspend-методы; default-реализации
«нет метрики», Android-адаптер `AndroidHealthConnectGateway` переопределяет все):
`totalSteps(start,end)`, `insertWeight(kg,time)` (write),
`sleepSessions(start,end)`, `restingHeartRate`, `hrvAvgMillis`,
`spo2AvgPercent`, `latestBodyFatPercent`, `latestVo2Max`, `latestHeightCm`.
Разрешения: `HealthConnectPermissions.readStepsPermissions +
readWeightWritePermissions + readSleepPermissions + readVitalsPermissions`
(RestingHeartRate, HRV RMSSD, OxygenSaturation, BodyFat, Vo2Max, Height).

Все suspend-читалки УЖЕ ложатся в таблицы (hrv_ms и vo2max — есть в
vitals_daily и пишутся `HcVitalsReader`/`HcDailyMetricsRefresher`). Кандидаты
HC, которые НЕ ложатся: BasalMetabolicRate (TODO выше), HydrationRecord (нет
таблицы и нет метода гейта), обычные HeartRateRecord (только Resting),
ExerciseSession (нет). То есть «hrv/vo2max не ложатся» — неверно, ложатся;
не ложатся BMR/вода/обычный пульс/тренировки.

## 7. Готовность: вердикт по графикам

- Полностью готовы «из коробки» (ряд + range-API + сглаживание или trivial):
  вес (п.4 API), сон (duration+стадии), пуль покоя, SpO2, % жира, шаги (нужен
  ranged-читатель — 15-строчный метод по образцу `SleepRepository.range`).
- Готовы с SQL-агрегатом без смены схемы: ккал/Б/Ж/У по дням (GROUP BY образец
  в `NutritionCollector.dailyTotals`), число приёмов, distance/active_kcal
  (с пометкой «оценка»).
- Линия цели есть: ккал — `norms_daily.target_kcal` (разрежен), шаги — 8000,
  вес — `profiles.goal_weight_kg` (через `WeightRepository.goalWeightKg()`).
- Узкое место истории: sleep/vitals растут только «сегодня+вчера» на запуск —
  длинные ряды возможны лишь из Huawei-ZIP (sleep/rhr/fat/spo2, без hrv/vo2max).
