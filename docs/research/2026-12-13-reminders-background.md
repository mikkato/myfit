# Фон и напоминания — реестр состояния (2026-12-13)

Запрос владельца (вербатим): «Программа должна иметь возможность работать в
фоновом режиме и уведомлять пользователя (gentle reminder о еде, упражнениях,
воде).» Док фиксирует, что из этого уже есть в коде, чего нет и какие варианты
достойны реализации. Якоря — файл:строка по состоянию репозитория на 13.12.2026.

## 1. Реестр «есть / нет»

| Возможность | Статус | Якорь |
|---|---|---|
| Напоминание о ЕДЕ (ужин 21:30) | **ЕСТЬ** (`DINNER_LOG`) | `core/health/.../Reminders.kt:15` |
| Напоминание о ВЗВЕШИВАНИИ (08:00) | **ЕСТЬ** (`WEIGH_IN`) | `core/health/.../Reminders.kt:16` |
| Напоминание о ВОДЕ | **НЕТ** — ни kind, ни данных | см. п. 4 |
| Напоминание об УПРАЖНЕНИЯХ | **НЕТ** — ни kind, ни журнала тренировок | см. п. 5 |
| Фоновая работа (счёт шагов) | **ЕСТЬ** — FGS `foregroundServiceType="health"` | `core/health/.../sensor/StepCounterService.kt:82`, `app/src/main/AndroidManifest.xml:107-110` |
| Канал уведомлений напоминаний | **ЕСТЬ** `mf_reminders` (IMPORTANCE_DEFAULT) | `app/src/main/kotlin/ru/myfit/ReminderWiring.kt:29,51-62` |
| POST_NOTIFICATIONS в манифесте | **ЕСТЬ** | `app/src/main/AndroidManifest.xml:12` |
| Runtime-запрос POST_NOTIFICATIONS | **НЕТ** — только тихий гейт при показе | `app/src/main/kotlin/ru/myfit/ReminderWiring.kt:73-77` |
| Точное время («в 20:30 ± минута») | **НЕТ** — WorkManager periodic, окно ~15 мин | `core/health/.../ReminderWorker.kt:25-27` (TODO M4) |
| Battery-онбординг Huawei (whitelist/автозапуск) | **НЕТ в коде** — только требование ТЗ | `docs/TZ-MYFIT.md:497,674`; `docs/DATA-SOURCES.md:69-72` |
| last-fired persistence | **НЕТ** — in-process кэш | `core/health/.../ReminderWorker.kt:56-61` (TODO M4 → SettingsKv) |

## 2. Текущий Reminder-контур (как работает)

Слой данных — таблица `mf_reminders (kind PK, enabled, time_local 'HH:MM'|NULL)`
(`core/data/src/main/kotlin/ru/myfit/data/MyFitSchemaV01.kt:339-344`).

- `ReminderKind`: ровно два значения — `DINNER_LOG("dinner_log", "21:30")` и
  `WEIGH_IN("weigh_in", "08:00")` (`:core:health` `Reminders.kt:14-17`). Время
  хранится в `mf_reminders.time_local`, НЕ в SettingsKv; SettingsKv
  (`core/data/.../SettingsKv.kt:10`) используется для прочих настроек
  (например `steps_enabled`, `AppContainer.kt:398`), а не для напоминаний.
- Чистые функции: `parseTimeLocal` (`Reminders.kt:25`), `nextTriggerMs`
  (`Reminders.kt:42,50`), `shouldFireToday` (`ReminderStore.kt:48-52`).
- `ReminderStore(gateway)`: `all()` / `find(kind)` / `set(kind, enabled,
  timeLocal)` с upsert INSERT OR REPLACE (`ReminderStore.kt:12-38`).
- Доставка — **WorkManager PeriodicWorkRequest, период 1 день**, unique name =
  `kind.dbKey`, `ExistingPeriodicWorkPolicy.UPDATE`, `setInitialDelay(nextTriggerMs)`
  (`ReminderWorker.kt:99-105`, `ReminderScheduler.schedule` `:90-106`).
  **Constraints нет никаких** (ни NetworkType, ни BatteryNotLow) — прецедент
  SYNC-DESIGN (`docs/SYNC-DESIGN.md:104-107,534-541`) ссылается на эти же
  строки как на паттерн периодической постановки.
- lib: `androidx.work:work-runtime` **2.11.0** (`gradle/libs.versions.toml:20,46`);
  зависимость подключена в `:core:health` (`core/health/build.gradle.kts:34`).
