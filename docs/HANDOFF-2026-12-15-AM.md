# HANDOFF утро 15.12.2026

HEAD = **9097cab** (origin/main). Бар зелёный (testDebugUnitTest + assembleDebug,
15.12, JDK D:/LSDF/runtimes/jdk21). worktree чистый.

## Закрыто сегодня
- **Pull-проверка восстановления с Яндекс.Диска — пройдена живьём** (очередь
  п.2 из HANDOFF-2026-12-13-EOD). Сценарий: «Выгрузить на Диск» → `pm clear
  ru.myfit` → вход по коду → «Загрузить с Диска» → «Копия с Диска загружена и
  слита.» Сверка по БД (db+WAL через `run-as … base64`): вернулись water_log
  (750 мл 14.12 + 500 мл 15.12), weight_log 82,5 кг, food_entries (1 приём,
  1840 ккал), norms_daily 14.12, напоминания. UI после force-stop/restart:
  «500 мл из 2 000 мл». Скриншот: `tests/screenshots/pull_restore_15.12.png`.
- Вода −250/+250 проверена тапами (500 мл за два +250).
- Нюансы входа с чистого приложения (уточнение к приёму из скилла):
  - сам тап «Войти в Yandex.Disk» пишет pending-верификатор в
    `mf_settings.xml` (`yd_pkce_verifier/state`), но открывает authorize с
    `myfit://oauth` → страница Яндекса «redirect_uri не совпадает» (клиент
    зарегистрирован с verification_code). Это НОРМА для current-сборки;
  - рабочий путь: тем же тапом записать verifier, затем в Chrome по CDP
    (`adb forward tcp:9222 localabstract:chrome_devtools_remote`,
    `Runtime.evaluate`, `location.href=…`) переоткрыть authorize с
    `redirect_uri=https%3A%2F%2Foauth.yandex.ru%2Fverification_code`, ТЕМ ЖЕ
    challenge=base64url(sha256(verifier)), state, device_id → «Войти как …» →
    код с verification_code → поле «Код подтверждения» в приложении.
    Сессия Яндекс ID в Chrome пережила pm clear — пароля не спрашивал.
  - `exec-out cat databases/myfit.db` отдаёт STALE main-файл (данные в WAL):
    тянуть db + `-wal` + `-shm` triple и открывать вместе.

## Очередь (переставляется словами владельца)
1. Волна 2 аудита зон — ЗАКРЫТА 15.12 (решение владельца по кольцу принято:
   единый блок — код 14.12 ему уже соответствует, приёмка
   `tests/screenshots/hero_single_block_15.12.png`; голая зона чата —
   пустое состояние в карточке с гуттером s3; обходы дерева: bannerErr в
   UI не встречается, FormSection/glassCard в оверлеях — no-op через
   LocalMfInOverlay, «История отчётов» — заголовок над рядом карточек,
   не голый блок).
2. **РЕШЕНИЕ ВЛАДЕЛЬЦА 15.12: кольцо+макросы = ЕДИНЫЙ БЛОК** (как §2.1 док);
   компактная карточка 14.12 остаётся.
3. НЕ трогать без явного «да»: стекло FAB/навбара (§3.0 FROZEN).
4. Из наблюдения 15.12: после pull цели ккал «из 0» до генерации норм на
   сегодня — поведение по дизайну (нормы на день), но можно обсудить
   перенос вчерашних норм при восстановлении.

## Бар и окружение (эта машина)
`cd D:/MyProjects/myfit && JAVA_HOME="D:/LSDF/runtimes/jdk21" ./gradlew.bat
testDebugUnitTest assembleDebug --max-workers=1`
Эмулятор: AVD LSDF_Pixel_36 (emulator-5554), adb D:/LSDF/android/sdk/
platform-tools/adb.exe. Табы y≈2295: Дневник x≈100, Ассистент x≈305,
Настройки x≈978. Приложение авторизовано на Яндекс.Диске (после 06:45 15.12).
