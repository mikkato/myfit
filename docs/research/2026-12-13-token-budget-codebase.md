# Разведка: бюджет токенов ИИ с cut-off и деградацией (2026-12-13)

Read-only разведка поверхности кода myfit под фичу «месячный бюджет токенов».
Все претензии проверены чтением кода; ссылки `file:line` относительны корня репозитория.

## 0. Главный факт-контекст

**Чата M5 ещё нет.** Таб «Ассистент» показывает только empty-state
(`app/src/main/kotlin/ru/myfit/MainScreen.kt:352` → `AssistantEmptyScreen`,
`feature/ai-chat/src/main/kotlin/ru/myfit/aichat/AssistantEmptyScreen.kt:32`).
ChatScreen/ChatViewModel не существуют; движковый контур
(`ChatEngine`/`RemoteChatEngine`/`RemoteChatClient`) уже портирован и готов,
UI-слой — предмет M5. Ни один экран сейчас не слушает `EngineEvent.Failed`
(grep по `app`/`feature` пуст). Это упрощает фичу: гейт встраивается ДО
появления первого потребителя.

## 1. Путь обращения к модели и точки вживления гейта

### 1.1 Основной путь (будущий M5-чат)

1. UI (M5, не написан) → `ChatEngine.stream(request)` —
   интерфейс `core/inference/src/main/kotlin/ru/myfit/inference/ChatEngine.kt:24-38`.
2. `RemoteChatEngine.stream` — `core/inference/.../RemoteChatEngine.kt:32`
   (channelFlow); собирает `WireMessage`-ленту (строки 33–43), внутри создаёт
   `RemoteChatClient(effective).chat(...)` — **RemoteChatEngine.kt:57**.
3. `RemoteChatClient.chat` — `RemoteChatClient.kt:69`; внутри — **цикл ретрая**
   `while (true)` `RemoteChatClient.kt:83`: при `BadRequest` со словами
   thinking/reasoning параметр снимается и запрос уходит ПОВТОРНО (163→120 execute).
4. `RemoteChatClient.execute` — `RemoteChatClient.kt:120`; payload → байты
   (строка 139), `transport.post(...)` — **RemoteChatClient.kt:141–147** —
   физический выход в сеть. Успешный обмен пишется в учёт на
   **RemoteChatClient.kt:163** (`ModelUsageRecorder.record(sampleOf(...))`).

### 1.2 Где врезать пре-полётную проверку

- **Единая нижняя точка для ВСЕГО удалённого трафика** —
  `RemoteChatClient.execute` непосредственно перед `transport.post`
  (RemoteChatClient.kt:141). Через неё проходят И чат, И все четыре пробы
  соединения (см. 1.3). Минус: ниже слоя, где есть смысл запроса (какой
  фиче тратить), и ретрай-цикл (RemoteChatClient.kt:83) будет повторять
  «проверку+трату» на каждой итерации.
- **Точка выше по смыслу** — обернуть `ChatEngine.stream` декоратором `BudgetGate`
  в :app (composition root `app/src/main/kotlin/ru/myfit/AppContainer.kt:54`),
  который до подписки на flow считает `ChatContext.estimatePrompt` и сверяет
  накопленное. Покрывает только движок — пробы мимо (см. ниже), зато знает
  назначение запроса и умеет выдать «бюджет исчерпан» как `EngineEvent.Failed`
  без сети (канал уже есть: RemoteChatEngine.kt:106-109 → UI M5).
- **Вывод: две точки, а не одна.** Верхняя (гейт перед `stream`) даёт
  осмысленный отказ и деградацию для чата; нижняя (страховка в
  `RemoteChatClient.execute` или явный флаг `budgetExempt` для диагностика)
  закрывает обходы.

### 1.3 Обходы движка — каждый жрёт бюджет

Все перечисленные вызывают `RemoteChatClient` **минуя `ChatEngine`**:

