# SYNC-DESIGN — Синхронизация MyFit ↔ Yandex.Disk (заморожено)

Дата: 2026-12-13. Статус: контракт заморожен; волны реализации — §8.
Основание: `docs/research/2026-12-13-yandex-disk-sync.md` (331 стр., §1 flow PKCE
без секрета, §2 эндпоинты Disk v1, §3 `:core:sync` по образцу `:core:mcp`, §4
SecretCipher, §5 UI + intent-filter, §6 конфликт-политика, §7 R1–R11, §8 fake-гейт).
Структура документа — как `docs/REPORTS-DESIGN.md` / `docs/CHARTS-DESIGN.md`.

Заморошенные решения владельца (не пересматриваются в этом документе):
без дополнительного пароля и шифрования на Диске; кнопка «Войти в Yandex.Disk»
открывает системный браузер; приоритет очереди работ — обычный (синк не воюет
за ресурсы).

Константы доктрины, действует на весь документ: UI-строки только русские без
эмодзи; иконки только MfGlyph (ui3_*); токены MfText/MfSize, хит-зоны ≥48dp;
офлайн-first (сеть только по действию пользователя); никаких новых библиотек
(`gradle/libs.versions.toml` заморожен ТЗ §11.1, только читается); HTTP — только
`HttpURLConnection` (паттерн `core/mcp/McpClient.kt`, `core/inference/HttpTransport.kt`).

---

## 0. Решения, зафиксированные один раз (без «или»)

**S-1. OAuth: authorization code + PKCE публичного клиента, без client_secret.**
Прямое следствие research §1: Яндекс прямо разрешает обмен кода без секрета при
`code_challenge_method=S256`. Device flow отвергнут (для устройств без браузера),
implicit-токен отвергнут (нет refresh). Регистрация клиента — один раз владельцем
(инструкция §10.1), тип «Для авторизации пользователей», Redirect URI
`myfit://oauth`, доступы `cloud_api:disk.app_folder` + `cloud_api:disk.info`.

**S-2. Браузер открывается через `Intent(ACTION_VIEW)`, не Custom Tabs.**
Проверено: `androidx.browser` в `gradle/libs.versions.toml` ОТСУТСТВУЕТ, а файл
заморожен. Custom Tabs без артефакта — это ручные PendingIntent-трюки с Chrome
intent, они дороже выигрыша. ACTION_VIEW — ноль зависимостей, возврат тем же
intent-filter'ом. Закрыто.

**S-3. Возврат кода — intent-filter `myfit://oauth` на MainActivity +
`launchMode="singleTask"`.** Single-activity заморожена ТЗ §3.2; у MainActivity
(`app/src/main/kotlin/ru/myfit/MainActivity.kt`) уже есть `onNewIntent`
(строка 38) для тапов напоминаний. Ветка OAuth НЕ дерёт `recreate()` — URI
кладётся в `AppContainer.oauthRedirectUri` (MutableStateFlow<String?>), Compose
забирает collect-ом. Cold start: тот же URI читается из `intent.data` в onCreate.

**S-4. client_id — константа BuildConfig из `local.properties`, поля ручного
ввода в панели НЕТ.** `client_id` не секрет (исследование §контекст), но и не
должен лежать в git открытой строкой-паролем от чужой регистрации. Заморожено:
ключ `myfit.yandex.clientId` в `local.properties` (файл в .gitignore, проверено
строка 4) → `buildConfigField("String", "YANDEX_CLIENT_ID", ...)` в
`app/build.gradle.kts` (defaultConfig, `buildConfig = true` уже включён,
строка 46). Пустое значение = клиент не настроен: панель показывает плашку
«OAuth-клиент не настроен — см. инструкцию разработчика» и кнопку входа
заблокированной. Поле «Свой client_id» не заводим: чужой client_id ломает
совпадение Redirect URI (research §2 правила redirect) и даёт ложные
надежды. Закрыто.

**S-5. Layout на Диске — корень папки приложения `app:/`, без подпапки MyFit.**
research §6 рекомендует `app:/` (это уже `disk:/Приложения/MyFit/`, изолировано,
хватает scope `cloud_api:disk.app_folder`). Дополнительный `app:/MyFit` —
дублирование изоляции; корень `disk:/MyFit` требует полных `disk.read`+`disk.write`
и не выбран. Структура (§6 документа): `latest.json` + `monthly/ГГГГ-ММ.json`.

**S-6. Файл-политика: `latest.json` (всегда перезапись) + месячные снапы, без gzip.**
Формат файла — дословно существующий экспорт `BackupExportImport.exportJson`
(`{"format":"myfit-backup","version":1,"exported_at":…,"profiles":[…],…}`,
`core/data/src/main/kotlin/ru/myfit/data/BackupExportImport.kt:22-63`).
Никакого `schema_version`/обёртки поверх — формат бэкапа и есть контракт.
История: ТОЛЬКО месячные снапы `monthly/2026-12.json` (не weekly, не .gz —
JSON и так десятки МБ максимум, gzip тянул бы zip-кодек в sync-слой). Ротация —
хранить 12 последних месячных. «latest-новее-побеждает» считается по
`exported_at` ВНУТРИ файла (research §6: отдельный sync.json-маркер не нужен).
Закрыто.

**S-7. pull — ТОЛЬКО через подтверждение пользователя; автоимпорта не бывает
никогда.** Импорт идемпотентен (`INSERT OR REPLACE` по PK, «последний импорт —
канон», ТЗ §5.5-5) и никогда не удаляет локальные строки — но он всё равно
запускается только из диалога подтверждения (прецедент: `BackupScreen` —
импорт жмёт сам пользователь, плашка-предупреждение `profileExists`
`BackupScreen.kt:117-122`). Фоновый процесс может скачать `latest.json` в кэш
и показать «есть копия свежее вашей» — применить может только тап.

