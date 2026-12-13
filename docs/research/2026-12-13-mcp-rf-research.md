# MCP / REST источники продуктов и КБЖУ для Android-приложения (калораж, RU-рынок)

Дата ресёрча: 2026-12-13. Все сетевые проверки делались живыми запросами (curl/urllib), не по описаниям.
Confidence: ✅ = проверено запросом сегодня; 🔶 = из официального описания/репо, не перепроверено; ❓ = слух/косвенно.

---

## 1. Официальный MCP ВкусВилла — главный кандидат

**URL:** `https://mcp.vkusvill.ru/mcp` (основной, с июля 2026).
**URL legacy:** `https://mcp001.vkusvill.ru/mcp` — ✅ живой, тот же бэкенд (`serverInfo: "VV MCP Server" v0.0.2`), обе ручки отвечают идентично. В новом коде использовать `mcp.vkusvill.ru/mcp`.
Посадочная страница: https://mcp.vkusvill.ru/ ✅
GitHub-манифест/roadmap: https://github.com/vkustech/vkusvill-mcp-server-manifest ✅
Habr: https://habr.com/ru/companies/vkusvill/articles/981866/ (декабрь 2025, первый релиз), https://habr.com/ru/companies/vkusvill/articles/1094732/ (октябрь 2026, OAuth-релиз)
- Юр. условия подключения ИИ-агентов: https://vkusvill.ru/legal/usloviya-podklyucheniya-ii-agentov/ 🔶

### Транспорт ✅
- **Streamable HTTP, JSON-RPC 2.0 поверх POST** на `/mcp`. `Content-Type: application/json`, `Accept: application/json, text/event-stream`.
- `GET /mcp` → 405 Method Not Allowed — SSE-стрим на GET не отдаётся, т.е. классический HTTP+SSE transport не используется (в отличие от dadata, см. ниже, где ответы приходят в SSE-фреймах `event: message`). Практически: сервер отвечает обычным JSON на POST, отдельных SSE-потоков не потребовал.
- **Stateless**: заголовок `Mcp-Session-Id` не требуется и не возвращается — каждый вызов автономен. Для мобильного клиента это идеально (нет сессии, нет reconnect-логики).
- Обязателен заголовок **`MCP-Protocol-Version: 2025-03-26`** на вызовах после initialize (без него — ошибка -32020 "missing required header"). ✅
- protocolVersion в initialize принимается `2025-03-26`. ✅
- ⚠️ Pitfall ✅: тело запроса должно быть валидным UTF-8. Cyrillic в `q` лучше слать как `ensure_ascii` (\uXXXX) или строго UTF-8 — при битой кодировке сервер отвечает `-32700 Malformed UTF-8`.
- Ответы тулов — `result.content[0].text` со **строкой JSON внутри** (в новых версиях есть и `structuredContent`). Парсить строку.

### Авторизация ✅
- **Публичные каталожные тулы работают полностью анонимно, без аккаунта** — проверено: initialize, tools/list, `vkusvill_products_search` («творог» → 141 товар, мода `full` с полем `properties` = КБЖУ+ккал на 100 г), `vkusvill_product_barcode` (валидирует EAN-13, корректно отвечает «не найден»).
- **Персонализированные тулы — OAuth 2.0 + PKCE**: `vkusvill_orders_history` анонимно → HTTP 401 `{"message":"Missing JWT token in request"}` ✅.
  - Authorization server: `https://oauth.vkusvill.ru/`; resource metadata: `https://mcp.vkusvill.ru/.well-known/oauth-protected-resource` ✅.
  - Scopes: `catalog.search`, `purchase_history.read`, `discounts.view`, `recommendations.personalized` ✅.
  - Модель: пользователь регистрирует OAuth-клиента на `https://vkusvill.ru/oauth/registration/`, получает client_id/client_secret на почту; JWT access token живёт 24 ч. Клиент пока привязан к одной карте лояльности (персональный агент) 🔶 (habr 1094732).
  - Для нашего ТЗ (справочник товаров/КБЖУ) **OAuth не нужен вообще**.
