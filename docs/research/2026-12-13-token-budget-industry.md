# Отраслевое исследование: пользовательский бюджет LLM-токенов с graceful degradation

Дата: 2026-12-13. Read-only исследование веба (доки, исходники, разборы). Контекст: Android офлайн-фитнес-приложение, BYO OpenAI-совместимые эндпоинты, юзер задаёт месячный бюджет токенов, движок считает, предупреждает и деградирует мягко (не молча).

---

## 1. Как считают бюджет: post-usage vs pre-flight, и гибрид reserve/commit

### 1.1 Post-usage (usage из ответа) — источник истины, но с дырами
- OpenAI Chat Completions возвращает `usage` в ответе; **при стриминге usage вообще не приходит, пока не передашь `stream_options: {"include_usage": true}`** — тогда он прилетает в дополнительном финальном чанке с пустым `choices`. Если стрим оборвался — финального чанка может не быть вовсе. Источник: https://developers.openai.com/cookbook/examples/how_to_stream_completions
- Классический баг метеринга: «usage нет → записать 0». Стриминговый трафик молча пишется как $0/0 токенов. Правило индустрии: **отсутствующий usage = unknown, не ноль**. Источники: https://dev.to/yutomakihara/five-ways-your-llm-cost-tracking-is-lying-to-you-191n , https://wso2.com/api-platform/learn/llm-streaming-responses («Record such requests as unknown or unreconciled usage, not as zero usage»).
- У Post-usage два структурных дефекта: (а) запоздание — параллельные запросы проходят мимо оставшейся квоты; (б) потерянные запросы — провайдер списал токены, ответа нет. Разбор: https://github.com/dazevich/go-llm-budget (README, мотивация two-phase reservations).

### 1.2 Pre-flight оценка — чтобы не «перелететь» лимит
- Стандартная формула пре-полёта: `estimate = prompt_tokens + max_tokens` (худший случай), потом пост-фактум возврат неиспользованного: `refund = reserved − actual`. Источник (паттерн «denial-of-wallet»): https://medium.com/towardsdev/token-aware-rate-limiting-denial-of-wallet-attack-c8f56adcfc97
- Так же устроен сам Anthropic: «ITPM rate limits are **estimated at the beginning of each request**, and the estimate is **adjusted during the request** to reflect the actual number of input tokens used». Источник: https://platform.claude.com/docs/en/api/rate-limits

### 1.3 Резерв/коммит (reserve → commit/refund) — устоявшийся паттерн rate-limiter'ов
- Прямая аналогия с преавторизацией карты: hold по оценке → settle по факту. Anthropic делает то же внутри. Источник: https://nexgismo.com/blog/llm-token-rate-limiting-reserve-reconcile-nodejs
- Готовые реализации API паттерна: `Reserve(estimation) → Commit(actual) / Cancel()` c `Decision{Allowed, Remaining, RetryAfter, Reason}` — Go-пакет: https://pkg.go.dev/github.com/hollis-labs/libs/llm/core/quota@v0.5.0 ; клиентский reserve-then-reconcile с sliding windows: https://github.com/parag-labs/quota-gate ; двухфазные атомарные резервации settle/release: https://github.com/dazevich/go-llm-budget
- **Важно для нас (single-user офлайн):** lease/TTL/idempotency в этих библиотеках решают проблему конкурентных распределённых клиентов. В одном Android-приложении с одним пользователем конкурентных резерваций почти нет — достаточно «оценка до запроса → фактическая корректировка после» в одной транзакции SQLite.