**S-8. Конфликт при push: md5 удалённого `latest.json` != последний выгружавшийся
→ диалог из трёх кнопок, без авто-мерджа.** Детект: `md5` из листинга
(research Q2: ETag не полагаемся) против ключа SettingsKv `yd_last_push_md5`.
Кнопки: «Выгрузить своё» (overwrite) / «Взять с Диска» (= путь pull из S-7) /
«Отмена». Локальные данные при этом не трогаются до выбора.

**S-9. Токены — SettingsKv + SecretCipher `enc:v1:`,refresh за 24 ч до истечения.**
Тот же канон ТЗ §10, что `McpRepository` (`enc:v1:`, сбой дешифровки не затирает).
План Б R7 (research §7): refresh без секрета может быть отвергнут Яндексом —
тогда «продление» = повторный authorization code в браузере (панель показывает
ту же кнопку «Войти в Yandex.Disk»). Структура вызовов (§2 `TokenProvider`) это
уже предусматривает: смена механизма — одна ветка в `ensureFreshToken()`.

**S-10. «Выйти» = локальное удаление токенов + попытка revoke + плашка со
ссылкой.** R4: revoke публичным клиентом может не пройти (секрет в доке
помечен обязательным при отсутствии Authorization-заголовка). Порядок:
попытка `POST /revoke_token` (ошибку глушим) → удалить все `yd_*` ключи →
показать постоянную плашку «Отозвать доступ: id.yandex.ru/personal/data-access».
Файлы на Диске НЕ удаляем (пользовательское решение).

**S-11. WorkManager ЕСТЬ (проверено grep: `workManager = "2.11.0"` в
libs.versions.toml:20, `libs.androidx.work.runtime` подключён в
`app/build.gradle.kts:70`; прецедент воркера —
`core/health/.../ReminderWorker.kt`).** Авто-синхронизация — периодический
`SyncWorker` wave-2 с `Constraints` networkType WIFI_ONLY + tumbling
`ExistingPeriodicWorkPolicy.UPDATE` (паттерн ReminderScheduler.schedule,
ReminderWorker.kt:99-105). Wave-1 — только ручной синк по кнопкам. Новая
библиотека не нужна — доктрина соблюдена фактом наличия.

**S-12. Панель «Синхронизация» — отдельный оверлей-экран `syncOpen` по
прецеденту `backupOpen`, живёт в `:feature/settings`.** Проверено: панель
«Резервная копия» — `feature/settings/.../BackupScreen.kt`, открывается
строкой `SettingsScreen.kt:179-184` (группа «Данные»), оверлей-хук —
`MainScreen.kt:812-857` (`MfOverlayScreen` + флаг `overlays.backupOpen`).
Синк — ровный второй прецедент: чистый композабл `SyncScreen` в
`:feature:settings`, вся сеть/URI/gateway — в `:app` (тот же разделитель,
что `onExportTo`/`onImportFrom`).

**S-13. Модуль `:core:sync` — чистый JVM-код, транспорт `fun interface` по
образцу `McpTransport`.** `settings.gradle.kts` include добавляет родитель.
Типы-двойники по замороженному паттерну «свой тип на модуль»: свой
`SyncSecretStore` (двойник `core/mcp/.../SecretStore.kt`, прод — делегат
`ru.myfit.data.SecretCipher`), свой `SyncKv` (двойник интерфейса к
`SettingsKv`, host-тесты — Map). `:core:sync` НЕ зависит от Android-классов,
единственный файл с `java.net` — `HttpsDiskTransport` (и он же
обогащается фейком в тестах, как `FakeTransport` в
`core/mcp/src/test/.../McpClientProtocolTest.kt:18`).

**S-14. Ручной ввод verification_code — аварийный fallback R2 в панели.**
Если живый тест S-1 flow не пройдет (тип клиента не принимает `myfit://oauth`),
панель показывает поле «Код подтверждения» + кнопку «Проверить код» (тексты
русские, заморожены §5.4): пользователь открывает
`oauth.yandex.ru/verification_code`, вводит код руками, приложение делает
тот же `exchangeCode`. Переключатель — константа BuildConfig
`YANDEX_MANUAL_CODE=true` (ставит родитель после живого теста). Wave-1
реализует оба пути: код-из-intent и поле-код.

---

## 1. Модули и границы

```
core/sync/                          (android-library как :core:mcp; код — чистый Kotlin)
  src/main/kotlin/ru/myfit/sync/
    SyncTransport.kt                fun interface DiskTransport + SyncResponse + HttpsDiskTransport
    Pkce.kt                         CodeVerifier/Challenge/State (MessageDigest SHA-256, Base64 URL)
    YandexOAuthClient.kt            buildAuthUrl/exchangeCode/refresh/revoke
    TokenRepository.kt              yd_* ключи SyncKv + SyncSecretStore, ensureFreshToken()
    DiskApi.kt                      ensureFolder/list/meta/upload/download/delete (+waitForOperation)
    SyncEngine.kt                   push()/planPull()/applyPull()/state() — политика §6
    SyncKv.kt                       interface SyncKv (+двойник SecretStore)
    SyncJson.kt                     парсинг ответов cloud-api (org.json)
  src/test/kotlin/ru/myfit/sync/    host-тесты §9 (fake DiskTransport, фейк-секреты)

feature/settings/
  SyncScreen.kt                     панель «Синхронизация» (чистый оверлей-контент,
                                    stateless-колбэки, как BackupScreen)

app/ (только родитель-оркестратор)
  MainActivity.kt                   onNewIntent/onCreate: ветка myfit://oauth
  AppContainer.kt                   sync-графика: transport/tokens/oauth/disk/engine,
                                    oauthRedirectUri: MutableStateFlow<String?>
  MainScreen.kt                     оверлей syncOpen + обмен кода + pull/push на IO
  Overlays.kt                       syncOpen (+Saver/anyScreenOpen/closeTopmostScreen)
  AndroidManifest.xml               intent-filter + launchMode (родитель)
```

