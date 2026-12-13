# Источники фитнес-данных myfit — разведка и замороженный план

Требование владельца (13.12.2026): «предусмотреть возможность достать и использовать
ВСЕ фитнес-данные, доступные телефону». Док — результат трёх разведывательных роёв
(стоковый Android/Pixel, Huawei/HarmonyOS, открытые форматы). Первоисточники и
уверенность — в логах разведки; здесь только FROZEN-вердикты.

Целевые устройства: Pixel 11 Pro (Android 16, HC = системный модуль) и
Huawei HarmonyOS 4.3 (apk-only, без GMS — Health Connect мёртв).

## 1. Каналы: данные → откуда → цена → без GMS?

| Данные | Канал | Цена | Huawei apk-only | Вердикт |
|---|---|---|---|---|
| Шаги | HC aggregate (Tier hc) / STEP_COUNTER FGS (Tier sensor) | есть | ✅ sensor (кроме HC) | уже в M4 |
| Дистанция, калории Total/Active | HC (native tracking 14+) | S | ❌ → MET-оценка | брать в M4.5 read-only |
| Вес | HC read+write (write есть) | есть | zip/manual | уже в M4 |
| **Сон (сессии + стадии)** | HC `SleepSessionRecord.stages` | S | ⚠️ только ZIP-история | **брать** (read-only, деградация «нет источника») |
| **RHR + HRV (RMSSD)** | HC `RestingHeartRate`/`HeartRateVariabilityRmssd` | S | ❌ | **брать** — тренд-сигнал восстановления |
| Рост | HC `HeightRecord` | S | manual | брать — автозаполнение Mifflin |
| **Тренировки** | HC `ExerciseSessionRecord` (+лапы, duration-агрегат) | M | ❌ | брать (read); свой трекинг — UI M5 |
| %жира / тощая масса | HC `BodyFat`/`LeanBodyMass` read | S | ❌ | брать read-слот (весы/часы пишут) |
| VO2max | HC `Vo2MaxRecord` | S | ❌ | опциональный виджет |
| Гидрация | HC `Hydration` | S | ❌ | вне контракта (решение ТЗ) |
| Glucose/BP/SpO2/темп. | HC vitals | S | ❌ | только record-слоты в абстракции, не UI |
| Стресс | канала нет (в HC типа НЕТ) | — | — | не обещать |
| Питание в HC | `NutritionRecord` write | M | ❌ | feature-flag, не v1 |
| ЧСС realtime | BLE GATT (Heart Rate Profile) напрямую | M | ✅ | фаза 2; интерфейс `HeartRateSource` заложить |
| Переходы активности | GMS Transition API | M | ❌ | низкий приоритет |
| История HC >30 дней | `READ_HEALTH_DATA_HISTORY` + **ZIP-экспорт UI HC (Android 14+)** | S/M | — | ZIP-импортёр = зеркало Huawei-паттерна |

Стоп-лист: Google Fit API (депрекат, смерть до конца 2026), Fitbit Web API
(закрыт 02.11.2026), Strava API (платная подписка разработчика + запрет AI с 06.2026),
Garmin Health API (корпоративный вход/NDA), adb backup (мёртв для target≥31),
root (wipe данных на Pixel = противоречит задаче), ЧСС камерой (PPG — нет API, LOW
точность).

## 2. Huawei: Health Kit ЗАКРЫТ, GDPR-ZIP — единственный канал

Health Service Kit для apk без AppGallery **недоступен**: требует аккаунт разработчика
Huawei + публикацию в AppGallery (или enterprise) + ручную верификацию scopes;
для HarmonyOS официально только материковый Китай. HiHealth — только premium-партнёры.
Content provider `com.huawei.health` защищён. Вывод: ретро-данные с Huawei — только
GDPR-ZIP (`Me → Privacy management → Request your data`).

### ⚠️ BLOCKER: текущий `HuaweiHealthZipImporter` парсит ВЫДУМАННЫЙ формат
Фикстура теста синтетическая; реальный дамп не удовлетворяет парсеру ни в одной
папке. Реальная схема дампа (сверено по 4 независимым парсерам):
- `Health detail data & description/` — записи `{type, deviceCode, samplePoints:
  [{key, value, startTime, endTime}]}`; **startTime — epoch-ms число**, `value` —
  **embedded JSON** (вес `{bodyWeight, bodyFatRate}`, SpO2 `{avgSaturation}`,
  stress `{score}`); ключи: `DATA_POINT_DYNAMIC_HEARTRATE`,
  `DATA_POINT_NEW_REST_HEARTRATE`, `PROFESSIONAL_SLEEP_{SHALLOW,DEEP,DREAM,WAKE,NOON}`,
  `BLOOD_OXYGEN_SATURATION`, `DRINK_WATER`, `WEIGHT_BODYFAT_BROAD`, `SLEEP_RECORD`.
