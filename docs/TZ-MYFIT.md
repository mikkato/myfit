# ТЗ — myfit: персональный фитнес-трекер + счётчик КБЖУ на Android

Версия: 1.1 · Дата: 2026-12-13 · Статус: решения заморожены · Реализация: не начинать до приёмки этого документа
Пересмотр v1.1: по своду критиков `docs/CRITIQUE-TZ-2026-12-13.md` — решения владельца приняты (фиксы критиков A-B1..M7 + MINOR, C-1..C-11 + MINOR, рамка позиционирования, cut-лист AI-v1, 5 VK-фич). Правки внесены в тело разделов; документ — единый актуальный контракт, без amendment-надстроек.
Репозиторий: `mikkato/myfit` · Пакет/namespace: `ru.myfit` · Язык UI: русский (все пользовательские ошибки — только по-русски)

Документ опирается на 4 верифицированных отчёта (приложение А): порт-инвентаризация MyAssist, MCP-ресёрч, health-ресёрч, OFF-ресёрч. Факты из отчётов цитируются с путями/версиями; там, где отчёт помечает уверенность ниже высокой, стоит пометка **[MED]** / **[LOW]**.

---

## 1. Цели, роли, не-цели v1

**Рамка позиционирования (v1.1, заморожено):** «точно под владельца» — критерий пригодности есть соответствие задачам одного человека, а не «уникальность для рынка». Фото-этикетка и BYO-LLM — удобство и честная бесплатность (свои ключи), а не рыночные дифференциаторы; реально редки три ставки: Huawei-лестница, RU-офлайн-каталог + ВкусВилл-MCP + write-back композиция, детерминированный WorkoutAdvisor (LLM только озвучивает).

### 1.1 Цели v1
1. Дневной дневник питания: записи приёмов пищи с граммовкой, итог ккал/Б/Ж/У за день, распределение по приёмам пищи (завтрак/обед/ужин/перекус).
2. Сканирование штрихкодов (порт `feature/scanner` из MyAssist) → поиск товара/КБЖУ через каскад источников → добавление в дневник.
3. Поиск товаров: офлайн-подсет Open Food Facts (RU), OFF REST, официальный MCP ВкусВилла, ручной ввод/создание товара.
4. Расчёт нормы калорий: Mifflin-St Jeor (ВОО) × коэффициент физической активности (КФА), целевой дефицит/профицит, контроль веса и шагов.
5. Шаги: Health Connect на Pixel; fallback-лестница на Huawei HarmonyOS 4.3 без GMS (см. §2.3, §6.2).
6. ИИ-ассистент питания: любой OpenAI-совместимый эндпоинт по API-ключу, каталог моделей + тестовый запрос (probe), выбор модели после теста, извлечение максимального контекста из метаданных модели, обязательный регулятор контекста; tools: дневник / каталог / расчёт нормы.

### 1.2 Роли (пользователи)
- **Владелец телефона** — единственный пользователь. Один активный профиль (`profiles.id = 1`). Мультипрофильность, синхронизация между устройствами, аккаунты — вне v1.

### 1.3 Не-цели v1 (заморожено)
- Flutter/Dart — НЕ используется (решение пользователя: Kotlin+Compose везде, модули MyAssist портируются 1:1).
- Аккаунты myfit, облачная синхронизация, веб-версия.
- Huawei Health Kit OAuth — только проектируется как адаптер фазы 2 (нет аккаунта разработчика Huawei; см. §6.2 Tier 3).
- Персонализированные тулы ВкусВилла (история заказов, персональные скидки, OAuth 2.0 + PKCE) — фаза 2.
- Уведомления/accessibility-скрейпинг Huawei Health — не поставляем (Tier 4 лестницы: только как per-user DIY, по умолчанию выключено, в v1 не реализуется).
- Готовые блюда/рецепты из ингредиентов (расчёт блюда по составу), подсчёт воды, пульс/сны, тренировки как сущности. Read-only рецепты из каталога ВкусВилл через MCP («рецепт под остаток ккал дня», §7.3, M3) — расчётом блюд не является и под эту не-цель не попадает (v1.1).
- ~~Фотораспознавание блюд~~ — **частично пересмотрено 13.12.2026**: распознавание фото **этикетки** через LLM-vision с экраном коррекции — в scope (§5.4); распознавание произвольных готовых блюд по фото — по-прежнему не-цель.
- iOS, Wear OS, специфика планшетов.
- Платный слой FoodBase (food-bd.com, от 2 990 ₽/мес) — упомянут как опциональный будущий слой, в v1 не интегрируется.
- Open Prices API — в v1 не интегрируется (цены, не КБЖУ; RU-покрытие минимально, проект EU-centric).

---

## 2. Целевые устройства и матрица платформ

### 2.1 Матрица
| Параметр | Pixel 11 Pro (основной) | Huawei HarmonyOS 4.3 (второй) |
|---|---|---|
| Платформа | Android 14+ (Health Connect — модуль ОС, неудаляемый) | HarmonyOS 4.3: представляется как Android 12 / API 31 **[MED]** |
| GMS | есть | нет |
| Health Connect | доступен из коробки, Settings → Privacy → Health Connect | **недоступен** (HC требует Google Play services; без GMS — никак, даже сайдлоадом APK) **[HIGH в отчёте]** |
| Huawei Health → мой app | — | закрыт: нет публичного content provider, SecurityException **[MED-HIGH]** |
| Шаги | Health Connect `StepsRecord` aggregate | Tier 0: собственный `TYPE_STEP_COUNTER` FGS; Tier 1: GDPR ZIP-импорт; ручной ввод |
| Дистрибуция | Google Play | apk-only сайдлоад, без Huawei аккаунта разработчика |
| ABI | arm64-v8a | arm64-v8a (общий фильтр) |

### 2.2 SDK-кортежи (как в MyAssist, заморожено)
- `minSdk = 31`, `compileSdk = 37` (+ `compileSdkMinor = 2`), `targetSdk = 36` (зеркально MyAssist `app/build.gradle.kts`).
- JVM target 17 в app/library; `jvmToolchain(21)` в KMP-модулях и host-тестах.
- `abiFilters "arm64-v8a"` (override `-PmfAbis=...`, по образцу `-PmaAbis`).
- Health Connect требует compileSdk ≥ 36 и AGP ≥ 8.9.1 — выполнены (37 / 9.5.1).

### 2.3 Правило совместимости
Приложение обязано полностью работать на устройстве без GMS и без Health Connect: `HealthConnectClient.getSdkStatus()` проверяется при старте, при недоступности StepSource автоматически деградирует по лестнице (§6.2). Никаких fatal-веток от отсутствия Google-сервисов.

---

## 3. Архитектура модулей Gradle

### 3.1 Список модулей (`settings.gradle.kts`, `rootProject.name = "myfit"`)
```
:app
:core:model        — чистые доменные модели (KMP, jvmSharedMain) [НОВЫЙ, упрощённый порт каркаса]
:core:data         — MyFitDb (raw SQLiteOpenHelper), SettingsKv, SecretCipher [ПОРТ паттерна core/data]
:core:inference    — OpenAI-совместимый LLM-стек [ПОРТ 1:1 из MyAssist]
:core:mcp          — Streamable-HTTP MCP-клиент [ПОРТ из MyAssist, лёгкая абстракция]
:core:catalog      — репозиторий-агрегатор товаров/КБЖУ [НОВЫЙ]
:core:nutrition    — дневник, нормы Mifflin-St Jeor × КФА [НОВЫЙ]
:core:health       — StepSource-абстракция и реализации [НОВЫЙ]
:core:ui           — тема MyFitTheme (по образцу MaTheme), палитры, тип-шкала, иконки [ПОРТ-шаблон core/ui]
:feature:diary     — экран дневника [НОВЫЙ]
:feature:scanner   — сканер ШК [ПОРТ 1:1 из MyAssist]
:feature:ai-chat   — чат с ассистентом + ChatContext (регулятор) [НОВЫЙ экран + ПОРТ ChatContext]
:feature:settings  — эндпоинты LLM, MCP-серверы, источники шагов, экспорт [НОВЫЙ]
```
Паттерны Gradle из MyAssist: feature-модули — `com.android.library` + `org.jetbrains.kotlin.plugin.compose`; KMP-модули — `com.android.kotlin.multiplatform.library` с source-сетами `jvmSharedMain`/`jvmSharedTest` (`jvmSharedMain.dependsOn(commonMain)`, androidMain/jvmMain → jvmSharedMain).

### 3.2 Портируется 1:1 из MyAssist (repo `C:/Users/mikkato/AppData/Local/Temp/myassist`)

**:feature:scanner** ← `feature/scanner/src/main/kotlin/ru/myassist/scanner/`:
| Файл-источник | Объём | Что берём |
|---|---|---|
| `ScannerScreen.kt` | 409 строк | целиком (fullscreen-сканер; двухкадровое подтверждение кода, stop-frame, sweep-анимация, `RESULT_HOLD_MS = 900`) |
| `CodeAnalyzer.kt` | — | `ScanHit(text, formatLabel, box)`, `scanAnnotation(hit)`, `decodeImageProxy(proxy)`, `decodeBitmap(bitmap)`, `scannerFormats` (QR/DataMatrix/Aztec/PDF417/Code128/39/93/Codabar/ITF/**EAN-8/EAN-13/UPC-A**/UPC-E…), `BarcodeReader(Options(tryHarder, tryRotate, tryDownscale))`, reproject в FILL_CENTER |
| `MarkingCodeParser.kt` | — | `parseMarkingCode(raw): MarkingParseResult` (GS1 AI 01/21/8005/91/92/93, GS=ASCII 29, `PlainGtin(gtin14, kind, checksumOk)`, криптохвост никогда не печатается) |
| `ScannerAccess.kt` | — | `hasCameraPermission`, `const val SCANNER_ENABLED = true` (флаг-гейт, переименовать в `MyFitFlags.SCANNER_ENABLED`) |
| `src/main/AndroidManifest.xml` | — | `CAMERA` permission + `uses-feature android.hardware.camera required=false` |
| тесты `CodeAnalyzerTest.kt` (96 L), `MarkingCodeParserTest.kt` (129 L) | — | перенос как есть (чистый JUnit4, без Android-зависимостей) |

**НЕ портируем:** `DocScannerScreen.kt` (скан документов — вне скоупа myfit).
Зависимости модуля (точные алиасы `gradle/libs.versions.toml` MyAssist): `camera = "1.5.1"` (`androidx.camera:camera-{core,camera2,lifecycle,view}` — **без camera-video**, решение ADR-003: добавление требует знака владельца), `zb = "3.2.1"` (`io.github.zxing-cpp:android`) — Apache-2.0, pinned. Декод полностью на устройстве, кадр никуда не отправляется. Связь `:core:model` + `:core:ui` (`MaIcons`/`MaText`) тривиально заменяется на наши аналоги; API `ScanHit`/`scanAnnotation`/`decodeImageProxy` — 1-в-1. Кадр декодится на dedicated single-thread daemon executor `"scanner-decode"` + `AtomicBoolean` in-flight guard; единый `ResolutionSelector(RATIO_4_3_FALLBACK_AUTO_STRATEGY)` для Preview+ImageAnalysis; `STRATEGY_KEEP_ONLY_LATEST`.