1. **ConnectionProbe — генерация**: `ConnectionProbe.kt:149` (`RemoteChatClient(effective, transport).chat(...)`).
2. **ConnectionProbe — tool calling**: `ConnectionProbe.kt:207`.
3. **ConnectionProbe — JSON-режим**: `ConnectionProbe.kt:227`.
4. **ConnectionProbe — vision** (base64-картинка 400×200, дорогой prompt):
   `ConnectionProbe.kt:253` + генератор картинки `VisionProbeImage.kt`, промпт
   `VisionProbeSpec.kt:26-29`. Один полный «Проверить подключение» = **4
   генерации** + GET `/models` (`ModelCatalog.kt:43-46`, через
   `transport.get` напрямую — токенов не тратит, но это не chat).
5. **Ретрай внутри клиента**: `RemoteChatClient.kt:83-115` — скрытая вторая
   (и третья) отправка того же payload при отклонении thinking/reasoning-параметра.
6. **MealPlanFlow (план питания)**: `core/nutrition/.../llm/MealPlanFlow.kt:11`
   — сам сеть не делает, но KDoc прямо говорит: «транспорт вешает
   M5-чат (RemoteChatClient/ChatEngine)»; json_mode-запрос с промптом
   `MealPromptBuilder` станет ещё одним потребителем — MUST пройти гейт.
7. **MCP tool-calls**: `core/mcp/.../McpChatTools.kt:20` — мост инструментов в
   цикл чата. Сам вызов MCP-сервера токенов не тратит, но каждый tool-call
   порождает **следующий цикл `stream()`** с tool-результатом в истории
   (урезанным до 2 КБ, `ChatContext.kt:33,65`), т.е. многократные пролёты
   через движок одним пользовательским сообщением. Гейт обязан проверять
   КАЖДЫЙ цикл, а не только первый.
8. **Суммаризация/подсказки**: отдельных вызовов в коде пока нет (grep пуст) —
   зафиксировать как категорию: любой будущий «тихий» фоновый промпт
   (например `ProfileInsights.summaryForLlm` → LLM-додумывание,
   `core/nutrition/.../ProfileInsights.kt:24`) обязан идти через тот же контур.

## 2. Учёт: что уже есть

- **`ModelUsageRecorder`** — `core/inference/.../ModelUsage.kt:42-97`:
  глобальный `object` с одним `@Volatile Sink` (`attach` — строка 51,
  `record` — строка 55, исключения приёмника глотаются).
- **Кто пишет**: только `RemoteChatClient.execute` на успешном обмене —
  `RemoteChatClient.kt:163-169`. Ошибочные/не дошедшие запросы не считаются.
- **Кто читает**: **никто**. `ModelUsageRecorder.attach` встречается только в
  тесте `core/inference/src/test/.../ModelUsageTest.kt:80-85`. В `:app`
  (`AppContainer.kt`, `MyFitApp.kt`, `boot()` — AppContainer.kt:252-278) sink
  не навешан → **семплы уходят в пустоту; персистентного накопителя нет.**
- **`ModelUsageSample`** (ModelUsage.kt:13-20): promptTokens/completionTokens/
  requestBytes/responseBytes + флаги оценки; `sampleOf` (строка 63) предпочитает
  usage эндпоинта, иначе эвристика `UsageEstimate` 3.2 char/token
  (ModelUsage.kt:23-35) — в т.ч. оценка по data-URI картинок (строки 77-78).
- **`InferenceMetrics`** (`InferenceMetrics.kt:14-41`) — только последний
  TTFT/токены-в-секунду in-memory; для бюджета непригоден.
- **Схемы БД**: в `core/data/.../MyFitSchemaV01.kt` таблицы usage **нет**
  (grep `usage` — 0 совпадений; каталог таблиц: products:15, user_products:74,
  product_sources:99, off_cache:112, food_entries:123, steps_daily:147,
  weight_log:159, body_photos:173, profiles:192, norms_daily:241,
  mcp_servers:254, **llm_endpoints:272**, write_queue:290, ai_messages:306,
  step_counter_state:317, scan_miss_queue:329, mf_reminders:339). В
  `llm_endpoints` (272-286) учётных колонок нет.