### 1.4 Точность эвристики chars/token для русского
- Расхожая таблица языковых коэффициентов в реальном прод-коде: russian = **3.2 chars/token** (при tiktoken как preferred-методе и эвристике как fallback со safety margin): https://github.com/hydropix/TranslateBooksWithLLMs/blob/0a26cec8/src/core/context_optimizer.py
- Обзоры дают ~3.1–3.7 chars/token для русского против ~4–5 для английского: https://iamulya.one/posts/tokenisation-in-depth (~3.1), https://tokensave.app/blog/tokens-per-word (3.7)
- Реальные замеры по токенизаторам (главный вывод — разброс 5-кратный, зависит от модели): cl100k (GPT-4): 2.3 chars/token; o200k (GPT-4o+): ~3.9–4.0; Llama-3/DeepSeek: ~3.4; Qwen: ~3.1; YandexGPT/GigaChat: ~5 (русский дешевле английского); старые Claude-прокси: ~2.0. Источники: https://s8p.tech/near-science/cyrillic-byte-tax , https://futurecraft.pro/blog/tokens-explained , https://mindarts.ru/en/blog/ru-en-tokenization-cost
- Практический вывод из замеров: «4 chars/token везде» — систематически недооценивает русский в 1.5–2× (для cl100k-семейства). Для консервативной до-оценки бюджета на неизвестном BYO-эндпоинте брать **2.5–3.0 chars/token для ru** (т.е. завышать оценку), либо `max(2.5, observed_ratio)` из ранее полученных реальных usage этого эндпоинта. Эвристика ±20–30% — норма, см. §6.

**Итог §1:** отраслевой стандарт — гибрид: до-оценка (prompt-эвристика + max_tokens) как gate, post-usage как правда, корректировка после ответа. Чистый post-usage-подсчёт для жёсткого лимита неприемлем (перерасход + потерянные стримы).

---

## 2. Открытые реализации для подражания

### 2.1 LiteLLM proxy — эталон модели бюджета (серверный, но модель данных отличная)
- **Hard limit**: `max_budget` (в USD) — «once spend reaches max_budget the key's requests fail until the budget resets»; **Soft limit**: `soft_budget` — «never blocks a request, LiteLLM alerts when spend crosses it». Источник: https://docs.litellm.ai/docs/proxy/key_budgets
- **Период**: `budget_duration` ("30d"/"1mo" и т.п.); сброс на календарных границах: daily → полночь, weekly → понедельник, monthly → 1-е число, в настроенном таймзоне. Источник: https://docs.litellm.ai/docs/proxy/budget_reset_and_tz
- **Пороги предупреждений**: Slack/webhook-алерты при остатке 15% и 5% и при пересечении; email владельцу по умолчанию на **80%** (настраивается список процентов); отдельный webhook `threshold_crossed` на 85%/95%; плюс `projected_limit_exceeded` — проекция «по текущему темпу бюджет кончится до конца периода». Источники: https://docs.litellm.ai/docs/proxy/budget_alerts , https://docs.litellm.ai/docs/proxy/alerting
- **Дедупликация алертов**: не чаще раза в 24 ч на порог (`budget_alert_ttl=86400`) — чтобы не спамить. Там же.
- **Несколько окон** (`budget_limits`): 24h + 30d одновременно, отказ при переполнении любого. Источник: https://docs.litellm.ai/docs/proxy/budget_windows — для нашего MVP избыточно (см. YAGNI).
- Проверка: spend пишется после ответа, лимиты проверяются на следующем запросе; при пересечении max_budget — ошибка `budget_exceeded` с внятным текстом. Источник: https://docs.litellm.ai/docs/proxy/budget_alerts

### 2.2 Open WebUI и экосистема фильтлов (blizже всего к user-side сценарию)
- Ядра Open WebUI **не умеет enforcing-лимитов** — админы только видят расход (`get_token_usage_by_user`), запрос на лимиты открыт: https://github.com/open-webui/open-webui/issues/23323 (там же формулировка «soft (warn) or hard (block)»). Это подтверждает: user-side бюджеты — незанятая ниша, наш дифференциатор.
- Фильтр-эталон `openwebui-usage-tracking-filter`: дневной+месячный токен-квота на юзера, показывает юзеру где он стоит, **предупреждает при приближении, блокирует до обращения к модели** («the model is never called and no tokens are consumed»), понятный текст ошибки.prompt+completion считаются в лимит. Источник: https://github.com/beaudamore/openwebui-usage-tracking-filter
- `owui-quota`: период daily/weekly/monthly, **день-бакетинг в таймзоне сервера**, приоритет квот user > group > default. Источник: https://github.com/xyonium/owui-quota
- `quota-for-openwebui`: простейший месячный лимит запросов в JSON-файле, ключ месяца «2025-06», блокировка до следующего месяца — доказательство, что «ключ YYYY-MM + счётчик» работает даже в JSON, не говоря о SQLite. Источник: https://github.com/stneric/quota-for-openwebui
- Скользящее окно как альтернатива: фильтр-пайплайн Open WebUI (sliding window по timestamps запросов): https://github.com/open-webui/pipelines/blob/49c8d2f8843940f04b6856b32a693a2f6e493d89/examples/filters/rate_limit_filter_pipeline.py