Границы (кто кого вызывает):
- `:core:sync` знает ТОЛЬКО про HTTP/JSON/токены. Про SQLite не знает: `SyncEngine`
  принимает строку json на вход/выходе; экспорт/импорт делает `:app` вызовами
  `BackupExportImport` (там уже `ru.myfit.data.SqlGateway`).
- `:feature:settings` не знает про сеть и Android-намерения: `SyncScreen` —
  чистые параметры+колбэки (прецедент `BackupScreen(onExportTo, onImportFrom,
  statusMessage, importCounts, profileExists)`).
- `:app` — сборщик: `AppContainer` конструирует графику (lazy, без Hilt,
  образец `AppContainer.kt:54-88`), `MainScreen` крутит состояния панели.
- Вызовы из `:app`: `container.syncEngine.push()`, `container.syncEngine.planPull()`,
  `container.yandexOAuth.exchangeCode(...)` — все на `Dispatchers.IO` внутри
  `scope.launch`, ответ на Main (паттерн `MainScreen.kt:815-851`).

---

## 2. Public API (точные сигнатуры, заморожены)

### 2.1 Транспорт (`SyncTransport.kt`)

```kotlin
/** Ответ транспорта: код, заголовки (значение — первая строка), тело. */
data class SyncResponse(
    val status: Int,
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    val isSuccess: Boolean get() = status in 200..299
}

/**
 * Единственная точка сетевых вызовов синхронизации (fun interface — образец
 * McpTransport, core/mcp/McpClient.kt:24). Прод — HttpsDiskTransport
 * (HttpURLConnection, connect 10 с / read 60 с, PUT c
 * setFixedLengthStreamingMode); host-тесты подставляют fake-лямбду и
 * возвращают заготовленные фикстуры cloud-api БЕЗ сети (§9).
 */
fun interface DiskTransport {
    suspend fun request(
        method: String,               // GET/POST/PUT/DELETE
        url: String,
        headers: Map<String, String>, // вызывающий кладёт Authorization сам
        body: ByteArray?,             // null — без тела; PUT upload — сырые байты
    ): SyncResponse
}
```

Мокается ровно как `FakeTransport` в `McpClientProtocolTest.kt:18`:
`DiskTransport { method, url, headers, body -> SyncResponse(200, mapOf(), фикстура) )}` —
лямбда пишет вызовы в список для проверок (URL, заголовки, байты PUT).

### 2.2 OAuth (`YandexOAuthClient.kt`, `Pkce.kt`)

```kotlin
data class TokenBundle(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,            // now + expires_in*1000 на момент ответа
)

/** PKCE-параметры одного запуска авторизации (живут в памяти + SettingsKv-страховка §4). */
data class PkcePending(val codeVerifier: String, val state: String, val startedAtMs: Long)

object Pkce {
    fun newCodeVerifier(): String                 // 64 символа [A-Za-z0-9-._~]
    fun codeChallenge(verifier: String): String   // BASE64URL(SHA-256(verifier)), RFC 7636 B
    fun newState(): String                        // 32 hex, < 1024 (док Яндекса)
}

class YandexOAuthClient(
    private val transport: DiskTransport,
    private val clientId: String,                 // из BuildConfig.YANDEX_CLIENT_ID
) {
    /** GET https://oauth.yandex.ru/authorize (открывается ACTION_VIEW, S-2). */
    fun buildAuthUrl(pending: PkcePending, deviceId: String, deviceName: String): String

    /** POST oauth.yandex.ru/token, grant_type=authorization_code + code_verifier.
     *  Ошибки — SyncAuthException(русская фраза) (research §7: unauthorized_client и пр.). */
    suspend fun exchangeCode(code: String, codeVerifier: String): TokenBundle

    /** grant_type=refresh_token; возвращает НОВУЮ пару (ротация, research §1.7). */
    suspend fun refresh(refreshToken: String): TokenBundle

    /** POST revoke_token; false при любом отказе (R4) — вызывающий глушит. */
    suspend fun revoke(accessToken: String): Boolean
}
```

### 2.3 Disk (`DiskApi.kt`)

```kotlin
data class DiskItem(
    val name: String,
    val path: String,        // «app:/latest.json»
    val isFolder: Boolean,
    val size: Long,
    val md5: String?,        // есть у файлов (research §2 response-objects)
    val modified: String?,   // ISO8601
)

class DiskApi(
    private val transport: DiskTransport,
    private val tokenProvider: suspend () -> String,  // заголовок «Authorization: OAuth <tok>» (не Bearer!)
) {
    /** PUT /v1/disk/resources?path=app%3A — идемпотентность Q1: 201 И 409 считаем успехом. */
    suspend fun ensureFolder(path: String = APP_ROOT): Unit
    suspend fun list(path: String): List<DiskItem>     // GET /v1/disk/resources
    suspend fun meta(path: String): DiskItem?          // тот же GET, 404 -> null
    /** GET upload?path&overwrite=true -> PUT href (одной операцией, без токена на href). */
    suspend fun upload(path: String, bytes: ByteArray, overwrite: Boolean = true): Unit
    /** GET download?path -> GET href (тот же OAuth-токен). */
    suspend fun download(path: String): ByteArray
    suspend fun delete(path: String): Unit             // DELETE, 204/202
    /** 202+operation — поллинг /v1/disk/operations?id= до success|failed. */
    suspend fun waitForOperation(href: String): Unit

    companion object { const val APP_ROOT = "app:/" }
}
```