## 3. Настройки: куда вписать «месячный бюджет»

- **Экрана эндпоинтов ещё нет.** В `feature/settings/.../SettingsScreen.kt`
  группа «ИИ-ассистент» — заглушка: **SettingsScreen.kt:194-199**
  («LLM-эндпоинты и MCP-серверы появятся в следующих сборках»).
- Хранилище эндпоинтов уже есть: `LlmEndpointRepository`
  (`core/inference/.../LlmEndpointRepository.kt:48+`, таблица `llm_endpoints`,
  ТЗ §4.10; колонка budget туда НЕ пройдёт без ALTER — лучше отдельная сущность).
- **Куда логично**: строка «Месячный бюджет токенов» в группу «ИИ-ассистент»
  SettingsScreen (рядом с будущими эндпоинтами/MCP). Само значение —
  `SettingsKv` (`core/data/.../SettingsKv.kt:10`, SharedPreferences
  `mf_settings`: getLong/putLong строки 27-31; правило ТЗ §4: настройки — SP,
  НЕ БД; пример ключа-константы: `AppContainer.KEY_STEPS_ENABLED`,
  AppContainer.kt:282). Порог-предупреждение (например 80%) — тоже KV.

## 4. Офлайн-движок MockEngine

`core/inference/.../MockEngine.kt:14-46`: `EngineKind.LOCAL` (строка 20),
сеть не делает, `ModelUsageRecorder` НЕ вызывает (эмитирует фиктивный
`EngineEvent.Usage`, строка 43). **Под бюджет не попадает — бесплатно**;
фиксировать правило: гейт проверяет `request`/движок по `kind == REMOTE`
(тип `EngineKind` — `EngineTypes.kt:18`), LOCAL всегда пропускается.
Иначе тестовый/демо-контур (ТЗ §9) начнёт блокироваться.

## 5. UI ошибок: как вписать «бюджет исчерпан» и «осталось N%»

- Каталог ошибок: `core/inference/.../InferenceError.kt:8-58` — sealed class,
  у каждой `code` + замороженная русская `userMessage` (например `RateLimit`
  18-24: «Превышен лимит запросов…», `Auth` 15-16).
- Магистраль в UI: `RemoteChatEngine.stream` ловит `InferenceError` и шлёт
  `EngineEvent.Failed(code, userMessage)` — **RemoteChatEngine.kt:106-107**
  (catch) и канал `Failed` объявлен в `EngineTypes.kt:86-89`.
- **Способ вписания**: новый `class BudgetExhausted(...) : InferenceError(
  "BUDGET_EXHAUSTED", "Месячный бюджет токенов исчерпан…")` в InferenceError.kt —
  дальше едет по существующему руслу без правок движка (если гейт живёт НАД
  движком — эмулировать `EngineEvent.Failed("BUDGET_EXHAUSTED", ...)`).
  Мягкое предупреждение «осталось N%» — НЕ ошибка: отдельный non-blocking
  канал (StateFlow остатка рядом с накопителем; UI M5 рисует инлайн-плашку).
  **Ни один экран ошибки ИИ сейчас не рендерит** (чат — M5), так что
  «вписать» = заложить контракт с самого начала.

## 6. Чего не хватает (инфраструктура)

1. **Таблица накопления** — нет (см. §2). Нужна `ai_usage` + миграция
   MyFitSchemaV01 (паттерн: строки DDL в списке, `MyFitSchemaV01.kt:15+`).
2. **Персистентный sink** — нет: `attach` в `AppContainer.boot()`
   (AppContainer.kt:252) с записью каждого `ModelUsageSample` в `ai_usage`.
3. **Периодизация** — нет нигде; колонка `period TEXT` ('YYYY-MM') в таблице
   + SUM по периоду; неделя — оверкилл, месяц соответствует ТЗ.