### 2.3 LobeChat / Jan / AnythingLLM
- Ни в одном из трёх нет встроенного user-side бюджет/лимит токенов: AnythingLLM desktop прямо позиционируется «no token limits»: https://llmperks.com/software/chat-ui/anythingllm ; для LobeChat рекомендации по бюджету — «ставь лимит в дашборде провайдера», т.е. вне приложения: https://byoktools.com/tools/lobechat ; сравнения фиксируют «usage limits not published» для Jan/LobeChat: https://geekchamp.com/compare/jan-vs-lobechat
- Вывод: зрелых прецедентов «пользователь сам себе задал месячный бюджет в локальном приложении» нет — ориентируемся на серверные модели (LiteLLM) и фильтры (Open WebUI), упрощая под одиночный девайс.

### 2.4 LangChain / OpenAI guidance по cost control
- LangChain даёт счётчики, но не бюджеты: `get_usage_metadata_callback()` — контекстный «per-request token ceiling» перед логированием; `UsageMetadataCallbackHandler` — аккумуляция по моделям для сессионных роллапов; явная директива: «LangChain gives you the numbers; billing layer is yours». Источник: https://medium.com/@simon.budziak/token-cost-attribution-in-multi-model-langchain-pipelines-873de1d1b266 ; https://docs.langchain.com/langsmith/cost-tracking
- Практика «aggregate per-call, persist per-session»: свой callback-хендлер пишет структурированные записи usage в durable store — ровно наша SQLite-модель (events + rollup).
- OpenAI cookbook: usage-контракт стриминга (см. §1.1), `stream_options.include_usage` должен быть частью контракта любого клиента.

---

## 3. Периодизация: календарный месяц vs скользящие 30 дней vs token bucket