Ретраи: `429/503` — экспоненциальный backoff 2^n, максимум 3 (research R8);
`401` — один рефреш через `tokenProvider` и повтор (research §5.5).

### 2.4 Оркестрация (`SyncEngine.kt`) и состояние панели

```kotlin
/** Снимок для панели (одним объектом, перерисовка по состоянию, без Flow-библиотек). */
data class BackupSyncState(
    val clientConfigured: Boolean,     // BuildConfig.YANDEX_CLIENT_ID != ""
    val authorized: Boolean,           // refresh-токен жив
    val waitingForCode: Boolean,       // браузер открыт, ждём intent (S-3)
    val busy: Boolean,                 // идет сеть-операция
    val lastSyncAtMs: Long?,           // SettingsKv yd_last_sync_at
    val lastDirection: String?,        // "push" / "pull" / null
    val error: String?,                // русская строка последней ошибки
    val manualCodeFallback: Boolean,   // S-14
)

/** Результат planPull: что найдено на Диске — панель рисует диалог подтверждения (S-7). */
data class PullPlan(
    val remoteJson: String,
    val remoteExportedAtMs: Long,      // exported_at внутри файла
    val remoteNewerThanLocal: Boolean, // сравнение с yd_last_push_exported_at / локальным exported_at
)

/** Исход push — конфликт по S-8. */
sealed interface PushOutcome {
    object Uploaded : PushOutcome
    data class Conflict(val remoteMd5: String?, val localKnownMd5: String?) : PushOutcome
}

class SyncEngine(
    private val disk: DiskApi,
    private val tokens: TokenRepository,
    private val kv: SyncKv,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    /** Экспорт делает вызывающий (:app), сюда приходит готовый JSON. */
    suspend fun push(json: String): PushOutcome
    /** Скачал latest.json, распарсил exported_at. НЕ импортирует (S-7). */
    suspend fun planPull(): PullPlan
    /** Применяет подтвержденный импорт json-а в БД делает вызывающий (:app) — сюда
     *  только фиксация состояния: yd_last_sync_at, направление. */
    suspend fun recordPulled(json: String)
    /** md5 локального latest после push (для детекта S-8). */
    fun lastLocalSnapshot(): Pair<Long, String?> // exportedAtMs to md5
}
```

Порядок push (заморожен): `ensureFolder()` → листинг `app:/` → если
`latest.json.md5 != yd_last_push_md5` И `yd_last_push_md5 != null` →
вернуть `Conflict` → иначе: проверить отсутствие `monthly/ГГГГ-ММ.json`
(месяц по `exported_at`) — при отсутствии сначала `upload("app:/monthly/…", json)`,
ротация >12 старых, затем `upload("app:/latest.json", json, overwrite=true)` →
записать `yd_last_push_md5`, `yd_last_push_exported_at`, `yd_last_sync_at`.

---

## 3. Конфигурация OAuth

- **client_id**: `local.properties` → `myfit.yandex.clientId=<id>` →
  `app/build.gradle.kts` defaultConfig (строку пишет родитель, шаблон):
  ```kotlin
  buildConfigField("String", "YANDEX_CLIENT_ID",
      "\"" + (project.findProperty("myfit.yandex.clientId") as String? ?: "") + "\"")
  ```
  `buildConfig = true` уже включен (`app/build.gradle.kts:46`). В репозиторий
  id не попадает; значение по умолчанию — пустая строка = «клиент не настроен»
  (S-4).
- **redirect_uri**: `myfit://oauth`. В манифесте `:app` (правка родителя):
  ```xml
  <activity android:name=".MainActivity" android:launchMode="singleTask" ...>
      <!-- существующий LAUNCHER-фильтр ... -->
      <intent-filter>
          <action android:name="android.intent.action.VIEW" />
          <category android:name="android.intent.category.DEFAULT" />
          <category android:name="android.intent.category.BROWSABLE" />
          <data android:scheme="myfit" android:host="oauth" />
      </intent-filter>
  </activity>
  ```
  Тот же адрес — в списке Redirect URI регистрируемого клиента (research §2:
  совпадают схема/хост/порт/путь). Схема уникальна (не угадываемая), перехват
  кода чужим приложением нейтрализован PKCE (research R3).
- **OAuth-хосты** (константы `YandexOAuthClient`, research §2):
  `https://oauth.yandex.ru/authorize`, `/token`, `/revoke_token`.
- **Disk-хост**: `https://cloud-api.yandex.net/v1/disk/...`; заголовок строго
  `Authorization: OAuth <access_token>` (тип OAuth, не Bearer — research §1.6).
- **Права клиента**: `cloud_api:disk.app_folder` (файлы) — группа `cloud_api`
  одна, в лимит типа «Для авторизации» (3 группы) влезает (research R2).
- **device_id**: UUID, генерируется один раз в `TokenRepository.ensureDevice()`,
  хранится NOT шифрованно (`yd_device_id`, ASCII 36 символов в лимит 6–50);
  `yd_device_name` — `Build.MODEL`-подобная строка (пишет :app, feature не знает).

---

## 4. Токены: хранение, refresh, выход