- Каждое пробуждение воркера проверяет `shouldFireToday` («время наступило
  сегодня И сегодня ещё не срабатывали») и зовёт `ReminderNotifier.show(kind)`
  (`ReminderWorker.kt:34-48`). Notifier/gateway — companion-зависимости,
  устанавливает :app (`ReminderWiring.install`, `ReminderWiring.kt:31-39`;
  `AppContainer.boot` `app/src/main/kotlin/ru/myfit/AppContainer.kt:378`).
- Показ: канал `mf_reminders`, заголовки «Запишите ужин»/«Взвеситесь»
  (нейтральные, ТЗ §4.15), тап → MainActivity с `EXTRA_OPEN_DIARY` /
  `EXTRA_OPEN_WEIGH_IN`, id 4301/4302 (`ReminderWiring.kt:93-110`).
- UI: тумблеры+время в Настройках — `ReminderLine`/`ReminderTimeDialog`
  (`feature/settings/.../SettingsScreen.kt:147-155,225-236,255,301`), состояние
  читается/пишется через `AppContainer.reminderState/setReminder`
  (`AppContainer.kt:326-344`, вызовы `MainScreen.kt:364-375,640-647`).
- ensureChannel-паттерн: идемпотентный `ensureChannel(context)` в companion —
  эталон `StepCounterService.kt:110-121` (канал `mf_health`, IMPORTANCE_LOW),
  та же форма у `ReminderWiring.ensureChannel` (`ReminderWiring.kt:51-62`).

### Точность времени — главный дефект контура

`PeriodicWorkRequest(1 day) + initialDelay(nextTriggerMs)` давит в планировщик
WorkManager: фактическое окно запуска — до ~15 мин после заданного времени, а
на Huawei с агрессивным doze/kill — хуже; после force-stop/перезагрузки
initialDelay не «догоняется» — расписание переставляется только при следующем
холодном старте приложения (`ReminderScheduler.scheduleDefaults` в
`ReminderWiring.install`, `ReminderWiring.kt:37`). В коде это осознанный TODO:
`ReminderWorker.kt:25-27` — «точность до минуты требует exact alarm
(SCHEDULE_EXACT_ALARM)… решение о переходе — на вехе M4». ТЗ §4.15
(`docs/TZ-MYFIT.md:372`) допускает ОБА варианта: «PeriodicWorkRequest/exact
alarm по локальному времени».

Прямых AlarmManager/exact-алармов в репозитории нет вообще: grep по
`AlarmManager|setExactAndAllowWhileIdle|SCHEDULE_EXACT_ALARM|USE_EXACT_ALARM`
даёт только комментарий-TODO в `ReminderWorker.kt:25`. M4-прецедента «exact»
в кодовой базе НЕТ — выбирать придётся с нуля.

### Разрешения и запрос POST_NOTIFICATIONS

Манифест declares: POST_NOTIFICATIONS, FOREGROUND_SERVICE,
FOREGROUND_SERVICE_HEALTH, ACTIVITY_RECOGNITION, CAMERA
(`app/src/main/AndroidManifest.xml:9-14`). Единственный существующий
runtime-launcher в UI — `ACTIVITY_RECOGNITION` для тумблера «Считать шаги»
(`MainScreen.kt:275-283`). **Запроса POST_NOTIFICATIONS нет ни в одной точке**
(ни onboarding, ни Настройки); эффект — на Android 13+ при неотданном
разрешении напоминания молча не показываются (`ReminderWiring.kt:73-77`,
«тихий skip, не краш»). Пользователь включает тумблер напоминания, а уведомлений
не видит — это дыра №1 по UX.

## 3. StepCounterService: закрыт ли вопрос «работа в фоне»

Частично. Это FGS с `FOREGROUND_SERVICE_TYPE_HEALTH`
(`StepCounterService.kt:11,82`), START_STICKY (`:60`), per-sample persist в
`step_counter_state` (`:18-19` — переживает смерть процесса), канал `mf_health`
IMPORTANCE_LOW (`:110-121`), перезапуск после reboot из `AppContainer.boot`
(`AppContainer.kt:388-395`). Он доказывает, что фоновый контур приложения
уметь жить, НО:
- он не решает задачу «напоминание в момент Т» — это другой механизм;
- его выживание на Huawei — нерешённый риск R3 (ТЗ: «EMUI/HarmonyOS убивает
  FGS… silent gaps после doze/kill» `docs/TZ-MYFIT.md:497,674`), а экран
  онбординга whitelist в коде отсутствует (grep по
  `ACTION_APPLICATION_DETAILS|REQUEST_IGNORE_BATTERY_OPTIMIZATIONS|автозапуск`
  — ноль вapp/feature/core).