4. **Пре-полётная оценка** — ЕСТЬ и переиспользуема:
   `ChatContext.estimatePrompt(systemPrompt, messages)` —
   `feature/ai-chat/.../ChatContext.kt:52-55` (системный + лента +
   надбавки PER_MESSAGE_TOKENS=4 / REQUEST_OVERHEAD_TOKENS=16, строки 27-30)
   и `UsageEstimate.estimate` — `ModelUsage.kt:31-34`. Ограничения: оценка не
   знает про image data-URL в исходящем запросе (в estimatePrompt их нет —
   WireMessage.imageDataUrls живут только в движке, см. тест-кейс vision) и не
   резервирует ответ — есть `ChatContext.replyReserveTokens` (строка 58) и
   `maxTokens` запроса; итоговая оценка = estimatePrompt +
   min(replyReserve, request.maxTokens).
5. **Гейт** — нет (очевидно); ни `TokenBucketRateLimiter`-аналога для токенов
   нет (существующий `TokenBucketRateLimiter` в `core/mcp` — про RPS ВкусВилла,
   AppContainer.kt:132, не про токены).
6. **Учёт неуспешных обменов**: `record` вызывается только на успехе
   (RemoteChatClient.kt:163 — после чтения ответа целиком); запрос, отвалив-
   шийся на середине стрима, эндпоинтом оплачен, но не учтён. Принять как
   известное занижение или писать семпл и в `finally`.

## 7. FROZEN VERDICT

### 7.1 Архитектура-кандидат: **и то, и другое (двухслойный)**

- **Слой A — `BudgetGate` в :app перед движком** (декоратор `ChatEngine` или
  проверка в будущей ChatViewModel): rich-отказ русской строкой до всякой сети,
  деградация (уменьшить `maxTokens`/срезать историю через `trimHistory`,
  ChatContext.kt:80), предупреждение «осталось N%». Покрывает чат + MealPlanFlow.
- **Слой B — страховка в `RemoteChatClient.execute` перед post**
  (RemoteChatClient.kt:141): дешёвая проверка «исчерпан → бросить
  `InferenceError.BudgetExhausted`» до байта на проводе; закрывает пробы и
  будущие прямые вызовы. Пробам ConnectionProbe (диагностика) — явный флаг
  `exemptFromBudget` (пробить подключение при нуле бюджетов — легитимный
  сценарий пользователя; 4 пробы × крошечные maxTokens).
- Чистый «гейт в :app» не годится: 4 обхода проб. Чистый «фильтр в движке»
  не годится: нет смысла/деградации и оценка токенов до сборки WireMessage
  удобнее на ChatRequest.

### 7.2 DDL-кандидат (в список MyFitSchemaV01, §4.16)

```sql
CREATE TABLE IF NOT EXISTS ai_usage (
    id                 INTEGER PRIMARY KEY AUTOINCREMENT,
    ts                 INTEGER NOT NULL,          -- millis записи
    period             TEXT NOT NULL,             -- 'YYYY-MM' (UTC+3 день?)
    endpoint_id        INTEGER,                   -- llm_endpoints.id, NULL = неизвестно
    prompt_tokens      INTEGER NOT NULL DEFAULT 0,
    completion_tokens  INTEGER NOT NULL DEFAULT 0,
    request_bytes      INTEGER NOT NULL DEFAULT 0,
    response_bytes     INTEGER NOT NULL DEFAULT 0,
    prompt_estimated   INTEGER NOT NULL DEFAULT 0,
    completion_estimated INTEGER NOT NULL DEFAULT 0,
    origin             TEXT NOT NULL DEFAULT 'chat',  -- chat|probe|meal_plan|mcp_cycle
    created_at         INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_ai_usage_period ON ai_usage(period);
```

Бюджет/порог — `SettingsKv` (`ai_budget_tokens`, `ai_budget_warn_pct`);
SUM(prompt+completion) WHERE period=текущий — остаток. Опционально rollup-
строка, но на объёмах телефона INDEX по period достаточен.

### 7.3 MUST пройти гейт (5+ мест-обходов)

