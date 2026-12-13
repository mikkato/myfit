# UI-DESIGN — myfit: замороженная дизайн-спецификация

Версия: 1.1 · Дата: 2026-12-13 · Статус: **FROZEN** (изменение — только через новую версию документа)
Пересмотр v1.1: синхронизировано с ТЗ v1.1 (`docs/TZ-MYFIT.md`, свод критиков `docs/CRITIQUE-TZ-2026-12-13.md`): face/окружности по фото/векторный оверлей зон убраны из wireframe'ов §7.4–7.5; добавлены ProductImage + PopArt-заглушка (§2.12), превью плана питания (§2.11), «Частые»/«Сканировать ещё»/MISS-очередь, экран «Мои товары», импорт/экспорт, напоминания, EMA-7/плато.
Автор: UI/UX-дизайнер роя myfit · Для: кодеры M1–M5
Основа: ТЗ `docs/TZ-MYFIT.md` §2 (minSdk 31), §9 (экраны/состояния), §11.1 (Compose BOM 2026.09.00, material3 1.5.0-rc01).
Стек реализации: Kotlin + Compose, single-Activity, без навигационной библиотеки, Material3 1.5.0-rc01.

Принципы (домашняя доктрина, обязательны):
1. Все метрики компонентов — только из токенов (§1.7), никаких «на глаз».
2. Минимальная зона нажатия **48×48 dp** всегда; визуальный размер может быть меньше (иконка 24, чип 32, бейдж 20) — хит-область расширяется до 48 (`Modifier.minimumInteractiveComponentSize()` / явный `requiredHeight(48.dp)` + кликабельный контейнер).
3. Высота кнопок — через общий хелпер `MfButton` (§6), не `Button(...)` с дефолтами Material.
4. Одна лестница размеров иконок на уровень: app bar / bottom bar = 24, список = 24, inline (чипы/бейдж/инлайн-подсказка) = 16, пустое-состояние = 40. Не смешивать в одной полосе.
5. Отступы — только лесенка `MfSpace` (база 4).
6. Никаких emoji в UI-копии. Иконки — Material Symbols Rounded (один стиль stroke, weight 400–500 в одном уровне).
7. Все строки ошибок и подсказок — только по-русски (примеры в документе — канонические строки copy).
8. Плоский утилитарный стиль: плотный, data-first; тени почти нет, иерархия — тональными поверхностями (surfaceContainer*).
9. Контраст текстовых пар ≥ 4.5:1 во всех трёх темах (проверено расчётом WCAG, таблица §5.1).
10. Числа КБЖУ/граммы/шаги — tabular figures (`FontFeature.Setting(Feature.Script("tnum"))`, константа `MfType.tabularNums`), чтобы столбцы не «прыгали».

---

## 1. DESIGN TOKENS

### 1.1 Палитры (полные наборы hex)