- Rate limit анонимно ✅: заголовки `X-RateLimit-Limit: 60`, `X-RateLimit-Reset: 60` → **~60 запросов в минуту с IP**. После авторизации лимиты увеличены 🔶 (манифест, сентябрь 2026). Точных чисел для auth-режима публично нет ❓.
- Сервер для 401 сам отдаёт инструкции (в `initialize.instructions`) — стандартный MCP-клиент с OAuth сам проведёт пользователя через регистрацию.

### Инструменты (tools/list вернул 11 шт) ✅
| Тул | Суть | КБЖУ? | Анонимно? |
|---|---|---|---|
| `vkusvill_products_search` | поиск по тексту; params: q, page, limit, category_id, sort(popularity\|rating\|price_asc\|price_desc\|new), vvonly, **mode: full\|short\|custom + fields** | да, в `properties` при mode=full | ✅ |
| `vkusvill_product_details` | по id: состав, **КБЖУ/ккал**, фото, рейтинг, цена | ✅ | ✅ |
| `vkusvill_product_barcode` | по **EAN-13** (паттерн `^\d{13}$`): состав, **КБЖУ**, цена, рейтинг | ✅ | ✅ |
| `vkusvill_product_analogs` | аналоги по id | ✅ | ✅ |
| `vkusvill_products_discount` | акции по запросу | ✅ | ✅ |
| `vkusvill_recipes` | рецепты, пищевая ценность на 100 г | ✅ | ✅ |
| `vkusvill_shops` | магазины, координаты | – | ✅ |
| `vkusvill_cart_link_create` | ссылка-корзина, до 100 позиций | – | ✅ |
| `vkusvill_orders_history` | заказы за 30 дней | – | ❌ OAuth |
| `vkusvill_product_lp` | «Любимый продукт» | – | ❌ OAuth |
| `vkusvill_discounts_personal` | персональные «6 скидок» | – | ❌ OAuth |

Пример проверки ✅: «творог» → id 27695 «Творог 5%, 180 г», properties: «белки 15 г, жиры 5 г, углеводы 3.1 г; 117.4 ккал» на 100 г. То есть **КБЖУ есть прямо в каталоге, в текстовом виде внутри `properties`** — для калькулятора калорий нужен парсинг этой строки (несколько производителей в одном товаре разделены `<br>`; формат «белки X г, жиры Y г, углеводы Z г; N ккал» регуляркой извлекается).
- В наличии: `available_quantity` доступен в fields, но заполняется только для авторизованных (наличие по адресу доставки требует OAuth + адрес в ЛК) ✅/🔶.
- Штрихкод товара **не возвращается** в полях поиска (enum полей: id,name,slug,description,price,available_quantity,unit,weight,rating,url,images,category,properties) ✅ — тул barcode работает только если сканер уже дал EAN.

### Версии/история (манифест vkustech) 🔶
дек-2025: 3 тула → мар-2026: КБЖУ в поиске + analogos/discount/shops → май-2026: recipes → июл-2026: URL перенесён на mcp.vkusvill.ru, barcode-тул, mode/fields → сент-2026: OAuth + orders_history/LP, лимиты ↑ → окт-2026: discounts_personal, корзина до 100, refresh token. Сервер активно развивается, «экспериментальный» статус официально не снят 🔶 — закладывать graceful degradation.

### Вердикт для ТЗ
**Primary MCP-источник.** Анонимный streamable-HTTP без ключей, каталог + КБЖУ + штрихкод + рецепты. Идеально ложится на уже готовый MCP-клиент (streamable HTTP, URL+headers: нужен только заголовок `MCP-Protocol-Version`). Ограничения: только ассортимент ВкусВилла (не универсальный справочник продуктов), КБЖУ в semi-structured тексте, rate limit 60/мин/IP.

---

## 2. Elzehorn/vv_mcp (community-обёртка)