Хранилище — `SettingsKv` (`core/data/.../SettingsKv.kt`, SharedPreferences
`mf_settings`) + `SyncSecretStore` (двойник `SecretStore` из `:core:mcp`;
прод — делегат `ru.myfit.data.SecretCipher`: AES/GCM, ключ Keystore,
шифротекст с префиксом `enc:v1:`, `decode()` отдаёт null при сбое Keystore —
вызывающий ОБЯЗАН сохранить старый шифр, урок донора P1-2 из
`McpRepository.kt:13-14`). В `:core:sync` нет android.util.Base64 —
`SyncSecretStore` — контракт повторяет `core/mcp/.../SecretStore.kt`
(encode/decode/mask), тестовый фейк — Base64 с java.util (паттерн
`McpRepositoryTest.kt:43 FakeSecretStore`).

Ключи SettingsKv (префикс `yd_`, список заморожен):

| Ключ | Шифр? | Содержимое |
|---|---|---|
| `yd_access_cipher` | да (enc:v1:) | access_token |
| `yd_refresh_cipher` | да (enc:v1:) | refresh_token (всегда НОВЫЙ после ротации) |
| `yd_expires_at` | нет | epoch ms истечения access |
| `yd_device_id` | нет | UUID устройства (S §3) |
| `yd_device_name` | нет | имя для consent-страницы |
| `yd_pkce_verifier`, `yd_pkce_state`, `yd_pkce_started_at` | нет | страховка возврата после смерти процесса (код живет 10 мин — просрочку ловим по started_at) |
| `yd_last_push_md5` | нет | md5 последнего выгруженного latest.json (S-8) |
| `yd_last_push_exported_at` | нет | exported_at того же снимка |
| `yd_last_sync_at` | нет | epoch ms последней успешной операции |
| `yd_last_direction` | нет | "push"/"pull" |

Refresh-политика (`TokenRepository.ensureFreshToken()`, вызывается перед КАЖДЫМ
DiskApi-вызовом через tokenProvider): если `yd_expires_at - now < 24ч` →
`refresh()`, сохранить обе новые строки (research §1.7: ротация, старый refresh
аннулируется). 401 от Диска → один принудительный refresh + повтор; отказ refresh →
очистить `yd_access_cipher`, состояние «требуется повторный вход» (панель
показывает кнопку входа). План Б R7: если Яндекс отвергнет refresh без секрета —
`ensureFreshToken()` бросает «нужен повторный вход», и это уже рабочий путь
(S-9); фиксация — живым тестом после регистрации клиента (§10).

Выход (S-10): `oauth.revoke(accessToken)` (результат игнорируем) →
`kv.remove()` всех `yd_*` ключей, КРОМЕ `yd_device_id`/`yd_device_name`
(переиспользуются при следующем входе) → плашка со ссылкой
`id.yandex.ru/personal/data-access`. Файлы на Диске не трогаем.

---

## 5. Поток UI шаг за шагом (панель «Синхронизация»)

### 5.1 Вход в панель
Настройки → группа «Данные» → новая `SettingsRow` сразу после «Резервная
копия» (`SettingsScreen.kt:179-184` — соседняя строка-прецедент):
`title = "Синхронизация"`, `subtitle = "Резервные копии на Яндекс Диске"`,
`glyph = MfGlyph.chip` (нового глифа не заводим — генерация пака ui3_* через
tools/icons задача волной-2 polish), `onClick = onOpenSync` (параметр
`onOpenSync: () -> Unit = {}` рядом с `onOpenBackup`). Открытие — оверлей
`syncOpen` (S-12), точная строка-задача родителю в §8.

### 5.2 Авторизация (кнопка → браузер → возврат)
1. Тап «Войти в Yandex.Disk» (Button, fillMaxWidth, hit ≥ `MfSize.btnLargeHit`,
   прецедент `BackupScreen.kt:98-103`). Если `!clientConfigured` — кнопка
   disabled + warn-плашка «OAuth-клиент не настроен разработчиком» (S-4).
2. `:app`: `Pkce.newCodeVerifier()/newState()` → сохранить `yd_pkce_*` →
   `state.waitingForCode = true` → `context.startActivity(Intent(ACTION_VIEW,
   Uri.parse(oauth.buildAuthUrl(...))))` (S-2). Нет браузера — русская ошибка
   в `state.error`, состояние возвращается.
3. Яндекс редиректит `myfit://oauth?code=…&state=…`; MainActivity
   (`launchMode="singleTask"`) принимает в `onNewIntent`/`onCreate` (S-3):
   `container.oauthRedirectUri.value = intent.dataString`, ветка OAuth НЕ
   вызывает `recreate()` (не трогать поведение EXTRA_OPEN_DIARY,
   `MainActivity.kt:38-41`).
4. `MainScreen` collects flow: сверка `state` с `yd_pkce_state` (расхождение →
   «Ответ авторизации не совпал, попробуйте снова»), `exchangeCode`,
   сохранение токенов, очистка `yd_pkce_*`, `waitingForCode=false`.
5. `BackHandler`-совместимость: панель — обычный оверлей; глобальная цепочка
   М4.7 `closeTopmostScreen()` должна закрывать её. Точная строка-задача
   родителю (§8-Р4): в `Overlays.kt` добавить
   `var syncOpen by mutableStateOf(false)`; в `anyScreenOpen()`
   дописать `|| syncOpen`; в `closeTopmostScreen()` вставить строку
   `if (syncOpen) { syncOpen = false; return true }` ПЕРЕД строкой
   `if (backupOpen) {...}` (панель синка — самый вложенный экран «Данных»);
   в Saver save/restore — строки `"syncOpen" to it.syncOpen` и
   `syncOpen = it["syncOpen"] as? Boolean ?: false`.

### 5.3 Состояния панели (заморожены, русские)
- **Клиент не настроен**: плашка «OAuth-клиент не настроен — синхронизация
  недоступна».
