# Open Food Facts как food-catalog backend для myfit — research report

Дата: 2026-12-13. Все live-запросы к API делались с User-Agent `myfit-research/1.0 (contact: research@example.com)`; числа counts сняты с prod API в этот день.

---

## 1) OFF v2 REST API (состояние на декабрь 2026)

### Получение продукта по штрихкоду
- Эндпоинт: `GET https://world.openfoodfacts.org/api/v2/product/{barcode}.json` (документирован как «Get A Product By Barcode»). Для RU-локали зеркалируется на `https://ru.openfoodfacts.org` — одна и та же база, другой домен/язык интерфейса. Проверено живым запросом. [1][2]
- Ответ: `{ "status": 1, "status_verbose": "product found", "product": {...} }` или `{ "status": 0, "status_verbose": "product not found" }` (проверено на несуществующем баркоде). Рекомендация OFF: при status 0 не показывать ошибку, а предлагать добавить продукт. [2]
- `?fields=code,product_name,nutriments,...` — резать ответ; `?blame=1` — авторство полей. Официальный паттерн для мобильных. [3]
- Bulk: `code` в search принимает список через запятую: `/api/v2/search?code=A,B,C&fields=...`. [3]

### Nutriments JSON-структура (проверено на RU-продукте 4601674085292, ru.openfoodfacts.org)
Для каждого нутриента X (proteins, fat, carbohydrates, sugars, salt, saturated-fat, …) и для `energy-kcal` / `energy-kj`:
- `X_100g` — значение на 100 g/100 ml (число);
- `X_serving` — на порцию (если заполнен serving);
- `X_unit`, `X_value` — единица/введённое значение;
- голое `X` — «актуальное» значение (100g или serving в зависимости от `nutrition_data_per`).
- Поля порции: `serving_size` (текст, напр. "800g" — парсить осторожно), `serving_quantity` (число, граммы). [4]
- Энергия бывает в kJ и kcal — всегда читать `energy-kcal_100g`, при отсутствии конвертировать kJ/4.184.
- Полезно: `nutriments` может существовать без калорий; есть флаг `no_nutriments` (на упаковке нет таблицы БЖУ). Для КБЖУ-калоризатора фильтровать продукты по наличию `nutriments.energy-kcal_100g`.

### Поиск (v2)
- `GET /api/v2/search` — структурированный (фильтровый) поиск: `countries_tags_en=russia`, `brands_tags=vkusvill`, `categories_tags_en=…`, `stores_tags=…`, диет-фильтры; числовые сравнения нутриентов (`sugars_100g<8`), `sort_by=last_modified_t`. Тег-параметры принимают `|` (OR) и префикс `-` (NOT). [3][5]
- Точный barcode в search — параметр `code` (supports comma-separated list). «bars contains» — наследие v1 `/cgi/search.pl`, в v2 не нужен: для barcode всегда GET product. [3]
- Полнотекстового поиска в v2/v3 на сервере OFF НЕТ; планируется отдельный Search-a-licious (`search.openfoodfacts.org`, есть ранний API). Legacy `/cgi/search.pl` — не рекомендуется для новых интеграций. [1][3]
- Пагинация: `page` + `page_size` (дефолт 24). В ответе: `count` (всего совпадений), `page`, `page_size`, `page_count` (число продуктов **в текущей странице**, НЕ всего страниц — классическая ловушка; всего страниц = `floor((count-1)/page_size)+1`). [5]
- Живая проверка counts (prod, 2026-12-13): `countries_tags_en=russia` → **38 015**; `countries_tags_en=france` → **1 306 772**; всего база → **4 963 496**.