https://github.com/Elzehorn/vv_mcp ✅ (репо прочитано, 4⭐, создан 2026-02-27, Python, MIT)
- **Локальный stdio-сервер**, проксирующий официальный API `mcp001.vkusvill.ru/mcp` (JSON-RPC клиент внутри). Для Android бесполезен напрямую (это мост для Claude Desktop/Claude Code, не хостинг).
- Tools (из `src/vvmcp/server.py`, проверено в коде — в README неполно): **6 шт**: `search_products`, `get_product_details`, `get_product_by_url`, `create_cart_link`, `get_categories`, `get_products_by_category` ✅.
- Ограничение из README: наличие по адресу доставки недоступно через официальный API (нужен Puppeteer-обход, см. artwist-polyakov/openclaw-homebot-guide).
- **Вердикт:** в ТЗ не включать; ценен только как референс, что официальный API стабилен и его обёртывают.

---

## 3. Open Food Facts MCP-серверы

### MrBridgeHQ/open-food-facts-mcp
**Репозиторий не существует** ✅: GitHub API по org MrBridgeHQ отдаёт только форки awesome-списков, поиск `org:MrBridgeHQ` → total_count 0. Ссылка в ТЗ, видимо, устарела/ошибочна. В каталогах (mcpmarket/glama) под этим именем мог быть листинг-зеркало другого автора.

### JagjeevanAK/OpenFoodFacts-MCP ✅
https://github.com/JagjeevanAK/OpenFoodFacts-MCP — TypeScript, 24⭐, последний push 2026-02-03, не архивирован.
- Транспорт: **stdio (по умолчанию) + опционально локальный HTTP/SSE** (`TRANSPORT=http PORT=3000` → `http://localhost:3000/sse`) — только self-hosted, публичного хостинга нет.
- ~20+ тулов поверх OFF REST: searchProducts, getProductByBarcode, analyzeProduct (LLM), compareProducts, searchByCategory/Brand, advancedSearch, getNutriScore, getEcoScore, getAdditivesInfo, getAllergenCheck, getProductPrices (Open Prices) и др.
- Рядом в той же нише живые: domdomegg/openfoodfacts-mcp (4⭐, push 2026-12-09 — самый активный), charliezstong/nutri-mcp (5⭐), StefanOOEOrg/mcp-food.

**Вердикт (как и предполагалось): ❌ не использовать MCP-обёртки OFF из Android.** Это self-hosted stdio/proxy-серверы без публичного URL; они лишь ретранслируют публичный OFF REST API. Правильная интеграция — прямой REST (см. §5): меньше latency, нет зависимости от чужого апстрима, тот же JSON.

---

## 4. Другие открытые RU MCP-серверы (для списка в спеке)

### 4.1. Vladimir-Human/ru-marketplace-mcp — лучший из агрегаторов
https://github.com/Vladimir-Human/ru-marketplace-mcp ✅ — 234⭐, создан 2026-07, последний push 2026-12-12 (очень активен), Python, PyPI + ghcr + MCP Registry.
- 53 MCP-сервера / 51 площадка РФ+Китая, 122 инструмента, read-only, **без API-ключей**.
- **Пресет `@grocery`: 12 сетей** — ВкусВилл, Глобус, Магнит, Ашан, METRO, Яндекс Лавка, Яндекс Еда, Лента, Пятёрочка, Перекрёсток, Азбука Вкуса, Дикси. Транспорт доступа к площадкам: часть через анонимный HTTP (ВкусВилл, Магнит, Лента? — нет, Лента через Chrome), часть требует локальный Chrome CDP (Пятёрочка, Перекрёсток, Азбука Вкуса, Дикси).
- ⚠️ Для Android неприменим как удалённый сервер: ставится локально (`uvx ru-marketplace-mcp`), это stdio-процессы, часть площадок — скрейпинг через браузер оператора.
- **Вердикт:** в спеку как «self-hosted gateway на бэкенде» (поднять на VPS, дать приложению свой remote-эндпоинт) — но это скрейпинг-зоопарк, хрупко и юридически серая зона. Не core.