| Модель | Кто так делает | Плюсы | Минусы для офлайн-девайса |
|---|---|---|---|
| Календарный месяц (1-е число, таймзона) | LiteLLM (`30d`/`1mo` → reset на 1-е число в IANA-таймзоне, DST обрабатывается `zoneinfo`; при сбросе часов вперёд переносится, при обратном — первое вхождение) https://docs.litellm.ai/docs/proxy/budget_reset_and_tz ; owui-quota (day-bucketed in timezone) https://github.com/xyonium/owui-quota | Совпадает с ментальной моделью «месячный бюджет» и биллингом провайдеров; состояние = ключ периода | Нужен таймзон; сброс «на глазах» в начале месяца |
| Скользящие 30 дней | ChatGPT долго использовал скользящие окна 3h/weekly (источник: https://whizi.io/resources/chatgpt-limit-reached ) | Нет рывков на границах | Требует хранить события всего окна; «остаток» нелинеен и объясним юзеру хуже; offline clock-drift искажает окно |
| Token bucket со скоростью | Классические rate limiters, a21.ai GCRA: https://medium.com/@a21ai/deterministic-rate-limiting-token-bucket-quota-enforcement-at-1m-rps-lock-free-atomic-cell-9f1c1e17f0b6 | Размазывает расход по дням, защищает от дневных всплесков | Скорость refill'а — абстракция, чуждая юзеру, купившему «N токенов на месяц»; требует учёта «спящего» устройства (refill за 3 дня офлайна?) |

**Часовой пояс и «двойной месяц»:** при привязке к календарю ключ периода — локальная дата `YYYY-MM`. Перевод часов (DST/смена TZ на телефоне) может лишь исказить границу суток максимум на час, но **не создаёт двух месяцев и не пропускает их**: месяц-ключ вычисляется из локальной даты момента запроса. Практика LiteLLM подтверждает жизнеспособность календарного месяца + IANA-таймзона + явного DST-правила. Для офлайн-приложения: фиксировать таймзон устройства на момент тика запроса, при смене TZ просто пересчитывать ключ новой даты (старшие бакеты не перекладывать — иначе юзер сможет «переездом» обнулить расход; в single-user фитнес-приложении это не угроза безопасности, но ломает честность учёта).

**Вывод §3:** календарный месяц по локальному `YYYY-MM` — проще всего (одна SUM по бакетам), честнее всего объясняется юзеру («лимит обновляется 1-го числа») и не требует хранения сырых событий дальше нескольких дней (см. §7).

---

## 4. Ступени деградации при исчерпании — прецеденты

Прямых прецедентов полного «лестничного» graded degradation под бюджет у open-source нет, но каждая отдельная ступень где-то обкатана:

1. **Раннее предупреждение (soft threshold)** — LiteLLM: soft_budget + пороги 80% (email), 85/95% (webhook), 15%/5% остатка; дедуп 24 ч. https://docs.litellm.ai/docs/proxy/budget_alerts
2. **Предложение перейти в экономный режим на 90%** — OpenAI Codex: «automatically offer you to switch to GPT-5-Codex-Mini when you reach **90% of your 5-hour usage limit** to help you work longer without interruptions». Источник: https://help.openai.com/en/articles/9624314-mo
3. **Сжатие контекста (урезание истории)** — Claude Code auto-compact: сворачивает историю в структурированное саммари при приближении к лимиту окна, вместо смерти сессии;Anthropic смещает триггер автосаммари раньше (400K из 1M) специально ради снижения затрат. Источники: https://code.claude.com/docs/en/context-window , https://thenewstack.io/claude-code-400k-autocompact . Нюанс: саммари-компакция **сама стоит запрос к модели** — в экономном режиме history-урезание должно быть «немое» (просто отбрасывать старые ходы), а не суммаризационное.
4. **Переключение на дешёвый/локальный движок** — ChatGPT при исчерпании лимита флагмана автоматически отдаёт запрос mini-модели вместо блокировки: https://help.openai.com/en/articles/9624314-mo («GPT-5.4 mini ... as a rate limit fallback»), обзор https://fast.io/resources/what-model-does-chatgpt-use-after-limit . Для нашего офлайн-сценария роль «mini» играет локальная модель (если подключена) или тупой локальный fallback (без LLM: подсказки из шаблонов).
5. **Полный cut-off с внятным сообщением** — LiteLLM `budget_exceeded` (запрос не доходит до провайдера, юзер видит текст) https://docs.litellm.ai/docs/proxy/budget_alerts ; openwebui-usage-tracking-filter блокирует «before it reaches the model» с «clear explanation»: https://github.com/beaudamore/openwebui-usage-tracking-filter
6. **Честность деградации — критический урок.** ChatGPT годами делал silent fallback на mini без уведомления — волна претензий пользователей, «the one that makes people think the product broke»; сравнение трёх поведений (hard stop / visible downgrade / silent fallback) с выводом «тихий даунгрейд — худший»: https://whizi.io/resources/why-chatgpt-switched-to-a-weaker-model и жалобы: https://reddit.com/r/ChatGPT/comments/1rxdi81/pro_users_now_get_surprise_silent_downgrades_to
   → **Каждая ступень деградации у нас явно анонсируется в UI** (баннер + отметка в ответе «работает в экономном режиме»).

---

## 5. Формула рекомендуемого минимума бюджета

Оценка «типового месяца» по классам запросов (все константы — юзер-видимые пресеты «лёгкий/обычный/активный», пересчитываются на месте):

```
B_min = D × [ C × (P_chat + O_chat) + S × (P_sum + O_sum) + T × L × (P_tool + O_tool) ]
  D     = 30 (дней)
  C     = чатов/день;  P_chat ≈ 1500–4000 (системка + история последних K ходов + вопрос),
                         O_chat ≈ 400–600           # класс чата ~2–4k prompt + ~0.5k completion
  S     = суммаризаций/день (недельный обзор, дневник тренировок): 1/7,
                         P_sum ≈ 2000–3000, O_sum ≈ 300
  T×L   = tool-loops (анализ замера/плана): N инструментов × L итераций,
                         каждая итерация = (P_tool + history) + O_tool ≈ 1.5–2.5k токенов
  + запас 20% на ретраи/оценочную природуusage (см. §6)
```

Важный неочевидный множитель: **история чата пересылается каждый ход** — стоимость хода растёт с длиной треда, пока не включено окно истории. Claude Code борется с этим компактацией, и их данные (компакция экономит ~950K→17K токенов на сессию) показывают масштаб эффекта: https://trailhq.com/blog/claude-code-compact . В формуле это учтено ограничением `P_chat ≤ 4k` (жёсткое окно истории K последних ходов — иначе оценка «неопределённая»).

Примеры (без vision):
- Лёгкий: 30 × [1×(2000+500)] + 4×2500 ≈ **85k/мес** → рекомендовать минимум 150k (запас + оценочность).
- Обычный: 30 × [3×(3000+500) + (1/7)×2500] + 8×2000 ≈ **334k/мес** → рекомендовать ~500k.
- Активный (ежедневный разбор тренировок tool-loop ×3): 30 × [4×3500 + 3×2×2000] ≈ **780k/мес** → рекомендовать ~1M.

Эти пресеты и пересчёт показываются юзеру при онбординге («при ~3 вопросах в день хватит ≈500k токенов»), плюс Live-коррекция: после первой недели рекомендованный минимум пересчитывается от фактического расхода (паттерн projected_limit_exceeded у LiteLLM: экстраполяция расхода на остаток периода, https://docs.litellm.ai/docs/proxy/budget_alerts).

---

## 6. Честность оценки: «usage может не быть»

Как показывают оценочность в индустрии:
- **Явный флаг происхождения**: OpenRouter отдаёт `usage_is_estimated=true`, когда учёт использовал fallback-количества, и отдельно документирует, что флаг описывает путь учёта, а не сертификат точности; отсутствующее число ≠ ноль. Источник: https://openrouter.ai/docs/features/model-routing/broadcast (раздел accounting; в выдаче — https://openrouter.ai/docs/guides/features/broadcast)
- **tiktoken-fallback при отсутствии usage** с явным логированием «estimated»: реальный прод-коммит AutoGPT — при отсутствии `x-total-cost` и streaming usage дооценивают токены tiktoken'ом и стоимость по прайсу, помечая источник: https://github.com/Significant-Gravitas/AutoGPT/commit/8420ad0c138ee53cb094fc59da941283f2d58f53
- **Каждая оценка несёт причину**: «учётчики» вроде Oceans LLM пишут на событие расхода reason дооценки (`estimated_usage_missing` = 1 токен на 4 байта тела запроса и текста, `invalid_cache_token_usage` и т.п.); «A null or omitted quantity is unavailable, not zero». Источник: https://oceans-llm.com/spend/pricing-and-accounting
- Консервативная дооценка допустима намеренно: при неизвестной cache-ставкеbilling по полной цене input — «safe over-estimate» (там же, и в AutoGPT-PR: https://github.com/Significant-Gravitas/AutoGPT/pull/12762/files)

UX-паттерн для UI: «Использовано ≈ 342k / 500k» + сноска «часть значений оценена (±20–30%), точность зависит от эндпоинта»; записи без usage помечать иконкой оценки в детализации. Никогда не рисовать «точную» цифру из оценочной.

---

## 7. FROZEN VERDICT (параметры для myfit)

**Тип лимита.** Один месяцый бюджет токенов на приложение (prompt+completion суммарно), в единицах токенов (не USD — BYO-эндпоинты с неизвестными прайсами). Один бюджет на все эндпоинты.

**Учёт.** Гибрид pre-check + post-commit: до запроса — оценка `ceil(chars/2.5)` для ru-миксов (эвристика 3.2 допустима как верхняя для o200k-эндпоинтов, но 2.5 безопаснее для cl100k/Qwen/Claude-классов; ratio уточняется по факту первых ответов) + резерв `max_tokens` на ответ; после — списание фактического `usage`, при отсутствии usage — дооценка из фактического текста запроса/ответа с флагом `estimated=1`. Блокировать запрос заранее, если `used + estimate > budget` — с текстом какой ступени не хватает.

**Период.** Календарный месяц по локальному ключу `YYYY-MM` (таймзон устройства на момент запроса; при смене TZ историю не перекладывать). Reset 1-го числа 00:00 локального времени. Не скользящие 30 дней, не token bucket.

**Пороги и форма деградации (лестница, каждая ступень анонсируется):**
- **80%** — одноразовый в сутки баннер/уведомление: использовано X/Y, прогноз до конца месяца, ссылка на детализацию (прецедент: LiteLLM 80% email-threshold; дедуп 24 ч).
- **95%** — экономный режим с явного согласия юзера (прецедент: Codex-оффер на 90%): окно истории режется до последних 2–3 ходов «немое» (без LLM-саммаризации!), отключаются дорогие фичи: vision-разбор еды, генерация планов, длинная суммаризация; ответы короче (↓ max_tokens).
- **100%** — если подключена локальная модель (Ollama/GGUF) — видимый переезд на неё с плашкой «работает локальная модель, качество ниже» (прецедент: ChatGPT fallback на mini; урок ChatGPT — **не молча**).
- **100% без локального движка** — cut-off: запросы не отправляются (не тратятся) до 1-го числа, русское сообщение с цифрами, датой сброса и кнопками «детализация / поднять бюджет». (прецедент: LiteLLM budget_exceeded; openwebui filter блокирует до обращения к модели.)
- Ступени монотонны: отпустил бюджет — откат лестницы вверх тоже с уведомлением.

**Хранение офлайн (SQLite, одна БД приложения):**
- `llm_request_log` (детальная журнал-таблица): ts_utc, local_month_key, endpoint_id, feature, prompt_tokens, completion_tokens, estimated (0/1), status. Пишется в той же транзакции, что и инкремент счётчика — это наш «commit».
- `llm_daily_rollup` (day, local_month_key, tokens_in, tokens_out, est_in, est_out) — апсерт при каждом запросе.
- Текущий расход месяца = `SUM(rollup WHERE local_month_key=...)`; журнал чистится/архивируется старше ~60–90 дней, rollup живёт вечно (дешёвый). Никаких sum по сырым событиям всего периода.
- Сбой записи/обрыв: запрос с unknown-usage помечается, оценка дописывается позже при возможности; никогда не «0».

**YAGNI-лист (НЕ делать в v1):**
- Пер-эндпоинт / пер-фича / пер-модель бюджеты (LiteLLM model_max_budget, budget per tag) — один общий бюджет.
- Множественные окна (24h+30d budget_limits), tpm/rpm-лимиты.
- USD-бюджет и курсы/прайс-таблицы (BYO-прайсы неизвестны; токены честнее).
- Полноценный reserve/refund-lease с TTL, idempotency-ключами, GC expired leases — это для распределённых гейтвеев (quota-gate/go-llm-budget), у нас один процесс.
- On-device tiktoken/jtokkit «для точности» — эвристики + фактический usage достаточны; jtokkit добавить позже, если точность станет жалобой.
- Скользящее окно, token bucket refill, «перенос остатка» (LiteLLM budget_rollover) — усложнение объяснения без выгоды.
- Облачная синхронизация бюджета, антифрод, server-side truth — офлайн-first, ложь юзера самому себе не наш threat model.
- Автоматическая (не согласованная) деградация выше 95%: silent mode признан анти-паттерном (кейс ChatGPT silent mini-fallback).

**Формула рекомендуемого минимума** (§5): `B_min = 30×[C×(P_chat+O_chat) + S×(P_sum+O_sum)] + T×L×(P_tool+O_tool)`, ×1.2 запас; пресеты 150k / 500k / 1M токенов/мес; после 7 дней — автокоррекция по факту (projected).