Тема выбирается в Настройках: `Системная | Светлая | Тёмная | AMOLED` (AMOLED = тёмная с background/surface #000000). Маппинг на `MyFitTheme(darkTheme, palette)`.

Поля палитры (один `data class MfPalette`, §6.1). Названия токенов цвета = имена полей.

#### LIGHT

| Токен | HEX | Контраст-пара (проверено) |
|---|---|---|
| background | #F6F7F9 | onSurface #191C20 → 15.9:1 |
| surface | #FFFFFF | onSurface → 17.1:1 |
| surfaceContainerLowest | #FFFFFF | — |
| surfaceContainerLow | #F2F3F6 | — |
| surfaceContainer | #ECEEF2 | onSurfaceVariant → 7.6:1 |
| surfaceContainerHigh | #E4E6EB | — |
| surfaceContainerHighest | #DDE0E5 | — |
| onSurface | #191C20 | — |
| onSurfaceVariant | #464A52 | на surface 8.9:1 |
| outline | #74777F | на surface 4.5:1 (non-text ≥3:1 ✔) |
| outlineVariant (разделители, декор) | #C6CAD2 | 1.6:1 — разделители декоративные; значимые рамки — `outline` |
| primary | #005AC1 | на surface 6.5:1 |
| onPrimary | #FFFFFF | 6.5:1 |
| primaryContainer | #D7E3FA | onPrimaryContainer → 10.9:1 |
| onPrimaryContainer | #002A5C | — |
| secondary | #555F6D | — |
| onSecondary | #FFFFFF | — |
| secondaryContainer | #DDE2EC | onSecondaryContainer #131C28 |
| kcalGood | #1B7A3E | на surface 5.4:1 |
| goodContainer | #CDEED5 | текст #07371A → 10.7:1 |
| onGoodContainer | #07371A | — |
| kcalWarning | #8A5300 | на surface 6.3:1 |
| warnContainer | #FFDFBA | текст #402900 → 10.8:1 |
| onWarnContainer | #402900 | — |
| kcalOver | #B3261E | на surface 6.5:1 |
| overContainer | #FFDAD6 | onOverContainer #410002 → 13.3:1 |
| onOverContainer | #410002 | — |
| protein | #1565C0 | на surface 5.7:1 |
| proteinContainer | #D7E7FF | onProteinContainer #0A2E5C → 10.8:1 |
| onProteinContainer | #0A2E5C | — |
| fat | #A05A00 | на surface 5.3:1 |
| fatContainer | #FFE0BF | onFatContainer #4A2B00 → 10.2:1 |
| onFatContainer | #4A2B00 | — |
| carbs | #6A3CC7 | на surface 6.8:1 |
| carbsContainer | #E9DEFF | onCarbsContainer #26105C → 12.5:1 |
| onCarbsContainer | #26105C | — |
| stepsAccent | #00796B | на surface 5.3:1 |
| stepsContainer | #BFE9E2 | onStepsContainer #004038 → 8.9:1 |
| onStepsContainer | #004038 | — |
| srcHc / srcHcContainer / onSrcHcContainer | #005AC1 / #D7E3FA / #002A5C | 10.9:1 |
| srcSensor / container / on | #4F46B4 / #E2E0FF / #1B1760 | 12.2:1 |
| srcZip / container / on | #8A5300 / #F1E2C3 / #4A3617 | 9.0:1 |
| srcManual / container / on | #55595F / #E2E4E9 / #464A52 | 7.0:1 |
| ringTrack (декор) | #E8EAEE | — |
| scrim | #000000, 60% (#99000000) | диалоги/оверлеи |
| snackbarBg / snackbarText / snackbarAction | #2B2F36 / #F2F2F7 / #A8C7FF | 12.0:1 / 7.9:1 |
| bannerWarnBg / bannerWarnText | #FFF0DC / #5C3A00 | 9.1:1 |
| bannerErrBg / bannerErrText | #FFEBE8 / #7A1710 | 9.4:1 |
| link | #005AC1 | 6.5:1 |
| disabled content (on-surface 38%) | #191C20 @ 38% alpha | disabled вне требований контраста |

#### DARK

| Токен | HEX | Контраст-пара (проверено) |
|---|---|---|
| background | #101317 | onSurface → 14.5:1 |
| surface | #171A1E | onSurface → 13.6:1 |
| surfaceContainerLowest | #121418 | — |
| surfaceContainerLow | #1B1F24 | — |
| surfaceContainer | #1E2228 | onSurfaceVariant → 9.3:1 |
| surfaceContainerHigh | #272B31 | — |
| surfaceContainerHighest | #2F343B | — |
| onSurface | #E2E3E8 | — |
| onSurfaceVariant | #C2C6CE | на surface 10.2:1 |
| outline | #8E9199 | на surface 5.5:1 |
| outlineVariant | #44484F | 2.1:1 (декор-разделитель) |
| primary | #A8C7FF | на surface 10.2:1 |
| onPrimary | #002F5B | 7.9:1 |
| primaryContainer | #173253 | onPrimaryContainer #A8C7FF → 7.6:1 |
| onPrimaryContainer | #D7E3FA | — |
| secondary | #C2C7D2 / onSecondary #2C313C | secondaryContainer #424853 |
| kcalGood | #7FDB96 | на surface 10.4:1 |
| goodContainer | #0F3520 | текст kcalGood → 8.1:1 |
| onGoodContainer | #B9EDC8 | — |
| kcalWarning | #F6C177 | на surface 10.6:1 |
| warnContainer | #3C2A0A | текст kcalWarning → 8.4:1 |
| onWarnContainer | #FFDFBA | — |
| kcalOver | #FFB4AB | на surface 10.3:1 |
| overContainer | #4A1A15 | текст kcalOver → 8.5:1; onOverContainer #FFDAD6 |
| onOverContainer | #FFDAD6 | — |
| protein | #8AB6FF | на surface 8.5:1 |
| proteinContainer | #173A63 | текст protein → 6.9:1 |
| onProteinContainer | #A9C9FF | — |
| fat | #F0B479 | на surface 9.6:1 |
| fatContainer | #4A2F0A | текст fat → 6.8:1 |
| onFatContainer | #FFDEB2 | — |
| carbs | #C4A9FF | на surface 8.7:1 |
| carbsContainer | #33205E | текст carbs → 7.7:1 |
| onCarbsContainer | #E2D4FF | — |
| stepsAccent | #5FD6C2 | на surface 9.9:1 |
| stepsContainer | #0E3B34 | текст stepsAccent → 7.0:1 |
| onStepsContainer | #B6EEE4 | — |
| srcHc / container / on | #A8C7FF / #173253 / #D7E3FA | 7.6:1 |
| srcSensor / container / on | #BDBAFF / #2A2757 / #DDD9FF | 7.6:1 |
| srcZip / container / on | #E7C58B / #3C2F18 / #F1DFBB | 7.9:1 |
| srcManual / container / on | #B9BDC5 / #2A2E35 / #C2C6CE | 8.0:1 |
| ringTrack | #33373E | — |
| scrim | #000000, 70% (#B3000000) | — |
| snackbarBg / snackbarText / snackbarAction | #E5E1E6 / #322F35 / #004882 | 10.2:1 / 7.2:1 |
| bannerWarnBg / bannerWarnText | #3C2A0A / #F6C177 | 8.4:1 |
| bannerErrBg / bannerErrText | #4A1A15 / #FFB4AB | 8.5:1 |
| link | #A8C7FF | 10.2:1 |

#### AMOLED

Наследует DARK целиком; отличаются только поверхности:
background #000000 · surface #000000 · surfaceContainerLowest #000000 · surfaceContainerLow #0C0F12 · surfaceContainer #12151A · surfaceContainerHigh #191D22 · surfaceContainerHighest #21252B · outlineVariant #3A3E45 · ringTrack #1F2329.
Текстовые/семантические цвета идентичны DARK; контрасты перепроверены на #000000/#0C0F12: onSurface 16.4:1, kcalGood 12.5:1, kcalWarning 12.8:1, kcalOver 12.4:1, protein 10.2:1, fat 11.5:1, carbs 10.5:1, stepsAccent 11.9:1, onSurfaceVariant 11.2:1 — все ≥4.5:1.

Триада макросов (канон): белки = синий #1565C0/#8AB6FF, жиры = янтарный #A05A00/#F0B479, углеводы = фиолетовый #6A3CC7/#C4A9FF. Различимы при дейтеранопии/протанопии (синий vs янтарь vs фиолет не смешиваются; в любом случае макры всегда подписаны словом «Б/Ж/У» — цвет не единственный носитель смысла).

### 1.2 Типографика

Шрифт: системный Roboto (никаких загружаемых шрифтов в v1). Стиль-токены `MfType.*`. Все размеры sp.

| Токен | Размер/линия | Вес | Где |
|---|---|---|---|
| displayNumber | 34/40 | Medium + tabular | число ккал в центре кольца |
| headline | 24/32 | Regular | экраны-заголовки пустых состояний (редко) |
| titleLarge | 19/25 | Medium | заголовок TopAppBar |
| titleMedium | 16/22 | Medium | заголовок секции/карточки |
| titleSmall | 13/18 | Medium | подзаголовки карточек, имена товаров в EntryRow |
| bodyLarge | 16/22 | Regular | основной текст чата, значения форм |
| bodyMedium | 14/20 | Regular | текст списков, лейблы таблиц КБЖУ |
| bodySmall | 12/16 | Regular | вспомогательный текст, детали ошибок |
| labelLarge | 14/20 | Medium | текст кнопок |
| labelMedium | 12/16 | Medium | подписи чипов, label поля ввода |
| labelInline | 11/14 | Medium | текст в бейджах источника (минимальный размер в UI) |
| numberTable | 15/20 | Medium + tabular | цифры КБЖУ в строках/таблицах |
| numberSmall | 13/18 | Regular + tabular | граммы, «остаток ккал» |

Запрещено: текст < 11sp; вес Light/Thin; курсив в UI.
`MfType.tabularNums = TextFeature...` — применять ко всем `displayNumber`, `numberTable`, `numberSmall`.

### 1.3 Отступы (лесенка, база 4)

`MfSpace`: s1=4 · s2=8 · s3=12 · s4=16 · s5=20 · s6=24 · s8=32 · s10=40 · s12=48.

Правила применения:
- Горизонтальный отступ экрана (gutter): **s4=16** (списки Дневника, формы).
- Между карточками/секциями: **s4=16**; внутри карточки: **s3=12**; между группами настроек: **s6=24**.
- Вертикальный отступ первой карточки под TopAppBar: **s3=12**; нижней карточки над bottom bar: **s8=32** (чтобы не пряталось под FAB-зоной).
- Везде — только значения из лесенки; промежуточные 6/10/14/18 dp запрещены.

### 1.4 Радиусы

`MfRadius`: none=0 · xs=4 (бейджи источника) · sm=8 (чипы-фильтры, инпуты-числа) · md=12 (карточки, ToolCallCard) · lg=16 (bottom sheet, меню) · pill=50% (кнопки, чип граммовки) · circle (FAB, аватар, индикатор навбара).

### 1.5 Elevation / outline policy

Плоская модель: **тени нет** ни у списков, ни у карточек — иерархия тонами surfaceContainer* (Low→Highest). Исключения:
- Диалоги: tonal elevation 3 (поверхность surfaceContainerHigh + scrim §1.1), тень Material default.
- Modal bottom sheet: tonal 1 + верхняя кромка: drag-handle 32×4 dp `outlineVariant`, радиусы lg.
- Outlined-кнопка и TextField(outlined): рамка 1 dp `outline`, в фокусе 2 dp `primary` + label `primary`.
- TopAppBar/bottom bar: без тени; TopAppBar фон surface, при прокрутке не тонировать (фон постоянный — densité-решение).

### 1.6 Лестница иконок

`MfIcon`: inline=16.dp · bar=24.dp · hero=40.dp.
- TopAppBar и BottomBar: только 24.
- Список (ведущая/хвостовая иконка строки): только 24.
- Чипы, бейджи источника, инлайн-подсказки: только 16.
- Пустые состояния: hero 40.
Одна полоса = один размер. Stroke Material Symbols Rounded 400; filled — только у «активного» таба (индикатор) и статуса probe ✓.

### 1.7 Метрики компонентов (`MfSize`)

| Токен | Значение | Комментарий |
|---|---|---|
| hitMin | 48.dp | абсолютный минимум хита (правило доктрины) |
| btnVisual / btnHit | 40.dp / 48.dp | обычные кнопки: визуал 40, хит 48 |
| btnLargeVisual / btnLargeHit | 48.dp / 56.dp | первичные CTA листов («Добавить в завтрак», «Создать товар») |
| btnMinWidth | 64.dp | M3-минимум |
| iconBtnVisual / iconBtnHit | 40.dp / 48.dp | иконка-кнопки (24 в центре) |
| inputVisual / inputHit | 52.dp / 56.dp | TextField (outlined), включая label-вырез |
| rowListMin | 56.dp | минимальная высота строки списка/настроек |
| rowEntryMin | 64.dp | EntryRow дневника |
| chipVisual / chipHit | 32.dp / 48.dp | чипы (граммовка, режимы, фильтр) |
| badgeH | 20.dp | бейдж источника (иконка 12–16, текст labelInline, паддинг-x 6) |
| navBarH | 80.dp | M3 NavigationBar |
| topBarH | 64.dp | CenterAligned? нет — стандартный TopAppBar 64 |
| fabSize | 56.dp | FAB сканера |
| avatarSize / avatarHit | 40.dp / 48.dp | аватар в TopAppBar |
| ringD | 168.dp | KcalRing (см. §2.1, масштаб по fontScale) |
| ringStroke | 14.dp | дуга факта = трек |
| ringOverStroke | 4.dp | внешняя дуга перерасхода |
| dialogW / dialogMaxW | 312.dp / 560.dp | MfConfirm |
| sheetPeekHalf | 50% высоты экрана | ProductCard half-состояние |
| stepperBtn | 40.dp / 48.dp | −/+ граммов |
| sliderTrack | 4.dp (visual), хит 48 | |
| divider | 1.dp | цвет outlineVariant |
| switch | M3 default 52×32, хит 48 | |
| motionState / motionShort / motionMedium / motionLong | 100ms / 150ms / 250ms / 350ms | easing: standard `CubicBezier(0.2,0,0,1)`; ringSweep=600ms LinearEasing; при `Settings.Global.ANIMATOR_DURATION_SCALE==0` — анимации выключить (Compose `LocalAnimationSpec`-обёртка `MfMotion.anim()`) |

### 1.8 Стекло и воздух (вставка декабря 2026, требование владельца)

Поверх плоской модели §1.5 — стеклянные подложки карточек/панелей вместо жёстких
бордеров. Никаких новых цветов палитры §1.1: прозрачность — alpha существующих
ролей; единственный служебный литерал (цвет тени) живёт в токенах (§6.2 п.1/2).
Реализация: `Modifier.glassCard()` / `Modifier.glassIconPlaque()` в `:core:ui`
(`MfGlass.kt`), режим темы — из `LocalThemeMode`.

Токены (новые поля, `MfTokens.kt`; существующие не менялись):

| Токен | Значение | Комментарий |
|---|---|---|
| `MfGlass.fillLight` | 0.72f | alpha подложки light = surface × 0.72 |
| `MfGlass.fillDark` | 0.66f | alpha подложки dark/amoled = surfaceContainer × 0.66 |
| `MfGlass.edgeLight` / `edgeDark` | 0.55f / 0.16f | верхняя кромка 1dp: white × alpha |
| `MfGlass.edgeWidth` | 1.dp | ширина кромки |
| `MfGlass.edgeColor` | white | база кромки (alpha добавляется по теме) |
| `MfGlass.elevation` | 6.dp | мягкая тень под стеклом |
| `MfGlass.shadowColor` | rgba(20,22,30,0.10) | цвет тени (ARGB 0x1A14161E) |
| `MfRadius.card` / `shapeCard` | md / shapeMd | алиас карточного радиуса для glassCard |
| `MfSize.tabIcon` | 27.dp | оригинальные пиктограммы табов/FAB (диапазон 26–28) в хите 48 |
| `MfSize.avatarIcon` | 36.dp | зарезервирован (растровый аватар рисуется в avatarSize 40 без внутренних паддингов) |
| плашка иконки (dark) | surfaceContainerHigh × fillDark | в `glassIconPlaque`: на тёмной нав-панели тон surfaceContainer не читается |

Правила:
- Стекло: карточки приёмов пищи и блок кольца (Дневник), группы Настроек
  (вертикальные паддинги групп s5), лист тела оверлеев `MfOverlayScreen`
  (радиус lg), строки «Мои товары». FAB и структура навигации §3.0 не тронуты.
- Воздух (Дневник): ритм секций увеличен (отступы MealSection s1→s3, блок
  кольца отделён s8), внутренние паддинги карточек +s1 (s3→s4 / s1→s2).
- Читаемость цветных пиктограмм: под иконкой — скруглённая плашка surface
  alpha (`glassIconPlaque`, как подложка тайла); tint цветных растров не
  применяется (пак автора monochrome-устойчив только на нейтральной подложке).

---

## 2. СПЕЦИФИКАЦИИ КОМПОНЕНТОВ

### 2.1 KcalRing (`feature/diary/KcalRing.kt`)

```
            ╭───────────── 168 dp ╀────────────╮
            │      ╭──────────────────╮        │
            │   ╭──┤   ╭──────────╮   ├──╮     │  дуга трека 14dp, trackColor ringTrack
            │   │  │   │  1 840    │   │  │     │  дуга факта 14dp, cap=Rounded
            │   │  │   │ из 2 150  │   │  │     │  center: displayNumber + bodySmall
            │   │  │   │ − 310     │   │  │     │  + число остатка
            │   ╰──┤   ╰──────────╯   ├──╯     │
            │      ╰──────────────────╯        │
            ╰──────────────────────────────────╯
```
- Диаметр `ringD=168`; фактический `size = ringD × min(fontScale, 1.5)` (см. §5.3).
- Трек: полный круг stroke 14, `ringTrack`. Факт: дуга stroke 14, cap `Rounded`, угол = 360°×min(факт/норма,1), старт −90°.
- Цвет дуги: ≤80% нормы → `kcalGood`; 80–100% → `kcalWarning`; >100% → `kcalOver`.
- **Перерасход**: дуга факта = полный круг `kcalOver`; сверх — внешняя дуга `ringOverStroke=4`, отступ от основной 4dp, цвет `kcalOver`, угол = 360°×((факт−норма)/норма) (cap по углу до 330°); под числом — чип badgeH `overContainer/onOverContainer` «+310 ккал».
- Центр-стек (gap s1=4): `displayNumber` факт («1 840», tabular) → `bodySmall onSurfaceVariant` («из 2 150 ккал») → `numberSmall` остаток: до цели «осталось 310» (onSurfaceVariant) / после «перерасход 310» (kcalOver).
- Анимация: `ringSweep 600ms` при изменении факта; на reduced-motion — мгновенно.
- Accessibility: `mergeDescendants`, `contentDescription = "Съедено 1840 ккал из 2150, остаток 310"` — генерировать строкой.

Полоса макросов под кольцом (тот же блок): 3 сегмента-бара высотой 8dp, скругление pill, отступы между 4dp, каждый: фон `XContainer`, факт `X`, перерасход сегмента — поверх `kcalOver`; подписи строкой `bodyMedium`: «Б 96 / 120 г» и т.д., цвета цифр = `protein/fat/carbs`.

### 2.2 MealSection (`feature/diary/MealSection.kt`)

```
 Завтрак · 520 ккал                              [+]      ← header 40dp (visual), хит 48
 ┌ EntryRow ... ┐
```
- Header: `titleMedium` название приёма + `numberTable onSurfaceVariant` итог «· 520 ккал»; справа iconBtn «+» (визуал 40, иконка 24, хит 48) — открытие выбора продукта для этого приёма.
- Header sticky не делать. Между header и первой строкой s1=4. Секции разделяются s4=16.
- Пустой приём: строка-плейсхолдер высотой 40, `bodySmall onSurfaceVariant`, текст «Пусто» + inline-иконка 16.
- Порядок фиксирован: Завтрак, Обед, Ужин, Перекус.

### 2.3 EntryRow (`feature/diary/EntryRow.kt`, высота ≥ rowEntryMin=64)

```
 ┌───────────────────────────────────────────────────────────────┐
 │ [ProductImage 40]  Творог 5% «Домик» 90 г   [источник-бейдж]  │ titleSmall, в 1 строку ellipsize
 │  110 ккал · Б 14,9 · Ж 4,5 · У 3,3        14:32               │ bodySmall + numberTable
 └───────────────────────────────────────────────────────────────┘
```
- Слева — `ProductImage` 40×40 (§8.1: фото / поп-арт-заглушка / буква; v1.1). Паддинг-x s4, паддинг-y s3. Имя — `titleSmall onSurface`; вторая строка: ккал `numberTable`, макры `bodySmall onSurfaceVariant` с цветными точками 8dp (protein/fat/carbs — цвет + подпись буквой, см. принцип 8).
- Справа: `StepSourceBadge`-аналог `SourceBadge` (hc/sensor/zip/manual → §2.6 цвета; текст «OFF»/«ВВ»/«мой»).
- Swipe-влево (`SwipeToDismissBox`, material3): фон `kcalOver`, справа иконка 24 `trash` `onOverContainer`; порог срабатывания 50% ширины. После отпускания — строка исчезает, `Snackbar` (M3 SnackbarHost, якорь над bottom bar): текст «Запись удалена», action «Отменить» (`labelLarge snackbarAction`), duration 4000ms. Undo = отмена soft-delete.
- Долгое нажатие — не использовать. Edit — тапом по строке (открывает граммовку в режиме правки).
- Хит: вся строка 64dp ≥ 48.

### 2.4 ProductCardSheet (modal bottom sheet, `:feature:catalog` UI + оверлей app)

Два состояния одного листа (Saver-флаг `productSheet` / `gramsSheet` в `Overlays.kt`):

**A. Карточка товара (peek 50% → expanded)**
```
 ─── (drag handle 32×4) ──────────────────────────────  lg 16
 [ProductImage 72×72, sm 8 — фото/поп-арт/буква, §8.1]  Название товара, может в 2 строки      titleMedium
                     Бренд · штрихкод 4600...  (numberSmall)
 [бейдж источника]   «данные: Open Food Facts» bodySmall
 ┌ КБЖУ на 100 г ──────────────────────────┐  таблица 4 строки × 36dp:
 │ Калорийность   187 ккал                 │  лейбл bodyMedium onSurfaceVariant
 │ Белки          16,0 г                   │  число numberTable (цвет макроса)
 ...
 │ Порция         200 г                    │
 └─────────────────────────────────────────┘
 [ Искать ещё в источниках… ]  (text button, если найден не первым)
 [ Аналог по КБЖУ (ВкусВилл) ]  (text button, M3; ТЗ §6.3 VK-2)
 [ Добавить в дневник ]        MfButton large, полная ширина − gutters
 [ Сканировать ещё ] + «добавлено: N»  (v1.1, после добавления; §8.4)
```
- MISS-вариант (§4.2): заголовок «Товара нет ни в одном источнике», вместо таблицы — форма создания, CTA «Создать товар», чекбокс «Отправить в Open Food Facts» (виден только при заданном OFF-аккаунте).

**B. Граммовка (expanded)**
```
 Название  ·  187 ккал/100г
 ┌─ числовое поле 88×52 (grams, inputVisual) ─┐
 [− 40×40]            слайдер 0–500 г           [+ 40×40]   шаг степпера 5 г, long-press ×2
 Быстрые чипы (chipVisual 32, gap s2):  +10 г  +25 г  +50 г  +100 г   Порция 200 г
 (v1.1, A-M6) переключатель единиц «г | шт | мл» + множитель порции ×N (NumberPicker 1–20):
   при «шт/мл» grams = шт × portion_g (§4.2 user_products); предпросмотр пересчитывается мгновенно
 ┌ предпросмотр 52dp, surfaceContainer, md 12:
 │ 374 ккал · Б 32 · Ж 9 · У 6,6            numberTable
 │ Впишется в остаток: 310 − 374 → перерасход 64 ккал   bodySmall (kcalOver при перерасходе)
 └
 Ошибка: «Сначала укажите вес»   bodyMedium kcalOver, у поля
 [Добавить в Завтрак ▾]  MfButton large width-fill; ▾ — DropdownMenu приёмов,
                          дефолт по времени: <11:00 Завтрак, 11–16 Обед, 16–21 Ужин, else Перекус (ТЗ §5.3)
```

### 2.5 ToolCallCard (`feature/ai-chat`)

```
 ┌ surfaceContainer, md 12, паддинг s3 ───────────────────┐
 │ [иконка 16 wrench] myfit_diary_get          [312 мс]   │ titleSmall mono-подобный? нет: Roboto Medium
 │ день: 2026-12-13                                       │ bodySmall onSurfaceVariant (аргументы)
 │ ✓ Найдено 6 записей, итог 1 840 ккал                   │ bodySmall kcalGood / kcalOver(ошибка)
 └─────────────────────────────────────────────────────────┘
```
- Состояния: «Выполняется…» (progress-индикатор 16 inline), успех (✓-иконка 16 `kcalGood` + итог одной строкой), ошибка (`!` 16 `kcalOver` + русская строка ошибки).
- **Confirm-to-write** (только `myfit_diary_add`, ТЗ §7.3): вариант карточки с рамкой 1dp `outline`, заголовок «Ассистент предлагает запись в дневник», тело — что/сколько/в какой приём (числа numberTable), две кнопки рядом gap s2: «Отменить» (text, btnVisual 40/хит 48) и «Подтвердить» (filled, 40/48). До тапа «Подтвердить» — tool не исполняется; после — карточка переходит в success-вид с галочкой и строкой «Добавлено в Обед».

### 2.6 SourceBadge / StepSourceChip

- Форма: badgeH 20dp, radius xs, паддинг-x 6, иконка 12 (Material Symbols), текст labelInline.
- Шаги (Дневник, чип дня): `StepSourceChip` = chipVisual 32: иконка 16 + число шагов tabular + подпись источника:
  hc → srcHc, иконка `favorite` ; sensor → srcSensor, иконка `directions_walk`; zip → srcZip, иконка `folder_zip`; manual → srcManual, иконка `edit`.
  Контрасты пар «текст-на-контейнере» проверены ≥6.7:1 во всех темах (§1.1).
- Источник данных карточки (products): «OFF» (srcHc-пара), «ВВ» (srcSensor), «дамп» (srcZip), «мой товар» (srcManual). Рядом всегда текстовая подпись — цвет не единственный носитель.

### 2.7 NormsCard (`feature/settings/NormsCard.kt`)

Карточка surfaceContainer, md 12, паддинг s4. Строки расшифровки 40dp, `bodyMedium` / `numberTable` справа:
```
 Базовый обмен (Миффлин-Сан Жеар)      1 654 ккал
 Коэффициент активности (1.55)       × 1,55
 Норма поддержания                     2 564 ккал
 Цель: похудение (−15%)                −385 ккал
 ─────────── divider ───────────
 Итоговая норма                       2 179 ккал   ← titleMedium + numberTable 20sp Medium tabular
 Макросы: Б 163 · Ж 73 · У 218 г      bodySmall
```
Кнопка «Переопределить норму» (text button, открывает числовое поле `target_kcal_override`; при переопределении строка итога помечается «вручную»).

### 2.8 ProbeStageList (Настройки LLM / «перепроверить» в чате)
Список из **5 этапов** модели `ProbeStage(name, ok, detail)` — порядок канон (v1.1): `models → generation → tool_calling → json_mode → vision`. Строка 44dp (хит не нужен — не кликабельна; паддинг-y s2): иконка-статус 16 слева (`hourglass_empty` ожидание / `progress` 16 spin / `check_circle` 16 `kcalGood` / `error` 16 `kcalOver`), имя этапа `labelLarge` (переводы copy: «Каталог моделей», «Генерация», «Вызов инструментов», «JSON-режим», «Зрение»), справа время «0,8 с» `numberSmall`, ниже `detail` `bodySmall onSurfaceVariant` в 1 строку ellipsize. Vision-этап: показывается превью тест-картинки 400×200 «КБЖУ: 250 ккал» и распознанный ответ (ТЗ §7.2 п.6).
Итог-плашка при fallback модели: warnContainer «Модели запрошенной нет — выбрана <id>».
Ошибочный итог: `finishReason == length` → строка copy «Модель израсходовала бюджет на рассуждение. Выберите модель без deep-thinking.»

### 2.9 McpServerCard (Настройки → MCP)

Карточка surfaceContainerHigh, md 12, паддинг s3; высота ≥ 88.
```
 [иконка 24 dns]  ВкусВилл                       [switch 52×32, хит 48]
 mcp.vkusvill.ru/mcp               bodySmall onSurfaceVariant ellipsize
 [✓ 12 инструментов]  [read-only]   [Проверить]  [Изменить]
  badge kcalGood      badge neutral  text-кнопки 40/48, gap s2
```
Состояния: проверка идёт (инлайн-спиннер 16 у «Проверить»); ошибка — строка `bannerErrText` `bodySmall` «Сервер недоступен: таймаут»; выключен — вся карточка 38% alpha по контенту, switch off. Токен показывать замаскированным: `abcd…` (правило ТЗ §10).

### 2.10 Общие кнопки/инпуты

- `MfButton(variant: Filled|Tonal|Outlined|Text, size: Normal|Large)` — высота btnVisual|btnLargeVisual, хит 48|56, паддинг-x s4, radius pill, мин. ширина 64, `labelLarge`. Disabled: content 38% alpha, no-ripple.
- `MfTextField(outlined, label, supportingText/errorText)` — высота inputVisual 52 (описание под полём +6+12), label врезается в рамку (M3 OutlinedTextField без изменений, но `errorText` = `kcalOver` + иконка 16), клавиатуры: цифры — `KeyboardType.Decimal` с `Number`-локалью RU (запятая).
- Иконка-кнопки: `MfIconButton` — визуал 40, хит 48, contentDescription обязателен (RU): «Добавить запись», «Удалить», «Вспышка», «Ввести код вручную».

---

## 3. ЭКРАННЫЕ РАСКЛАДКИ

### 3.0 Навигация — финальное решение (FROZEN, см. FD-1)

Низ: **NavigationBar 80dp с ТРЕМЯ пунктами + центральный FAB-сканер 56dp** (центр bar, круг, `primaryContainer`/`onPrimaryContainer`, иконка 24 `qr_code_scanner`):

```
 ┌──────────────────────────────────────────────────────┐
 │  [Дневник]   [Ассистент]   ╭────╮  [Настройки]       │  NavigationBar surface
 │   book        smart_toy    │скан│    tune            │  active: pill 64×32 primaryContainer + иконка filled 24
 │                            ╰────╯                    │  label labelMedium 12
 └──────────────────────────────────────────────────────┘
```
- Профиль — **не таб**: кнопка-аватар 40 (хит 48) в правом конце TopAppBar Дневника (иконка-инициалы, `person`). Тап → состояние таба `profile` (back возвращает на дневник).
- Сканер — полноэкранный оверлей из FAB (`scannerOpen` Saver-флаг), не таб.
- Обоснование: 5 пунктов навбара разрешили бы, но Сканер — не «место», а одноразовое действие (скан→лист→возврат), профиль — низкочастотный (заполняется один раз). 3 пункта + FAB дают самую частую цель (дневник) слева и скан под большим пальцем по центру; пустой таб Ассистента до настройки LLM не удаляем (ТЗ §9.2 требует незакрытый таб).
- Порядок слева направо заморожен: Дневник | Ассистент | [скан-FAB] | Настройки.
- Профиль-экран занимает тот же слот TopAppBar: аватар заменяется на «Назад» (стрелка 24).
- **Вставка декабря 2026 (требование владельца, §1.8):** структура и порядок
  навигации не меняются; Material-иконки навигации заменены оригинальными
  пиксель-арт пиктограммами автора (pack `myfit_ui_*`, `:core:ui` drawable-nodpi):
  Дневник=`myfit_ui_diary`, Ассистент=`myfit_ui_assistant`, скан-FAB=`myfit_ui_scan`,
  Настройки=`myfit_ui_settings`, аватар TopAppBar=`myfit_ui_profile` (круглая
  обрезка). Размер пиктограмм в табах/FAB — 27dp (`MfSize.tabIcon`) на стеклянной
  плашке surface alpha (`glassIconPlaque`, §1.8) внутри хита 48; tint нет.

### 3.1 Дневник (таб по умолчанию)

```
 ┌ TopAppBar 64dp ──────────────────────────────────────┐
 │ [‹ 12 дек]        13 декабря 2026        [аватар 40] │ заголовок date «13 декабря», titleLarge; ‹› — стрелки-кнопки 40/хит48 «Предыдущий день/Следующий день»; смена дня свайпом по контенту — нет (конфликт со swipe-удалением)
 ├─ (баннер no-network / doze, §4, height 48, поверх) ──┤
 │ ┌ card surfaceContainer md12, паддинг s4 ──────────┐ │ y: topBar+12
 │ │            KcalRing 168 (центр блока)            │ │
 │ │   [Б 96/120] [Ж 61/73] [У 210/269] макрос-полоса │ │ после кольца s4
 │ │   [чип-шаги 7 812 · hc]      [пусто если нет]   │ │ s4 выше
 │ └──────────────────────────────────────────────────┘ │
 │ Завтрак · 520 ккал                              [+]  │ секция-хедер 40/48
 │ ┌ EntryRow 64 (ProductImage 40 слева) ┐ ...           │ v1.1 §8.1
 │ Обед · 810 ккал                                 [+]  │ s4 перед каждой секцией
 │ ...                                                  │
 │ (плашка «Отменить план · осталось 20 ч» под кольцом, │ batch undo 24ч, §8.2, если день содержит batch)
 │ (bottom spacer 32 над nav bar)                       │
 └ [Дневник] [Ассистент] (скан) [Настройки] ────────────┘
```
- FAB «+» как отдельная кнопка НЕ ставим — «+» есть в каждом MealSection (ТЗ «+» → поиск/скан/ручной: внутри секции открывается BottomSheet выбора: **чипы «Частые» + «Повторить вчерашний приём» (v1.1, §8.3)** / «Поиск товара» / «Сканировать» / «Ручная запись»; лист: 3 строки × 56 + поток чипов, иконки 24).
- Empty state (день без записей): под кольцом герой-иконка 40 `restaurant` onSurfaceVariant, `bodyLarge` «Записей пока нет», `bodySmall` «Нажмите «+» в приёме пищи, чтобы добавить первый продукт».
- Error state: дневник читает локальную БД — ошибки сети не касаются ядра; поиск из «+» офлайн помечается чипом «локально» (§4.1).
- Кольцо и макрос-полоса скроллятся вместе со списком (не sticky).

### 3.2 Профиль

```
 TopAppBar: [←] Профиль
 ┌ Форма (поверх carдочек-групп, md12) ────────────────┐
 │ Пол            [Мужской ▾]  segmented 2 кнопки 40/48 │
 │ Дата рождения  [12.05.1990 ▾] date-picker M3         │
 │ Рост, см       [182        ]  input 52               │
 │ Активность     [1,55 — умеренная ▾] Dropdown 5:      │
 │                 1,4 низкая · 1,55 · 1,7 · 2,0 · 2,4  │
 │ Формула        [Миффлин-Сан Жеар ▾ | Хэрис-Бенедикт] │
 │ Цель           [Похудение ▾] (Похудение/Поддержание/Набор)
 │ Коррекция, %   [−15 | слайд −25..+20, шаг 5 ]        │
 └──────────────────────────────────────────────────────┘
 ┌ NormsCard §2.7 ┐ (+ строка «+ активность сегодня» при тумблере §8.7; bannerErrBg пола РПП при override <1200/1500)
 (v1.1) [Тумблер «Норма по активности дня»] switch-строка под NormsCard (§8.7)
 ┌ Карточка веса ──────────────────────────────────────┐
 │ Вес                          [30 дн] [90 дн]  чипы32 │
 │ Canvas-график 96dp: линия stepsAccent 2dp, точки 4dp │ сетка горизонт. 3 линии outlineVariant 1dp
 │  + EMA-7 пунктир + линия цели «цель» (v1.1, §8.7)    │ при плато 14 дней ±5% — bannerWarnBg «14 дней без движения»
 │ 82,4 кг      min/max подписи bodySmall numberSmall   │ долгое нажатие на точку — правка веса за дату
 │ [ + Взвеситься ] text-button; диалог: input Decimal  │
 │   «кг» + подсказка «Данные Health Connect не требуются» │
 │ Цель: [ 78,0 кг ] input 52 (goal_weight_kg, v1.1)    │
 └──────────────────────────────────────────────────────┘
 ┌ % жира (v1.1): поле + support-строка источника («вручную»/«оценка по фото» warn) │
 │  + кнопка-калькулятор US Navy (ручные шея/живот/бедро) │ + вход «Визуальная оценка» §7.4 (при vision+гейт)
 ┌ «Приоритетные зоны»: поток чипов выбранных зон (§7.5) │ пустое — текст + «Выбрать»
 ┌ «Неделя»: adherence-свод (дни с ≥3 приёмами N/7, попадание в норму %) — v1.1, ТЗ §9.2
 [ Импорт данных (ZIP Huawei Health) ] rowListMin 56 + chevron 24
```
- Валидация: ошибка под полём (`kcalOver`, bodySmall) — «Укажите рост от 100 до 250 см», «Дата рождения в будущем» и т.п.; сохранение мгновенное поblur без кнопки «Сохранить».
- **Анкета (v1.2, анкета владельца 13.12):** ниже основной формы — заголовок «Анкета для точных оценок (необязательно)» (titleMedium) в той же прокрутке: чипы одиночного выбора (FilterChip, повторный тап снимает) для типа активности (Офисная/На ногах/Физическая/Сменная), перекусов, алкоголя, курения, стиля питания, готовки; степперы «−/+» (хит 48dp) для приёмов пищи 2–6, воды 0–15, сна 0–14 (шаг 1, подпись «часов»); «Нелюбимые продукты (через запятую)» — OutlinedTextField; «Типичные блюда» — поле ввода + кнопка «Добавить», выбранные блюда — chip-облако с удалением по тапу (хранение JSON-массивом). Все поля необязательны; «Сохранить» валидирует только основные поля, анкету пишет как есть (пустое → NULL).
- Empty state: профиль пуст → форма открыта с дефолтами, NormsCard заменён плейсхолдером «Заполните профиль — норма рассчитается автоматически» (bodyMedium onSurfaceVariant, 56dp).

### 3.3 Сканер (полноэкранный оверлей, порт ScannerScreen)

```
 ┌ статус-бар прозрачный, scrim сверху 20% ─────────────┐
 │ [× 40/48]            Сканирование         [⚡40/48]  │ TopBar поверх камеры: scrim-подложка градиент #B3000000→transparent 88dp
 │                                                      │
 │        ┌─────────── видоискатель ───────────┐        │ центр: квадрат min(70%w,70%h−88), 4 уголка 32dp×4dp white,
 │        │                                    │        │ скан-линия sweep 240dp×2dp #A8C7FF loop 1600ms
 │        └────────────────────────────────────┘        │ стоп-кадр 2 кадра-подтверждения → вспышка-свип → 900ms → лист
 │  Кадр никуда не отправляется — декодирование на устройстве   ← bodySmall white80%, снизу над футером
 │ [ Галерея 56 fill-tonal ]   [ Ввести код вручную 56 text ]  │ футер 96dp, scrim низ 40%
 └──────────────────────────────────────────────────────┘
```
- Разрешения: нет CAMERA → экран-объяснение (герой 40 `photo_camera`, copy «Для сканирования нужен доступ к камере», кнопка «Разрешить»).
- Fallback галерея (`decodeBitmap`) и ручной ввод (диалог: числовое поле 8–14 цифр; copy ошибки «Штрихкод должен содержать от 8 до 14 цифр») — обязательны (R8).
- После успеха → ProductCardSheet поверх затемнённого превью (скан stays до закрытия листа).
- MISS → состояние «Создать товар» листа (§2.4A-MISS).

### 3.4 Ассистент

```
 TopAppBar 64: [Ассистент]        [chip: llama-70b @ 131072]  [⟳ 40/48]
    чип модели: chipVisual, chip bg surfaceContainerHigh, текст labelMedium tabular (id + @ctx), тап → лист выбора эндпоинта; ⟳ = повтор probe (открывает лист с ProbeStageList)
 ┌ лента чата, gutter s4, bubble-gap s2, группа-gap s4 ┐
 │ user:     правый bubble primaryContainer, onPrimaryContainer,
 │           radius lg, но нижний-правый 4; паддинг s3; bodyLarge
 │ assistant: левый bubble surfaceContainer, radius lg (низ-левый 4);
 │            markdown-подобный текст — без rich-форматирования в v1, просто текст
 │ tool-card: ToolCallCard §2.5, на всю ширину ленты
 └──────────────────────────────────────────────────────┘
 ┌ Composer 56..max144: TextFieldOutlined multilane (placeholder «Спросите про дневник…»)
   [иконка-отправки iconBtn 40/48, disabled 38% пока пусто]  ┘ safe-area bottom + s2
```
- Empty state (LLM не настроен): герой 40 `smart_toy`, titleMedium «Ассистент не настроен», bodyMedium «Добавьте эндпоинт в Настройках — любой OpenAI-совместимый», кнопка MfButton Filled «Открыть настройки» (48/56) → таб Настройки.
- Streaming-индикатор: три точки в левом bubble (анимация 600ms loop; off при reduced-motion).
- Строки ошибок (копия InferenceError → UI): «Нет сети», «Эндпоинт отклонил ключ», «Превышен лимит запросов, повторить через N с», «Сервер недоступен». Ошибка = bubble-карточка overContainer + кнопка-текст «Повторить».
- Модельный чип при не-подтверждённых tools: дописывать бейдж «без инструментов» (warnContainer).

### 3.5 Настройки

Единый скролл-список групп; заголовок группы `titleMedium`, паддинг-x s4, группы s6. Строка строки=rowListMin 56, иконка 24 слева, value `bodyMedium onSurfaceVariant` справа, chevron 24.

```
 Профиль            →(тот же экран Профиля)
 ── ИИ-ассистент ──────────────────────────────
 Эндпоинты                          список карточек:
 ┌ llm card surfaceContainerHigh md12 ────────────────┐
 │ [ключ 24] api.deepseek.com      [switch]           │ base_url без схемы, ellipsize middle
 │ модель: deepseek-chat @ 65536      [Настроить] [Проверить]
 │ (после «Проверить» — модалка ProbeStageList §2.8 + выбор модели из каталога; выбор модели ТОЛЬКО после успешного probe — пока — кнопка «Выбрать модель» disabled с supporting «Сначала проверьте подключение»)
 │ [ + Добавить эндпоинт ] text-button 56
 ── MCP-серверы ───────────────────────────────
 [McpServerCard ВкусВилл]  [McpServerCard DaData (выкл, «добавьте ключ DaData»)]
 [ + Добавить сервер ]
 ── Шаги и здоровье ───────────────────────────
 Здоровье: Health Connect      → карточка статуса: доступен(✓ kcalGood)/недоступен(§4.3)
 Счётчик устройства (FGS)      [switch] + строка-подсказка «Требует разрешения на активность»
 Онбординг батареи             → карточка-инструкция §4.4 (видна при активном FGS)
 Импорт ZIP Huawei Health      → выбор файла, прогресс-лист, «импорт завершён: 87 дней»
 Ручной ввод шагов             → диалог input Integer + дата
 ── Open Food Facts ───────────────────────────
 Аккаунт OFF                   [логин]/[Не задан]; модалка: user_id+password (Keystore),
                               supporting: «Нужен для отправки новых товаров в Open Food Facts. Пароль хранится в защищённом хранилище устройства.»
 Отложенная отправка           «3 в очереди · последняя ошибка: таймаут» → детальный лист
 Офлайн-каталог                «срез RU: 38 015 товаров · 2026-11» [Перескачать (Wi-Fi)]
 ── Напоминания (v1.1, §8.6) ──────────────────
 Запись ужина        [switch] [21:30 чип→TimePicker]
 Взвешивание         [switch] [08:00 чип→TimePicker]
 ── Данные (v1.1, §8.5) ───────────────────────
 Мои товары          → CRUD user_products (+бейдж «override»), счётчик «N товаров»
 Незаполненные коды  → список scan_miss_queue «N кодов» (§8.4)
 Импорт (JSON)       → SAF-выбор файла; плашки про ключи/канон (§8.5)
 Экспорт (JSON)      → версионный round-trip, свои таблицы, без секретов
 Экспорт (CSV)       → читательский выгон дневника
 О приложении                  → AboutScreen: лицензии (CameraX Apache-2.0, zxing-cpp Apache-2.0, ODbL-атрибуция «Данные: Open Food Facts (ODbL), ВкусВилл», версия 0.1.0 (1))
```

---

## 4. СОСТОЯНИЯ ВЗАИМОДЕЙСТВИЯ

### 4.1 Баннер «нет сети»
Полноширинная плашка под TopAppBar (не snackbar — состояние длительное): высота 48, `bannerWarnBg/bannerWarnText`, иконка 24 `wifi_off` + `bodyMedium` «Нет сети — дневник и локальный поиск работают» + action text «Повторить» (хит 48). Показывается при `connectivity == offline`, скрывается сама. Результаты каталога офлайн получают чип badgeH «локально» (srcManual-пара).

### 4.2 MISS → создание товара
См. §2.4A-MISS. Copy формы: поля «Название*», «Штрихкод (только чтение)», «Ккал на 100 г*», «Белки/Жиры/Углеводы, г», «Порция, г». Ошибки: «Укажите калорийность», «Название обязательно». Чекбокс «Отправить в Open Food Facts» + `bodySmall` «Вы соглашаетесь опубликовать данные под лицензией ODbL» (виден при аккаунте OFF). CTA «Создать товар» (large, fill) — создание локального user_products мгновенно; отправка в очередь с статус-строкой «Добавлено в очередь отправки».

### 4.3 HC недоступен (Huawei)
В Настройках «Здоровье»: карточка warnContainer md12 паддинг s3: иконка 24 `directions_walk` `kcalWarning`, заголовок titleMedium «Здоровье: датчик устройства», bodyMedium «Health Connect на этом телефоне недоступен. Шаги считаем встроенным счётчиком.» + кнопка text «Настроить счётчик» → §4.4.
В Дневнике при FGS-выключенном: баннер (§4.1 стиль, warn) «Шаги не считаются — запустить счётчик», action «Запустить» (запрашивает ACTIVITY_RECOGNITION + старт FGS).

### 4.4 Doze/battery-онбординг и предупреждение
Онбординг-карточка (Настройки → после включения FGS): чек-лист 3 строки × 56: «Разрешение „Физическая активность“ выдано» ✓/✗; «myfit в списке не оптимизировать батарею» + кнопка «Открыть настройки батареи»; «Автозапуск в Phone Manager разрешён» + «Открыть Phone Manager». Статусы — иконки 16 `check_circle`/`error`.
Предупреждение о пропуске (Дневник, если нет обновления шагов >24ч при активности экрана): bannerWarnBg «Возможно, шаги не считались ночью. Импортируйте данные или введите вручную.» actions «Импорт» / «Ввести».
OFF 429 (в детализации очереди): «Сервер Open Food Facts ограничил запросы, повторим через 42 с».

---

## 5. ДОСТУПНОСТЬ И ПЛОТНОСТЬ

### 5.1 Контраст (проверено расчётом WCAG 2.x relative luminance, декабрь 2026)
Все пары «текст-на-фоне» §1.1: min зафиксированный 4.5:1 (наименьшие: kcalGood light 5.31, fat light 5.31, srcZip dark 7.9, macro-chips dark 6.76). Значимые non-text (рамки, иконки контролов, дуга кольца): ≥3:1 через `outline` (light 4.5, dark 5.5, на black ≥3). Декоративные разделители/ringTrack вне порога — не несут смысла (значения всегда дублированы текстом).
Комбинации запрещены: текст `outline` на `surfaceContainerHigh` и темнее — только `onSurfaceVariant`.

### 5.2 Тач-цели
Все интерактивы — 48×48 минимум (визуал меньше — расширяем хит: кнопки 40/48, чипы 32/48, бейджи НЕ кликабельны, переключатели табов 64×32 индикатор сидят в слайсе навбара 80dp ≥48). Расстояние между соседними хитами ≥8dp (s2). Swipe-удаление имеет альтернативу: долгое нажатие не используем — вместо этого Edit-строка → кнопка «Удалить» в листе граммовки (drag-alternative по checklist доктрины).

### 5.3 Масштаб шрифта (fontScale до 2.0)
- Все размеры sp (не dp) — текст масштабируется системой; контейнеры — wrap/expand.
- KcalRing: диаметр `168 × min(fontScale, 1.5)`, центральный текст `displayNumber × min(fontScale,1.3)`, autosize-фолбэк −10% до fit.
- EntryRow: min-height 64 превращается в wrap (тексты в 2 строки), имя эллипсится в 1 строку всегда, ккал не эллипсится (перенос).
- TopAppBar title при scale ≥1.5 → `titleMedium`; высота bar остаётся 64 (M3 behavior), длинная дата «13 декабря 2026» сокращается до «13 дек».
- Bottom bar: подпись таба при scale ≥1.3 скрывается (иконка + contentDescription) — стандартное M3-поведение NavigationBar, фиксируем как ожидаемое.
- Диалоги: ширина min(312, экран−48), далее растут по высоте со скроллом.
- Тест-кейс DoD: при fontScale 2.0 ни один экран не имеет горизонтального скролла и обрезанного текста контролов.

### 5.4 Прочее
- Reduced motion (animator duration scale 0): ring sweep, sweep-линия сканера, спиннеры → статичные состояния; сканер-свип заменяется статичной линией.
- TalkBack: порядок = визуальный; все icon-buttons имеют RU contentDescription; кольцо — один узел с развёрнутым описанием (§2.1); swipe-подтверждение анонсируется «Проведите влево для удаления» на первой строке списка.
- Цвет — не единственный канал: макросы с буквами Б/Ж/У, источники с подписями, ошибка с иконкой+текстом.

---

## 6. МАППИНГ В КОД (:core:model + :core:ui)

### 6.1 Имена, которые кодеры используют дословно

`:core:model` — `ru.myfit.model.theme`:
```kotlin
// палитра: одно поле = один токен §1.1 (hex как в таблицах)
data class MfPalette(/* surface, background, onSurface, ... — ровно имена §1.1 */)
val MfLightPalette: MfPalette
val MfDarkPalette: MfPalette
val MfAmoledPalette: MfPalette
enum class MfThemeMode { System, Light, Dark, Amoled }
```

`:core:ui` — `ru.myfit.ui`:
```kotlin
object MfSpace   { val s1 = 4.dp; val s2 = 8.dp; val s3 = 12.dp; val s4 = 16.dp
                   val s5 = 20.dp; val s6 = 24.dp; val s8 = 32.dp; val s10 = 40.dp; val s12 = 48.dp }
object MfRadius  { none=0.dp; xs=4.dp; sm=8.dp; md=12.dp; lg=16.dp; pill }
object MfIcon    { inline=16.dp; bar=24.dp; hero=40.dp }
object MfSize    { hitMin=48.dp; btnVisual=40.dp; btnHit=48.dp; btnLargeVisual=48.dp;
                   btnLargeHit=56.dp; inputVisual=52.dp; rowListMin=56.dp; rowEntryMin=64.dp;
                   chipVisual=32.dp; badgeH=20.dp; navBarH=80.dp; topBarH=64.dp; fabSize=56.dp;
                   ringD=168.dp; ringStroke=14.dp; ringOverStroke=4.dp; dialogW=312.dp;
                   dialogMaxW=560.dp; avatarSize=40.dp; stepperBtn=40.dp }
object MfMotion  { stateShort=100; short=150; medium=250; long=350; ringSweep=600 /*ms*/;
                   val StandardEasing = CubicBezierEasing(0.2f,0f,0f,1f) }
object MfType    { displayNumber, headline, titleLarge, titleMedium, titleSmall,
                   bodyLarge, bodyMedium, bodySmall, labelLarge, labelMedium, labelInline,
                   numberTable, numberSmall; val tabularNums: TextStyle → с FontFeature tnum }
@Composable fun MyFitTheme(mode: MfThemeMode, content: ...)     // по образцу MaTheme
@Composable fun MfButton(variant, size, onClick, modifier, content) // высота из MfSize, хит-правило внутри
@Composable fun MfIconButton(icon, contentDescription, ...)      // 40/48
@Composable fun MfTextField(...)                                  // 52, error-строка
@Composable fun MfConfirm(title, text, confirmLabel, onConfirm, onDismiss) // диалог 312/560
@Composable fun MfOverlayScreen(...)                              // fullscreen-обёртка сканера
object MfIcons   // Material Symbols Rounded: names: diary_add=Plus, scan=QrCodeScanner, ...
@Composable fun KcalRing(factKcal, targetKcal, modifier)          // feature/diary, но токены только Mf*
```

### 6.2 Правила имплементации
1. `Color(0xFF...)` вне `MfLightPalette/MfDarkPalette/MfAmoledPalette` — запрещены (detekt/lint-правило: custom rule или review-gate).
2. Любое `.padding(...)`/`height(...)`/`width(...)` — из `MfSpace/MfSize`; литералы вне токенов — только внутри файлов токенов и wireframe-специфичных констант компонента (например, скан-линия 240dp — приватный `private val` в ScannerScreen).
3. Кнопки — только `MfButton/MfIconButton`; прямые `Button{}`/`IconButton{}` в feature-коде запрещены.
4. Тема: компоненты получают цвета исключительно через `LocalMfPalette` (CompositionLocal, кладёт MyFitTheme), не через `MaterialTheme.colorScheme` (маппинг M3 colorScheme = MfPalette для нативных M3-компонентов: NavigationBar, Snackbar, DatePicker наследуют тему через ColorScheme, построенный из той же MfPalette — единственный источник правды).
5. Числовые Text — `MfType.numberTable/numberSmall/displayNumber` (tabular уже внутри).
6. Русские copy-строки — в `feature/*/ui/strings.xml` каждой фичи; код не хранит литералы; все строки §2–§4 этого документа — дословный канон copy.

---

## 7. ТАБЛИЦА ЗАМОРОЖЕННЫХ РЕШЕНИЙ (FROZEN DECISIONS)

| # | Вопрос | Решение (frozen) |
|---|---|---|
| FD-1 | Навигация: 5 табов vs иначе | Bottom bar = 3 пункта (Дневник/Ассистент/Настройки) + центральный FAB Сканер; Профиль — аватар в TopAppBar Дневника. Таб «Профиль» не создаётся |
| FD-2 | FAB «+» в Дневнике | Отдельного FAB «+» нет; «+» в хедере каждого MealSection → лист «Поиск/Скан/Ручная» |
| FD-3 | Тема AMOLED | Четвёртый режим темы (не «тёмная+чёрный»), поверхности §1.1, выбор в Настройках |
| FD-4 | Триада макросов | белки #1565C0/#8AB6FF, жиры #A05A00/#F0B479, углеводы #6A3CC7/#C4A9FF (+light/dark контейнеры §1.1), всегда с буквами Б/Ж/У |
| FD-5 | Цвет кольца по зонам | ≤80% kcalGood, 80–100% kcalWarning, >100% kcalOver + внешняя дуга перерасхода 4dp |
| FD-6 | Хит-правило | 48dp безусловный минимум; визуал может быть меньше; кнопки 40/48, large 48/56 |
| FD-7 | Тени | Теневая модель отключена; иерархия тонами surfaceContainer*; тень только dialog/sheet |
| FD-8 | Шрифт | Системный Roboto; tabular tnum для всех числовых токенов MfType |
| FD-9 | Пустой Ассистент | Таб остаётся, empty-state + CTA «Открыть настройки» (не скрытый таб) |
| FD-10 | Switch-удаление записи | Swipe-влево + snackbar «Отменить» 4000ms; не-свайп альтернатива — кнопка «Удалить» в листе правки |
| FD-11 | Выбор приёма при добавлении | Дефолт по времени (<11 завтраку, 11–16 обед, 16–21 ужин, else перекус) + Dropdown «Добавить в <приём>» |
| FD-12 | Граммовка | Поле Decimal + слайдер 0–500 + степпер ±5 + чипы +10/+25/+50/+100 г + «Порция Ng» |
| FD-13 | Модель LLM в чате | Чип «id @ ctx» в TopAppBar; выбор модели только после probe; ⟳ = повтор ProbeStageList |
| FD-14 | Tool-запись в дневник | ToolCallCard confirm-вариант: «Отменить»/«Подтвердить», без тапа нет записи |
| FD-15 | Разметка «Честного ЗНАКА» | В UI показывается только найденный товар; криптохвост/серийник не рендерятся нигде |
| FD-16 | Сканер-оверлей | Полноэкранный, TopBar/футер на scrim-градиентах; видоискатель квадрат min(70%w, 70%h−88) |
| FD-17 | Бейджи источников | 4 пары light/dark §1.1 + текстовые подписи «OFF/ВВ/дамп/мой», «hc/sensor/zip/manual» |
| FD-18 | Диалоги | Ширина 312dp (phone), max 560; через MfConfirm; scrim 60/70% |
| FD-19 | Иконки | Material Symbols Rounded, ladder 16/24/40, одна лестница на полосу, filled только active |
| FD-20 | fontScale 200% | sp везде; кольцо растёт до ×1.5; подписи таба скрываются ≥1.3; запрет горизонтального скролла |
| FD-21 | OFF-аккаунт поле | password masked, Keystore, supporting-текст про лицензию; без аккаунта чекбокс «отправить в OFF» скрыт |
| FD-22 | Sanner manual fallback | Диалог ручного ввода 8–14 цифр всегда доступен (кнопка футера) — R8 |
| FD-23 | Кнопка сохранения Профиля | Нет; автосохранение по blur/pick; ошибки под полём |
| FD-24 | Плотность | Одна плотность (компактная), no-conditional density; gutters 16 |
| FD-25 | Анимации | Тайминги MfMotion только; reduced-motion гасит sweep/scale-анимации |
| FD-26 (v1.1) | Превью товара | ProductImage 3 состояния: фото → PopArtIcon (детермин-заглушка, палитра вне темы) → буква; никогда пустой слот |
| FD-27 (v1.1) | Зоны тела в v1 | Только ручные чипы low/medium; high, AI-подсветка и векторный оверлей — НЕ в v1 |
| FD-28 (v1.1) | Превью плана питания | Отдельный sheet §8.2 с дельтой «итог vs бюджет»; undo батча — плашка 24 ч в дне |

---

## 8. DoD-ЧЕКЛИСТЫ ПО ЭКРАНАМ (acceptance для кодеров)

### Дневник
- [ ] Кольцо: 3 зоны цвета + перерасход (внешняя дуга + чип «+N ккал») — скрин-тест на 0%, 50%, 95%, 110%.
- [ ] Макрос-полоса: перерасход сегмента виден цветом И подписью.
- [ ] EntryRow ≥64dp, swipе-удаление + undo-snackbar 4000ms + кнопка «Удалить» в листе.
- [ ] Смена дня стрелками ≤ 2 тапа; заголовок-дата RU-формат; пустой день = empty-state копия.
- [ ] Чип шагов с иконкой источника (4 варианта); при FGS-off — doze-баннер с действием.
- [ ] TalkBack: кольцо=1 узел; порядок обхода = визуальный. fontScale 2.0 без гориз. скролла.
- [ ] Все цвета из MfPalette, отступы из MfSpace (проверка grep на литералы dp).

### Профиль
- [ ] Форма: 7 полей, валидации RU, автосохранение, NormsCard пересчитывается мгновенно (MSJ/HB, 5 КФА, −25..+20).
- [ ] Вес: график 30/90d чип-переключатель, min/max подписи, «+ Взвеситься» диалог (Decimal, 20–400).
- [ ] Нормы: «Переопределить норму» → override + метка «вручную».
- [ ] Пустой профиль — плейсхолдер NormsCard; ошибок сети нет (локально).

### Сканер
- [ ] Двухкадровое подтверждение → стоп-кадр → 900ms → лист (порт-тайминги сохранены).
- [ ] Нет камеры: rationale + «Разрешить»; без CAMERA crash-free.
- [ ] Галерея-фолбэк и ручной ввод (ошибка «8–14 цифр») работают в авиарежиме.
- [ ] DataMatrix «ЧЗ»: криптохвост не появляется ни в одном view/логе (grep-тест).
- [ ] Sweep-линия выключается при animatorScale=0.

### Карточка товара / граммовка
- [ ] Таблица КБЖУ/100г + порция; бейдж источника с подписью; MISS-форма создания с чекбоксом OFF (скрыт без аккаунта).
- [ ] Степпер ±5, чипы +10/25/50/100, слайдер 0–500, предпросмотр «впишется в остаток» (перерасход = kcalOver).
- [ ] «Добавить в <приём>» — дефолт по времени суток.

### Ассистент
- [ ] Пустой без LLM: copy + CTA в настройки.
- [ ] Чип «model @ ctx» + ⟳ probe (ProbeStageList 5 этапов, RU-названия, время).
- [ ] ToolCallCard read + confirm-to-write (без «Подтвердить» — нет записи в БД; проверено тестом).
- [ ] Ошибки InferenceError → 4 канонических RU-строк + «Повторить».

### Настройки
- [ ] LLM: CRUD, «Выбрать модель» disabled до успешного probe; контекст из метаданных (≠32768 при наличии), fallback-плашка.
- [ ] MCP: карточки ВВ (вкл) и DaData (выкл + «добавьте ключ»), «Проверить» → tools_cache count; токен маскирован `abcd…`.
- [ ] Шаги: статус HC; FGS switch + батарея-онбординг 3 пункта; ZIP-импорт с прогрессом и итогом «N дней»; ручной ввод.
- [ ] OFF: аккаунт в Keystore, статус очереди, 429-copy; экспорт SAF; About с лицензиями/ODbL-атрибуцией.

### Глобальные
- [ ] Ни одного литерального цвета в feature-коде; ни одной «голой» Button; все отступы MfSpace. Исключение — MfPopArtPalette (§8.1), живёт в токенах :core:ui.
- [ ] Контраст-пары §1.1 совпадают с реализацией (скриншот-дифф светлая/тёмная/amoled на 375dp).
- [ ] 48dp хиты везде (layout inspector), шрифт-200% скриншоты на pixel_api35 и api31-noGms.
- [ ] Никаких emoji в strings.xml; все строки ошибок RU.

### v1.1-добавления
- [ ] ProductImage: 3 состояния (фото/поп-арт/буква); offline-скриншот списка = поп-арт; один gtin → одна картинка после двух запусков (скрин-дифф).
- [ ] «Частые» чипы: топ-8 по приёму; тап добавляет за 2 действия; «повторить вчерашний приём» = одна группа undo.
- [ ] «Сканировать ещё» возвращает в видоискатель без потери сессии; счётчик растёт; после 3 MISS — «Заполнить позже» + код в очереди.
- [ ] MISS-очередь, «Мои товары», импорт/экспорт (round-trip экспорт→импорт на чистом телефоне сохраняет дневник; секретов в файле нет — grep), напоминания (сработка в выбранное время, тумблеры).
- [ ] Превью плана: дельта «итог vs бюджет», плашка «план обрезан» на фикстуре обрезанного JSON, «Отменить план» удаляет весь batch ≤24 ч.
- [ ] Вес: EMA-7 линия + цель + плато-баннер на фикстуре 14 дней ±5%; правка точки веса.
- [ ] Пол РПП: NormsCard с override 1100 ккал — красная плашка; plan_create ниже пола — отказ.
- [ ] Wireframe §7.4: ровно 2 слота (Фас/Спина), чекбокс «на фото только я», нет строк про окружности/соматип; отказ модели → err-карточка.
- [ ] §7.5: чипы без high, нет кнопки «Разметить по фото».
- [ ] ProbeStageList: 5 этапов, vision с превью 400×200.

— Конец спецификации —


---

## 7. ADDENDUM (13.12.2026, к ТЗ §5.4): «Фото этикетки» — распознавание КБЖУ

### 7.1 LabelCameraScreen (полноэкранный оверлей, паттерн Сканера §3.3)
- Рамка-гайд «этикетка»: скруглённый прямоугольник соотношения 3:4, поля по 32.dp (s8), обводка 2.dp `outline`, radii `r2`; фон-затемнение 60%.
- Кнопка «Снять» — круг 64.dp, горизонтальный центр, отступ снизу s6; галерея — MfIconButton 48 (visual 40) top-start; закрытие — top-end; обе над 60% затемнением читаемы (`onSurfaceVariant` на подложке 40% `surface`).
- Прогресс распознавания: после съёмки кнопка заменяется кольцом прогресса 64.dp, подпись «Распознаю этикетку…» (body); отмена — повторный тап по кольцу.
- Задизейбленное состояние (нет vision-модели): пункт входа с подписью «Нужна vision-модель — Настройки → LLM» (caption, warning-цвет), тап ведёт в Настройки.

### 7.2 LabelCorrectionSheet (bottom sheet, высота 0.9, скролл)
Верх → низ:
1. Фото этикетки: высота 220.dp, scaleType fit, тап — полноэкранный просмотр с зумом (возврат — кнопка «К снимку»).
2. Чип уверенности: `confidence ≥ 0.7` → success-тон «Высокая уверенность»; `< 0.7` → warning-тон «Проверьте распознавание»; null-поля помечаются точкой-индикатором у поля.
3. Форма (MfTextField, все значения редактируемы): Название* (52.dp), Бренд, Порция г, Ккал*, Белки, Жиры, Углеводы, Сахара, Насыщенные — числа в один столбец 2×4 grid на широких, колонкой на узких; табличные цифры; суффиксы «г»/«ккал» как suffix-подпись.
4. Баннер согласованности (Б×4+Ж×9+У×4 вне ±25% от ккал): warning-карточка «Сумма макронутриентов не сходится с калорийностью — проверьте цифры», не блокирует.
5. Кнопки (sticky bottom, s4): «Переснять» (outlined) · «Заново» (text, повтор запроса на том же кадре) · «Сохранить» (filled, primary; disabled пока Название или Ккал пусты).
Сохранение → стандартный переход в карточку/граммовку; снэкбар «Товар добавлен в справочник» с действием «Показать».
Все строки русские, без эмодзи; токены — только §1 (MfSpace/MfSize/MfType); хит-зоны 48.dp безусловно.

### 7.3 Точки входа
- Оффер-экран MISS (§4.2): две кнопки одинаковой метрики MfSize.btn40: «Фото этикетки» (filled tonal) / «Вручную» (outlined).
- Ручной поиск: иконка камеры в правой части поля поиска (48 хит).
- Пустое состояние Дневника: text-кнопка «Распознать этикетку».

### 7.4 BodyAssess (ТЗ §5.5, v1.1): визуальная оценка тела — усечённая
- Вход: карточка раздела «Визуальная оценка» в Профиле: **2 слота-превью (Фас / Спина) 96×128.dp** (слот «Лицо» убран v1.1), пустой слот — пунктирная рамка `outline` + подпись caption; статус-чип (не сделано / обрабатывается / есть оценка / применено).
- Предупреждение-экран (первый запуск, MfConfirm 312.dp): текст ТЗ §5.5 (**«оценка с ошибкой может превышать 10 пунктов»**, v1.1) + **чекбокс «на фото только я»** + тумблер «Разрешить отправку фото тела LLM-провайдеру» (по умолчанию выкл.) + кнопка «Продолжить» (disabled без тумблера; съёмка disabled без чекбокса).
- Съёмка: оверлей LabelCameraScreen (7.1), гайд-контур: тело — вертикальный «человеческий» контур 9:16, обводка 2.dp, затемнение 60% (овал лица — вырезан v1.1).
- Экран результатов (bottom sheet 0.9): карточка-кадр сверху (листается свайпом **между 2 кадрами**, dots-индикатор), ниже — значения: «Оценка % жира» — число midpoint крупно (title) + подпись диапазона «18–24 %» caption (**диапазон показывается расширенный ±6 п.п., ТЗ §5.5**) + Slider на range_low..range_high (хит 48); чип ИМТ-класса (under/normal/over/obese — нейтральные подписи); чипы posture (neutral/наклон) — только чтение. **Строк «Оценки окружностей» и сома-типа НЕТ (вырезаны v1.1)**; вместо них — строка caption «Окружности подтвердите сантиметром». Отказ модели: вместо значений — карточка bannerErrBg «Модель отказала в оценке. Попробуйте другую модель или заполните % жира вручную».
- Снизу sticky: «Переснять» (outlined) · «Применить к профилю» (filled; под кнопкой caption «ручные значения не будут перезаписаны»; применение помечает источник «оценка по фото» — бейдж у поля %жира в Профиле, ТЗ §5.5 bf_source).
- Лента «было/стало» в Профиле: горизонтальный ряд карточек 72.dp (дата + дельта %жира со знаком, цвет success/warning по направлению к цели), последняя — с бейджем «применено».
- Плашка `under`: мягкая строка «нижняя граница ИМТ — обратитесь к специалисту» + телефон доверия 8-800-2000-122 (ТЗ §5.5).
- Возрастной гейт (<16) и vision-off: раздел не рендерится / задизейблен с подписью (как 7.1).

### 7.5 Приоритетные зоны тела (ТЗ §5.6, v1.1): только ручные чипы
- **Только редактор чипов в Профиле (работает без фото).** Векторная схема-разметка поверх кадра, шаг «после результатов §5.5» и AI-подсветки — **вырезаны из v1** (AI-предложения ≤3 без high и оверлей — v1.1-бэклог, ТЗ §5.6).
- Потоковая сетка чипов 10 зон (chipVisual 32/хит 48): не выбрана — outlined `outline`; уровень low — обводка 2.dp + подпись; уровень medium — warning 30% fill. **Уровня `high` нет (вырезан v1.1).** Тап по чипу: цикл none→low→medium→none (подпись ступени в tooltip caption); снятие — циклом тапа (долгое нажатие не используем — доктрина §5.2).
- Панель итога (sticky bottom): счётчик «выбрано N» (caption) + «Сохранить» (filled 40/48); справа — «Сбросить» (text, danger-подтверждение MfConfirm).
- Пустое состояние: текст «Выберите зоны, которые хотите прорабатывать» + кнопка «Выбрать вручную» (открывает сетку чипов); кнопки «Разметить по фото» нет.
- Словарь UI: заголовок раздела «Приоритетные зоны»; запрещённые слова в любых строках: «проблема», «жир», «лишний», «поправиться» (греп-гейт доклада).

---

## 8. ЭКРАННЫЕ ДОБАВЛЕНИЯ v1.1 (к ТЗ §5.3.x, §7.3, §9)

### 8.1 ProductImage (`:core:ui`, ТЗ §5.3.x)
Три состояния одного слота (слева в карточке товара / выдаче поиска / EntryRow):
- **Фото:** скругление sm=8, масштаб по месту — карточка 72×72, выдача поиска и EntryRow — 40×40 (визуал; контейнер 56 в списке настроек). Источник: files/product_img/<gtin>.jpg → placeholder до загрузки.
- **Поп-арт-заглушка PopArtIcon** (нет фото/нет сети): та же геометрия слота; квадрат с радиусом sm, **фиксированная палитра `MfPopArtPalette`** — 8 плоских контрастных цветов вне brand-темы (например #FF3B6B / #FFD400 / #00C2A8 / #7B2FF7 / #FF7A00 / #0057FF / #B6FF3B / #FF2E93) + обводка #111111 (в тёмных темах не меняется — заглушка вне темы, это осознанно); 2–4 цвета на картинку выбираются из seed (стабильно), силуэт-пиктограмма категории (24 трафаретных шаблона), растровая точка/штриховка одним цветом фона, без градиентов/теней. Детерминизм: один gtin/название → одна картинка навсегда.
- **Нет ничего (генератор без категории):** плитка sm=8 `surfaceContainerHigh`, первая буква названия `titleLarge onSurfaceVariant` по центру.
- Тест DoD: при fontScale/теме картинка не меняется; offline-скриншот = поп-арт, не пустой слот.

### 8.2 MealPlanPreviewSheet (bottom sheet 0.9, ТЗ §7.3)
Список приёмов (заголовок приёма titleMedium + строки items: name + граммы + ккал `numberTable`); item «уточнить/ручная проверка» — warn-чип badgeH и жёлтая рамка слота; под списком sticky-итог: «Итого N ккал · план B M ккал · Δ +/−K» (`numberTable`, дельта kcalGood/kcalOver) + чекбокс-плашка при salvage «план обрезан, часть приёмов не вошла» (bannerWarnBg); кнопки: «Добавить весь план» (large fill) · «Отменить» (text). После добавления в списке дня — карточка-плашка «Отменить план» (живёт 24 ч, ТЗ §4.5); после ВВ-позиций — строка-кнопка «Собрать корзину в ВкусВилле» (link-стиль, открывает внешнюю ссылку).

### 8.3 Лист «+» приёма: чипы «Частые» (ТЗ §5.3.5)
BottomSheet выбора расширяется: сверху горизонтальный поток чипов «Частые» (топ-8 приёма за 60 дней; chipVisual 32, аватар ProductImage 16 inline + имя ellipsize 140.dp; тап = граммовка по умолчанию), под ним чип-кнопка «Повторить вчерашний приём» (tonal, иконка 16 `repeat`), ниже — 3 канонические строки «Поиск/Скан/Ручная». В мультивыборе записей приёма — строка действия «Сохранить выбранные как продукт» (text).

### 8.4 Сканер: «Сканировать ещё» и MISS-очередь (ТЗ §5.3/§4.14)
- В продуктовой state карточки (после добавления): вторичная кнопка «Сканировать ещё» (outlined, полный возврат в видоискатель) + счётчик сессии `bodySmall onSurfaceVariant` «добавлено: N».
- Оффер-экран MISS после 3 подряд: третья кнопка «Заполнить позже» (text, иконка 16 `schedule`) → снэкбар «Код в очереди на заполнение (N)».
- Настройки → Данные → «Незаполненные коды»: строки rowListMin 56 — код `numberSmall` + дата `bodySmall` + chevron (открывает обычный оффер-экран).

### 8.5 Экран «Мои товары» и импорт/экспорт (Настройки → Данные, ТЗ A-M5/A-M1)
- «Мои товары»: список user_products (ProductImage 40 + имя + ккал/100г + бейдж «override», если перекрывает gtin из справочника; тап — форма как MISS-создание §4.2 в режиме правки + «Копировать» + «Удалить» с MfConfirm; правило override — ТЗ §8.2).
- «Импорт/экспорт»: две строки; экспорт — SAF + итог «N таблиц сохранено»; импорт — выбор файла, плашка warn «API-ключи, пароли и токены не экспортируются — введите их заново» + вторичная плашка при непустом профиле «Это устройство станет основным (канон) — данные будут слиты по правилам импорта».

### 8.6 Напоминания (Настройки, ТЗ §4.15)
Группа «Напоминания»: 2 строки rowListMin 56 с switch 52×32 (хит 48): «Запись ужина» time-chip «21:30» (тап — M3 TimePicker), «Взвешивание» «08:00». Поддерживающая строка `bodySmall`: «Не требуют интернета. Формулировки уведомлений нейтральные».

### 8.7 Профиль v1.1: вес, активность, поле %жира
- Вес-карточка: линия EMA-7 — stepsAccent 2dp пунктир рядом с фактической линией; горизонтальная линия цели `goal_weight_kg` (outline, подпись «цель»); при 14 днях ±5% — bannerWarnBg «14 дней без движения» с action «Не сейчас» (скрывает баннер до движения). Правка точек веса: долгое нажатие на точку → диалог «Изменить вес за <дата>» (Decimal).
- «Норма по активности дня»: switch-строка под NormsCard; при вкл. в NormsCard появляется строка «+ активность сегодня <N> ккал» и итог пересчитывается.
- Поле «% жира»: support-строка источника («вручную» / «оценка по фото — подтвердите измерением» warn-тон); калькулятор US Navy — отдельный диалог (ручные шея/живот/бедро → подсказка в поле с бейджем «оценка»).
- Плашка пола РПП: при target_kcal_override < 1200/1500 — bannerErrBg «Ниже безопасного минимума…» под итогом NormsCard, не блокирует.

— Конец спецификации v1.1 —