### 4.2. DaData официальный remote MCP ✅
`https://mcp.dadata.ru/mcp` (проверено initialize/tools/list/call): streamable HTTP (ответы в SSE-фреймах `event: message`), serverInfo «Dadata.ru 3.4.8», tools/list анонимно отдаёт 4 тула (clean_address, find_party, find_company_by_domain, find_company_by_email), **вызовы — 401 без API-ключа** (ключ DaData, бесплатный тариф 10 000 запросов/сут 🔶). К еде отношения не имеет; в спеку как полезная утилита (адреса доставки/компания производителя).

### 4.3. Yandex
Официальные MCP у Яндекса есть, но не ритейл: Яндекс 360 (календарь/почта/диск — yandex.ru/dev/yandex-360/mcp), Wiki/Forms MCP, Yandex Cloud MCP 🔶. Яндекс Маркет/Лавка официального публичного MCP-каталога нет ❌ (подтверждено отсутствием в выдаче/каталогах). Partner API Маркета — только для продавцов (ilyautov/yandex-market-mcp-ru — обёртка seller-API).

### 4.4. Маркетплейсы (WB/Ozon/Авито/Сбер/1С) — обзорно
- **tkbk-online/tkbk-mcp** (1⭐, push окт-2026 ✅): хостит `/mcp/avito`, `/mcp/dadata` и др., но авторизация = **ваши приватные ключи** (WB/Ozon/Avito OAuth client_credentials и т.д.). Это seller-инструменты, не каталог товаров для потребителя.
- «Russian API» (mcpmarket.com/server/russian-api) — серия из 50+ self-hosted обёрток (ЮKassa, МойСклад, СДЭК, WB, Ozon, DaData); все локальные, без публичного хостинга 🔶.
- Официальных публичных MCP у Магнита, Ленты, Купера/Сбера retail, Ozon retail, Wildberries — **не найдено** ❌. Community magnit-mcp (Delivery-MCP/magnit-mcp — «скилл» с браузерной автоматизацией; ignatyev/magnit-mcp — Chrome-агент) — не headless-серверы, в спеку не годятся ✅.
- Сберовский «Sber MCP» на mcpmarket — обёртка банковских API, 0 звёзд, к продуктам отношения не имеет 🔶.
- Агрегаторы-каталоги: glama.ai/mcp (фильтр e-commerce-and-retail), mcpmarket.com, mcp.market — при поиске «vkusvill/магнит/лента» единственный содержательный результат — сам ВкусВилл и ru-marketplace-mcp ✅.
- neuraldeep.ru/mcp/vkusvill ✅ — лендинг-зеркало ВВ-сервера от red_mad_robot (соавторы ВВ-MCP), упоминают «6 инструментов» (устаревшая цифра); публичного отдельного шлюза не обнаружено.

---

## 5. Прямые REST-фоллбэки (без MCP)

### 5.1. Неофициальный API ВкусВилла — ❌ недоступен
- `api.vkusvill.ru` — TCP-конnection timeout (не резолвится/закрыт снаружи) ✅.
- `vkusvill.ru/api/v1/...` → 404 `{"error":"Доступ закрыт"}` ✅ (ранее известный site-api закрыт; `site-api.vkusvill.ru` отдаёт 302 на ширму) ✅.
- Карточки `vkusvill.ru/goods/...` из дата-центра отдают 401/антибот ✅.
- **Вывод: официальный MCP сейчас — фактически единственный легальный стабильный программный путь к каталогу ВВ.** XML-выгрузка `vkusvill.ru/yml/...` не проверялась глубоко ❓ (yml для маркетплейсов частично известен сообществу 🔶).