- **Не авторизован**: текст «Копии дневника, веса и шагов на Яндекс Диске.
  Данные хранятся на Яндекс Диске без дополнительного шифрования.» (строка R10,
  дословно заморожена) + кнопка «Войти в Yandex.Disk».
- **Ждём возврата из браузера**: плашка «Откройте разрешение в браузере…»,
  кнопки скрыты, кнопка «Отменить» (сбрасывает waitingForCode/yd_pkce_*).
- **Авторизован**: статус «Последняя синхронизация: <дата время> — выгрузка»
  (или «загрузка с Диска»; при null — «Ещё не выполнялась»), кнопки
  «Выгрузить на Диск» / «Загрузить с Диска» / «Выйти».
- **Ошибка**: русская строка `state.error` под кнопками (429 → «Яндекс Диск
  отвечает слишком часто — попробуйте позже»; 401-после-refresh → «Требуется
  повторный вход» + кнопка входа).
- **Занято**: busy → кнопки disabled + «Синхронизация…» (паттерн `busy`
  HuaweiImportScreen).

### 5.4 Ручной ввод кода (fallback R2, S-14)
При `manualCodeFallback` под кнопкой входа — `OutlinedTextField`
(«Код подтверждения с oauth.yandex.ru/verification_code») + `OutlinedButton`
(«Проверить код»). Кнопка вызывает тот же `exchangeCode(code, verifier)`,
state-проверка проускается (ручной код приходит без redirect). Кнопка
«Открыть страницу кода» (ACTION_VIEW на verification_code) — рядом.

### 5.5 Подтверждение pull (S-7)
«Загрузить с Диска» → `planPull()` → AlertDialog:
заголовок «Загрузить копию с Диска?», тело — «Копия от <дата>. Данные будут
слиты: последняя копия побеждает, локальные записи не удаляются.» + (если
`remoteNewerThanLocal == false`) warn-плашка «Копия на Диске старше ваших
последних выгрузок.» Кнопки «Загрузить и применить» / «Отмена». Никакого
автозапуска после push/входа/фона (кроме wave-2 фона: он только помечает
наличие свежей копии числом в панели, не импортирует).

---

## 6. Файл-политика на Диске (layout + конфликт)

```
app:/                             (= disk:/Приложения/MyFit/, scope app_folder, S-5)
  latest.json                     — всегда перезапись (overwrite=true)
  monthly/2026-12.json            — снап месячный (первый push месяца)
```

- **Манифест**: отдельного latest-описателя/`sync.json` НЕТ (research §6:
  сравнение по `exported_at` внутри файла + `md5` из листинга). Поля формата —
  канон `BackupExportImport` (`format/version/exported_at/tables`);
  device/size в файл НЕ добавляем — формат заморожен существующим экспортом.
- **Месячные снапы (S-6)**: перед выгрузкой месяца, которого ещё нет в
  `monthly/` (листинг), пишем `monthly/ГГГГ-ММ.json` (тот же json);
  после успеха — удаление снапов старше 12 (`delete()`).
- **md5**: `java.security.MessageDigest("MD5")` по байтам json (UTF-8), hex —
  тот же алгоритм, что поле `md5` cloud-api сравнивает.
- **Конфликт push (S-8)**: `remote.md5 != yd_last_push_md5 &&
  yd_last_push_md5 != null` → диалог «На Диске есть копия, изменённая с вашей
  последней выгрузки.» кнопки: «Выгрузить своё» (overwrite), «Взять с Диска»
  (= путь §5.5), «Отмена».
- **pull всегда подтверждается (S-7), никогда авто поверх более свежего
  локального**: если локальные данные новее удалённых (локальный
  `exported_at` последней выгрузки > remote) — pull физически доступен, но
  только через диалог с warn-плашкой (S-7, ТЗ §5.5-5 семантика импорта).
- Ротация ошибок: `413` → русская ошибка «Копия слишком велика для Диска»
  (сегментация R9 — не реализуем, файл меньше лимита; research R9).

---

## 7. WorkManager (авто-синк wave-2)

- Факт grep (файл НЕ правился): `gradle/libs.versions.toml:20
  workManager = "2.11.0"`, `:46 androidx-work-runtime`; зависимость подключена
  в `app/build.gradle.kts:70`. Новая библиотека НЕ нужна (S-11).
- Wave-2: `app/src/main/kotlin/ru/myfit/SyncWorker.kt` — CoroutineWorker по
  образцу `core/health/.../ReminderWorker.kt`; `SyncScheduler.schedule(context,
  enabled)` — `PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.DAYS)` с
  `.setConstraints(Constraints.Builder()
      .setRequiredNetworkType(NetworkType.UNMETERED).build())`
  (вайфай-only, настройка-тумблер «Автовыгрузка по Wi-Fi» в панели, ключ
  SettingsKv `yd_auto_wifi`, default false) и
  `enqueueUniquePeriodicWork("myfit-sync", ExistingPeriodicWorkPolicy.UPDATE,
  request)` (прецедент ReminderWorker.kt:99-105).
- Воркер делает PUSH при `authorized && lastSyncAtMs старше 24ч`
  (экспорт → SyncEngine.push, конфликт в фоне = ТИХИЙ пропуск + плашка
  «Есть конфликт — откройте Синхронизацию» при следующем входе в панель;
  pull в фоне запрещен S-7 навсегда). Очередь-приоритет обычный (решение
  владельца): никаких enqueuePriority-игр.
- Тумблер появляется wave-2 вместе с воркером; wave-1 панель его НЕ содержит.

---