**:core:inference** ← `core/inference` (KMP, только `jvmSharedMain`, нулевые Android-импорты, зависимости: coroutines-core + `org.json`), файлы портируются 1:1 с заменой `ru.myassist` → `ru.myfit`:
- `EndpointConfig.kt` — `EndpointConfig(baseUrl, apiKey, model, connectTimeoutMs=15_000, readTimeoutMs=300_000, temperature=0.3, maxTokens=4_096, reasoningEffort, enableThinking, contextWindow=DEFAULT_CONTEXT_WINDOW, capabilities)`; `DEFAULT_CONTEXT_WINDOW = 32_768`; ключ — только Keystore-шифр.
- `EndpointUrl.kt` — `normalize/chatCompletions/models/isUsable/isPlainHttpAllowed` (http:// только localhost/127.0.0.1/10.0.2.2/192.168.*/10.*).
- `HttpTransport.kt` — рукописный `java.net.HttpURLConnection` (без Retrofit/OkHttp), User-Agent `myfit/0.1 (Android)`, редиректы без утечки `Authorization`, маппинг ошибок в `InferenceError.{Network,Protocol,Auth,RateLimit(retryAfter),Server,BadRequest}`.
- `ChatEngine.kt` — `EngineCapabilities(toolCalling, vision, jsonMode, probed)`, `RemoteChatEngine`, `vmKey` меняется при смене эндпоинта/ключа, deep-thinking только в `ReasoningMode.DEEP`.
- `ConnectionProbe.kt` — проба stages **models → generation → tool_calling → json_mode** (+ в myfit пятый этап `vision`, §7.2 п.6; бюджеты `GENERATION_TOKENS=512, TOOL_TOKENS=256, JSON_TOKENS=512`; tool-probe — фиктивная функция `mf_ping` [в порту переименовать с `ma_ping`]; `resolveModel(requested, available): ModelChoice` с fallback).
- `ModelCatalog.kt` — `{"data":[…]}` или `{"models":[…]}`, `id` fallback `name`, отсев `mode=embedding|rerank`, 401/403→Auth, 404→Protocol, 429→RateLimit(Retry-After).
- `ModelInfo.kt` — `MODEL_INFO_CONTEXT_KEYS = [context_length, max_model_len, context_window, context, max_context_length, max_input_tokens, n_ctx]`, `REASONING_KEYS`, `contextLimitFor(selectedId, models, fallback)`, `clampContextToCap`; cap берётся из **подтверждённой выбранной** модели (фикс W6).

**:core:mcp** ← `core/mcp/src/main/kotlin/ru/myassist/mcp/` (`McpClient.kt`, `McpModels.kt`, `McpChatTools.kt`): Streamable-HTTP JSON-RPC 2.0 поверх `HttpURLConnection` POST, `Accept: application/json, text/event-stream`, разбор plain JSON и SSE-обёртки (`parseMcpBody`), `Mcp-Session-Id` capture/replay, лимит тела `MAX_RESPONSE_BYTES = 8 MiB`, timeouts connect 10 s / read 60 s, флоу `initialize() → notifications/initialized → listTools() → callTool()`. `McpChatTools(servers)`: `definitions()` из tools-cache (read-only фильтр `looksWriteLike`), `execute(qualifiedName, args)`;qualified-имя `mcp_<slug>_<tool>` ≤64 символов. **Отличие от донора (заморожено):** персист серверов — не SharedPreferences, а таблица `mcp_servers` (§4); токены — `SecretCipher` с префиксом `enc:v1:`. `GatewayClient.kt` не переносится. `android.util.Base64/Log/Context` — вынести в тонкий androidMain-адаптор (замечание порт-инвентаря).

**:core:data (паттерн, не файл)** ← `core/data/src/androidMain/kotlin/AgentDb.kt` (411 строк):
- raw `SQLiteOpenHelper` **без Room/SQLDelight**, WAL в `onConfigure.enableWriteAheadLogging()`;
- идемпотентные версионированные схемы `object XxxSchemaVNN { val statements: List<String> }` в `jvmSharedMain` (`CREATE TABLE IF NOT EXISTS …`), вызываются из `onCreate` и `onUpgrade { if (oldVersion < NN) }`;
- host-тесты на реальном SQLite через `org.xerial:sqlite-jdbc:3.41.2.2`;
- FTS4 (FTS5 запрещён прецедентом MyAssist v11);
- настройки — SharedPreferences KV (`SettingsKv`), секреты — `SecretCipher`/`SecretCodec` (Android Keystore), неудачное декодирование сохраняет шифр (никогда не перезаписывает пустотой).
- `AgentDb` → `MyFitDb`, схема `MyFitSchemaVNN`.

**DI и навигация (паттерны MyAssist, заморожено):**
- Никаких Hilt/Koin: ручной composition root `class AppContainer(private val app: Application)` с lazy-синглтонами (образец `app/src/main/kotlin/ru/myassist/AgentApp.kt:234`).
- Single-Activity Compose, **без androidx.navigation**: состояние табов + полноэкранные оверлеи (сканер, карточка товара) — Saver-backed флаги в `Overlays.kt` (образец `scannerOpen`), рендер через `MainScreen.kt`.
- `:core:ui` — MyFitTheme по образцу `core/ui/src/main/kotlin/ru/myassist/ui/` (`MaTheme.kt` → `MyFitTheme`, палитры light/dark/amoled в `:core:model`, тип-шкала `MaText` → `MfText`, `MaIcons` → `MfIcons`, `MaOverlayScreen`, `MaConfirm`). haze/glassmorphism в v1 **не берём** (упрощение; RenderEffect на minSdk 31 доступен, если понадобится позже).

### 3.3 Новые модули — ответственности
- **:core:nutrition** — CRUD дневника, агрегаты дня, meal types, нормы: `MifflinStJeor.bmr(sex, weightKg, heightCm, ageYears)` = ♂ `10W + 6.25H − 5A + 5`, ♀ `10W + 6.25H − 5A − 161` **[HIGH: Frankenfield 2005, PMID 15883556 — MSJ попадает в ±10% измеренного RMR чаще аналогов]**; `targetKcal = bmr × КФА ± корректировка цели`. **Кэтч-Мак-Олди (заморожено, требование владельца 13.12): `bmr = 370 + 21.6 × LBM`, `LBM = W × (1 − BF%)`** — точнее при известной композиции тела; включается автоматически при наличии `body_fat_pct` (формула 'auto'; стандартная формула Katch-McArdle **[HIGH]**). Оценка BF по окружностям (шея/живот/бедро, метод US Navy, общепринятый полевой метод **[HIGH]**): m `495/(1.0324−0.19077·log10(живот−шея)+0.15456·log10(рост))−450`, f `495/(1.29579−0.35004·log10(живот+бедро−шея)+0.221·log10(рост))−450` (см; log10) — только как подсказка «оценить % жира», результат идёт в поле BF с пометкой «оценка». Альтернативная формула в настройках: Harris-Benedict (revised) — систематически завышает ВОО, оставлена как выбор спортсменов **[HIGH]**. КФА по схеме МР 2.3.1.2432-08: низкая ≈1.4 / средняя ≈2.0 / высокая ≈2.5 **[MED: МР подтверждён через fcgie.ru PDF; точные формулы сторонних приложений не верифицированы]** — пользователь выбирает из 5 градаций (1.4 / 1.55 / 1.7 / 2.0 / 2.4; заморожено как дефолтная шкала приложения). Пересчёт `norms_daily` при правках профиля — только с сегодня, прошедшие дни не переписываются (v1.1, A-MINOR). Computed `target_kcal` не ниже пола 1200 ккал (Ж) / 1500 ккал (М); ниже — только ручной override с явным предупреждением (§5.5, гейт РПП C-11, v1.1). «Норма по активности дня» (тумблер, v1.1, A-M3): `target = BMR × 1.4 + active_kcal` за день (Pixel — HC `ACTIVE_CALORIES_TOTAL`; Huawei — своя MET-оценка из `steps_daily.active_kcal`). Чистый Kotlin в `jvmSharedMain` (если модуль KMP) или plain `src/main/kotlin` — **заморожено: plain android.library, чистые функции вынесены в `:core:model` для JVM-тестирования**.
- **:core:catalog** — `CatalogRepository` — агрегатор-каскад (§5.3): таблица каталога + user-надстройка → RU-подсет → OFF REST → ВВ MCP → ручной ввод; `OffRepository` (изолирует миграцию v2→v3), `VkusvillMcpSource`, write-queue OFF, импортёр дампа.
- **:core:health** — `interface StepSource { suspend fun todaySteps(): StepReading; val id: String; val available: Boolean }` + реализации `HealthConnectSource`, `HuaweiSensorSource`, `GdprZipImporter`, `ManualSource`; `HealthRepository` выбирает активный по приоритету (см. §6.2); аналогично `WeightSource`.
- feature-модули — экраны Compose, состояние во ViewModel, никакого сетевого кода (весь I/O в core).

---

## 4. База данных

Одна база `myfit.db`, `class MyFitDb(context) : SQLiteOpenHelper(context, "myfit.db", null, VERSION=1)`, WAL, все DDL — `object MyFitSchemaV01 { val statements: List<String> }` в идемпотентном стиле (`IF NOT EXISTS`), хост-тест на sqlite-jdbc. **Замороженное решение: никакого Room** — «Room-кэш» из OFF-ресёрча реализуется эквивалентными SQLite-таблицами этого же файла (bulk-импорт 38k строк одной транзакцией; два DB-движка в одном приложении запрещены). Настройки — SharedPreferences (`mf_settings`), секреты — Keystore (`enc:v1:`), НЕ в БД plaintext.

Соглашение: времена — epoch millis (INTEGER) плюс человекочитаемая дата `TEXT 'YYYY-MM-DD'` там, где нужен группировочный ключ; `day` — локальная дата устройства (v1.1, A-MINOR), граница суток 04:00 (§5.1); деньги/граммы — REAL. V01 финален: приложение ещё не собиралось, все v1.1-колонки и таблицы входят сразу в `MyFitSchemaV01`.

### 4.1 `products` — кэш справочных товаров (OFF/дампы/ВВ; НЕ пользовательских)
```
id            INTEGER PRIMARY KEY AUTOINCREMENT
gtin          TEXT UNIQUE            -- нормализованный OFF-код (см. §5.2); NULL для ВВ-товаров без EAN в выдаче
source        TEXT NOT NULL CHECK (source IN ('dump','off','vv'))
external_id   TEXT                   -- id в источнике (id товара ВВ; = gtin для OFF)
name          TEXT NOT NULL
brand         TEXT
kcal_100g     REAL NOT NULL
protein_100g  REAL, fat_100g REAL, carb_100g REAL
sugars_100g   REAL, sat_fat_100g REAL
nutrition_per TEXT NOT NULL DEFAULT '100g'   -- '100g' | 'serving'
serving_g     REAL
nutriscore    TEXT
image_url     TEXT
source_updated_t INTEGER             -- last_modified_t источника
fetched_at    INTEGER NOT NULL
```
Индексы: `idx_products_gtin` (UNIQUE покрывает), `CREATE INDEX idx_products_source ON products(source, external_id)`. FTS4: `CREATE VIRTUAL TABLE products_fts USING fts4(name, brand, content='products', notindexed=...)`, триггеры синхронизации (прецедент MyAssist: FTS4).

### 4.2 `user_products` — пользовательские товары (ODbL-изоляция, §8.3)
```
id            INTEGER PRIMARY KEY AUTOINCREMENT
gtin          TEXT                   -- может не быть; UNIQUE WHERE gtin IS NOT NULL (частичный индекс)
name          TEXT NOT NULL
brand         TEXT
kcal_100g     REAL NOT NULL
protein_100g  REAL, fat_100g REAL, carb_100g REAL
sugars_100g   REAL, sat_fat_100g REAL
nutrition_per TEXT NOT NULL DEFAULT '100g'
serving_g     REAL
off_push_status TEXT                 -- NULL | 'pending' | 'pushed' | 'failed' | 'rejected'
portion_unit  TEXT                   -- (v1.1, A-M6) текстовая порция: 'шт' | 'мл' | 'ст. ложка' | свободный текст; NULL = граммы
portion_g     REAL                   -- (v1.1, A-M6) вес одной порции в граммах для пересчёта шт/мл → г
created_at    INTEGER NOT NULL, updated_at INTEGER NOT NULL
```
Хранится **отдельной надстройкой** поверх справочных данных: OFF-данные никогда не смешиваются с собственной базой (требование ODbL share-alike, tutorial «Local caching»).
Экран CRUD — «Мои товары» (§9.1.5, v1.1, A-M5): правка/удаление/копирование, override-справочных данных по тому же gtin (см. правило приоритета §8.2).

### 4.3 `product_sources` — привязка одного товара к нескольким источникам
```
id           INTEGER PRIMARY KEY AUTOINCREMENT
product_ref  TEXT NOT NULL           -- 'off:<gtin>' | 'vv:<id>' | 'dump:<gtin>' | 'usr:<id>'
source       TEXT NOT NULL, external_id TEXT NOT NULL
raw_json     TEXT                    -- сырой ответ (ВВ properties, OFF nutriments)
fetched_at   INTEGER NOT NULL, UNIQUE(source, external_id)
```

### 4.4 `off_cache` — HTTP-кэш ответов OFF
```
code             TEXT PRIMARY KEY    -- нормализованный gtin
json             TEXT NOT NULL       -- обрезанный fields= ответ
fetched_at       INTEGER NOT NULL
last_modified_t  INTEGER
hit_count        INTEGER DEFAULT 0
```
TTL 30 дней; инвалидация по `last_modified_t` дампа при его обновлении. Обязателен: лимит OFF 15 req/min делает кэш не опциональным, а архитектурным требованием.

### 4.5 `food_entries` — дневник
```
id             INTEGER PRIMARY KEY AUTOINCREMENT
day            TEXT NOT NULL                    -- 'YYYY-MM-DD' локальной даты
meal_type      TEXT NOT NULL CHECK (meal_type IN ('breakfast','lunch','dinner','snack'))
product_ref    TEXT NOT NULL                    -- см. product_sources.product_ref
product_name   TEXT NOT NULL                    -- снапшот на момент внесения
grams          REAL NOT NULL CHECK (grams > 0)
kcal           REAL NOT NULL                    -- снапшот: посчитанные на grams
protein_g      REAL NOT NULL, fat_g REAL NOT NULL, carb_g REAL NOT NULL
per_100g_snapshot INTEGER NOT NULL               -- базис, из которого считали (REAL-семантика: 100.0 или масса порции; v1.1, A-MINOR)
batch_id       TEXT                              -- (v1.1, A-M7) id пакета одной записи: «Добавить весь план» / undo-батч; одиночные записи — NULL
created_at     INTEGER NOT NULL, deleted_at INTEGER           -- soft delete
```
Индексы: `idx_entries_day (day, meal_type)`, `idx_entries_product (product_ref)`, `CREATE INDEX idx_entries_batch ON food_entries(batch_id)` (v1.1). Итоги за день — SQL-агрегат `SUM(...) GROUP BY`, не денормализованный счётчик.
Undo батча (v1.1, A-M7): все записи одного `meal_plan_create` получают один `batch_id`; «Отменить план» в превью и в дневнике удаляет soft-delete'ом весь батч; кнопка активна **24 ч** после добавления (потом — только поштучное удаление). Нерезолвленные позиции плана в БД **не пишутся** до ручной правки пользователем.

### 4.6 `steps_daily`
```
day          TEXT PRIMARY KEY                     -- 'YYYY-MM-DD'
source       TEXT NOT NULL CHECK (source IN ('hc','sensor','zip','manual'))
steps        INTEGER NOT NULL CHECK (steps >= 0)
distance_m   REAL                                  -- своя оценка: шаги × длина шага из профиля
active_kcal  REAL                                  -- своя MET-оценка (данные Huawei остаются в Huawei Health)
updated_at   INTEGER NOT NULL
```
Один день — одна каноническая строка; конфликт источников решается приоритетом активного StepSource (не max() — иначе задвоение).

### 4.7 `weight_log`
```
id         INTEGER PRIMARY KEY AUTOINCREMENT
day        TEXT NOT NULL, weight_kg REAL NOT NULL CHECK (weight_kg BETWEEN 20 AND 400)
source     TEXT NOT NULL CHECK (source IN ('manual','hc','zip'))
created_at INTEGER NOT NULL, UNIQUE(day, source)
```

### 4.7b `body_photos` (визуальная оценка тела, §5.5; v1.1 — усечена по cut-листу: лицо вырезано, оценки окружностей по фото вырезаны)
```
id            INTEGER PRIMARY KEY AUTOINCREMENT
kind          TEXT NOT NULL CHECK (kind IN ('front','back'))  -- тело в фас / тело в спину (face вырезан v1.1)
photo_path    TEXT NOT NULL            -- files/body_photos/<id>_<kind>.jpg (сжатое, ориентация исправлена)
taken_at      INTEGER NOT NULL
assess_json   TEXT                     -- сырой JSON LLM-оценки (аудит/повторный пересчёт без запроса)
assessed_model TEXT                    -- model@endpoint на момент оценки
prompt_ver    TEXT                     -- (v1.1, C-MINOR) версия шаблона промпта для аудита
est_body_fat_pct REAL, est_bmi_class TEXT          -- извлечённые оценки (могут быть NULL); somatype/est_measurements вырезаны v1.1
confidence    REAL                     -- 0..1 сводная — только как UI-подсказка (некалиброван, C-3)
applied_at    INTEGER                  -- когда пользователь подтвердил и значения легли в profiles
applied_fields TEXT                    -- CSV какие поля profiles обновлены
UNIQUE(kind, taken_at)
```

### 4.8 `profiles` (синглтон) и `norms_daily`
```
profiles:
  id            INTEGER PRIMARY KEY CHECK (id = 1)
  sex           TEXT NOT NULL CHECK (sex IN ('m','f'))
  birth_date    TEXT NOT NULL                     -- 'YYYY-MM-DD'; возраст = derived
  height_cm     REAL NOT NULL
  weight_log_ref                          -- текущий вес — из weight_log (§4.7), в profiles не дублируется
  body_fat_pct  REAL                              -- опц.; при наличии включает формулу Кэтч-Мак-Олди (§3.3)
  bf_source     TEXT NOT NULL DEFAULT 'manual' CHECK (bf_source IN ('manual','photo'))  -- (v1.1, C-1) происхождение % жира на уровне поля; при 'photo' Katch-auto НЕ включается (плашка «подтвердите % жира измерением»)
  goal_weight_kg REAL                             -- (v1.1, A-M4) целевой вес для тренда/плато-баннера
  neck_cm       REAL, waist_cm REAL, hip_cm REAL  -- опц. ок. окружности — ТОЛЬКО ручной ввод (сантиметр): оценка BF по окружностям ВМС флота США как подсказка калькулятора (§3.3); оценки окружностей по фото вырезаны из v1 (cut-лист)
  activity      TEXT NOT NULL                     -- ключ шкалы КФА: 'a14','a155','a17','a20','a24'
  formula       TEXT NOT NULL DEFAULT 'auto'      -- 'auto' (Katch при наличии BF, иначе MSJ) | 'msj' | 'hb' | 'katch'
  goal          TEXT NOT NULL DEFAULT 'maintain'  -- 'loss' | 'maintain' | 'gain'
  kcal_delta_pct INTEGER NOT NULL DEFAULT 0       -- дефицит/профицит, диапазон −25..+20
  stride_cm     REAL                              -- для дистанции из шагов (заморожено: stride = рост×0.415)
  target_kcal_override INTEGER                     -- ручной переопределённый таргет, иначе computed
  -- параметры для AI-поддержки (все опциональны, заполнение шагами, не блокер v1):
  train_experience TEXT                            -- 'none' | 'beginner' | 'intermediate' | 'advanced'
  train_goal    TEXT                              -- 'health' | 'fat_loss' | 'muscle_gain' | 'endurance' | 'mobility'
  equipment     TEXT                              -- JSON-массив: 'none','bodyweight','dumbbells','bands','gym_full'…
  train_days_pref INTEGER                          -- желаемых тренировок/нед 1..6
  health_notes  TEXT                              -- свободный текст: ограничения, травмы, хронические (только на устройстве; в LLM-запрос уходит только если пользователь включил тумблер «учитывать в ассистенте», §10)
  problem_zones TEXT                              -- CSV «zone:severity,…» по §5.6 (zone из фиксированного списка 10 зон, severity low|medium); в v1 источник — только ручной выбор (AI-предложения ≤3 без high — v1.1); источник AI-значений в истории — body_photos.assess_json
  -- анкета для точного AI-профилирования (v1.2, анкета владельца 13.12; все колонки nullable, заполнение пошагами, не блокер):
  activity_type TEXT                              -- (v1.2, анкета владельца 13.12) тип дневной активности: 'office' | 'on_foot' | 'physical' | 'shift'
  typical_meals TEXT                              -- (v1.2, анкета владельца 13.12) JSON-массив строк — типичные блюда
  meal_freq INTEGER                               -- (v1.2, анкета владельца 13.12) приёмов пищи в день 2..6
  snack_habit TEXT                                -- (v1.2, анкета владельца 13.12) 'none' | 'sweet' | 'salty' | 'mixed'
  water_cups INTEGER                              -- (v1.2, анкета владельца 13.12) стаканов воды в день 0..15
  sleep_hours INTEGER                             -- (v1.2, анкета владельца 13.12) часов сна 0..14
  alcohol TEXT                                    -- (v1.2, анкета владельца 13.12) 'none' | 'occasional' | 'weekly'
  smoking TEXT                                    -- (v1.2, анкета владельца 13.12) 'no' | 'yes' | 'quit'
  diet_style TEXT                                 -- (v1.2, анкета владельца 13.12) 'none' | 'vegetarian' | 'vegan' | 'halal' | 'keto' | 'paleo' | 'intermittent_fasting'
  food_dislikes TEXT                              -- (v1.2, анкета владельца 13.12) CSV через запятую — нелюбимые продукты
  cooking_style TEXT                              -- (v1.2, анкета владельца 13.12) 'home' | 'canteen' | 'delivery' | 'mixed'
  updated_at    INTEGER NOT NULL

norms_daily:   -- расчёт на каждый день (для графика «норма vs факт»)
  day TEXT PRIMARY KEY, bmr REAL NOT NULL, kfa REAL NOT NULL,
  target_kcal REAL NOT NULL,
  protein_g REAL, fat_g REAL, carb_g REAL          -- сплит 30/30/40 % ккал (замороженный дефолт)
```

### 4.9 `mcp_servers` (замена SharedPreferences-хранилища донора)
```
id                 INTEGER PRIMARY KEY AUTOINCREMENT
name               TEXT NOT NULL
url                TEXT NOT NULL
token_cipher       TEXT                 -- SecretCipher enc:v1:; NULL = анонимный сервер
username           TEXT                 -- непустой → HTTP Basic username:token
auth_scheme        TEXT DEFAULT 'bearer'
protocol_version   TEXT DEFAULT '2025-03-26'   -- заголовок MCP-Protocol-Version (§6.3)
enabled            INTEGER NOT NULL DEFAULT 1
chat_read_tools_only INTEGER NOT NULL DEFAULT 1
exposed_to_chat    INTEGER NOT NULL DEFAULT 1
tools_cache        TEXT                 -- кэш tools/list JSON (обновляется кнопкой «Проверить»)
updated_at         INTEGER NOT NULL
```
`toString()` маскирует токен (первые 4 символа + «…» — переносится из донора).

### 4.10 `llm_endpoints`
```
id              INTEGER PRIMARY KEY AUTOINCREMENT
base_url        TEXT NOT NULL
api_key_cipher  TEXT NOT NULL            -- Keystore, расшифровка только на запрос
model           TEXT                     -- выбранная из каталога эндпоинта ПОСЛЕ probe
context_window  INTEGER NOT NULL         -- из ModelInfo/probe; fallback 32768
capabilities_json TEXT                   -- EngineCapabilities после пробы
temperature     REAL DEFAULT 0.3, max_tokens INTEGER DEFAULT 4096
enabled         INTEGER NOT NULL DEFAULT 1
last_probe_json TEXT, last_probe_at INTEGER
created_at      INTEGER NOT NULL
```

### 4.11 `write_queue` — очередь WRITE в OFF (рекомендация OFF: очередь + экспоненциальный backoff)
```
id          INTEGER PRIMARY KEY AUTOINCREMENT
kind        TEXT NOT NULL CHECK (kind IN ('off_create','off_edit','off_image'))
code        TEXT NOT NULL                -- нормализованный gtin
payload_json TEXT NOT NULL               -- поля nutriment_* / multipart-описатель
images_dir  TEXT                         -- JPEG во filesDir для off_image
attempts    INTEGER NOT NULL DEFAULT 0
next_try_at INTEGER NOT NULL
status      TEXT NOT NULL DEFAULT 'pending'  -- 'pending'|'done'|'failed'
last_error  TEXT, created_at INTEGER NOT NULL
```
Backoff: `60s × 2^attempts`, потолок 24 ч; `failed` после 8 попыток (не ретраить 4xx, кроме 429 — экспоненциальный на 429/5xx).

### 4.12 `ai_messages` — история чата ассистента
```
id         INTEGER PRIMARY KEY AUTOINCREMENT
thread_id  INTEGER NOT NULL DEFAULT 1
role       TEXT NOT NULL CHECK (role IN ('system','user','assistant','tool'))
content    TEXT NOT NULL
created_at INTEGER NOT NULL
```
Обрезку при отправке делает ChatContext (§7.4); полная история хранится локально.
**Правило изображений (v1.1, C-MINOR):** base64-изображения в `content` **не храним** — в БД идёт текстовый placeholder («[фото этикетки]» / «[фото тела]»); бинарники живут только в filesDir по своим политикам (§5.4/§5.5). Для будущего image-контента в истории заложить правило trim: при сборке запроса старые image-блоки вырезаются раньше текстов (интерфейс `trimHistory` учитывает вес image-частей).

### 4.13 `step_counter_state` — сырьё Tier-0 сенсора Huawei
```
id             INTEGER PRIMARY KEY CHECK (id = 1)
last_raw       INTEGER NOT NULL          -- последнее значение TYPE_STEP_COUNTER
boot_count     INTEGER NOT NULL DEFAULT 0 -- перезагрузок обработано (raw < last → new baseline)
last_day       TEXT NOT NULL, last_day_total INTEGER NOT NULL
updated_at     INTEGER NOT NULL
```

### 4.14 `scan_miss_queue` — очередь незаполненных кодов (v1.1, A-B2)
```
code        TEXT PRIMARY KEY    -- нормализованный gtin отсканированного MISS-кода
gtin_norm   TEXT                -- (дублирует code после нормализации; поле оставлено для кодов, пришедших из DataMatrix)
scanned_at  INTEGER NOT NULL
filled      INTEGER DEFAULT 0   -- 1 = товар добит вручную/через фото-этикетку/из сети после постановки
```
Правило: после **3 MISS подряд** в сессии сканирования коды пишутся сюда, пользователю предлагается «заполнить позже» и вернуться к скану. Экран очереди — в Настройки → Данные («Незаполненные коды»): список с датой, тап → обычный оффер-экран §5.3.4 (фото этикетки / вручную), успешное заполнение ставит `filled=1`.

### 4.15 `mf_reminders` — напоминания (v1.1, A-M2; работа — M4)
```
kind        TEXT PRIMARY KEY    -- 'dinner_log' | 'weigh_in'
enabled     INTEGER             -- тумблер
time_local  TEXT                -- 'HH:MM' локального времени; дефолты: dinner_log 21:30, weigh_in 08:00
```
Доставка — WorkManager (уже в стеке §11.1) через `PeriodicWorkRequest`/exact alarm по локальному времени; при смене времени — пересчёт расписания. Уведомление кликабельно → Дневник (для `dinner_log`) / диалог «Взвеситься» (для `weigh_in`). Никакого трек-текста про еду/тело в заголовках — нейтральные формулировки («Записать ужин», «Данные на сегодня»).

---

## 5. Поток сканирования штрихкода

### 5.1 Конвейер
0. **Граница суток — 04:00 (v1.1, A-MINOR):** «сегодня» и ключ `day` считаются от локального порога 04:00, а не от полуночи: поздний ужин в 01:30 попадает в предыдущий день, а не в «перекус следующего дня». Часы угадывания приёма пищи (§5.3) при этом не сдвигаются.
1. `ScannerScreen` (порт): CameraX Preview+ImageAnalysis → `decodeImageProxy` на потоке `scanner-decode` → подтверждение **двумя идентичными детектами в последовательных кадрах** → стоп-кадр, свип, через 900 мс `onDecoded(ScanHit)`. В myfit `onDecoded` ведёт не в чат (как в MyAssist), а в `CatalogLookup` (оверлей карточки товара с граммовкой).
2. Классификация формата: линейный (EAN-8/13, UPC-A/E) → код товара как есть; **DataMatrix («Честный ЗНАК»)** → `MarkingCodeParser.parseMarkingCode(raw)`: `Parsed.code.gtin` (AI 01) или `PlainGtin(gtin14)` → использовать GTIN, отбросив ведущий 0 → EAN-13. Криптохвост (AI 91/92) и серийник (AI 21) **никогда не отправляются и не сохраняются** (правило GIS MT: коды маркировки не хранятся/не пересылаются; в UI показывается только результат поиска). Парсинг GS1 AI(17)/(11) → подсказка «срок годности» в карточке (опционально). Не удалось разобрать → ручной ввод (официальный escape hatch OFF-гайда). Факт-коррекция (v1.1, свод Б): «Честный ЗНАК» с дек-2025 сам показывает состав по DataMatrix-коду, а приложение ВкусВилла умеет сканировать ШК — наш парсинг AI(01) не уникален (и не конфликтует); ценность myfit — единый каскад в дневник, а не сам парсинг.
3. Кадр и расшифрованный код (кроме криптохвоста) в сеть не отправляются, кроме самих запросов поиска по §5.3.

### 5.2 Нормализация GTIN (правила OFF)
- EAN-8 — сжатый EAN-13 (5 ведущих нулей); UPC-A (12) → EAN-13 ведущим 0; ≤7 цифр после снятия ведущих нулей → паддинг до 8; 9–12 цифр → паддинг до 13.
- **Запрос в API шлём как отсканировано** (сервер нормализует сам), **в БД храним нормализованным** (иначе cache-key разъедется с ответом API) — оба правила заморожены.
- Валидация контрольной цифры (алгоритм переносится вместе с тестами) — предупреждение, не блокировка (миримся с кривыми кодами производителей).
- Коды с префикса `200` (внутренние OFF-коды без баркода) — не создаём, при встрече не ищем.

### 5.3 Каскад поиска товара (замороженный порядок, общий для скана и ручного поиска)
```
1. Локальная БД: user_products (gtin/name FTS) → products (+products_fts по имени)
2. OFF: off_cache (hit по TTL) → miss: GET https://world.openfoodfacts.org/api/v2/product/{barcode}.json?fields=...
   (RU-зеркало ru.openfoodfacts.org как фолбэк-домен; net/in-зеркала сегодня таймаутят — закладывать retry по зеркалам)
3. status 0 («product not found») → ВкусВилл MCP vkusvill_product_barcode (валидирует ^\d{13}$)
4. всё пусто → оффер-экран развилка (заморожено): «Товара нет» → две равноправные кнопки:
   a) **«Сфотографировать этикетку»** → §5.4 распознавание КБЖУ через LLM-vision;
   b) «Заполнить вручную» — финальный fallback, доступен с любого шага.
   В обоих случаях результат: локальный товар в user_products (всегда, мгновенно, работает офлайн), плюс
   предложение отправить в OFF: карточка КБЖУ с этикетки → write_queue('off_create')
   (POST /cgi/product_jqm2.pl, user_id+password в POST-теле; если баркода нет — сервер СОЗДАЁТ
    продукт; ответ {"status":1,"status_verbose":"fields saved"}; фото через v3.3 POST /api/v3/product/{code}/images,
    мин. 640×160 px, лицензия CC-BY-SA только своих фото). Стенд для тестов: world.openfoodfacts.net (Basic off:off).
```
`status 0` показываем не как ошибку, а как приглашение добавить (официальная рекомендация OFF). После выбора товара — экран граммовки (слайдер + числовое поле, порция `serving_quantity` по умолчанию, предпросмотр ккал/Б/Ж/У и вписывание в остаток дневной нормы) → «Добавить в <приём пищи>» с угадыванием приёма по времени суток (заморожено: <11:00 завтрак, 11–16 обед, 16–21 ужин, иначе перекус).

Параллельный поиск по тексту (ручной поиск в дневнике): `products_fts` → `search.openfoodfacts` v2 `/api/v2/search` (только v2: `/api/v3/search` не реализован) по `search_terms`-подобным фильтрам — **search-as-you-type к OFF запрещён лимитами (10 req/min)**: debounce ≥1.5 с, кнопка «Искать», пагинация page_size=24 (помнить ловушку: `page_count` = число товаров в странице, всего страниц = `floor((count-1)/page_size)+1`). Офлайн-строка (v1.1, A-MINOR): при `connectivity == offline` и пустой локальной выдаче — «В офлайн-срезе не найдено — включите сеть».

**Сессия сканирования и MISS-очередь (v1.1, A-B2):**
- В карточке найденного товара — кнопка **«Сканировать ещё»** (без выхода в таб: возврат прямо в видоискатель) + **счётчик сессии** «вы добавили N товаров», сбрасывается при закрытии сканера. Сканирование 4 товаров = один цикл UI, а не 4 полных выхода.
- **3 MISS подряд** в сессии → оффер-экран получает третью кнопку «Заполнить позже»: код уходит в `scan_miss_queue` (§4.14), сканер продолжает работу без ручной вбивки. Очередь — Настройки → Данные; там же «Незаполненные коды» доступны офлайн-фолбэком (ручной ввод КБЖУ).
- Честная строка онбординга о покрытии (v1.1): на экране согласия дамп-среза — «В офлайн-срезе есть не все товары: при попадании мимо среза предложим фото этикетки, ручной ввод или отложенное заполнение».

### 5.3.5 Переиспользование записей (v1.1, A-B1)
70–80 % дневниковых записей — повторы; переиспользование — часть ядра, а не украшение:
1. **Чипы «Частые»:** в листе «+» каждого приёма — блок топ-8 частых продуктов **этого meal_type за 60 дней** (SQL: `food_entries` группировка по `product_ref`, `COUNT DESC`, `LIMIT 8`). Добавление частого — 1 тап + граммовка по умолчанию (порция/последние граммы). Там же чип «повторить вчерашний приём».
2. **«Повторить вчерашний приём»:** в пустом приёме и в меню приёма — копирование всех записей соответствующего приёма за вчера сегодняшним днём, одной группой undo (общий `batch_id`, §4.5).
3. **«Сохранить выбранные как продукт»:** мультивыбор записей приёма → `user_products` снапшот-смесью (КБЖУ на 100 г = средневзвешенное по граммам составных; это **не рецепт** — плоский товар, не-цель «рецепты из ингредиентов» не нарушена), имя редактируется сразу.
4. Прочее (A-MINOR): смена meal_type при правке записи; правка grams/продукта = новая ревизия строки (soft-delete + новая, история не нужна); слияние дубликатов user_products по одинаковому gtin — при создании/импорте («такой код уже есть — обновить/добавить копию»).

### 5.3.x Изображения продуктов (v1.1, требование владельца 13.12)
1. **Источники (при наличии сети и данных):** OFF `image_url` (специфичный `image_front_url`, фолбэк `image_url` / `image_400x400` фронт-варианты; поле уже в `products`/`user_products` §4.1–4.2) — M2; изображения ВкусВилла из выдачи MCP (`vkusvill_product_details`/`search` в `properties`/поле картинок) — M3. Скачанное кэшируется на диск: `files/product_img/<gtin>.jpg` (ключ — нормализованный gtin, для ВВ без EAN — `vv_<external_id>.jpg`), TTL как `off_cache` (30 дней), при повторе сеть не дёргается; повторная загрузка только после инвалидации источника. Никаких картинок в БД — кэш чисто файловый.
2. **Заглушка PopArtIcon (нет фото / нет сети):** локальный детерминированный генератор `PopArtIcon` (чистый Kotlin, `:core:catalog`; никаких нейросетей — векторный рендер мгновенно и офлайн):
   - **seed = gtin, иначе нормализованное название** → стабильная картинка между запусками и переустановками (при равных входах — побитово один результат).
   - **Категорийная эвристика:** ~24 категории (молочка, мясо, рыба, хлеб, овощи, фрукты, ягоды, сладости, напитки, соусы, снеки, крупы, яйца, орехи, полуфабрикаты, детское, спортпит и т.п.) по OFF-тегам (`categories_tags`), иначе по ключевым словам названия; нет совпадения → нейтральная категория «общий».
   - **Стиль — трафарет Э.Уорхола:** плоские заливные силуэты-пиктограммы категории, 2–4 плоских цвета из фиксированной поп-арт палитры (контрастная, вне brand-цветов темы — отдельный `MfPopArtPalette` в UI-доке), жирная обводка, растровая точка/штриховка; без градиентов и теней.
   - **Рендер:** Compose `DrawScope`/`ImageBitmap` по векторному шаблону категории в размере сетки превью (56 dp источника); детерминизм цвета/слоя — из seed (стабильный хеш, не `Random()` без seed).
3. **Третье состояние:** нет фото и генератор не дал категорию — плитка с первой буквой названия (UI-док §2 ProductImage).
4. **Применение:** карточка товара, `EntryRow` дневника, выдача поиска — превью слева по токенам UI-дока.
5. **Тесты (host):** стабильность seed (одинаковый вход → одинаковый хеш битмапа), покрытие категорий эвристикой (фикстуры RU-названий), поведение без сети (заглушка без обращения к сети), TTL-инвалидация кэша.

### 5.4 Распознавание КБЖУ по фотографии этикетки (LLM-vision, добавлено по запросу владельца 13.12.2026)
Триггер: пункт (a) оффер-экрана §5.3.4 ( MISS по баркоду), а также кнопка «Фото этикетки» в ручном поиске и на пустом состоянии дневника.

**Конвейер (заморожен):**
1. Кадр: тот же `CameraX`-стек, что сканер (`DocScannerScreen`-подобный оверлей с рамкой-гайдом и явной кнопкой «Снять»; в myfit портируется из донора как `LabelCameraScreen`, JPEG + EXIF-поворот, максимум 2048 px по длинной стороне, ~1–2 МБ после даунскейла). Галерея — фолбэк-источник кадра.
2. **Локальный пре-фильтр:** перед LLM фото не распознаётся офлайн-движков в v1 нет — сразу к эндпоинту пользователя. Если LLM-эндпоинт не настроен или probe не подтвердил `capabilities.vision` — пункт «Сфотографировать этикетку» скрыт/задизейблен с подписью «нужна vision-модель в Настройках»; ручной ввод всегда доступен.
3. Запрос: один `chat/completions` c image_url (base64 data-URI в `content[].image_url.url`), **`temperature = 0` для extraction (v1.1, C-MINOR)** + жёсткий json_mode-промпт (русый текст): извлечь `{name, brand, serving_size_g, per: "100g", energy_kcal, protein_g, fat_g, carbs_g, sugars_g, saturated_fat_g, confidence: 0..1, warnings: []}` — только значения с этикетки, никаких «средних» догадок; отсутствующее поле = null (в промпте — явный null-пример, C-3); версия шаблона промпта `prompt_ver` пишется в аудит-запись (`product_sources.raw_json`, v1.1, C-MINOR). **json_mode не гарантирует валидную схему (C-2): локальная строгая валидация + field-level salvage** — валидные поля идут в форму, битые → null с подсветкой; повторный запрос — только при полном провале парсинга (1 повтор с ужесточающим напоминанием), дальше ошибка по-русски. **Гейты правдоподобия (v1.1, C-4):** kcal/100г ∈ [10, 950], белки/жиры/углеводы ∈ [0, 100], сумма Б+Ж+У ≤ 105, serving ∈ [1, 5000]; значение вне гейта → null + подсветка «проверьте цифру», в форму не подставляется как доверенное.
4. **Экран коррекции (обязателен, подтверждение владельца):** сверху — само фото (можно прицельно открыть и провести по строке КБЖУ), снизу — форма: название (обяз.), бренд, порция, ккал, Б, Ж, У, сахара, насыщенные — каждое число в редактируемом поле; **строка «проверьте цифры» показывается ВСЕГДА (v1.1, C-3 — confidence LLM некалиброван)**, чип «уверенность» — только UI-подсказка, не сигнал доверия; confidence < 0.7 → поля с null подсвечены как «не распознано — заполните»; кнопка «Переснять» / «Распознать заново» (второй снимок или повтор запроса). Валидация: ккал>0 обязателен; согласованность Б×4+Ж×9+У×4 в пределах ±25% от ккал → предупреждение «возможна ошибка распознавания», не блокировка.
4b. **Изображение запроса (v1.1, C-MINOR):** JPEG q80; даунскейл до 1280 px по длинной стороне, если файл >1.5 МБ; авто-повтор один раз на HTTP 413 (сильнее сжать и повторить).
5. Подтверждённая форма → `user_products` (`source='label-llm'`, фото сохраняется в `files/label_photos/<id>.jpg`, в `product_sources.raw_json` — сырой JSON LLM + id модели/эндпоинта для аудита) → далее стандартная карточка/граммовка §5.3 и тот же оффер write-back в OFF (фото в OFF уходит только если пользователь явочно отметил «моё фото», лицензия CC-BY-SA §8.3).
6. Стоимость/приватность: запрос идёт на эндпоинт пользователя (свои ключи), кадр больше никуда; в About — честная строка «фото этикетки отправляется вашему LLM-провайдеру». Лимит: 1 активный запрос, отмена при закрытии экрана.
7. Кэширование: повторный скан того же GTIN с распознанным товаром попадает в обычный каскад (user_products уровень 1) — LLM повторно не вызывается.
Тесты (host): парсер JSON-ответа LLM (полный/пустой/мусор/лишние поля), валидатор согласованности КБЖУ, нормализация `per: "serving"→"100g"` при известной порции.

### 5.5 Визуальная оценка физических параметров по фото (AI; v1.1 — усечена по cut-листу владельца)
Триггер: раздел «Визуальная оценка» в Профиле (у поля % жира), доступна только при подтверждённой `capabilities.vision` (как §5.4).

**Вырезано из v1 (cut-лист, заморожено):** оценки окружностей по фото (`est_measurements`), сома-тип, оценка лица (jawline/face — значения никуда не пишутся). §5.5 остаётся в усечённом объёме: **класс ИМТ + % жира широким диапазоном**.

**Что снимаем (набор из 2 кадров, каждый опционален, порядок заморожен):**
1. `front` — тело в фас; 2. `back` — тело в спину. Съёмка — `LabelCameraScreen`-оверлей с контуром-гайдом силуэта (тело), галерея — фолбэк. Перед съёмкой (рус., обязательный первый запуск): «Оценка приблизительная и не является медицинской; фото уходят вашему LLM-провайдеру» + **чекбокс «на фото только я» (v1.1, C-MINOR) — без него съёмка недоступна**.

**Конвейер:** один запрос к vision-эндпоинту со сделанными кадрами (несколько image_url в одном messages[0].content) + json_mode-промпт (усечённая схема): `{body:{bmi_class: 'under|normal|over|obese', body_fat_pct_est:{value, range_low, range_high}, posture:{anterior_tilt?, lumbar_sway?, shoulders:'sym|asym'}, confidence}}` — только тело; никаких окружностей/соматипа/лица. Модель обязана вернуть диапазоны, а не точку; ничего не видно — null (не додумывать). Шаблон промпта содержит телефон доверия **8-800-2000-122** (v1.1, C-11): при классе `under` или признаках нездорового фокуса на теле модель обязана мягко предложить обратиться туда. `prompt_ver` — в аудит-запись.
**Отказо-детект (v1.1, C-5):** hosted-модели отказывают на фото тела как **HTTP 200 с текстом отказа** в content вместо JSON. Детект: ответ не парсится как ожидаемый JSON И/ИЛИ содержит маркеры отказа (отказ рассматривать фото людей/тела) → русское состояние «Модель отказала в оценке. Попробуйте другую модель или заполните % жира вручную», без показа сырого текста модели.
**Локальная валидация + salvage и гейты — как §5.4 п.3 (C-2/C-4): битые поля → null, повтор только при полном провале.**

**Честные рамки метода (заморожено в UI):** визуальная оценка % жира — ориентировочная, **ошибка может превышать 10 п.п.** (v1.1, C-6 — «±5–7» был уровнем специализированных CV-приложений, не LLM); локально диапазон модели расширяем на **±6 п.п.** к range_low/range_high. Промо-текст раздела: «Оценка по фото — грубая подсказка с ошибкой более 10 пунктов. Точные цифры — весы и сантиметр; AI помогает на старте».
**Происхождение BF и каскад нормы (v1.1, C-1):** применение из фото ставит `profiles.bf_source='photo'`; при `bf_source='photo'` формула 'auto' **не включает Кэтч-Мак-Олди** (считаем MSJ) и у поля BF — плашка «подтвердите % жира измерением». Ручной ввод/правка BF руками → `bf_source='manual'`, Katch-auto разрешён. Явный выбор `formula='katch'` пользователем возможен всегда (осознанный выбор владельца).
**Экран коррекции (паттерн §5.4):** карточки по кадрам + извлечённые значения с ползунком диапазона для `%жира` (значение по midpoint), чипы posture, кнопка «Применить к профилю» — пишет в `profiles.body_fat_pct` только если поле не заполнялось руками (ручное > оценка; повторное применение — с подтверждением «перезаписать»), ставит `bf_source='photo'`. До «Применить» в БД ничего не попадает, кроме `body_photos` (§4.7b).
**Серия/динамика:** повторные наборы хранятся как история (`body_photos`), в Профиле — лента «было/стало» (last vs previous по подтверждённым оценкам) без облачной синхронизации.
**Приватность (§10):** раздел работает только при включённом тумблере передачи тела LLM (по умолчанию ВЫКЛ, отдельный от §5.4); удаление кадра = физическое удаление файла + чистка `assess_json`; авто purge-настройка «держать N дней».
**Этика/безопасность:** жёсткий дисклеймер; при классе `under` — мягкая плашка «нижняя граница ИМТ — обратитесь к специалисту» + строка с телефоном доверия 8-800-2000-122; приложение не diagnose-ит расстройства поведения (никаких текстов про «толстый/поправиться» — только нейтральные классы); **возраст-гейт: раздел скрыт, если в профиле возраст < 16; возраст self-reported — осознанное допущение (v1.1, C-MINOR)**; детерминированный пол таргета — §3.3/§7.3 (1200/1500 ккал).
Тесты (host): парсер assess-JSON (полный/частичный/мусор), **отказо-детект (HTTP 200 с текстом отказа → русское состояние)**, дельта-логика применения (ручное не перезаписывается; bf_source), расширение спана ±6 п.п., purge-политика файлов, возраст-гейт.

### 5.6 Приоритетные зоны тела (v1.1 — только ручные чипы; AI-предложения и векторный оверлей перенесены в v1.1-бэклог)
Триггер: редактор чипов зон в Профиле (постоянный, работает без фото).

**Механика v1 (заморожено):**
1. **Только ручные чипы:** пользователь сам выбирает зоны из фиксированного списка 10 зон (`abdomen|oblique|chest|arms|back|glutes|thigh_front|thigh_back|inner_thigh|calves`) и уровень `low|medium` (severity `high` вырезан — C-7: «high» на своём теле = дистресс). Никакого векторного оверлея на фото в v1 — чипы = 90 % пользы (cut-лист).
2. **AI-предложения зон — НЕ в v1 (v1.1-бэклог):** ≤3 предложенные чипы без severity `high`, без кнопки «принять все», с явной пометкой «предложение AI». enum-зоны не grounding-пригодны, `inner_thigh` сзади невидим (C-7) — поэтому в v1 AI-зоны не реализуем вовсе.
3. **Как используется:** (а) `WorkoutAdvisor` (§7.3) получает зоны и перераспределяет объём: на приоритетную зону — +1 упражнение и +1–2 подхода в шаблоне недели (без нарушения восстановления), приоритет составных движений + целевые аксессуары; кардио-блок не меняется от зон. Динамика серий по зонам — только для ручных зон. (б) Ассистент в советах по питанию учитывает только общую цель (зоны не влияют на калораж — локального жиросжигания не бывает); (в) при попытке пользователя спросить «как убрать жир именно с живота» ассистент по шаблону системного промпта честно объясняет отсутствие локального жиросжигания [HIGH: полевая консенсус-позиция спортивной науки] и переводит разговор в дефицит + тренировку целевой группы.
4. **UI-рамки:** нейтральный словарь («приоритетные зоны», никогда «проблема/жир/лишний»), дисклеймер тот же, возраст-гейт общий §5.5.
5. **Векторный оверлей зон на фото — v1.1 (заморожено):** интерактивная схема-разметка поверх кадров отложена; история выбора — `profiles.problem_zones` (CSV).
Тесты (host): CSV-кодирование profiles.problem_zones (пусто/полный/битый severity, reject 'high'), перераспределение объёма WorkoutAdvisor по зонам (табличные кейсы), лимит «не более +2 упражнений на зону/нед».

---

## 6. Интеграции

### 6.1 Health Connect (Pixel 11 Pro) — основной health-слой
- Артефакт: `androidx.health.connect:connect-client:1.1.0` (stable, 2026-08-26; Google Maven). 1.2.0-alpha не берём.
- Проверка доступности: `<queries><package android:name="com.google.android.apps.healthdata"/></queries>` + `HealthConnectClient.getSdkStatus(context)`; на Android 14+ — модуль ОС (Pixel 11 Pro: ноль настройки); на Android ≤13 — APK из Play, **требует GMS** (на Huawei недоступен в принципе).
- Manifest (все три слоя): `<uses-permission android:name="android.permission.health.READ_STEPS"/>`, `READ_DISTANCE`, `READ_TOTAL_CALORIES_BURNED`, `READ_ACTIVE_CALORIES_BURNED`, `READ_BASAL_METABOLIC_RATE`, `READ_WEIGHT`+`WRITE_WEIGHT`, `READ_NUTRITION`+`WRITE_NUTRITION`, специальные `READ_HEALTH_DATA_HISTORY` (история >30 дней по умолчанию) и `READ_HEALTH_DATA_IN_BACKGROUND` (проверка через `client.features.getFeatureStatus(...)`). **Гидрация (READ/WRITE_HYDRATION) из манифеста убрана (v1.1, A-MINOR): вода — не-цель, лишний health-тип в Play-декларации.**
- Rationale activity: intent-filter `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` + API-34 `activity-alias` на `android.intent.action.VIEW_PERMISSION_USAGE` (category `android.health.permissions`).
- Runtime: только экран разрешений Health Connect — `PermissionController.createRequestPermissionResultContract()`; проверка `client.permissionController.getGrantedPermissions()` перед каждым доступом (пользователь может отозвать).
- Чтение шагов: **`client.aggregate(AggregateRequest(metrics = setOf(StepsRecord.COUNT_TOTAL), timeRangeFilter = TimeRangeFilter.between(dayStart, dayEnd)))`**, а не `readRecords` (защита от двойного счёта между источниками — официальная рекомендация). Один aggregate-вызов на дневной бакет — весь путь чтения шагов/дистанции/калорий. Distance `DISTANCE_TOTAL`, TotalCalories `TOTAL_CALORIES_TOTAL`, Active `ACTIVE_CALORIES_TOTAL`.
- Запись: `WeightRecord` (ручное взвешивание, `Metadata.userRecorded()`), опционально `BasalMetabolicRateRecord` со своим BMR. `NutritionRecord` — API существует в 1.1.0, но реальное покрытие устройств **[MED]**: перед включением экспорта дневника в HC — фиче-флаг + тест; в v1 экспорт записей дневника в HC **выключен по умолчанию**.
- Бэкап HC: программно недоступен (в HealthPermissions — ни одной backup/restore константы); свои данные бэкапим сами (автобэкап + экспорт).
- Play Console: декларируем доступ к типам данных Health Connect + Data safety (обязательно для релиза; сайдлоад не ограничен).

### 6.2 Huawei HarmonyOS 4.3 — fallback-лестница (без аккаунта разработчика Huawei)
Фундамент: нет GMS → нет HC; Huawei Health пишет только в себя, content provider закрыт разрешениями `com.huawei.health.permission.*` **[MED-HIGH: ждать SecurityException]**. `HealthRepository` выбирает источник по матрице:

| Tier | Источник | Статус в v1 | Механика |
|---|---|---|---|
| 0 | `HuaweiSensorSource` — `Sensor.TYPE_STEP_COUNTER` FGS | включён по умолчанию на устройствах без HC | low-power сенсор-счётчик считает **только пока зарегистрирован**; `ACTIVITY_RECOGNITION` (runtime); foreground service `foregroundServiceType="health"`; персист last_raw в `step_counter_state`; дневной diff; reboot-detect (`raw < last` → new baseline). Дистанция/калории — свои оценки (stride × шаги, MET). **[MED]** On-device-риск: EMUI/HarmonyOS убивает FGS — онбординг-экраны whitelist автозапуска + «не оптимизировать батарею» в Phone Manager; классический отказ — молчаливые провалы после ночного doze; обязательна полевая проверка |
| 1 | `GdprZipImporter` | кнопка в настройках | пользователь в Huawei Health: Я → Настройки конфиденциальности → «Запрос данных» → ZIP по почте (пароль ставит сам); внутри **JSON-файлы по папкам наборов (daily-steps и т.п.), НЕ CSV**, точная схема зависит от версии/региона **[MED]** — импортёр парсит устойчиво: ищем записи со схемой {date, steps} / {startDateTime, value[]}, что не распарсилось — показываем список файлов с ручным выбором; заполняет `steps_daily(source='zip')` и `weight_log(source='zip')`. Триггер: пользователь сам запускает (async, часы/дни до готовности письма) — это миграция истории, не синк |
| 1b | `ManualSource` | всегда доступен, финальный fallback | ручной ввод шагов/веса за день |
| 2 | Health Sync (платный мост) | только справка в UI | на Huawei без GMS не пишет в HC — упоминаем как data-portability, не как API |
| 3 | Huawei Health Kit (`Scopes.HEALTHKIT_STEP_READ`, `DT_CONTINUOUS_STEPS_DELTA`, `readDailySummation()`) | **фаза 2**, нужен developer account + HMS Core ≥4.0.2.300 (для чтения Huawei Health ≥5.0.4.300), Huawei Health ≥11.x, OAuth Huawei ID; одобрение дни-недели | адаптер `HuaweiHealthKitSource` за `StepSource` — интерфейс готовим сейчас, реализацию НЕ пишем |
| 4 | notification/accessibility scraping | не поставляем | один сэмпл в день, ломается на каждом обновлении UI Health, разрешения «малварь-уровня» **[MED]** |

Триггеры перехода: старт на устройстве без HC (`getSdkStatus != AVAILABLE`) → Tier 0 + приглашение Tier 1; при пропуске сенсором дня (нет обновления >24 ч при наличии активности экрана) — баннер «шаги могли не считаться → импорт/ввод». Приоритет на день: ручной ввод > zip > sensor (hc > всё на Pixel).

### 6.3 ВкусВилл MCP (второй каталожный источник)
- URL: `https://mcp.vkusvill.ru/mcp` (legacy `mcp001.vkusvill.ru/mcp` — тот же бэкенд; в коде только новый). Статус сервера официально «экспериментальный» **[MED]** → graceful degradation обязателен: недоступность ВВ никогда не блокирует каскад.
- Транспорт: Streamable HTTP JSON-RPC 2.0 POST; `Accept: application/json, text/event-stream`; **stateless** (Mcp-Session-Id не требуется и не возвращается — нет reconnect-логики); `GET /mcp` → 405 (SSE-стрима нет). Заголовок `MCP-Protocol-Version: 2025-03-26` **обязателен** на вызовах после initialize (иначе −32020). Тело — строгий UTF-8; кириллицу в `q` кодировать `\uXXXX` (иначе −32700 Malformed UTF-8).
- Анонимно (без токена, проверено живыми вызовами 2026-12-13): initialize, tools/list, `vkusvill_products_search` (mode=`full` → КБЖУ в текстовом `properties`), `vkusvill_product_details`, **`vkusvill_product_barcode`** (паттерн `^\d{13}$` — принимаем только нормализованный EAN-13), `vkusvill_product_analogs`, `vkusvill_recipes`, **`vkusvill_cart_link_create` (v1.1, до 100 позиций — анонимная корзина)**. Ответы тулов: `result.content[0].text` — **строка JSON внутри**, парсить строку.
- **VK-фичи v1 (все 5 приняты владельцем, v1.1):** (1) **корзина ВкусВилл** — после «Добавить весь план» (§7.3) позиция с `vv:`-product_ref прокидываются в `vkusvill_cart_link_create` (≤100 позиций) → карточка «Собрать корзину в ВкусВилле» со ссылкой; M3. (2) **«Аналог по КБЖУ»** — в карточке товара кнопка через `vkusvill_product_analogs` (поиск похожего по КБЖУ/белку); M3. (4) **«Рецепт под остаток ккал дня»** — tool ассистента через `vkusvill_recipes`; M3. (3) **шопинг-лист «добор белка»** из недельного остатка и (5) **NEAT-адаптация нормы из Huawei-шагов** — M5 (§12). Все вызовы анонимные, через существующий token-bucket 60/мин.
- Парсинг КБЖУ из `properties`: регуляркой `белки\s*([\d.,]+)\s*г.*?жиры\s*([\d.,]+)\s*г.*?углеводы\s*([\d.,]+)\s*г.*?([\d.,]+)\s*ккал` на 100 г; несколько производителей в одном товаре разделены `<br>` → карточка «уточните производителя», дефолт — первая строка.
- Rate limit анонимно: `X-RateLimit-Limit: 60` → **60 запросов/мин с IP** — клиентский token-bucket: ≤0.9 запроса/с, очередь с отменой устаревших поисков, 429 → пауза до `X-RateLimit-Reset`.
- Персональные тулы (`vkusvill_orders_history`, LP, персональные скидки) — OAuth 2.0 + PKCE, authorization server `https://oauth.vkusvill.ru/`, scopes `catalog.search/purchase_history.read/discounts.view/recommendations.personalized`, регистрация клиента на vkusvill.ru/oauth/registration/, JWT 24 ч — **фаза 2**, в v1 не реализуем (наше использование — справочник КБЖУ — полностью анонимное).
- В `mcp_servers` предзаполняется одной строкой: `enabled=1, token_cipher=NULL, exposed_to_chat=1, chat_read_tools_only=1, protocol_version='2025-03-26'`.
- Юр. условие: соблюдать https://vkusvill.ru/legal/usloviya-podklyucheniya-ii-agentov/ **[MED]**; только чтение публичного каталога.

### 6.4 Open Food Facts REST
- **Чтение/поиск: v2** (v2 deprecated, но `/api/v3/search` не реализован — заморожено: read+search v2, write через v3 `POST /api/v3/product/{code}`, фото v3.3 `POST /api/v3/product/{code}/images`; слой `OffRepository` изолирует будущую миграцию; отдельного api-домена нет, тот же `world.openfoodfacts.org`).
- Nutriments: читать `energy-kcal_100g`; при отсутствии — `energy-kj_100g / 4.184`; в каталог кладём только товары с непустой калорийностью; `serving_quantity` (число, г) предпочесть текстовому `serving_size`.
- User-Agent **обязателен на всех запросах**: `myfit-android/0.1 (https://github.com/mikkato/myfit) scan` (формат гайда: MyApp - Android - ver - url - scan). Без UA — throttling/503.
- Лимиты: 15 read/min, 10 search/min на IP; 429 → экспоненциальный backoff; прочие 4xx не ретраим; WRITE — очередь (§4.11) по официальной рекомендации.
- WRITE-аутентификация: `user_id`+`password` в POST-теле (user_id — username, не email; сессии cookie не используем — cookie привязан к IP). Заморожено: пользователь вводит **свой бесплатный OFF-аккаунт** в Настройках (поле с объяснением лицензии); поле опционально — без него сценарий «создать в OFF» скрыт, локальный товар работает. Храним в Keystore (`enc:v1:`).
- Тесты WRITE — только на стенде `world.openfoodfacts.net` (Basic `off:off`).

### 6.5 DaData MCP (optional)
`https://mcp.dadata.ru/mcp` — streamable HTTP, ответы в SSE-фреймах `event: message` (наш MCP-клиент уже их варит через `parseMcpBody`), serverInfo «Dadata.ru 3.4.8», 4 тула анонимно в tools/list, **вызовы требуют API-ключ DaData** (бесплатный тариф 10 000 запросов/сут **[MED]**). Назначение в myfit: подсказка адреса производителя/доставки. В v1: предзаполненная **выключенная** карточка сервера в Настройках MCP («добавьте ключ DaData»). К калориям отношения не имеет.

### 6.6 Не интегрируем (вердикты ресёрча, для истории)
OFF MCP-обёртки (JagjeevanAK/OpenFoodFacts-MCP и др.) — self-hosted stdio/proxy без публичного URL, лишь ретранслируют тот же REST → прямой REST. `Elzehorn/vv_mcp` — локальный stdio-мост, бесполезен на Android. `Vladimir-Human/ru-marketplace-mcp` (234★, пресет @grocery 12 сетей) — stdio + частичный Chrome CDP скрейпинг, remote-вердикт: хрупко/юридически серо, не core. Магнит/Лента/Ozon/WB/Сбер — публичных consumer-MCP нет ❌; community «magnit-mcp» — браузерная автоматизация, не годится. Официальных MCP Яндекса для ритейла нет.

---

## 7. LLM-слой и ассистент питания

### 7.1 Конфиг
`llm_endpoints`: baseUrl + apiKey + model. Любой OpenAI-совместимый endpoint (ключ и baseUrl — от пользователя). Нормализация URL — `EndpointUrl.normalize` ( strips `/chat/completions|/completions|/embeddings|/models`, `/v1` дедуп, gateway-префиксы сохраняются). Ключ — Keystore, расшифровка только per-request.

### 7.2 Подключение: UX-поток настройки (заморожен)
1. Пользователь вводит baseUrl + apiKey → «Проверить подключение».
2. `ConnectionProbe.run(config, onStage)` с этапами **models → generation → tool_calling → json_mode**, прогресс по этапам в UI (каждый `ProbeStage(name, ok, detail)`).
3. Каталог моделей из `ModelCatalog.models()` (embeddings/rerank отсеяны). **Выбор модели пользователь делает из каталога эндпоинта — после успешного probe**, не до. Если запрошенной модели нет — probe первой доступной с плашкой fallback (`ModelChoice.fallback`).
4. При подтверждении модели: `contextLimitFor(selectedId, models, DEFAULT_CONTEXT_WINDOW)` + `clampContextToCap` — контекст извлекается из метаданных модели (`inputTokens`, ключи `MODEL_INFO_CONTEXT_KEYS`: `context_length, max_model_len, context_window, context, max_context_length, max_input_tokens, n_ctx`; размеры из суффиксов id `Nb`/`-aNb`), cap — строго с **подтверждённой выбранной** модели.
5. `finishReason == "length"` в probe → объяснение «модель израсходовала бюджет на рассуждение», предложить reasoning-off модель.
6. Способности (`EngineCapabilities.probed`) сохраняются в `capabilities_json`; tool-calling не подтверждён → ассистент работает без tools (обычный чат по контексту дневника), UI честно сообщает. **Vision (v1.1, C-10): probe-этап vision — пятый этап; тестовая картинка генерируется локально 400×200 px с читаемой надписью «КБЖУ: 250 ккал» (кириллица + цифры), ожидаем строгий ответ `{"kcal":250}`.** 1×1 PNG-прошлая версия — дыра: модель, дропающая image_url, «правильно» угадывала цвет. Подтверждение `capabilities.vision` включает опцию «Фото этикетки» (§5.4); неподтверждённая vision — пункт задизейблен с подсказкой.

### 7.3 Ассистент = чат + tools (OpenAI function-calling)
Локальные tools (спеки в `MyFitToolRegistry`, диспетчер по имени):
- `myfit_profile_get()` — анкетные данные: пол/возраст/рост/текущий вес/КФА/цель + всё из блока AI-параметров `profiles` (§4.8: BF%, опыт, оборудование, дни/нед, train_goal, health_notes — последнее только при включённом тумблере §10); **с 13.12 ответ включает компактную русскую сводку анкеты (`ProfileInsights.summaryForLlm`, §4.8 v1.2: тип активности, типичные блюда, приёмы пищи, вода, сон, алкоголь, стиль, нелюбимые продукты — только заполненные поля)**;
- `myfit_body_metrics()` — расчётное: BMR по активной формуле (MSJ/HB/Katch-auto) с указанием, какая формула и из каких входных; LBM/BF; TDEE; цель ккал; сплит Б/Ж/У; дефицит/профицит факт-за-неделю (вес-тренд × ккал-баланс);
- `myfit_diary_get(day)` — записи+итоги дня из БД;
- `myfit_diary_add(day, meal_type, product_ref, grams)` / по названию — **только с карточкой подтверждения в UI** (LLM никогда не пишет в дневник без тапа «Подтвердить»);
- `myfit_product_search(query | barcode)` — каскад §5.3 (read-only);
- `myfit_norms_compute()` — Миффлин/Кэтч × КФА + текущий факт дня;
- `myfit_meal_plan_create(day, meals_count, kcal_budget, macro_targets, prefs?)` — **создание рациона (требование владельца 13.12; v1.1 — ограничено по C-8/C-9/C-11)**: LLM возвращает строго JSON-рацион `[{meal_type, items:[{name, grams, kcal, protein, fat, carb, product_ref?}]}]` в json_mode; **жёсткие рамки плана (C-9): ≤4 приёма × ≤4 позиции, промпт требует компактный JSON (без пояснений); при обрезке по max_tokens — salvage до последнего полного item + плашка «план обрезан, часть приёмов не вошла»**, а не битый JSON целиком. **Бюджет резолва (C-8): ≤5 сетевых поисков на план** — все `myfit_product_search` плана идут через общий лимитер (≤0.15 rps OFF-search внутри bulk-обёртки, чтобы батч из 15 позиций не словил 429); сверх бюджета и промахнувшиеся — item «уточнить» без network-вызова. Каждый товар система резолвит через каскад (hit — реальные КБЖУ, miss — «уточнить»); LLM не придумывает КБЖУ: нерезолвленный item идёт без product_ref с нулевыми цифрами и видимой пометкой «ручная проверка» и **в БД не пишется до правки пользователем**. Ассистент показывает **превью-карточку рациона: пересчитанные итоги + строка «итог vs бюджет» (дельта к kcal_budget) + кнопка «Добавить весь план»** → подтверждение → пакетная запись food_entries с общим `batch_id` (§4.5) → **undo «Отменить план» живёт 24 ч** (превью и список дня). После добавления плана с ВВ-позициями — карточка **«Собрать корзину в ВкусВилле»** (`vkusvill_cart_link_create`, ≤100 позиций, анонимно; v1.1, VK-фича 1). **Пол РПП (C-11): kcal_budget ниже 1200 (Ж)/1500 (М) — tool отказывает** с русской строкой «Это ниже безопасного минимума; скорректируйте цель или таргет»; план с суточным итогом ниже пола — отказ записи. **Источник плана — BYO-эндпоинт пользователя, ВкусВилл опционален (v1.2):** независимый путь без каталога ВВ — `core/nutrition/llm/{MealPromptBuilder,MealPlanParser,MealPlanFlow}` («предложи ≤3 варианта приёма пищи под остаток дня» строго из записей дневника пользователя, антигаллюцинация по числовым id, итоги пересчёт из КБЖУ записей); промпт-паттерн §5.4 (temp=0, толерантный парсер с salvage, гейт ккал/100 г ∈ [10, 950], русский отказ, телефон доверия в шаблоне), версия шаблона `PROMPT_VER = "mp-1"` пишется в аудит-запись (prompt_ver, §4.12).
- `myfit_workout_recommend(days?)` — **рекомендации по упражнениям (требование владельца 13.12)**: чистый Kotlin-движок `WorkoutAdvisor` в `:core:nutrition` строит каркас недели из параметров профиля (опыт×цель×оборудование×дни, приоритетные зоны `problem_zones` — перераспределение объёма по §5.6.3, прогрессия объёма +10%/нед к 4-недельному плато — **по календарю, а не по adherence: честно, восстановление по пропущенным неделям не откатывает объём автоматически (v1.1, A-MINOR)**, шаблонные блоки: push/pull/legs/full-body, кардио-зоны от ЧСС-макс `208−0.7×возраст` [MED: Tanaka], шаги/NEAT из текущей статистики), а LLM только **озвучивает и адаптирует** каркас под health_notes; приложение никогда не отдаёт «советы по здоровью» от LLM без каркаса — медицинский дисклеймер в футере карточки («не является медицинской рекомендацией», рус.).
- **ВкусВилл-тулы (v1.1, анонимные MCP; спецификации §6.3):** `vkusvill_cart_link_create` — корзина после плана (M3, вызывается системой из превью, не LLM); «аналог по КБЖУ» — `vkusvill_product_analogs` из карточки товара (M3); «рецепт под остаток ккал дня» — `vkusvill_recipes` как tool ассистента с аргументом kcal_remaining (M3); «шопинг-лист добора белка» из недельного дефицита белка и NEAT-адаптация из Huawei-шагов — M5.
MCP-tools (ВкусВилл, опц. DaData) подключаются через портированный `McpChatTools.definitions()` из tools-cache, префикс `mcp_<slug>_<tool>`, read-only фильтр.
Системный промпт: русскоязычный диетолог-помощник; считать числами из tools, не выдумывать КБЖУ; при отсутствии обязательных анкетных полей — сначала задать короткий уточняющий вопрос, а не додумывать; все ошибки UI — по-русски (маппинг `InferenceError` → человекочитаемые: «нет сети», «эндпоинт отклонил ключ», «превышен лимит запросов, повторить через N с»).

### 7.4 Регулятор контекста (обязателен, порт `ChatContext`)
Перенос `feature/chat/.../ChatContext.kt` в `:feature:ai-chat` с оценщиком токенов ~3.2 char/token:
```
PER_MESSAGE_TOKENS = 4; REQUEST_OVERHEAD_TOKENS = 16
replyReserveTokens(limit) = min(limit/4, 2048).coerceAtLeast(256)
trimHistory(history, systemPrompt, currentTokens, contextLimit):
   оставляет хвост истории, влезающий в limit − replyReserve − system − current − overhead;
   всегда оставляет ≥1 последнее сообщение
outputBudget = (contextLimit / 4).coerceIn(1024, 16384)
```
`contextLimit` перечитывается перед каждой отправкой (провайдером из активной модели). Tool-результаты (ответы OFF/ВВ) в историю кладутся урезанными до 2 КБ.

---

## 8. Офлайн-стратегия каталога

### 8.1 RU-подсет OFF при первом запуске
- Не пакуем дамп в APK (решение ресёрча: раздувание + устаревание + ODbL-атрибуция).
- Срез: RU-only + `nutriments.energy-kcal_100g != null` + slim-поля → оценка 38 015 товаров (живой count 2026-12-13), ~50 % с выжившей калорийностью (оценка, точно считать на дампе) → ~20–40 MB raw / ~5–8 MB gz.
- Канал доставки: GitHub Releases `mikkato/myfit`, артефакт `myfit-ru-YYYYMM.jsonl.gz`, генерация раз в месяц из `HF openfoodfacts/product-database food.parquet (7 852 360 917 B)` на машине владельца (CI не нужен; дамп-скрипт `tools/make_ru_dump.py` живёт в repo). Скачивание — только по Wi-Fi с явного согласия в онбординге (пропуск = только сетевой режим поиска; на экране согласия — честная строка о покрытии среза, §5.3); resume-загрузка; импорт в `products` одной транзакцией с прогрессом. **Онбординг-тур 1-го дня (v1.1, A-MINOR): после импорта — 4 шага-подсветки (скан, «+», кольцо, ассистент), пропускаемые одним тапом.**
- Версия среза в `mf_settings` (`dump_version`), перескачивание по релизу.

### 8.2 Иерархия чтения (заморожена)
`user_products` → `products` (дамп+кэш) → `off_cache` → OFF REST → ВВ MCP → ручной ввод. Все сетевые источники пишут результат в кэш. При отсутствии сети 1–2 уровни дают полный функционал дневника; сканер работает (поиск по локальному).
**Правило override (v1.1, A-M5):** `user_products` с непустым `gtin` перекрывает справочный `products` с тем же gtin во всех точках чтения (карточка, скан, план) — «моя запись важнее OFF/дампа»; показ карточки помечается бейджем «мой товар (переопределён)». Удаление override из «Мои товары» возвращает справочные данные.

### 8.3 ODbL-дисциплина
- База OFF — ODbL, текст DbCL, фото CC-BY-SA. Производная база обязана возвращаться в OFF (share-alike) → правки/создания идут через write-queue обратно в OFF; пользовательские товары — отдельная таблица, OFF-данные не смешивать с собственной закрытой базой.
- Атрибуция ODbL и «данные: Open Food Facts / ВкусВилл» — в About-экране и в экспорте.
- Источники-кандидаты с закрытыми лицензиями (calorizator.ru, Роскачество, ХЭППИ-фуд мёртв, USDA ≈0 RU) — не используем.

---

## 9. UI

### 9.1 Экраны (5 табов/оверлеев, single-Activity, без navigation-библиотеки)
1. **Дневник** — кольцо ккал (факт/норма), разбивка Б/Ж/У, секции приёмов пищи, «+» → **чипы «Частые» (топ-8 по приёму за 60 дней, §5.3.5)** / поиск / скан / ручной; **«повторить вчерашний приём»**; swipe-удаление; переход по дням (сутки с 04:00, §5.1); чип шагов дня (source-иконка: hc/sensor/zip/manual); баннер «Отменить план» 24 ч для batch-записей (§4.5); **превью плана питания** — bottom-sheet после `meal_plan_create`: итоги, дельта «итог vs бюджет», пометки «уточнить/ручная проверка», кнопки «Добавить весь план» / «Отменить» (UI-док §8.2).
2. **Профиль** — форма: пол/дата рождения/рост/вес (из journal), **% жира (опц., бейдж источника manual/photo, подсказка-калькулятор US Navy по ручным окружностям)**, **целевой вес `goal_weight_kg` (v1.1)**, активность/формула/цель + **тумблер «норма по активности дня» (BMR×1.4+active_kcal, v1.1, A-M3)**; блок «Для точных советов» (шаги опционального заполнения): опыт тренировок, цель тренировок, оборудование, дней/нед, заметки о здоровье + тумблер «учитывать в ассистенте»; карточка ВОО (формула-источник видна) ×КФА=норма с расшифровкой, плашка пола РПП при override ниже 1200/1500; **вес-график (30/90 дней) + EMA-7 тренд, линия цели, плато-баннер «14 дней без движения (±5%)» (v1.1, A-M4), правка точек веса**; редактор «Приоритетные зоны» (чипы, v1); импорт данных (ZIP Huawei Health).
3. **Сканер** — полноэкранный оверлей (порт ScannerScreen): прицел, вспышка, галерея-фолбэк через `decodeBitmap`; результат → карточка товара (фото/PopArt-превью §5.3.x, КБЖУ/100 г, источник, кнопка «Создать в OFF» при miss, **«Сканировать ещё» + счётчик сессии, «Аналог по КБЖУ» (ВВ, M3)**) → граммовка (**порция ×N, единицы шт/мл §4.2**); после 3 MISS — кнопка «Заполнить позже» (§4.14).
4. **Ассистент** — чат; индикатор активной модели (`id @ contextWindow`); карточки tool-вызовов (что спросил, что нашёл); подтверждение записи в дневник; превью плана питания; карточка «Собрать корзину в ВкусВилле» после плана; кнопка «перепроверить эндпоинт» (повтор probe).
5. **Настройки** — LLM-эндпоинты (CRUD + probe); MCP-серверы (карточки ВкусВилл/DaData, кнопка «Проверить» = tools/list → tools_cache); источники шагов (статус HC / FGS-сенсор + онбординг батареи / импорт ZIP / ручной); **напоминания (v1.1, A-M2): «Запись ужина» 21:30 + «Взвешивание» 08:00, тумблеры + время (§4.15)**; OFF-аккаунт; **группа «Данные» (v1.1): «Мои товары» (CRUD user_products с override-правилом §8.2, v1.1, A-M5), «Незаполненные коды» (scan_miss_queue §4.14), «Импорт/экспорт» — версионный JSON round-trip всех своих таблиц (A-M1): экспорт `{myfit_export: 1, tables…}` без OFF-дампа и без секретов, при импорте — **строка «API-ключи, пароли и токены не экспортируются — введите их заново»**; роль каноничного устройства — последний импорт, вопрос-плашка при импорте на второе устройство**; экспорт CSV; About (лицензии: CameraX Apache-2.0, zxing-cpp Apache-2.0, ODbL-атрибуция).

### 9.2 Ключевые состояния (все — русскоязычный copy)
| Состояние | UI |
|---|---|
| Нет сети | баннер «нет сети», дневник/скан/дамп работают, поиск по каталогу с пометкой «локально» |
| MISS по всем источникам | экран создания товара: barcode, название, КБЖУ, чекбокс «отправить в OFF» (если аккаунт задан) |
| HC недоступен (Huawei) | карточка «Здоровье: датчик устройства», переход к онбордингу FGS/батарейного whitelist |
| FGS-сенсор не запущен | жёлтый баннер в Дневнике «шаги не считаются — запустить» + предупреждение про doze |
| LLM не настроен | таб Ассистента с empty-state «Добавьте эндпоинт в Настройках» (не скрытый таб) |
| Probe упал | этап-таблица stages с detail по каждому, без «неизвестной ошибки» |
| OFF 429 | «Сервер Open Food Facts ограничил запросы, повторим через N с» (backoff-статус write-queue) |
| ВВ MCP недоступен | пометка источника «недоступен», каскад продолжается молча |
| Офлайн-поиск пуст (v1.1) | «В офлайн-срезе не найдено — включите сеть» |
| MISS×3 подряд (v1.1) | третья кнопка «Заполнить позже» → `scan_miss_queue` + счётчик очереди |
| Модель отказала на фото тела (v1.1) | «Модель отказала в оценке. Попробуйте другую модель или заполните % жира вручную» (без сырого текста модели) |
| План обрезан по токенам (v1.1) | warn-плашка «план обрезан, часть приёмов не вошла» в превью; salvaged-хвост показывается |
| Пол РПП (v1.1) | «Это ниже безопасного минимума…» — план/таргет ниже 1200(Ж)/1500(М) не применяется; ручной override — с красной плашкой |
| Плато веса (v1.1) | баннер «14 дней без движения (±5%)» над вес-графиком, без морализаторства |

**Недельный свод adherence (v1.1, A-MINOR):** карточка в Профиле за последнюю неделю — дни с записями ≥3 приёмов / 7, средний %-попадания в норму ±10%, без оценок и серии-стриков (данные для честной обратной связи, не геймификация).

---

## 10. Безопасность и приватность
- Все секреты (LLM api key, OFF password, MCP tokens) — `SecretCipher` (Android Keystore), ciphertext с префиксом `enc:v1:`; расшифровка in-memory per-request; маскирование в UI/логах (первые 4 символа + «…»); неудачное декодирование не затирает значение.
- Запрет cleartext в сетевой конфигурации; исключение http:// — только localhost/127.0.0.1/10.0.2.2/192.168.*/10.* (вторая линия — `EndpointUrl.isPlainHttpAllowed`); редиректы без передачи `Authorization` на чужой хост; TLS-обходных флагов нет.
- Данные о здоровье: всё остаётся на устройстве (SQLite); экспорт — только явный пользовательский; нет аналитики, нет third-party SDK сверх библиотек каталога; camera-кадр не сохраняется и не уходит (декларация в UI сканера). **Исключение — фото этикетки (§5.4), фото тела (§5.5; лицо вырезано v1.1) и анкетные данные, явно переданные выбранному LLM: `health_notes` и блок тренировок уходят в системный промпт только при включённом тумблере «учитывать в ассистенте» (по умолчанию ВЫКЛ); для §5.5 — отдельный тумблер передачи фото тела (по умолчанию ВЫКЛ) + чекбокс «на фото только я» на съёмке; на экране тумблера — прямая строка «данные уйдут вашему LLM-провайдеру»; удаление фото физическое.**
- Crypto-хвосты «Честного ЗНАКА» не сохраняются/не пересылаются (правило GIS MT).
- Play: Health Connect data-type access request + Data safety form (health data — device-only, не shared); declared permissions минимальны (CAMERA, ACTIVITY_RECOGNITION, health.*).
- Резервное копирование: Android auto-backup своих таблиц (не OFF-дампа — перескачивается) + **версионный JSON round-trip импорт/экспорт (v1.1, A-M1): секретов в файле нет (Keystore-шифры не переносятся между устройствами осознанно), в UI импорта — строка «ключи и пароли введите заново»**.

---

## 11. Сборка, CI, тесты

### 11.1 Версии (заморожены, зеркало MyAssist gradle-стэка)
Gradle **9.8.2** · AGP **9.5.1** · Kotlin **2.4.21** · Compose BOM **2026.09.00** · material3 **1.5.0-rc01** · core-ktx **1.19.1** · activity-compose **1.13.0** · lifecycle **2.11.0** · coroutines **1.11.0** · CameraX **1.5.1** · zxing-cpp android **3.2.1** · health-connect **1.1.0** · junit **4.13.2** · org.json **20240303** · workManager **2.11.0** (write-queue scheduler, дамп-загрузка) · sqlite-jdbc **3.41.2.2** (только тесты) · ext-junit 1.2.1 / runner 1.6.2. gradle.properties: `-Xmx3g`, parallel, caching, useAndroidX, nonTransitiveRClass. Repos: google, mavenCentral (jitpack не нужен). `namespace="ru.myfit"`, `applicationId="ru.myfit"`, versionCode 1 / versionName 0.1.0.

### 11.2 Тесты
- Host-тесты JUnit4 (без эмулятора): схемы `MyFitSchemaVNN` на реальном SQLite (sqlite-jdbc) — идемпотентность onCreate/onUpgrade; парсеры (MarkingCodeParser + тесты-доноры, GS1, properties-парсер ВВ, normalization EAN/UPC/GTIN-14); ChatContext.trimming/replyReserve; Mifflin/HB/KFA табличные кейсы; `ModelCatalog.parse/parseModels`, `EndpointUrl.normalize` (донорные тесты переносим); `ConnectionProbe` против фейкового транспорта; `parseMcpBody` (JSON и SSE-обёртки); GDPR-ZIP импортёр на фикстуре-архиве; дельта-шаги с reboot-кейсом (`raw < last`).
- Эмуляторы в CI/локально: **`api35_gapis` (Pixel)** — основная ветка (Health Connect доступен как модуль ОС, HC-разрешения, full-демо); **API 31 image без Google APIs** — «Huawei-симуляция»: нет GMS → проверка `getSdkStatus` деградации, FGS-сенсор (`TYPE_STEP_COUNTER` через эмулятор sensor), ручной ввод, отсутствие крашей на HC-вызовах, write-queue офлайн-поведение.
- Инструированные (минимум): запуск+навигация табов (`compose ui-test-junit4`), скан-оверлей открывается без камеры (`uses-feature required=false`).

### 11.3 Критерии приёмки демо на эмуляторе
1. Первый запуск → онбординг (профиль, Wi-Fi-дамп, источники) → дневник пустой с корректной нормой (Миффлин из профиля).
2. Сканирование из галереи фикстуры (EAN-13 и DataMatrix «Честный знак» с AI(01)) → товар найден в локальном дампе без сети (авиарежим) → добавление в дневник меняет кольцо и Б/Ж/У.
3. MISS-штрихкод в авиарежиме → создание user-товара; включение сети → карточка «отправить в OFF» (на стенде .net — создание проходит, `fields saved`).
4. Поиск «творог» → выдача ВВ MCP с разобранными КБЖУ (эмулятор с сетью).
5. Настройка LLM: probe показывает **5 этапов (models → generation → tool_calling → json_mode → vision, v1.1)**, модель выбрана из каталога, контекст подхвачен (видно число ≠ 32768 при наличии метаданных); vision-probe на картинке «КБЖУ: 250 ккал» возвращает `{"kcal":250}` (C-10); ассистент по вопросу «сколько я съел сегодня» вызывает `myfit_diary_get` (видно tool-карточку) и отвечает числом из ответа; история длиннее лимита не падает (trimming).
6. Huawei-эмулятор (API 31 без GMS): приложение не показывает ни одного краша, шаги считаются FGS-сенсором (эмуляция шагов), баннер doze-онбординга, импорт ZIP-фикстуры заполняет `steps_daily`.

---

## 12. Дорожная карта M1–M5

| Этап | Содержание | Чек-лист файлов (главные) |
|---|---|---|
| **M1 Каркас + дневник вручную** | gradle-skeleton, MyFitDb V01 (все таблицы §4.1–4.15, включая scan_miss_queue и mf_reminders), core/ui тема, табы, Дневник+Профиль CRUD, нормы MSJ×КФА, **сутки с 04:00, «Частые» чипы и «повторить вчерашний приём» (§5.3.5), порция ×N/шт/мл, превью плана — UI-заготовка без LLM** | §15 (полный файл-by-файл список) |
| **M2 Сканер + OFF** | порт feature/scanner (4 файла + 2 теста), GTIN-нормализация, OffRepository v2 read + fields=, off_cache TTL, каскад 1→2→5, карточка товара+граммовка, user_products, write-queue + v3 write (стенд), онбординг дампа + GitHub Release артефакт, make_ru_dump.py, **«Сканировать ещё»+счётчик+MISS-очередь (§4.14/§5.3), «Мои товары» CRUD + override (§8.2), импорт/экспорт round-trip (A-M1), загрузка фото OFF + PopArtIcon (§5.3.x)** | `feature/scanner/*`, `core/catalog/{OffRepository,OffCache,GtinNormalizer,WriteQueue,DumpImporter,ProductImageLoader,PopArtIcon,MyProductsRepo}.kt`, `core/data/{ExportImport}.kt` |
| **M3 ВкусВилл MCP + агрегация** | порт core/mcp (McpClient/Models/ChatTools + SSE-парсер), mcp_servers UI «Проверить», VkusvillMcpSource + product_barcode + properties-парсер + token-bucket 60/мин, product_sources, FTS4 поиск, DaData-карточка (выкл.), **ВВ-изображения в карточку (§5.3.x), корзина cart_link_create после плана (VK-1), «аналог по КБЖУ» product_analogs (VK-2), «рецепт под остаток ккал» recipes (VK-4) — M3** | `core/mcp/*`, `core/catalog/{VkusvillSource,PropertiesParser,RateLimiter,VvCart,VvAnalogs}.kt`, `feature/settings/McpCards.kt` |
| **M4 Здоровье + напоминания** | StepSource + HealthConnectSource (aggregate COUNT_TOTAL, permissions-флоу, rationale), HuaweiSensorSource FGS + step_counter_state + battery-онбординг, GdprZipImporter, ManualSource, steps_daily/weight_log вес-график, вес→HC write, **EMA-7 тренд + целевой вес + плато-баннер (A-M4), «норма по активности дня» (A-M3), напоминания mf_reminders + WorkManager-волна (A-M2): ужин 21:30 + взвешивание, тумблеры — здесь, рядом со здоровьем, отдельным компактным подрейпом в конце M4 (решение замораживается: не M1 — скелет раньше времени, не M5 — там и так LLM+релиз)** | `core/health/*`, `app/StepCounterService.kt`, `app/ReminderScheduler.kt`, `feature/settings/RemindersCard.kt` |
| **M5 ИИ-ассистент + релиз** | порт core/inference целиком, экран настроек эндпоинта с probe-UX (**5 этапов, vision-probe 400×200 «КБЖУ: 250 ккал»**), ChatContext порт, MyFitToolRegistry (diary/catalog/norms + McpChatTools), ассистент-чат, **plan_create с рамками C-8/C-9/C-11 + превью + undo-батч + корзина ВВ**, **§5.4 фото этикетки: LabelCameraScreen + LabelVisionClient + экран коррекции (гейты C-2/C-3/C-4, temp=0, JPEG q80/1280/413)**, **§5.5 визуальная оценка тела (усечённая: front/back, ИМТ+BF-диапазон, отказо-детект C-5, bf_source C-1; face/somatype/est_measurements НЕ реализуем)**, vision probe (capabilities.vision), **шопинг-лист «добор белка» из недельного остатка (VK-3) и NEAT-адаптация из Huawei-шагов (VK-5)**, Play declarations, data safety, about/лицензии, экспорт | `core/inference/*`, `feature/ai-chat/*`, `feature/settings/EndpointSetup.kt`, `app/MyFitToolRegistry.kt`, `feature/scanner/LabelCameraScreen.kt`, `core/catalog/LabelVision.kt`, `feature/diary/LabelCorrectionSheet.kt`, `core/nutrition/BodyAssess.kt`, `feature/settings/BodyAssessSection.kt`, `core/nutrition/{ProteinShoppingList,NeatAdapter}.kt` |

Порядок фиксирован: M2 до M3 (каскад работает без ВВ), M4 параллелимо с M3, M5 последний (LLM — надстройка над дневником/каталогом/нормами).

---

## 13. Риски

| # | Риск | Вероятность | Ущерб | Митигация |
|---|---|---|---|---|
| R1 | ВкусВилл MCP официально «экспериментальный», сменит контракт/сломается | Средняя | Средний | graceful degradation (уже в каскаде), tools_cache, режим read-only fallback на OFF, properties-парсер с тестами-фикстурами, метрика доли MISS |
| R2 | Плохое RU-покрытие/качество OFF (много товаров без КБЖУ; ВкусВилл в OFF 71 SKU против ~6–8 тыс. своих) | Высокая (факт ресёрча) | Высокий для ценности | RU-дамп фильтром «есть kcal», ВВ MCP для ВВ-ассортимента, user_products + вклад в OFF (Robotoff докрутит), FoodBase как будущий платный слой |
| R3 | Huawei FGS-сенсор: silent gaps после doze/kill **[MED]** | Высокая | Средний (только Huawei) | battery-whitelist онбординг, ежедневная self-check-проверка «данные есть?», fallback ручной ввод/ZIP, честная иконка источника в UI |
| R4 | Схема Huawei GDPR-ZIP меняется по версиям/регионам **[MED]** | Средняя | Низкий | устойчивый парсер + выбор файлов вручную, импорт асинхронный и не блокирует app |
| R5 | Health Connect NutritionRecord/гидрация — покрытие устройств **[MED]** | Средняя | Низкий | экспорт в HC выключен по умолчанию (фиче-флаг), опираться на свои таблицы |
| R6 | OFF rate-limit бан IP | Низкая | Средний | кэш обязателен, debounce поиска, backoff, WRITE-очередь, зеркальные домены |
| R7 | LLM-эндпоинты пользователя неоднородны (нет tools, кривые метаданные контекста) | Высокая | Низкий | probe до выбора, деградация в обычный чат, контекст-фолбэк 32768, тестовый запрос обязателен |
| R8 | zxing-cpp не читает плохие/мокрые ШК на камере Huawei | Средняя | Средний | tryHarder/tryRotate/tryDownscale (уже в порте), ручной ввод кода с клавиатуры в UI сканера |
| R9 | ODbL-нарушение при смешивании баз | Низкая | Высокий (юридический) | отдельная таблица user_products, write-back в OFF, атрибуция — архитектурно (архитектура = комплаенс) |
| R10 | Health Connect data-type access request в Play не одобрят | Низкая | Средний | приложение полнофункционально без HC-чтения (Huawei-ветка = Pixel-фолбэк); подать с грамотным описанием экранов |
| R11 | Отказы hosted-vision моделей на фото тела (HTTP 200 с текстом отказа) (v1.1) | Высокая (уже наблюдалась критиками) | Средний (только §5.5) | **уже митигирован**: отказо-детект C-5 → русское состояние + фолбэк «вручную»; раздел опционален, по умолчанию ВЫКЛ |
| R12 | Шум AI-зон (enum не grounding-пригоден, неверные подсветки → дистресс) (v1.1) | Высокая при AI-зонах | Средний | **митигация принята: в v1 зоны только ручные (§5.6); AI-предложения ≤3 без high — только в v1.1-бэклоге** |

---

## 14. Приложения

### А. Источники (из 4 отчётов, дата верификации 2026-12-13)
- Порт-инвентарь MyAssist: `C:/Users/mikkato/AppData/Local/Temp/myassist` (read-only scan) — scanner/inference/mcp/data/build-стэк; `docs/swarm/2026-12-07/scanner-docs-roulette-faces.md` («Сканер-каркас»), `media-sensors.md` (risk 1 — camera-video).
- MCP-ресёрч: `https://mcp.vkusvill.ru/mcp` (initialize/tools/list/call живые), `.well-known/oauth-protected-resource`, github.com/vkustech/vkusvill-mcp-server-manifest, Habr 981866 и 1094732, vkusvill.ru/legal/usloviya-podklyucheniya-ii-agentov/, mcp.dadata.ru/mcp, github.com/Vladimir-Human/ru-marketplace-mcp, github.com/JagjeevanAK/OpenFoodFacts-MCP (отвергнут), glama.ai/mcp + mcpmarket.com.
- Health-ресёрч: developer.android.com/health-and-fitness/health-connect/{availability,get-started,data-types,features/steps}, androidx/releases/health-connect (1.1.0 stable 2026-08-26), maven.google.com metadata, platform HealthPermissions.java (API 35, 85 констант, backup/restore нет), support.google.com/android/answer/15323271, AOSP Sensor.java TYPE_STEP_COUNTER, github.com/christianeirich/huawei-health-to-health-connect, Huawei Health Kit docs (developer.huawei.com), PubMed 15883556 (MSJ), МР 2.3.1.2432-08.
- OFF-ресёрч: openfoodfacts.github.io/openfoodfacts-server/api/ (v2/v3 статус, лимиты 15/10, UA, auth, стенд off:off), tutorial-off-api, ref-barcode-normalization, tutorial-uploading-photo, cheatsheet; живые counts: russia **38 015**, france 1 306 772, total 4 963 496, brands=vkusvill 71, stores=vkusvill 4; дампы: static.openfoodfacts.org JSONL.gz 14 082 127 282 B, ru CSV.gz 1 566 842 284 B, HF food.parquet 7 852 360 917 B; Open Prices (359 215 RU-цен); markirovka.ru/getmark.ru (ЧЗ = GS1 DataMatrix, AI 01/21/17/11/91/92).

### Б. Открытые MCP РФ — инвентарь (вердикты)
| Сервер | Статус | Вердикт |
|---|---|---|
| `mcp.vkusvill.ru/mcp` | живой, анонимный каталог | ✅ core-источник |
| `mcp.dadata.ru/mcp` | живой, вызовы по ключу | optional (адреса/компании) |
| ru-marketplace-mcp (53 сервера/122 tool, @grocery 12 сетей) | только self-hosted stdio+CDP | не remote; серая зона; не core |
| Elzehorn/vv_mcp | локальный stdio-мост | референс, не интеграция |
| OFF MCP-обёртки (JagjeevanAK и др.) | self-hosted | ❌ → прямой REST |
| Яндекс ритейл, Магнит, Лента, Ozon, WB, Сбер consumer | публичных не найдено | ❌ |
| neuraldeep.ru/mcp/vkusvill | лендинг-зеркало ВВ | дубликат, не отдельный шлюз |

### В. Словарь
КБЖУ — калории/белки/жиры/углеводы. ВОО — базовый обмен (BMR). КФА — коэффициент физической активности (МР 2.3.1.2432-08). GTIN/EAN/UPC — идентификаторы товара. HC — Health Connect. FGS — foreground service.

---

## 15. Файл-by-файл чек-лист имплементации M1

```
gradle/libs.versions.toml                       # версии §11.1 (камера/zxing закладываем сразу, уже на этом этапе)
gradle/wrapper/gradle-wrapper.properties        # Gradle 9.8.2
settings.gradle.kts                             # rootProject.name="myfit", модули §3.1
build.gradle.kts                                # plugin-алиасы (agp 9.5.1, kotlin 2.4.21, compose-плагин)
gradle.properties                               # -Xmx3g, parallel, caching, useAndroidX, nonTransitiveRClass
app/build.gradle.kts                            # ru.myfit, minSdk31/target36/compileSdk37+minor2, arm64-v8a, vc1/vn0.1.0
app/src/main/AndroidManifest.xml                # MainActivity single-Activity; CAMERA/ACTIVITY_RECOGNITION; queries healthdata;
                                                #   HC rationale activity + activity-alias; networkSecurityConfig (no cleartext)
app/src/main/kotlin/ru/myfit/MainActivity.kt    # setContent { MyFitTheme { MainScreen() } }
app/src/main/kotlin/ru/myfit/MainScreen.kt      # табы Дневник/Профиль/Настройки + оверлеи
app/src/main/kotlin/ru/myfit/Overlays.kt        # Saver-флаги: scannerOpen=false, productSheet, gramsSheet
app/src/main/kotlin/ru/myfit/AppContainer.kt    # ручной DI: db, settings, cipher, repositories (lazy)
app/src/main/kotlin/ru/myfit/MyFitApp.kt        # Application -> AppContainer
core/model/src/main/kotlin/ru/myfit/model/…     # Sex, MealType, FoodEntry, ProductRef, Profile, Norms, Palette-light/dark/amoled
core/data/src/main/kotlin/ru/myfit/data/MyFitDb.kt        # SQLiteOpenHelper V1 + WAL (порт-паттерн AgentDb)
core/data/src/main/kotlin/ru/myfit/data/MyFitSchemaV01.kt # все таблицы §4.1–4.15 идемпотентно (v1.1: + scan_miss_queue, mf_reminders, batch_id, portion_*, bf_source, goal_weight_kg)
core/data/src/main/kotlin/ru/myfit/data/SettingsKv.kt     # SharedPreferences KV
core/data/src/main/kotlin/ru/myfit/data/SecretCipher.kt   # Keystore enc:v1: (перенос из донора)
core/data/src/test/kotlin/…/SchemaV01Test.kt    # sqlite-jdbc: onCreate=idempotent, FK, индексы, FTS4
core/nutrition/src/main/kotlin/ru/myfit/nutrition/Norms.kt        # MSJ/HB/KFA-шкала/цель/сплит БЖУ (чистый Kotlin)
core/nutrition/src/main/kotlin/ru/myfit/nutrition/DiaryRepository.kt  # CRUD+агрегаты food_entries, soft delete
core/nutrition/src/test/kotlin/…/NormsTest.kt   # табличные кейсы (Mifflin ♂/♀, HB, КФА 5 градаций, delta)
core/nutrition/src/test/kotlin/…/DiaryRepoTest.kt  # на sqlite-jdbc через MyFitSchemaV01
core/ui/src/main/kotlin/ru/myfit/ui/MyFitTheme.kt   # порт-шаблон MaTheme: palettes+typography+shapes
core/ui/src/main/kotlin/ru/myfit/ui/{MfIcons,MfText,MfOverlayScreen,MfConfirm}.kt
feature/diary/src/main/kotlin/ru/myfit/diary/{DiaryScreen,MealSection,EntryRow,KcalRing}.kt
feature/settings/src/main/kotlin/ru/myfit/settings/{ProfileScreen,NormsCard,AboutScreen}.kt
tools/make_ru_dump.py                            # заглушка M1 (реальная генерация — M2), README: формат артефакта
tests/golden/norms.json                          # фикстуры-эталон расчётов
```
DoD M1: §11.3 кейсы 1 и (частично) 2 без сканера: профиль → норма считается и видна; ручной поиск пуст (каталога ещё нет) → «ручная запись» с КБЖУ появляется в дневнике, кольцо пересчитано; `./gradlew check` зелёный на host-тестах; сборка `assembleDebug` на Gradle 9.8.2.

— Конец ТЗ —