- `Sport per minute merged data & description/` — **главный источник шагов**:
  `sportDataUserData[].sportBasicInfos[].{steps, distance, calorie}` (calorie в
  условных единицах ÷100–1000); записи **триплицируются — дедуп обязателен**
  (ключ key+startTime+endTime).
- `Motion path detail data & description/` — тренировки: GPS/HR в `;`-блобе
  `attribute`, `totalSteps/totalDistance/totalCalories`.
- Дамп — ZIP с паролем (AES).

Фикс-лист парсера (по приоритету): (1) epoch-ms startTime + зона; (2) обход
`records[].samplePoints[]` (ключи в samplePoint, не в record); (3) раскрытие
embedded-JSON в value; (4) merged-папка как источник шагов + дедуп триплов;
(5) метрики сна/HR/SpO2/воды в новые таблицы; (6) `.xls` сводку игнорировать
осознанно.

### Выживание FGS на EMUI/HarmonyOS (онбординг обязателен)
Auto-launch + Secondary launch + Run in background = ON (App launch → Manage
automatically → off); Battery optimization → Don't allow; лок в Recents.
PowerGenie убивает фон — без root лечение только тумблерами.

## 3. Открытые каналы и переносимость

**Брать:**
1. **OMH/IEEE 1752.1-совместимый CSV+JSON слой экспорта** поверх myfit-backup v1
   (LOINC 55423-8 шаги / 29463-7 вес, UCUM, provenance-колонка; профиль
   `timestamp_iso,value,unit,source_app,provenance`). Цена S. Это exit-стратегия и
   будущий FHIR без зависимости.
2. **Импортёры Gadgetbridge-SQLite** (шаги/пульс/сон/SpO2 с Xiaomi/Amazfit/Bangle) и
   **mifit/zepp JSON-экспортов** (Jenwein/mifit, zepp-export) — реальные часы
   владельца без GMS. Направление строго GB→myfit (write-канала в GB нет).
3. **Google Takeout (Fit)** — одноразовый импорт истории: Daily activity CSV +
   Activities TCX. Цена S.
4. **Health Connect ZIP-importer** (экспорт из UI HC на Android 14+) — канал истории
   при переезде/сбросе; формат недокументирован (MED) — парсить по факту дампа.
5. **wger** — открытый хаб: REST (вес/замеры/питание/тренировки) + официальный
   open-source MCP-сервер → эталон и BYO-LLM-партнёр для нашего MCP-слоя.
6. **USDA FoodData Central** — второй food-каталог (CC0, без ODbL-шара) после OFF.
7. Референсы своего MCP: quantified-self-mcp (provenance+caveats),
   health-connect-mcp («raw never to model»).
8. Garmin/Strava — только ручной импорт GPX/TCX из их bulk-export (открытые форматы),
   никаких API.
9. Withings — отложить до появления устройств (щедрый free API, но с 10.2026 серая
   зона).

## 4. Замороженный порядок работ (сверх текущей M4-волны)
1. **M4-fix (BLOCKER): переписать HuaweiHealthZipImporter под реальную схему** +
   golden-фикстура из реального GDPR-дампа (не синтетика).
2. **M4.5 «Все данные телефона» (Pixel)**: расширение HealthConnectSource-контракта —
   сон/RHR/HRV/рост/BodyFat/VO2max (read-only деградация), таблицы
   `sleep_daily`, `vitals_daily`; HC-ZIP-импортёр.
3. **M4.6 (Huawei)**: EMUI-онбординг-экран выживания FGS; импорт метрик из
   реального дампа (сон/HR/SpO2/вода/жиры тела).
4. **M5-рядом**: экспорт-слой OMH-совместимый CSV+JSON; wger-публикация/MCP;
   Gadgetbridge/mifit-импортёры; BLE `HeartRateSource` (фаза 2).
5. Не делать: Fit/Fitbit/Strava/Garmin API, FHIR-SDK в приложении, стресс-метрики,
   ЧСС камерой, hydration-UI.