## 8. Волны и файлы-чек-лист (2 волны, дизъюнктивные файлы)

### Волна 1 — транспорт + авторизация + панель + fake-тесты (без живой сети)

| Файл (ребёнок) | Задача | Объём |
|---|---|---|
| `core/sync/src/main/AndroidManifest.xml` | пустой `<manifest/>`, namespace `ru.myfit.sync` | S |
| `core/sync/src/main/kotlin/ru/myfit/sync/SyncTransport.kt` | §2.1 interface + SyncResponse + `HttpsDiskTransport` (HttpURLConnection, connect 10 c/read 60 c, `setFixedLengthStreamingMode`, backoff НЕ здесь) | M |
| `.../sync/Pkce.kt` | verifier/challenge/state; вектор RFC 7636 B.2 фикстура | S |
| `.../sync/SyncKv.kt` | `interface SyncKv { getString/putString/getLong/putLong/remove }` + `interface SyncSecretStore { encode/decode/mask }` (двойники SettingsKv/SecretStore) | S |
| `.../sync/YandexOAuthClient.kt` | §2.2 (form-urlencoded вручную, org.json) | M |
| `.../sync/TokenRepository.kt` | §4 ключи/ensureFreshToken()/logout(); урок P1-2: null-decode не затирает | M |
| `.../sync/SyncJson.kt` | парсер листинга/upload-href/download-href/operation/token-ответа (org.json) | M |
| `.../sync/DiskApi.kt` | §2.3 + backoff 429/503 2^n×3 + 401-рефреш-повтор + waitForOperation | L |
| `.../sync/SyncEngine.kt` | §2.4 push/planPull/recordPulled + политика §6 (месячные снапы, ротация 12, конфликт) | L |
| `feature/settings/src/main/kotlin/ru/myfit/settings/SyncScreen.kt` | §5: состояния/кнопки/плашки/поле кода/диалог pull (чистый композабл, колбэки `onLogin/onCancelLogin/onPush/onPullConfirmed(String)->/onManualCode(String)/onLogout/onDismissPull/onConfirmPull`) | L |
| `core/sync/src/test/kotlin/ru/myfit/sync/*` | §9 (five test classes) | L |

Родителю (gradle/апповые/манифестные файлы правит ТОЛЬКО родитель):
- **Р1** `settings.gradle.kts` — `include(":core:sync")` (строка). — S
- **Р2** `core/sync/build.gradle.kts` — android-library по образцу
  `core/mcp/build.gradle.kts`; deps: `:core:model`, coroutines-core, json;
  test: junit, json, coroutines-test (sqlite-jdbc не нужен — БД не трогаем). — S
- **Р3** `app/build.gradle.kts` — `implementation(project(":core:sync"))` +
  `buildConfigField` YANDEX_CLIENT_ID + YANDEX_MANUAL_CODE (§3). — S
- **Р4** `app/src/main/kotlin/ru/myfit/Overlays.kt` — точная задача §5.2 п.5:
  `syncOpen` + `anyScreenOpen` + строка
  `if (syncOpen) { syncOpen = false; return true }` перед `backupOpen` в
  `closeTopmostScreen()` + две Saver-строки. — S
- **Р5** `app/src/main/AndroidManifest.xml` — intent-filter +
  `launchMode="singleTask"` (шаблон §3). — S
- **Р6** `app/src/main/kotlin/ru/myfit/MainActivity.kt` — ветка OAuth в
  onCreate/onNewIntent → `container.oauthRedirectUri`. — S
- **Р7** `app/src/main/kotlin/ru/myfit/AppContainer.kt` — sync-графика (kv,
  secretStore-адаптер на SecretCipher, transport, oauth, disk с tokenProvider
  из TokenRepository, engine), `oauthRedirectUri: MutableStateFlow<String?>`. — M
- **Р8** `app/src/main/kotlin/ru/myfit/MainScreen.kt` — блок
  `if (overlays.syncOpen) { MfOverlayScreen(title = "Синхронизация") { SyncScreen(...) } }`
  + exchange-пайплайн collect'а + push/pull на IO (BackupExportImport через
  `container.dataSqlGateway()`, прецедент MainScreen.kt:815-851) + ACTION_VIEW
  входа/страницы кода. — L
- **Р9** `feature/settings/.../SettingsScreen.kt` — параметр `onOpenSync` +
  строка «Синхронизация» в группе «Данные» после «Резервная копия»
  (`glyph = MfGlyph.chip`). — S

Файлы, которые волны не трогают: `MyFitSchemaV01.kt`, `MyFitDb.kt`,
`BackupExportImport.kt` (только вызовы), `SecretCipher.kt`, `SettingsKv.kt`,
`libs.versions.toml`, `core/reports/**`, `core/charts/**`.

### Волна 2 — автономность и живые проверки (файлы не пересекаются с волной 1)

| Файл | Задача |
|---|---|
| `app/src/main/kotlin/ru/myfit/SyncWorker.kt` + `SyncScheduler` | §7 (вайфай-only, сутки, push-only, конфликт-тишина) — M |
| правки `MainScreen.kt`/`SyncScreen.kt` (родитель/ребёнок согласованно) | тумблер «Автовыгрузка по Wi-Fi» + плашка фонового конфликта — S |
| правки `SyncEngine.kt` | ничего не меняется по API; при живом тесте — ветка плана Б R7 в `TokenRepository.ensureFreshToken()` (одна ветка) |
| `tools/icons` (вне gradle) | новый глиф `ui3_cloud` + замена MfGlyph.chip в строке панели — polish S |
| чек-лист устройства (§10.2) | живые curl/R2/Q1/R4/R7 после регистрации клиента |

---

