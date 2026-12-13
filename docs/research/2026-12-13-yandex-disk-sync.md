# Синхронизация MyFit с Yandex.Disk через OAuth публичного клиента (без секрета, без сервера)

Дата: 2026-12-13. Статус: исследование (только чтение). Все факты — из официальной
документации Яндекса (URL в §2 и в сносках); ничего не додумано. Личный опыт
референс-архитектуры PersonalNotes не использован (там свой E2EE-сервер, Disk/OAuth нет).

Замороженные решения владельца, от которых идем: без серверной прослойки, без
client_secret (публичный клиент), без дополнительного пароля и шифрования — на Диске
лежат обычные JSON-бэкапы, какие уже умеет экспортировать приложение
(`BackupExportImport.exportJson`, `core/data/src/main/kotlin/ru/myfit/data/BackupExportImport.kt`,
формат `{"format":"myfit-backup","version":1,"exported_at":…,"profiles":[…]}`, имя файла
`myfit-backup-ГГГГ-ММ-ДД.json` — `feature/settings/.../BackupScreen.kt:33`).

---

## §1. Вердикт-схема: рабочий flow шаг за шагом

Яндекс OAuth официально поддерживает authorization code flow с PKCE (RFC 7636) и
прямо пишет: *«Если для защиты данных применяется расширение PKCE и в запросе
передается параметр `code_verifier`, то секретный ключ передавать не требуется»*
(https://yandex.ru/dev/id/doc/ru/codes/code-url.md, раздел «Обмен кода…»). Это и есть
законный режим «публичного клиента без секрета».

Шаги:

0. Одноразово: зарегистрировать приложение на https://oauth.yandex.ru/
   тип «Для авторизации пользователей» (иначе redirect_uri неизменяем и
   зафиксирован verification_code — см. §7 R2), платформа Веб-сервисы +
   Redirect URI `myfit://oauth`, доступы `cloud_api:disk.*` (одна группа —
   в лимит типа пролезает). Получаем `client_id`. Секрет не используем.
   Fallback при отказе живого теста — тип «Для доступа к API» + ручной ввод
   verification_code (хуже UX).
1. Приложение генерирует:
   - `code_verifier` — случайная строка (RFC 7636, 43–128 символов), хранится в памяти до обмена;
   - `code_challenge = BASE64URL(SHA-256(code_verifier))`, `code_challenge_method=S256`;
   - `state` — случайная строка (защита от подмены ответа, до 1024 символов);
   - `device_id` — стабильный UUID устройства (6–50 ASCII-символов) + `device_name`
     (имя устройства, до 100 символов) — токен привяжется к устройству, лимит 30
     токенов на пару «приложение+пользователь», старейший вытесняется.
2. Открываем системный браузер (Custom Tabs / ACTION_VIEW):
   ```
   https://oauth.yandex.ru/authorize?response_type=code
     &client_id=<client_id>
     &redirect_uri=myfit://oauth               (должен совпадать с зарегистрированным)
     &state=<state>
     &code_challenge=<code_challenge>
     &code_challenge_method=S256
     &device_id=<uuid>&device_name=<имя устройства>
   ```
3. Пользователь входит и жмет «Разрешить». Яндекс редиректит на
   `myfit://oauth?code=<код>&state=<state>`. **Код живет 10 минут.** Ошибка приходит
   тем же редиректом (`error=unauthorized_client` — приложение на модерации/заблокировано).
4. Возврат в приложение через intent-filter на схему (см. §5), сверка `state`.
5. POST-обмен (тело urlencode, HTTPS):
   ```
   POST https://oauth.yandex.ru/token
   grant_type=authorization_code
   &code=<код>
   &client_id=<client_id>
   &code_verifier=<code_verifier>
   ```
   Ответ 200: `{access_token, refresh_token, token_type:"bearer", expires_in (сек), scope?}`.
6. Все запросы к Диску — заголовок `Authorization: OAuth <access_token>`
   (формат заголовка задан документацией Disk API, тип `OAuth`, не `Bearer` —
   https://yandex.ru/dev/yandex-360/disk/rest/ru/concepts/quickstart.md).
7. Продление: `POST https://oauth.yandex.ru/token` с
   `grant_type=refresh_token&refresh_token=…&client_id=…`. Возвращается новая пара
   `access_token` + `refresh_token` **обе со одинаковым сроком жизни**; «рекомендуем
   обновлять долгоживущие токены раз в три месяца»
   (https://yandex.ru/dev/id/doc/ru/tokens/refresh-client.md). Ротация: всегда
   сохранять НОВЫЙ refresh_token, старый аннулируется выдачей.
8. Срок жизни: для «продлеваемого» токена — несколько месяцев, продлевается при каждой
   авторизации; при регистрации показывается как «не менее, чем 1 год». Ограниченные
   права дают токен с фиксированным TTL (берется минимальный из выбранных прав)
   (https://yandex.ru/dev/id/doc/ru/concepts/ya-oauth-intro.md#ttl). Практически:
   refresh-цикл раз в ~3 месяца держит сессию бессрочно.
9. Отзыв: пользователь — на https://id.yandex.ru/personal/data-access (refresh
   отзывается автоматически), сменой пароля, «Выйти везде», включением/выключением 2FA;
   приложение — `POST https://oauth.yandex.ru/revoke_token` с `access_token` +
   `client_id` (+secret, см. риск R4) (https://yandex.ru/dev/id/doc/ru/tokens/token-invalidate.md).

**Device code flow** (https://yandex.ru/dev/id/doc/ru/codes/screen-code-oauth.md):
`POST https://oauth.yandex.ru/device/code` → пара `device_code`/`user_code`, пользователь
вводит `user_code` на https://oauth.yandex.ru/device на другом устройстве, приложение
поллитит токен-эндпоинт. **Неприменим**: он для устройств без браузера/ввода (Smart TV);
на Android у нас есть браузер, код в URL надёжнее и без поллинга. Есть и третий,
«ручной» вариант — вывод кода на странице https://oauth.yandex.ru/verification_code
(для консольных приложений) — годится только как аварийный fallback отладки.

---

## §2. Эндпоинты — сводная таблица

### Яндекс OAuth (первоисточник: https://yandex.ru/dev/id/doc/ru/)

| Что | Метод/URL | Ключевые параметры | Первоисточник |
|---|---|---|---|
| Авторизация | GET `https://oauth.yandex.ru/authorize` | `response_type=code`, `client_id`, `redirect_uri`, `state`, `code_challenge`, `code_challenge_method=S256`, `device_id`, `device_name`, `scope`, `force_confirm=yes` | codes/code-url.md |
| Обмен кода | POST `https://oauth.yandex.ru/token` | `grant_type=authorization_code`, `code`, `client_id`, `code_verifier` (secret не нужен при PKCE) | codes/code-url.md |
| Продление | POST `https://oauth.yandex.ru/token` | `grant_type=refresh_token`, `refresh_token`, `client_id` | tokens/refresh-client.md |
| Отзыв | POST `https://oauth.yandex.ru/revoke_token` | `access_token`, `client_id` (+`client_secret`/Basic) | tokens/token-invalidate.md |
| Device flow | POST `https://oauth.yandex.ru/device/code`, страница `https://oauth.yandex.ru/device` | `client_id`, `device_id`, `device_name` | codes/screen-code-oauth.md |
| Допустимые scope клиента | GET `https://oauth.yandex.ru/client/<client_id>/info` | — | codes/code-url.md |

Правила redirect (register-auth.md, codes/code-url.md): адрес обязан быть в списке
**Redirect URI** настроек приложения; совпадать должны схема, хост, порт (если есть)
и путь; query/fragment могут отличаться; при неточном совпадении параметр
`redirect_uri` молча игнорируется (берется первый из настроек). Про «мобильное
приложение»: на шаге «Платформы» выбирается **Android-приложение** и указываются
`package name` (= `applicationId`), Google Play URL и SHA256-отпечатки подписи;
для Android Яндекс рекомендует свой LoginSDK (mobileauthsdk/android/3.1.3).

### Yandex.Disk REST API v1 (первоисточник: https://yandex.ru/dev/yandex-360/disk/rest/ru/, хост `cloud-api.yandex.net`)

Заголовки: `Authorization: OAuth <token>`; JSON-only (`Accept`/`Content-Type: application/json`).
Пути: `disk:/...` или `/...`; своя папка — `app:/`.

| Операция | Метод/URL | Параметры | Ответ | Первоисточник |
|---|---|---|---|---|
| Листинг папки | GET `/v1/disk/resources?path=app%3A%2FMyFit` | `path` (URL-кодировать), `fields`, пагинация `_embedded.items` | 200, JSON-объект папки со `_embedded.items[]` (`name`, `path`, `type`, `size`, `md5`, `modified`) | concepts/app-folders.md, reference/response-objects.md |
| Мета ресурса | GET `/v1/disk/resources?path=…` | `path` | 200 JSON | reference/meta.md |
| Создать папку | PUT `/v1/disk/resources?path=%2FMyFit` | `path` | 201 + Link; **идемпотентность повторного PUT на существующую папку в доке не описана** — проверить живым вызовом (коды ошибок: 400/401/403/404/406/413/423/429/503/507, 409 нет) | reference/create-folder.md |
| Запросить upload-URL | GET `/v1/disk/resources/upload?path=…&overwrite=true` | `path`, `overwrite=true` (иначе перезапись отменяется) | 200 `{href:"https://…uploader…", method:"PUT"}`; **href живет 30 минут** | reference/upload.md |
| Загрузка файла | PUT `<href>` из предыдущего ответа | тело = сырые байты, **одной операцией**; токен не нужен; имя файла ≤255 симв., путь ≤32760 | 201 (или 201 + operation, если асинхронно) | reference/upload.md |
| Скачивание | GET `/v1/disk/resources/download?path=…` затем GET `<href>` | `path` | 200 `{href}` (срок ограничен), затем GET по href **с тем же OAuth-токеном** | reference/content.md |
| Удаление | DELETE `/v1/disk/resources?path=…` | `path`, `force_async`, `purge` (мимо корзины) | 204 или 202 + ссылка на операцию | reference/delete.md |
| Статус операции | GET `/v1/disk/operations?id=…` | — | `processing`/`success`/`failed` | reference/operations.md |
| Копирование/перемещение | POST `/v1/disk/resources/copy`, `/move` | `from`,`path`,`overwrite` | 201/202+operation | reference/copy.md, move.md |
| Свободное место | GET `/v1/disk` | — | JSON `total_space`/`used` | reference/capacity.md |
| Сохранить файл из интернета | POST `/v1/disk/resources/upload?url=…&path=…` | — | 202 + operation | reference/upload-ext.md |

Про формулировку задания «PUT /rest?device_id=&with=crawler»: это **легаси-Web-API
Диска 2012–2014 годов, в актуальной документации отсутствует** (в llms-индексе
disk-api такого эндпоинта нет; `device_id` относится только к OAuth-токенам Яндекс ID).
Актуальный эквивалент — `PUT /v1/disk/resources?path=` (строка таблицы выше).
Точно так же «SpecialAppFolder/`/Applications/MyFit`» в новых терминах — это
**папка приложения**: при первом запросе с правом `cloud_api:disk.app_folder` Яндекс
сам создает `disk:/Приложения/<Название приложения>` (для англоязычной учетки — `Apps`;
при коллизии имени добавляется `_client_id`) и доступ к ней через `app:/` —
concepts/app-folders.md. Корень `disk:/MyFit` доступен только с полным
`cloud_api:disk.write`+`disk.read`. Разрешена папка приложения **без верификации**
приложения — верификация (Госуслуги) влияет только на предупреждение пользователю и
лимит >5 приложений, а не на права Disk (confirm-account.md).

Лимиты/частота: числовых rate-limit в доке нет; документированы `429 Too Many Requests`
(«слишком много запросов») и `423` (техработы) на всех ресурсных методах
(create-folder.md и др.) → ретраи с экспоненциальным backoff, одинаково для 429/503.
Ограничение на размер одного PUT-файла в доке не названо числом; есть код `413`
(«файл слишком большой») и `403/507` (нет места). Для JSON-бэкапа MyFit (десятки МБ
в худшем случае) это не ограничение; multipart-дозагрузки в публичном API нет — один
файл = один PUT (upload.md). Чанков при таком раскладе не нужно; при гипотетическом
огромном файле путь один — несколько файлов сегментов + сборка на клиенте.

CORS нерелевантен — клиент нативный (HttpURLConnection), не браузер.

---

## §3. Интеграция в модули MyFit

HTTP-стек: **OkHttp/Retrofit в проекте нет и не будет** (в `gradle/libs.versions.toml`
нет ни okhttp, ни retrofit, ни ktor; файл заморожен ТЗ §11.1 и менять его нельзя).
Приложение ходит в сеть исключительно через `HttpURLConnection`:
`core/inference/.../HttpTransport.kt` («единственная точка сетевых вызовов inference»),
`core/mcp/.../McpClient.kt` (connect 10 s / read 60 s), `core/catalog/.../OffHttp.kt`
(GET с обязательным User-Agent). Синхрон-слой следует тому же паттерну.

Новый модуль `:core:sync` (include в settings.gradle.kts — на этапе имплементации),
внешних зависимостей не требует; ориентироваться на структуру `:core:mcp` (интерфейс
транспорта + прод-реализация + host-тесты с фейком). Классы:

- `SyncHttpTransport` — интерфейс `request(method, url, headers, bodyStream): (status, headers, bodyStream)`;
  прод `HttpURLConnection` (PUT с `setFixedLengthStreamingMode` для файла бэкапа;
  таймауты как в McpClient); host-тесты подставляют fake (см. §8).
- `YandexDiskClient(transport, tokenProvider)` — typed-обертка §2: `listAppFolder()`,
  `upload(path, bytes, overwrite)`, `download(path)`, `delete(path)`, `ensureFolder()`,
  `waitForOperation(href)` (поллинг `operations` до `success|failed`).
- `YandexOAuthClient(transport)` — `buildAuthorizeUrl(verifier,state)`, `exchangeCode(code, verifier)`,
  `refresh(refreshToken)`, `revoke()`; PKCE: `CodeVerifier.generate()` / SHA-256 из
  `java.security.MessageDigest` (без новых зависимостей).
- `TokenRepository` — хранение токенов (§4), `device_id` persistence.
- `DiskSyncManager` — оркестрация: экспорт `BackupExportImport.exportJson(gateway)` →
  upload в `app:/myfit-backup-<дата>.json` + `app:/latest.json`; импорт: download
  `latest.json` → `BackupExportImport.import()` (он идемпотентен, INSERT OR REPLACE
  по PK); конфликтная политика §6. Фоновый прогон — WorkManager (уже в libs).
- Сборка запросов к токен-эндпоинту — form-urlencoded вручную (как везде в проекте),
  JSON — org.json (алиас `json` в libs).

Подключение: `AppContainer` (app) собирает синх-графику по примеру
`BackupExportImport`/`LlmEndpointRepository`; слой UI — `feature/settings`
(чистые композаблы, работа с URI/сетью — в :app или :core:sync, по текущему разделению).

---

## §4. Хранение токенов

В проекте уже есть штатный механизм для секретов: `SecretCipher`
(`core/data/src/main/kotlin/ru/myfit/data/SecretCipher.kt`) — AES/GCM, ключ в Android
Keystore, шифротекст с префиксом `enc:v1:`; поверх — интерфейс `SecretStore`
(`core/inference/SecretStore.kt`, контракт ТЗ §10: null при сбое Keystore = не
перезаписывать). Тот же путь, что для LLM API-ключей и MCP-токенов: **plaintext в
памяти per-request, в хранилище только `enc:v1:<base64>`**.

Решение: `access_token` и `refresh_token` класть в то же настроечное хранилище, через
которое работают `LlmEndpointRepository`/`McpRepository` (шифр SecretCipher), отдельными
ключами `yd_access_cipher`, `yd_refresh_cipher`, плюс нешифрованные мета (`expires_at`,
`device_id`, `device_name`). Отдельный EncryptedSharedPreferences/androidx-security-crypto
НЕ нужен: он не в libs и тянул бы вторую систему ключей поверх существующей Keystore-схемы;
ТЗ §10 уже заморозил SecretCipher как канон для секретов.
Документация Яндекса это же требует прямым текстом: токен «должен быть доступен только
вашему приложению, не сохраняйте его в браузере или открытых конфигурационных файлах»
(codes/code-url.md).

`device_id` — UUID, сгенерировать один раз, сохранить в те же настройки (не Android
SSAID: он меняется при reset и «не печатаемый ASCII» не является, но UUID проще и
соответствует требованию «не короче 6, не длиннее 50 ASCII»).

---

## §5. UI: кнопка «Войти в Yandex.Disk»

Место — «Настройки → Данные» рядом с BackupScreen
(`feature/settings/.../SettingsScreen.kt:183` уже ведет на backup-оверлей).

Механика возврата без лишней библиотеки (androidx.browser в libs нет; Custom Tabs
можно добавить через Chrome intent без нового артефакта либо просто `ACTION_VIEW`):

1. `ChromeCustomTabs`/`Intent(ACTION_VIEW, authorizeUrl)` — открываем браузер.
2. В `app/src/main/AndroidManifest.xml` activity с `intent-filter`:
   `android:scheme="myfit"`, `android:host="oauth"`, category BROWSABLE.
   Возврат: `onNewIntent` → достать `code`, `state` из `intent.data`.
3. Сверить `state`, вызвать `exchangeCode`, положить токены, показать статус
   «Подключено: <имя пользователя>» (опционально GET `https://login.yandex.ru/info` —
   user-information.md).
4. Кнопка «Выйти» = `revoke_token` (если пройдет без секрета, иначе просто локальное
   удаление токенов) + плашка со ссылкой на id.yandex.ru/personal/data-access.
5. Экран синхронизации: дата/время последней выгрузки, кнопки «Выгрузить»,
   «Загрузить и применить» (с подтверждением), статус-ошибка 429/401 (401 → разовый
   refresh и повтор, затем — «требуется повторный вход»).

Разрешения в реестре приложения (права OAuth): `cloud_api:disk.app_folder`
(+`cloud_api:disk.info` для плашки о свободном месте). Если владелец решит хранить в
корне `/MyFit` вместо `app:/` — вместо app_folder нужны `cloud_api:disk.read`+`cloud_api:disk.write`.
Название доступа вводится в выпадающем списке регистрации (quickstart.md#oauth).

---

## §6. Конфликт-политика и layout папок

Layout (рекомендация — папка приложения, `app:/`):

```
app:/                                  (= disk:/Приложения/<Название>/)
  latest.json                          — последний экспорт (всегда перезаписывается)
  history/myfit-backup-YYYY-MM-DD.json — суточные снапшоты (опционально, ротация N=7)
  sync.json                            — маркер: {"device":"…","exported_at":…,"sha256":"…"}
```

`latest.json` отдельным именем снимает проблему «одноименная загрузка = гонка»:
upload идемпотентен по имени при `overwrite=true`. `sync.json` не обязателен, если
устроить сравнение по `exported_at` внутри файла (он есть в формате).

Политика (минимум, адекватный офлайн-first приложению без слияния построчно):

- Разрешен конфликт «оба изменили офлайн» только на уровне файла целиком:
  при выгрузке сравниваем `modified`/`content` `latest.json` с тем снимком
  (`snapshotCanonical` + sha), на котором делалась прошлая выгрузка.
- Расхождение → пользователю выбор (диалог, без авто-мерджа):
  1) «Выгрузить мое» (overwrite=true), 2) «Взять с Диска» (download+import, импорт
  идемпотентен и делает last-write-wins по PK), 3) «Отмена».
- Импорт с Диска никогда не удаляет локальные строки, которых нет в файле
  (INSERT OR REPLACE по PK, см. BackupExportImport.kt) — «последний импорт канон» по ТЗ §5.5-5.
- Бэкап на Диск НЕ заменяет ручной экспорт и не шифруется (решение владельца; на
  Диске данные видны пользователю и Яндексу — зафиксировано в §7 как принятое).
- Ротация history: перед выгрузкой удалять `history/*` старше N дней (DELETE, §2).

---

## §7. Риски и открытые вопросы

| # | Риск/вопрос | Статус по доке | Митигция |
|---|---|---|---|
| R1 | **OAuth-клиент обязателен.** Без регистрации приложения на oauth.yandex.ru авторизация невозможна вообще (`unauthorized_client`, пока приложение не прошло модерацию). | register-client.md | Зарегистрировать заранее; для типа «Для доступа к API» токен для своих тестов получается без кода — отладочным токеном (tokens/debug-token.md) и страницу `oauth.yandex.ru/authorize?response_type=token`. |
| R2 | **Развилка типа приложения.** Официальная связка «Disk + свой клиент» в quickstart.md советует тип «Для доступа к API», НО у такого типа **redirect_uri неизменяем** и зафиксирован `https://oauth.yandex.ru/verification_code` (register-api.md) — код показывается на странице, ручной ввод. Для «войти в браузере и вернуться в приложение» нужен тип «Для авторизации пользователей» (register-auth.md) с платформой Веб-сервисы (Redirect URI) + Android-платформа; лимит такого типа — 3 группы разрешений, `cloud_api` — одна группа, пролезает. | register-auth.md, register-api.md | Проверить живым тестом: приложение типа «Для авторизации» с правом `cloud_api:disk.app_folder` + Redirect URI. Fallback — verification_code-страница + ручной ввод кода (работает с обоими типами, хуже UX). |
| R3 | **Custom scheme `myfit://` как Redirect URI** прямой докой не запрещен и не разрешен явно: требования — адрес в списке Redirect URI + совпадение схемы/хоста/порта/пути (register-auth.md). Экосистема Яндекса использует custom-схемы (LoginSDK возвращает результат через scheme-редирект); https App Links тоже прошли бы, если есть домен с asset links. **Loopback `http://127.0.0.1:port` докой не описан** и на Android ненадежен (браузер не вернется в приложение) — не применять. | register-auth.md#platforms, mobileauthsdk | Зарегистрировать `myfit://oauth` (+ затем `https://<домен>/oauth` при появлении домена). Перехват чужим приложением той же схемы нейтрализован PKCE: без `code_verifier` перехваченный код бесполезен (code-url.md). Отдельный уникальный scheme (не угадываемый) — по правилам AppAuth. |
| R4 | **revoke_token без секрета**: в формате запроса `client_secret` помечен «обязателен, если нет Authorization-заголовка», PKCE-ослабления для revoke в доке нет. Отзыв публичным клиентом может не пройти. | token-invalidate.md#cleartext | «Выйти» = локальное удаление токенов (официально допустимо: «можно удалять токены из локального хранилища») + подсказка пользователю отозвать на id.yandex.ru/personal/data-access. Проверять живым запросом при имплементации. |
| R5 | **Верификация разработчика.** Невеифицированный аккаунт: пользователь видит предупреждение на экране согласия; ≤5 приложений; поддержка ограничена. Верификация — через Госуслуги (РФ). | confirm-account.md | Пройти верификацию до релиза; до этого — предупреждение в UI есть, оно не блокирует поток. |
| R6 | **Юридические требования** к Программам (законы РФ, без контента-нарушений) — формальная модерация Яндекс ID. MyFit (дневник питания) им соответствует. | requirements.md | Описать приложение честно при регистрации. |
| R7 | **Refresh без секрета**: в refresh-запросе `client_secret` опционален (refresh-client.md), но явной фразы «без секрета можно» (как для code-exchange) нет; поведение refresh для PKCE-клиента — подтвердить живым тестом сразу после регистрации клиента. | refresh-client.md | Если refresh без секрета откажет — план Б: повторный authorization code в браузере раз в срок жизни токена (несколько месяцев; продлеваемый токен сам «продлевается при каждой авторизации», ya-oauth-intro.md#ttl). |
| R8 | **Rate limit без чисел**: 429/423 документированы, лимит — «слишком много запросов», константы нет. | create-folder.md и др. | Синк редкий (ручной/WorkManager, не чаще раза в час), backoff 2^n, не поллить upload-href. |
| R9 | **Лимит размера PUT**: числа в доке нет (только код 413 и 30-минутный TTL upload-href). | upload.md | Файл бэкапа мал; upload-href запрашивать непосредственно перед PUT; при 413 — деградация на сегментацию `part-001…`. |
| R10 | **Данные на Диске в открытом виде** (решение владельца). Плюс: пользователь видит и может удалить файлы в «Приложения/MyFit» — дока явно разрешает (app-folders.md). Минус: кто-то с доступом к аккаунту Яндекса читает дневник питания. | app-folders.md | Принято владельцем; в UI — строка «данные хранятся на Яндекс Диске без дополнительного шифрования». |
| R11 | **30 device-токенов** на пользователя для приложения (лимит Яндекс ID) — для личного приложения не проблема; старейший токен вытесняется автоматически. | code-url.md#optional | device_id стабилен на устройство → 1 токен на устройство. |
| Q1 | Повторный `PUT /resources?path=<существующая папка>` — 201/409? | не описано | Хост-тест через fake-гейт (не определяет семантику Яндекса) → финально один ручной curl после регистрации клиента. |
| Q2 | Возвращает ли Disk `ETag`/`revert`-версии для детекта изменений | meta.md полность не вычитан на ETag | Детект конфликта через `modified`+`md5` (оба есть в response-objects.md). |

---

## §8. Тестопригодность: host-тесты синх-слоя

Полностью host-тестируется без Яндекса, по образцу `core/mcp` и `core/inference`
(там фейк транспорта и фейк SecretStore на java.util.Base64 уже применяются):

- `SyncHttpTransport` — интерфейс; фейк-гейт в тестах возвращает заготовленные
  ответы cloud-api (JSON-фикстуры из §2: листинг, upload-href, download-href,
  operations success/failed, 429/401/413) и пишет полученное PUT-тело в `ByteArrayOutputStream`
  → проверяем, что файл долетел байт-в-байт (sha256).
- Проверяются: сборка URL (URL-кодирование путей `app:/`), заголовки `Authorization: OAuth`,
  PKCE (S256 от фиксированного verifier — известный вектор RFC 7636), state-сверка,
  обмен/ротация refresh (старый refresh заменяется новым), backoff на 429 (виртуальное
  время kotlinx-coroutines-test), конфликт-диалог (гейт отдает измененный md5),
  идемпотентность импорта поверх существующей БД (sqlite-jdbc, уже используется в тестях
  BackupExportImportTest).
- `TokenRepository` тестируется фейком SecretStore (паттерн LlmEndpointRepositoryTest):
  шифр `enc:v1:` в хранилище, plaintext не светится, сбой «Keystore» не затирает старый шифр.
- Не эмулируется честно: реальный consent-экран Яндекса и фактический redirect —
  это один ручной чек-лист на устройстве после регистрации OAuth-клиента.

---

## Источники (все — официальные доки Яндекса, проверено 2026-12-13)

- OAuth обзор/схема: https://yandex.ru/dev/id/doc/ru/concepts/ya-oauth-intro.md
- Код подтверждения из URL + PKCE + обмен на токен: https://yandex.ru/dev/id/doc/ru/codes/code-url.md
- Ручной код (verification_code): https://yandex.ru/dev/id/doc/ru/codes/screen-code.md
- Device flow: https://yandex.ru/dev/id/doc/ru/codes/screen-code-oauth.md
- Refresh: https://yandex.ru/dev/id/doc/ru/tokens/refresh-client.md
- Отзыв: https://yandex.ru/dev/id/doc/ru/tokens/token-invalidate.md
- Регистрация (типы): https://yandex.ru/dev/id/doc/ru/register-client.md · для API: https://yandex.ru/dev/id/doc/ru/register-api.md · для авторизации (платформы, Redirect URI, Android): https://yandex.ru/dev/id/doc/ru/register-auth.md
- Верификация: https://yandex.ru/dev/id/doc/ru/confirm-account.md · требования: https://yandex.ru/dev/id/doc/ru/requirements.md · советы: https://yandex.ru/dev/id/doc/ru/tips.md
- LoginSDK Android: https://yandex.ru/dev/id/doc/ru/mobileauthsdk/android/3.1.3/sdk-android.md
- Disk API вход/права `cloud_api:disk.*`: https://yandex.ru/dev/yandex-360/disk/rest/ru/concepts/quickstart.md
- Папки приложений `app:/`: https://yandex.ru/dev/yandex-360/disk/rest/ru/concepts/app-folders.md
- Загрузка: https://yandex.ru/dev/yandex-360/disk/rest/ru/reference/upload.md · скачивание: …/content.md · папка: …/create-folder.md · удаление: …/delete.md · операции: …/operations.md · мета: …/meta.md · индекс доки: https://yandex.ru/dev/yandex-360/disk/rest/ru/llms.txt
- Коды ошибок OAuth (`unauthorized_client`, `invalid_grant`, …): codes/code-url.md#token-response
- Индекс OAuth-доки: https://yandex.ru/dev/id/doc/ru/llms.txt
