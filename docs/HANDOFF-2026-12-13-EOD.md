# HANDOFF вечер 13.12.2026 (продолжение на другом компе)

## Что уже в GitHub (origin/main, всё зелёное)
HEAD = **830fa13**. Последняя сессия закрыта, worktree чистый (кроме
untracked local.properties — его НЕ коммитить, там client_id).

- **830fa13** — волна 1 аудита зон: зазоры карточек s2→s3 (Дневник 7 мест +
  ряды, Настройки (двойной зазор убран: у SettingsGroup снят padding top,
  корневая Column s3), LlmEndpoints/Backup/About/HuaweiImport/Reports),
  analogsError в Граммовке → MfWarnPlate(ERROR), ключ «белк» в
  ChartLegendIcons.
- **ff72261** — темы Omarchy + легенда-таблица:
  - `core/model/.../ThemeCatalog.kt`: 12 Omarchy-палитр (MIT, ядро bg/fg/acc +
    ANSI), деривация полной MyFitPalette, гейт `ThemeCatalogContrastTest`
    (22 пары ≥4.5:1, графика ≥3:1, монотонность тонов).
  - `app/.../AppThemeState.kt` — реактивный стор (ключи `theme_mode`,
    `theme_id` в mf_settings), `SettingsKv.listen()`, `MyFitTheme(mode,
    paletteOverride)`; wiring: MainActivity, AppContainer.themeState,
    MainScreen (SettingsScreen themeMode/themeId/onThemeMode/onThemeId,
    aboutThemeLabel = themeState.label()).
  - Настройки → группа «Оформление»: чипы режима + свотчи (`ThemeModeChips`,
    `ThemeSwatches` в SettingsScreen.kt), подпись «Палитры — из каталога
    Omarchy (MIT)…». Проверено скриншотами: catppuccin dark/latte/возврат к
    классической — контраст читается, переключение живое.
  - Динамика: `core/charts/.../compose/MfLegendTable.kt` + `ChartLegendIcons`
    (таблица легенды с пиктограммами, hero+mini), текст под графиком:
    padding s3/воздух s2, плашка итога surfaceContainer+trophy, gapText+help.
- **a39efa5** — Синхронизация: зонирование FormSection, перевход «Разрешить
  другой аккаунт» (SyncSection.RELOGIN_BUTTON, reloginPending →
  WAITING_PLATE/MANUAL_CODE/CANCEL в LoggedIn), build.gradle.kts читает
  local.properties (mfProp). Синхронизация с Яндекс.Диском проверена ЖИВО:
  вход по коду → «Копия выгружена на Диск.» (см. tests/screenshots/sync_*.png).

## Бар и окружение
- Бар: `JAVA_HOME="C:/Program Files/Eclipse Adoptium/jdk-21.0.13.10002-hotspot" ./gradlew.bat testDebugUnitTest assembleDebug --max-workers=1` → BUILD SUCCESSFUL (1020+ тестов).
- Эмулятор: `C:/DevStack/Android/Sdk/emulator/emulator.exe -avd api35_gapis -gpu host`
  (см. скилл android-emulator-windows; окно двигать сразу после запуска).
  adb `C:/DevStack/Android/Sdk/platform-tools/adb.exe`. Табы y=2295:
  Дневник≈97, Ассистент≈305, Настройки≈970. Приложение АВТОРИЗОВАНО на
  Яндекс.Диске (токены в prefs устройства); debug-сборка с manualCode.
- local.properties: `myfit.yandex.clientId=…` (в gitignore) +
  `myfit.yandex.manualCode=true` (ручной код — debug-only).

## Очередь на завтра (по приоритету)
1. **Волна 2 аудита зон** (рой 2 критиков, полный разбор в логе сессии;
   главные находки, ещё НЕ сделаны):
   - **Двойное стекло** — системное: `MfOverlayScreen` (core/ui, L71-77) уже
     кладёт тело на glassCard(shapeLg), а FormSection/glassCard внутри
     оверлеев = карточка-в-карточке. Правка: правило «внутри оверлея — без
     glassCard» на уровне каркаса или замена в перечисленных экранах
     (AboutScreen 130/161/263/279, BackupScreen 94/103/129, WeightScreen,
     TrendsScreen, MyProductsScreen, SyncScreen, ProfileFormScreen,
     LlmEndpoints, AiBudget, HuaweiImport 133).
   - Голые зоны → карточки/плашки: ChatScreen шапка L252-273 и поле ввода
     L356-380; ProfileFormScreen аватар L169-227 и bannerErrText L480;
     LlmEndpoints подпись L147-152; SyncScreen L438-444 (R10 «без
     шифрования» → MfWarnPlate(WARN)) и errorLine L294-304/383-393 (свой
     bannerErrBg → MfWarnPlate(ERROR)); BackupScreen текст L87-92,
     statusMessage L151; HuaweiImport L85-113 форма, warnings L160-166,
     «не распознано» L179-185 внутрь плашки L170; ReportsScreen заголовок
     «История отчётов» L187; CatalogLookup список L110-131 + пустое
     L133-140 (MfEmptyState); ManualProductForm всю форму в FormSection +
     ошибка L74; ProductCardSheet header L59-65/предпросмотр L102/MissScreen
     L153-191; MainScreen ProfileForm-оверлей NormsCard L1373 (зазор 0!),
     кнопка аналога L1467.
   - Мелочи иерархии: ChatScreen gutter s3 vs s4 (L282 vs 293/359),
     MainScreen L1064 литерал RoundedCornerShape(20.dp) → MfRadius,
     MainScreen L1908-1914 лишняя обёртка About-оверлея, внутренний паддинг
     кольца Дневника s5 vs s4 остальных.
   - Кольцо+макросы Дневника = две карточки (док стр.288 требует один блок)
     — РАЗВЕДАННО, разделено правкой владельца 13.12: спросить before fix.
2. **Pull-проверка восстановления**: clear data приложения на эмуляторе →
   вход (manualCode или myfit://oauth) → «Загрузить с Диска» → сверить
   дневник/вес. Push уже проверен живьём, pull — НЕТ.
3. **Вода**: минус-тап −250 мл и долгий тап = ввод объёма (из «делай все»).
4. **Липкий заголовок** Настроек.
5. НЕ трогать без явного «да» владельца: стекло FAB/навбара (§3.0 FROZEN),
   кольцо+макросы (см. выше).

## Доктрина (коротко; полная — docs/UI-DESIGN-MYFIT.md + HANDOFF-2026-12-13-M5.md)
- Иконки только MfGlyph (новый глиф — через tools/icons build_pack.py, гейт
  IoU); UI-строки только русские; ноль эмодзи/CJK; числа NBSP+запятая;
  хиты ≥ MfSize.hitMin; тесты чистый JVM, @Test-имена без точек/точек с
  запятой; градиент/тени запрещены, поверхности — тонами.
- Gradle/git/adb — только родитель; коммит только после зелёного бара.
- Темы: новые Omarchy-темы добавлять в ThemeCatalog.themes + тест гейта
  обязан пройти (не ослаблять пороги).