1. `RemoteChatEngine.stream` → чат M5 (RemoteChatEngine.kt:57) — основной путь.
2. `ConnectionProbe` генерация (ConnectionProbe.kt:149) — exempt-флаг + учёт.
3. `ConnectionProbe` tool-calling (ConnectionProbe.kt:207) — exempt + учёт.
4. `ConnectionProbe` JSON-режим (ConnectionProbe.kt:227) — exempt + учёт.
5. `ConnectionProbe` vision с base64-картинкой (ConnectionProbe.kt:253) —
   самый дорогой проб; exempt только по явному тапу «Проверить подключение».
6. `MealPlanFlow` json_mode-план (core/nutrition/.../MealPlanFlow.kt:11 —
   транспорт вешается на RemoteChatClient в M5) — полный гейт.
7. Ретрай-цикл `RemoteChatClient.kt:83` — каждая повторная отправка считается
   заново (иначе скрытый дабл-спент).
8. MCP tool-cycle: каждый `EngineEvent.ToolCall` → tool-результат → новый
   `stream()` (McpChatTools.kt:20) — гейт на каждой итерации цикла.
9. MockEngine — НЕ гейтится (kind==LOCAL, MockEngine.kt:20), зафиксировать.

### 7.4 Объём работ: **M** (не S: schema+миграция+sink+гейт+UI; не L: чат-M5
ещё не написан и строится сразу с гейтом)

| Файл | Работа |
|---|---|
| `core/data/.../MyFitSchemaV01.kt` | таблица `ai_usage` + индекс (+ тест SchemaV01Test) |
| `core/inference/.../ModelUsage.kt` | поле `origin` в sample (или обёртка) — минимально |
| новый `app/.../usage/ModelUsageStore.kt` (:app или :core:data) | Sink→SQL, SUM(period), StateFlow остатка |
| `app/.../AppContainer.kt` (boot, 252) | attach sink; lazy store; ключи KV бюджета |
| новый `core/inference/.../BudgetGate.kt` | декоратор ChatEngine: estimatePrompt-пре-флайт, деградация maxTokens/trimHistory, Failed(BUDGET_EXHAUSTED) |
| `core/inference/.../RemoteChatClient.kt` | страховка перед post:141 + флаг exempt; учёт ретраев |
| `core/inference/.../InferenceError.kt` | `BudgetExhausted` (рус. строка) |
| `core/inference/.../ConnectionProbe.kt` | exempt-параметр конструктора |
| `feature/settings/.../SettingsScreen.kt` (194-199) | поле «Месячный бюджет токенов» + индикатор расхода |
| M5 ChatScreen (будущий) | плашка «осталось N%», обработка Failed(BUDGET_EXHAUSTED) |

### 7.5 Риск-лист

- **R1 (высокий)**: sink attach сейчас отсутствует — фича «из коробки» может
  молча считать нули, если boot() не прикручен первым. Тест на end-to-end
  record→SUM обязателен.
- **R2 (средний)**: ретрай RemoteChatClient.kt:83 и MCP-циклы кратным образом
  умножают трату относительно «одного сообщения пользователя».
- **R3 (средний)**: оценка токенов эвристическая (3.2 char/token,
  ModelUsage.kt:25) и не видит base64 картинок на этапе ChatRequest — чат-гейт
  недооценит vision-сообщение; mitigation: requestBytes-фолбэк (байты есть в
  sample'е post-factum) или перенос оценки на WireMessage-слой.
- **R4 (средний)**: неуспешные оборванные стримы не пишутся в учёт
  (RemoteChatClient.kt:163 только успех) → систематическое занижение.
- **R5 (низкий)**: период «месяц» требует часового пояса; DayBoundary (04:00)
  в схеме есть только для дневных ключей — периодизацию считать по локальному
  'YYYY-MM' и зафиксировать решение.
- **R6 (низкий)**: MockEngine эмитит фиктивный Usage (MockEngine.kt:43) — UI
  «осталось N%» не должен реагировать на LOCAL-движок.
- **R7 (низкий)**: бюджет в SP, накопление в БД — бэкап (BackupExportImport)
  должен покрыть ai_usage, иначе восстановление обнулит расход.