### Rate limits и User-Agent
- **15 req/min/IP на чтение продукта** (`GET /api/v*/product`, включая страницы сайта), **10 req/min/IP на search**. Для мобильного приложения лимиты считаются per user (IP пользователя), но кэш обязателен: «не использовать search для search-as-you-type». Превышение → HTTP 429, затем возможный IP-бан (снимают по письму). [1]
- **Custom User-Agent обязателен** на всех запросах, формат `AppName/Version (ContactEmail)`; в гайде по сканированию — развёрнутый вариант `MyApp - Android - 2.1 - https://… - scan`. Без UA детектируются как бот. [1][2]
- Глобальные (не per-IP) лимиты на инфраструктуру → возможен HTTP 503; рекомендация OFF для WRITE: очередь запросов в приложении, экспоненциальный backoff на 429/5xx, не ретраить прочие 4xx. [1]
- Если нужно выкачать больше «нескольких сотен» продуктов — официально просят брать дампы, а не API. [1]
- READ — без аутентификации (только UA). WRITE — аутентификация: сессия через login (`/cgi/session.pl`, cookie, до 10 сессий, cookie привязан к IP — плохо для мобильного) **или** логин `user_id`+`password` в теле POST/PUT (не GET; user_id — username, не email). OFF рекомендует завести глобальный аккаунт приложения и слать `app_name`, `app_version`, `app_uuid` (salted uuid пользователя для точечных банов). Будущее — Keycloak/OIDC, но legacy-логин остаётся. [1]
- Стенд для тестов: `world.openfoodfacts.net` (HTTP Basic `off:off`), отдельная БД аккаунтов. [1]

### SDK
Официальный **Kotlin Multiplatform** пакет `openfoodfacts-kotlin` (github.com/openfoodfacts/openfoodfacts-kotlin) — читает и пишет продукты, аплоад фото; есть dev-app. Альтернатива — openfoodfacts-python (не для нас). Android-приложение самого OFF переписано на Flutter, старый Kotlin-клиент объявлен deprecated — но `openfoodfacts-kotlin` — отдельная поддерживаемая библиотека. [6][7]

---

## 2) OFF v3 API: статус в 2026

Прямо из официального API-интро (Product Opener docs, декабрь 2026): [1]

| Версия | Статус |
|---|---|
| **v3** (актуальная под-версия **v3.6**) | ✅ Current — рекомендована для новых интеграций (v3.6: new tags schema `tags_sources`) |
| **v2** | ⚠️ **Deprecated** — поддерживается ради обратной совместимости; «мигрируйте на v3 для новых интеграций» |
| v1/v0 | Legacy, не рекомендуется |

Но: **v3 ещё не полный** — официальная таблица feature availability [1]:
- Read product: v2 ✅ / v3 ✅ (`/api/v3/product/{code}`, проверено в OpenAPI `api-v3.yaml`);
- Write product: v2 ✅ / v3 ✅ (`POST/PATCH /api/v3/product/{code}` — «Create or Update Product»);
- **Structured search: только v2** (`/api/v2/search`); `/api/v3/search` не реализован;
- Image upload: v2 (`/cgi/product_image_upload.pl`) и v3.3+ (`POST /api/v3/product/{code}/images`);
- Attribute groups / taxonomy suggestions: есть в обоих (v3-пути предпочтительны).

Отдельного домена `api.openfoodfacts.org` **нет** — OpenAPI v3 указывает тот же `world.openfoodfacts.org` (+staging `world.openfoodfacts.net`). «Pomme d'API» — внутренний проект переписывания API, не отдельный хост. [1][8][9]

**Вывод для myfit:** v2-эндпоинты живы и дефакто стандарт (весь экосистемный софт на них); deprecation-баннер = сигнал, но search в v3 нет вообще, поэтому практический план: **читать/isać по v2, write делать через v3 (`/api/v3/product/{code}` + v3.3 images), либо всё через v2, если нужен один путь**. Слой-обёртка `OFFRepository` в Kotlin изолирует миграцию.

---

## 3) Покрытие российских продуктов