## 4. Вода: данных нет

- В схеме воды нет. Близкое — `profiles.water_cups INTEGER 0..15`
  (`MyFitSchemaV01.kt:224`) — статичная анкета «сколько стаканов пьёшь», не
  дневник (маппится в `ProfileRepository.kt:53,80,105,125,150`).
- Huawei-ZIP-импортёр **парсит** `drinkWater` в
  `ImportReport.metrics.waterMlByDay`
  (`core/health/.../HuaweiHealthZipImporter.kt:243,403,420,521`; тест
  `HuaweiHealthZipImporterTest.kt:114-115`), но **в БД не кладёт** — таблицы,
  колонки и writers нет (подтверждено независимым ресёрчем:
  `docs/research/2026-12-13-charts-data.md` §5 «Вода: НЕТ временного ряда»).
  DATA-SOURCES обещает фикс: «метрики сна/HR/SpO2/воды в новые таблицы»
  (`docs/DATA-SOURCES.md:66`, пункт 3 M4.6 `:104-105`).
- Health-Connect-гейт `HydrationRecord` не читает (там же, charts-data §5).

Вывод: напоминание о воде строить пока не на чем ПО КАНалу данных (нет ни
фактического ряда, ни даже цели «N мл/день» в norms_daily). Минимально честный
вариант — напоминание-ритуал по расписанию (как dinner_log) + ручной учёт, либо
сначала `water_daily` (таблица + zip-writer + HC HydrationRecord) и только потом
kind `WATER_LOG`.

## 5. Упражнения: журнала тренировок нет

- Таблиц тренировок/сессий/упражнений в схеме нет (полный список CREATE TABLE:
  `MyFitSchemaV01.kt:15-377` — products/food_entries/steps_daily/weight_log/
  sleep_daily/vitals_daily/... ни одной train_*/workout_* таблицы).
- Колонки `train_experience`, `train_goal`, `train_days_pref` есть в `profiles`
  (`MyFitSchemaV01.kt:211-214`), но это анкета; в Profile-модель они даже не
  маппятся (`ProfileRepository.kt:40-41,93`).
- `WorkoutAdvisor` (`core/nutrition/.../WorkoutAdvisor.kt:1-45`) — детерминированный
  генератор НЕДЕЛЬНОГО ПЛАНА (ТЗ §7.3 `myfit_workout_recommend`), чистая функция;
  UI/вызывающего кода нет (grep WorkoutAdvisor вне tests — ноль), факт
  «тренировка состоялась» не пишется nowhere.
- Косвенный сигнал активности есть: шаги (`steps_daily`, Tier-0 FGS/HC) и
  `NeatEstimator` (`core/health/.../NeatEstimator.kt`); «уровень нагрузки»
  сегодня = шаги/MET-оценка, не тренировки.

Вывод: «напоминание об упражнениях» без журнала — это либо (а) ritual-напоминание
по дням недели из `profiles.train_days_pref` (данные анкеты уже есть!), без
отметки выполнения; либо (б) полный контур: таблица `workout_sessions` +
отметка «сделано» + напоминание «в плановый день не отмечено». (а) — S, (б) — M+
и упирается в отсутствие UI плана.

## 6. Huawei-риски (что говорит ТЗ, что в коде)

- Фундамент: нет GMS → нет Health Connect; Huawei Health закрыт
  (`docs/TZ-MYFIT.md:492-501`, лестница Tier 0-3).
- R3 (`docs/TZ-MYFIT.md:674`): FGS silent gaps после doze/kill [MED],
  лечение: battery-whitelist онбординг, daily self-check «данные есть?»,
  fallback ручной ввод/ZIP. В коде онбординга нет.
- DATA-SOURCES `:69-72`: обязательный онбординг-чеклист EMUI — Auto-launch +
  Secondary launch + Run in background = ON (App launch → Manage automatically →
  off), Battery optimization → Don't allow, лок в Recents; PowerGenie убивает
  фон, без root лечение только тумблерами.
- Для напоминаний это означает: на Huawei и WorkManager-периодика, и exact
  alarms одинаково зависят от battery-whitelist; `setExactAndAllowWhileIdle`
  проходит через doze лучше, но не переживает kill процесса приложения без
  автозапуска; `SCHEDULE_EXACT_ALARM` на Android 13/14 требует гранта (на
  Huawei без GMS — обычный grant через Settings, но с 14 API политика ужесточена;
  `USE_EXACT_ALARM` — только будильник-приложения, нам не положен).