## 9. Тесты (host, без сети; fake DiskTransport)

Принцип research §8 + `McpClientProtocolTest.kt:18`: фейк — лямбда
`DiskTransport`, возвращает заготовленные JSON-фикстуры cloud-api/OAuth и
пишет вызовы `(method, url, headers, body)` в список. `SyncKv` — Map-backed
фейк, `SyncSecretStore` — Base64-фейк (паттерн FakeSecretStore
`McpRepositoryTest.kt:43`). Ни одного реального сокета.

`core/sync/src/test/kotlin/ru/myfit/sync/`:
- `PkceTest` — challenge на фиксированном verifier = известный вектор RFC 7636
  (`dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk` →
  `E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM`); длина verifier 43–128; state
  уникален.
- `YandexOAuthClientTest` — buildAuthUrl: URL-кодирование `redirect_uri`,
  все параметры (device_id/device_name/S256); exchangeCode: тело
  form-urlencoded содержит code_verifier, тело НЕ содержит client_secret;
  refresh: заголовок ответа с новой парой → обе строки новые;
  400 invalid_grant → SyncAuthException с русской фразой; revoke по 200 → true,
  по 403 → false (не бросает).
- `TokenRepositoryTest` — шифр `enc:v1:`-префикс в фейк-хранилище, plaintext не
  светится ни в одном ключе; refresh срабатывает ровно при `expires_at-now<24h`
  (фейк nowMs); ротация: новый refresh перезаписал старый; decode-fail →
  старый шифр цел; logout снимает токены, device_id остаётся.
- `DiskApiTest` — заголовок `Authorization: OAuth ` (префикс OAuth, не Bearer);
  URL-кодирование `app%3A%2F…`; upload: GET upload?overwrite=true → PUT href
  байт-в-байт (sha256 тела из ByteArrayOutputStream фейка), на PUT-токен не
  вешается; 429→503→200: три попытки с ростом пауз (virtual time
  kotlinx-coroutines-test); 401 → refresh → один повтор; ensureFolder: 201 и
  409 оба успех (Q1-страховка); download: GET download?path → GET href С
  токеном; 202 → поллинг operations до success.
- `SyncEngineTest` — push чистого пула: ensureFolder+upload latest+monthly;
  второй push того же снимка: md5 совпадает → повторный upload; чужой md5 →
  PushOutcome.Conflict (upload НЕ вызывался); «Выгрузить своё» из конфликта →
  overwrite; первый push декабря пишет monthly/2026-12.json ровно один раз;
  13-й снап → delete самого старого; planPull: exported_at парсится,
  remoteNewerThanLocal по yd_last_push_exported_at; recordPulled обновляет
  yd_last_sync_at/direction.
- `SyncJsonTest` — фикстуры `_embedded.items` (файл/папка/отсутствующий md5),
  upload-href, error-ответ Яндекса `{"message":…}` → русская деградация.

Интеграция с импортом не дублируется: идемпотентность импорта уже накрыта
`BackupExportImportTest` (sqlite-jdbc) — SyncEngine до БД не дотягивается (граница §1).

---

## 10. Открытые вопросы (дефолт действует, живые проверки — после регистрации клиента)

1. **Инструкция владельцу по регистрации OAuth-клиента (R1/R2) — владелец
   регистрирует САМ по шагам.** Дефолт заморожен: (1) oauth.yandex.ru →
   «Создать приложение», тип «Для авторизации пользователей»; (2) платформы →
   Веб-сервисы: Redirect URI `myfit://oauth`; + Android-платформа: package
   `ru.myfit`; (3) доступы: `cloud_api:disk.app_folder`, `cloud_api:disk.info`;
   (4) срок действия токена — минимально возможный НЕ выбирать, продлеваемый;
   (5) client_id → `local.properties` (`myfit.yandex.clientId=…`); (6)
   модерация/верификация (R5/R6) не блокирует собственные тесты до релиза.
   Тесты волны-1 сети не требуют; живые проверки — чек-лист п.2.
2. **Живой чек-лист (после п.1, вручную, один прогон; curl-команды фиксированы
   ниже) — Q1 идемпотентность PUT папки, R2 redirect с custom-схемой, R4
   revoke без секрета, R7 refresh без секрета.** Дефолт при отказе каждого:
   R2 → включить `YANDEX_MANUAL_CODE=true` (S-14, код уже написан wave-1);
   R4 → уже дефолт S-10; R7 → план Б S-9 (повторный вход в браузере);
   Q1 → DiskApi уже считает 409 успехом.
   curl-скелеты (токен из панели нельзя — подставить тестовый debug-токен,
   research §7 R1):
   `curl -X PUT "https://cloud-api.yandex.net/v1/disk/resources?path=app%3A" -H "Authorization: OAuth $TOK"` → 201 vs 409;
   `curl -X POST https://oauth.yandex.ru/token -d "grant_type=refresh_token&refresh_token=$RT&client_id=$CID"` → 200 vs 400;
   `curl -X POST https://oauth.yandex.ru/revoke_token -d "access_token=$AT&client_id=$CID"` → 204 vs 400.
3. **Плашка имени аккаунта (login.yandex.ru/info).** Дефолт: НЕ заводим — один
   лишний эндпоинт на старте, пользователя и так видно на consent-странице;
   при желании владельца добавляется в wave-2 одной строкой статуса.
4. **Фоновый pull-уведомитель («на Диске копия свежее»).** Дефолт: нет —
   wave-2 воркер только толкает (S-7), детект чужой свежести показывается при
   открытии панели (list latest.json.modified при входе, если есть сеть).

---

Конец документа. Секции: 0–10 (11 разделов). Символов CJK: ноль.