Live counts prod API (2026-12-13): [10]
- `countries_tags_en=russia`: **38 015** продуктов (против 1 306 772 у Франции, ~4.96 млн всего) → РФ ≈ 0.8% базы, в ~34 раза меньше Франции.
- `brands_tags=vkusvill`: **71**; `stores_tags=vkusvill`: **4**. У ВкусВилл ~6–8 тыс. SKU → **покрытие <1–2%**, использовать ВкусВилл-API/MCP как основной источник для этого ритейлера — решение в ТЗ верное.
- Качество внутри RU-подвыборки хуже среднего: значительная часть заведена пользователями без таблицы КБЖУ (штрихкод есть, калорий нет) — это независимые сторонние обзоры подтверждают («у многих местных товаров нет КБЖУ, данные вносят пользователи»). [11]
- Фильтр «RU且有 nutrition» при загрузке дампа: `countries_tags_en ∋ russia` + `nutriments.energy-kcal_100g != null` — типично выживает порядка половины (оценка по completeness; точно считать на дампе).

### Создание продукта с телефона (вклад в OFF)
- **Да, можно.** `POST /cgi/product_jqm2.pl` (v2 «Add or Edit A Product»): если баркода нет — **создаёт новый продукт** (буквально в спецификации: «If the barcode exists then you will be editing the existing product, however if it doesn't you will be creating a new product»). Требует `user_id`+`password` в POST-теле + `code`. Поля питания: `nutrition_data_per=100g|serving`, `serving_size`, `nutriment_energy=…&nutriment_energy_unit=kcal`, `nutriment_proteins=…` и т.д. Возвращает `{"status":1,"status_verbose":"fields saved"}`. В v3 — `POST /api/v3/product/{code}` (Create or Update Product). [2][3][9]
- **Фото**: `POST /cgi/product_image_upload.pl` c multipart-полями `imagefield=front|ingredients|nutrition|packaging[_lang]` и `imgupload_<field>=<binary>`; минимум 640×160 px; лицензия фото обязательна CC-BY-SA (только свои/пользовательские с согласием). В v3.3+ структурированный `POST /api/v3/product/{code}/images` + селекция изображений. «Оффлайн-аплоад» как фичи сервера нет — но это обычный клиентский queue: хранить JPEG в Room/файлах, слать при появлении сети с retry (официальная рекомендация OFF — именно очередь WRITE + экспоненциальный backoff). [3][12][1]
- Robotoff (AI OFF) по фото достроит данные сам; если юзер сразу вводит КБЖУ+категорию — сервер посчитает Nutri-Score. [1]

### Юридический нюанс (ODbL)
База под ODbL, содержимое DbCL, фото CC-BY-SA. Ключевое из официального кэшированного туториала: **не смешивать OFF-данные с собственной закрытой базой** — производная база обязана возвращаться в OFF (share-alike). Для myfit: user-created продукты хранить отдельной таблицей-«надстройкой» (user cache поверх OFF), правки OFF-продуктов пушить обратно WRITE-API; оффлайн-кэш OFF-дампа — с атрибуцией ODbL в about-экране. Заполнение пустых КБЖУ у существующего OFF-продукта — тоже возврат в OFF. [13][1][14]

---

## 4) Open Prices API

- Это **про цены, не про питание** — подтверждено живым запросом: `GET https://prices.openfoodfacts.org/api/v1/prices?page=1&size=1` возвращает price-объекты: `price`, `price_is_discounted`, currency, дата, ссылка на `product` (код, бренд — только дедупликационные поля OFF, без nutriments), `location` (OSM-ид точки), `proof` (фото ценника/чека как подтверждение). Документация: `https://prices.openfoodfacts.org/api/docs` (Swagger; корень `/api/v1/status` = `{"status":"running"}`). [15][16]
- Польза для myfit: косвенная — цены для «сколько стоит съеденное», или как сигнал свежести/распространённости баркода. RU-покрытие минимальное (проект EU-centric). В pipeline поиска продуктов не нужен.

---

## 5) Оффлайн-стратегия

### Дампы (проверено HEAD-запросами 2026-12-13, свежая генерация)
| Файл | Размер | Комментарий |
|---|---|---|
| `https://static.openfoodfacts.org/data/openfoodfacts-products.jsonl.gz` | **14 082 127 282 B ≈ 13.1 GiB** (~43 GiB распакованный) | вся база, nightly (Last-Modified 13.12.2026) [17][18] |
| `https://ru.openfoodfacts.org/data/en.openfoodfacts.org.products.csv.gz` | **1 566 842 284 B ≈ 1.5 GiB** (~9 GiB CSV) | tab-delimited CSV, все продукты, ~все поля [19] |
| HF `openfoodfacts/product-database` → `food.parquet` | **7 852 360 917 B ≈ 7.3 GiB** | daily Parquet (openfoodfacts-exports), col-parquet удобнее для извлечения подмножеств [20] |
| `openfoodfacts-ai-format.jsonl.gz`, `data/ssr/*`, country extracts по прямым URL | 404 | публичных «pre-sliced RU» дампов по стабильным URL нет; настраиваемый экспорт — через advanced search `/cgi/search.pl` (CSV, но не API-лимиты? — это веб-форма, не для продакшена) [19] |

Официальная политика: >нескольких сотен продуктов — дампы; локальные инстансы Product Opener для тяжёлых случаев; realtime-стрима изменений нет (обещают исследовать). Кэшировать можно, ODbL share-alike обязателен. [1][13]

### Рекомендация для myfit (minSdk 31)
1. **Не паковать дамп в APK.** Даже RU-slim (38k продуктов × ~0.5–1 KB JSON ≈ 20–40 MB raw, ~5–8 MB gz) — раздувание APK + устаревание из коробки + ODbL-атрибуцию сложнее. Play позволяет ~200 MB, но смысла нет.
2. **First-launch / on-demand download**: на своём CDN (или GitHub Releases/CDN) генерировать раз в месяц из `food.parquet` срез «RU-only + есть energy-kcal_100g + slim-поля» → Room bulk-import (одна транзакция/Flow; 38k строк Room импортирует за секунды). Фолбэк — качать 1.5 GiB CSV на сервере-агрегаторе, не на телефоне.
3. **Runtime-иерархия** (как в ТЗ): Room user-cache (ручной ввод + импортированные/редактированные) → локальный RU-дамп → OFF API GET product по баркоду (с disk cache кэш-слоя) → ВкусВилл MCP → manual + optional OFF create. Лимит OFF 15 read/min делает локальный кэш обязательным, а не опциональным. [1]
4. Кэш ответов API: Room таблица `off_cache(code, json, fetched_at)` с TTL (например 30 дней, `last_modified_t` из дампа как инвалидация).
5. WRITE-queue в Room (create/edit продукта, фото) с retry/backoff — ровно как советует OFF. [1]

---

## 6) Штрихкоды: EAN/UPC + «Честный знак»

### Нормализация OFF (официальная) [21]
- Типы: EAN-13/GTIN-13; EAN-8 (сжатый вариант EAN-13 с 5 ведущими нулями); UPC-A/12 (ведущий 0 → EAN-13); UPC-E/7; EAN-14 (кейсы).
- Правило OFF: ≤7 цифр (после снятия ведущих нулей) → паддинг до **8**; 9–12 цифр → паддинг до **13**. Так нормализованы `code` в БД/дампах. **API нормализует сам** на read и write (`034000470693` найдёт `0034000470693`). Официальный совет из barcode-скан-туториала: **не нормализовать самой приложением — слать как отсканировано**; контрольную цифру валидировать (алгоритм есть в SDK), но мирятся с кривыми баркодами производителей. Хранить в Room нормализованный вид (как OFF), иначе cache-key разъедется с ответом API. [21][2]
- OFF также раздаёт внутренние коды с префикса `200` для продуктов без баркода (wiki API/Read/Product). [22]

### «Честный знак» (спецификация для ТЗ)
- Маркировка ЧЗ — это **GS1 DataMatrix**, не QR и не EAN; линейные сканеры его не читают, нужен 2D (ZXing/ML Kit читают DataMatrix штатно — на Android minSdk 31 ML Kit `BARCODE_FORMAT = DATA_MATRIX` доступен). [23][24]
- Внутри кода — структурированные GS1 AI: `(01)` GTIN (14 цифр; для розницы = EAN-13 с ведущим 0), `(21)` уникальный серийный номер, `(17)` годен до, `(11)` дата выработки, плюс `(91)` ключ проверки и `(92)` криптохвост (подпись). Т.е. **штрихкод-идентификатор продукта внутри DataMatrix = тот же GTIN, что и EAN-13 на упаковке**. [24][25]
- Поведение приложения: после декода DataMatrix распарсить TLV по FNC1/AI, вынуть AI(01), отбросить ведущий 0 → получить EAN-13 → тот же путь поиска (cache → RU-дамп → OFF → ВкусВилл). AI(17)/(11) можно использовать для «срок годности»-подсказок. Не слать весь DataMatrix в OFF (там нет такого ключа, и серийный номер уникален на единицу товара — это не идентичность продукта). Если AI-парсинг не удался — фолбэк manual entry (официальный escape hatch OFF-гайда). [2][24]
- Сканировать оба: EAN-13/EAN-8/UPC-A + DataMatrix (ML Kit formats list: `EAN_13, EAN_8, UPC_A, DATA_MATRIX`).

---

## 7) Альтернативные RU-датасеты — verdict

| Датасет | Что это | Лицензия/цена | Вердикт для myfit |
|---|---|---|---|
| **ХЭППИ-фуд (happy-food.ru)** | бывший популярный счётчик калорий + БД | сайт/сервис закрыт; домен теперь у сервиса доставки готового питания (happyfood.tb.ru) — открытой БД нет | ❌ мертво |
| **Роскачество** | результаты веерных исследований, декларации производителей внутри карточек | нет публичного API/дампа; парсинг — серый | ❌ как источник БЖУ по баркоду непригодно |
| **Справочники химсостава (Барзанова/Скуиченко, «Химический состав пищевых продуктов», ion.ru-зеркала; Роспотребнадзор таблицы)** | классические таблицы на 100 г для сырьевых продуктов | фактически public reference, но не машиночитаемо легально/нет баркодов | ⚠️ годится только как словарь «базовые продукты без бренда» для ручного ввода, с ручной вбивкой |
| **calorizator.ru** | большая народная таблица калорийности готовой продукции | нет открытой лицензии; парсинг — ToS-риск | ❌ |
| **FoodBase (food-bd.com)** | коммерческая БД РФ/РБ: 32k+ баркодов, 75k+ продуктов/блюд, JSON API по штрихкоду и названию | проприетарная, от 2 990 ₽/мес; сама использует OFF как fallback и помечает `source:"openfoodfacts"` с ODbL | ⚠️ лучший покрыватель RU-брендов; кандидат на paid-фолбэк после OFF, если упрёмся в пробелы. Не «открытый» |
| **USDA FoodData Central** | отличная открытая БД | Open | ❌ прикладной смысл для US-штрихкодов, РФ-покрытие ~0 |
| **Open Prices** | цены | ODbL | ⚠️ не питание; см. §4 |
| **Собственная user-база + contrib-queue в OFF** | user-created продукты в Room, пуш в OFF WRITE | ODbL share-alike | ✅ основной компенсатор дыр РФ-покрытия (уже в ТЗ) |

Открытых, легальных, barcode-keyed RU-датасетов с открытой лицензией **нет**; рынок занят проприетарной FoodBase. Стратегия ТЗ (OFF + ВкусВилл + ручная база юзера с возвратом в OFF) — оптимальная из открытых; FoodBase оставить как опциональный платный слой. [11][26][27][28][29]

---

## Источники
1. OFF API Introduction (Product Opener docs, live 2026-12-13) — https://openfoodfacts.github.io/openfoodfacts-server/api/ (v2/v3 статус-таблица, rate limits 15/10 req/min, User-Agent, auth, staging off:off, write queue guidance)
2. Tutorial: Using the OFF API — https://openfoodfacts.github.io/openfoodfacts-server/api/tutorial-off-api/ (GET product by barcode, status 0/1, POST product_jqm2.pl)
3. API CheatSheet (GitHub openfoodfacts-server docs/api/ref-cheatsheet.md) — fields=, blame, bulk code=, add_ prefix, nutriment_* write params, search v2 note, suggest.pl, taxonomy
4. Живой запрос `ru.openfoodfacts.org/api/v2/product/4601674085292.json` (nutriments _100g/_serving/_unit/_value, serving_size, serving_quantity, product_name_ru)
5. OpenAPI v2 spec (docs/api/ref/api.yaml): /api/v2/search pagination (count/page/page_size/page_count warning), tag params, nutrition comparisons
6. openfoodfacts-kotlin (official Kotlin MPP package) — https://github.com/openfoodfacts/openfoodfacts-kotlin
7. world.openfoodfacts.org/data — mobile apps note (deprecated Kotlin/Swift clients, Flutter)
8. API feature availability table v2 vs v3 — v3.6 latest; /api/v3/search not implemented
9. OpenAPI v3 spec (docs/api/ref/api-v3.yaml): /api/v3/product/{code} GET/POST/PATCH, /api/v3/product/{code}/images (upload/delete v3.3+), servers = world.openfoodfacts.org (нет api.openfoodfacts.org)
10. Живые counts v2 search (prod, 2026-12-13): russia 38 015 / france 1 306 772 / total 4 963 496; brands_tags=vkusvill 71; stores_tags=vkusvill 4
11. food-bd.com/stati/alternativa-open-food-facts — независимый разбор слабых мест OFF по РФ/РБ (пустые КБЖУ, нет меню)
12. Tutorial: Uploading photos — https://openfoodfacts.github.io/openfoodfacts-server/api/tutorial-uploading-photo-to-a-product/ (imagefield/imgupload_ fields, 640×160 min, CC-BY-SA)
13. Tutorial: Local caching of OFF data — ODbL share-alike, «do not mix OFF data with external product data», write-through back to OFF
14. world.openfoodfacts.org/data + ru.openfoodfacts.org/data — ODbL/DbCL/CC-BY-SA, XML API unsupported
15. OFF docs «Product prices» — Open Prices = цены, FAQ + API docs link
16. Живые запросы prices.openfoodfacts.org/api/v1/status и /api/v1/prices (schema price/product/location/proof; без nutriments)
17. HEAD https://static.openfoodfacts.org/data/openfoodfacts-products.jsonl.gz → 14 082 127 282 B, Last-Modified 2026-12-13
18. OFF blog DuckDB post — JSONL ~7GB gz / 43GB decompressed, 3M+ продуктов
19. HEAD https://ru.openfoodfacts.org/data/en.openfoodfacts.org.products.csv.gz → 1 566 842 284 B (data page: CSV gz ~0.9–1.5 GB / ~9 GB uncompressed)
20. HF API tree openfoodfacts/product-database — food.parquet 7 852 360 917 B (daily parquet export)
21. Reference: Barcode Normalization — https://openfoodfacts.github.io/openfoodfacts-server/api/ref-barcode-normalization/ (правила 8/13, авто-нормализация API)
22. wiki API/Read/Product — коды с префикса 200 (антискрап-страница, по сниппету поиска)
23. getmark.ru — ЧЗ использует GS1 DataMatrix, линейные сканеры не читают
24. markirovka.ru / честзнак-гайды — структура кода: (01) код товара, (21) серия, (91)/(92) криптохвост, (17) годен
25. ML Kit barcode formats (документация Google) — DATA_MATRIX supported on Android
26. happyfood.tb.ru — ХЭППИ-фуд домен занят доставкой, БД нет
27. calorizator.ru/product — есть база, лицензии нет
28. food-bd.com/dokumentaciya-api + /oferta — FoodBase API, source=openfoodfacts пометки, ODbL-пометки
29. web.ion.ru FD_tree_grid — справочник химсостава (не машиночитаемая лицензия)