## 7. Варианты gentle-напоминаний (что делать)

Три уровня точности (по возрастанию цены/риска):

1. **Как сейчас — WorkManager periodic (окно ~15 мин).** Плюс: переживает reboot
   сам, не требует разрешений кроме POST_NOTIFICATIONS, одинаково живёт на
   Huawei. Минус: «20:30» может прийти в 20:44; на Huawei после kill — ещё хуже.
   Годится для gentle-семантики «когда-нибудь вечером», НЕ годится для «в 20:30».
2. **Hybrid (рекомендуемый)**: `setExactAndAllowWhileIdle(RTC_WAKEUP)` на точку
   + `WorkManager` UNIQUE periodic как резерв раз в сутки (уже есть контур —
   добавить повторную постановку alarm в `doWork` и в boot-приёмник
   `RECEIVE_BOOT_COMPLETED`). Требует: `SCHEDULE_EXACT_ALARM` (declared +
   `canScheduleExactAlarms()`-гейт с переходом в настройки), `USE_EXACT_ALARM`
   НЕ использовать. ТЗ §4.15 прямо разрешает («PeriodicWorkRequest/exact alarm»,
   `TZ-MYFIT.md:372`). Дедупликация срабатываний — перенести `lastFired` из
   in-process кэша (`ReminderWorker.kt:56-61`) в SettingsKv (уже прописанный TODO).
3. **Daily ritual-напоминания без данных-основания** (вода/упражнения «по
   расписанию», не «потому что не выпил»): расширяют `ReminderKind`
   (`WATER_LOG`, `WORKOUT_LOG`), тексты — нейтральные по §4.15. Честно для v1:
   владелец просит gentle-напоминания, а не трекинг факта; привязка к данным —
   после `water_daily`/`workout_sessions`.

Каналы: gentle = **отдельный канал `mf_reminders` оставить IMPORTANCE_LOW?**
Сейчас DEFAULT (`ReminderWiring.kt:58`). Для «gentle» правильнее:
`IMPORTANCE_LOW` (без звука/вибрации, в shade) либо два канала
(«мягкие» LOW + обычные DEFAULT). Эталон тихого канала уже есть —
`StepCounterService.kt:117` (IMPORTANCE_LOW). DND-гейт кода нет и не нужен при
LOW; при желании — `Notification.CATEGORY_REMINDER` уже стоит
(`ReminderWiring.kt:102`).

## 8. Запрос владельца vs реальность на Huawei без GMS

| Просьба | Pixel 11 Pro | Huawei HarmonyOS 4.3 |
|---|---|---|
| «Работать в фоне» | да: FGS health + HC-модуль ОС | да с оговорками: FGS живёт только после whitelist-онбординга (автозапуск, без оптимизации, лок в Recents); без него — silent gaps (R3) |
| Уведомление о еде | да, ±15 мин сейчас; exact — после гибрид-доработки | то же, но точность зависит от battery-whitelist сильнее |
| О воде | возможно только ritual-напоминанием (учёта воды нет) | то же; ретро-вода появится только из перепарсенного ZIP (M4.6) |
| Об упражнениях | ritual-по `train_days_pref` — да; «не выполнено» — нет (сессий негде фиксировать) | то же |

## 9. Открытые вопросы (к владельцу)

1. Точность: достаточно ±15 мин («вечером») или нужны минуты (20:30 → hybrid
   с exact alarm и разрешением SCHEDULE_EXACT_ALARM + его отказ = деградация)?
2. POST_NOTIFICATIONS: где спрашиваем — онбординг или момент первого включения
   тумблера напоминания в Настройках? (сейчас не спрашиваем нигде — дыра).
3. Вода: v1 = ritual-напоминание + ручной учёт стаканов (новая маленькая
   таблица), или ждать `water_daily` из ZIP/HC (M4.6-фикс парсера — блоккер
   DATA-SOURCES §2)?
4. Упражнения: напоминать по дням анкеты `train_days_pref` (данные есть) или
   строить журнал сессий (M+ работы, UI плана пока отсутствует)?
5. Gentle = без звука (IMPORTANCE_LOW) или обычный звук? Два канала или один?
6. Huawei-онбординг (Auto-launch/Battery/Recents экран-инструкция) — делать в
   рамках этой вехи, раз без него ни фон, ни напоминания на Huawei не живут?
7. `lastFired` → SettingsKv (переживает kill, не дублирует уведомление) —
   включить в объём как обязательный fix TODO(M4)?