### 5.2. Open Food Facts REST — ✅ основной универсальный фоллбэк
- База: `https://world.openfoodfacts.org/api/v2/product/{EAN}.json` (search тем же доменом) — проверено, работает; **`countries_tags=russia` → 38 015 товаров** ✅ (грубая оценка RU-покрытия; по факту в RU-выборке много импортного вроде Nutella, отечественные SKU покрываны неровно 🔶). Фол-бэкенд-домены (net/in.openfoodfacts.org) сегодня таймаутят ✅ — закладывать retry по нескольким зеркалам.
- Nutriments: `nutriments.energy-kcal_100g`, `proteins_100g`, `fat_100g`, `carbohydrates_100g`, `sugars_100g`, `saturated-fat_100g`, плюс nutriscore_grade — структура подтверждена ✅ на живом ответе.
- Пользовательский агент обязателен (U-Agent header), иначе throttling/503 ✅.
- `ru.openfoodfacts.org` жив (200) ✅, фронт на русском; данные те же.
- **Open Prices API** ✅: `https://prices.openfoodfacts.org/api/v1/prices?country_code=RU` — работает без ключа; **RU-записей о ценах: 359 215** (total из API). Годится как второй источник цен RU-розницы, КБЖУ там нет.
- Иные открытые RU базы питания: сколь-либо пригодной открытой государственной/коммерческой БД КБЖУ с публичным REST не найдено ❌ (ближайшее — сами OFF + таблицы Роспотребнадзора/Хаваджановой без API, использовать вручную) 🔶.

### 5.3. Рекомендуемая матрица для ТЗ
| Сценарий | Источник | Тип |
|---|---|---|
| Поиск товара + КБЖУ (ассортимент ВВ) | `mcp.vkusvill.ru/mcp` `vkusvill_products_search`(mode=full)+`product_details` | MCP streamable HTTP, анонимно |
| Скан штрихкода → КБЖУ | OFF REST `api/v2/product/{ean}` → при miss → `vkusvill_product_barcode` | REST → MCP fallback |
| Универсальный каталог не-ВВ | OFF REST (v2 search) | REST |
| Цены RU-розницы | Open Prices API | REST |
| Персонализация (история/перс.скидки) | ВВ MCP + OAuth 2.0 PKCE (scope catalog.search и др.) | MCP, отложить на v2 |
| Адреса/компании | `mcp.dadata.ru/mcp` (нужен API-ключ) | MCP |
| Не включать | OFF MCP-обёртки, vv_mcp, ru-marketplace-mcp как remote, magnit/lenta «MCP» | self-hosted/scraping |

## Источники
- https://mcp.vkusvill.ru/ ; https://mcp.vkusvill.ru/mcp (initialize/tools/list/tools/call, живые вызовы 2026-12-13) ; https://mcp001.vkusvill.ru/mcp (то же)
- https://mcp.vkusvill.ru/.well-known/oauth-protected-resource (scopes)
- Habr 981866 (первый релиз, AGENTS.md/opencode.json примеры), Habr 1094732 (OAuth-поток, PKCE, JWT 24ч, регистрация клиента) — текст статьи прочитан в браузере
- https://github.com/vkustech/vkusvill-mcp-server-manifest (roadmap релизов)
- https://github.com/Elzehorn/vv_mcp (README + src/vvmcp/server.py)
- https://api.github.com: JagjeevanAK/OpenFoodFacts-MCP, domdomegg/openfoodfacts-mcp, Vladimir-Human/ru-marketplace-mcp (234⭐), FLUF-io/fluf-mcp, tkbk-online/tkbk-mcp, MrBridgeHQ (repo отсутствует)
- https://dadata.ru/mcp → mcp.dadata.ru/mcp (initialize/tools/list/call)
- https://glama.ai/mcp/servers?attributes=category%3Aecommerce-and-retail ; https://mcpmarket.com/server/dadata, /server/russian-api, /server/sber
- https://world.openfoodfacts.org/api/v2/search?countries_tags=russia (count 38 015); https://prices.openfoodfacts.org/api/v1/prices?country_code=RU (total 359 215)
- https://vkusvill.ru/legal/usloviya-podklyucheniya-ii-agentov/ (условия ИИ-агентов)
