# Исследование открытых библиотек иконок для myfit

Дата: 2026-12-13. Статус: read-only исследование, репозиторий не менялся (создан только этот файл).

Методология: все репозитории склонированы (blob:none) и проверены локально 2026-12-13; лицензии читаны из фактических LICENSE-файлов (git show HEAD:LICENSE), покрытие считано скриптом по именам SVG против инвентаря из 48 концептов myfit (плюс ручная валидация спорных совпадений), стиль проверен по содержимому реальных SVG (viewBox, stroke-width, fill/stroke). Числа иконок — количество .svg в репо на дату проверки.

Продуктовые требования (фильтр): монохром, tintable одним цветом (currentColor → Compose tint), stroke-стиль «воздух + стекло», тёмная/светлая тема, конверсия SVG → Android VectorDrawable, Huawei/HarmonyOS-совместимость (обычный VectorDrawable, без спец-фич).

Инвентарь (48): plate, chat, gear, barcode, profile, egg, salad, steak, apple, plus, steps, scale, chip, sparkles, moon, glass, flame, target, linechart, barchart, heart, heart_ecg, run, camera, calendar, bell, timer, stopwatch, battery, trophy, drop, cup, watch, mappin, mountain, dumbbell, kettlebell, bike, swim, rope, meditate, bread, fish, avocado, carrot, banana, pie, pizza.

---

## 1. Tabler Icons — https://github.com/tabler/tabler-icons
- Лицензия: **MIT** — https://github.com/tabler/tabler-icons/blob/main/LICENSE (проверен, "MIT License, Copyright (c) 2020-2026 Paweł Kuna"). Атрибуция не требуется.
- Стиль: stroke, viewBox 24×24, stroke-width 2, round caps/joins, единая сетка (https://github.com/tabler/tabler-icons/blob/main/icons/outline/run.svg); есть filled-набор (1373 шт).
- Покрытие: **47/48** (outline-набор 5579 SVG). Найден directly: chat=message, gear=adjustments/settings, barcode, profile=user, egg, salad, steak=meat, apple, plus, steps=footprint/walk, scale, chip=cpu, sparkles=sparkle, moon, glass, flame, target, linechart=chart-line, barchart=chart-bar, heart, heart_ecg=activity/heart-rate-monitor, run, camera, calendar, bell, timer=alarm, stopwatch, battery, trophy, drop=droplet, cup=coffee, watch, mappin=location, mountain, dumbbell+barbell, bike, swim=swimming/pool, rope=jump-rope, meditate=yoga, bread, fish, avocado, carrot, banana, pie=chart-pie, pizza. Нет: **kettlebell** (только barbell/dumbbell); **plate** — literalно нет, есть субститут `tools-kitchen` (тарелка с приборами) → считаю покрытым заменителем.
- Формат: SVG-файлы в git (`icons/outline/*.svg`), npm `@tabler/icons`, `aliases.json`; SVG чистые (stroke="currentColor") → svg2vectordrawable / Android Studio Vector Asset импортируются штатно.
- Активность: v3.58.x, последний push 2026-12-12 (максимально живая).

## 2. Lucide — https://github.com/lucide-icons/lucide
- Лицензия: **ISC** (пермиссивная, эквивалент MIT) — https://github.com/lucide-icons/lucide/blob/main/LICENSE ("ISC License, Copyright (c) 2026 Lucide Icons and Contributors").
- Стил: stroke 24×24, stroke-width 2, round caps — эталон единообразия (https://github.com/lucide-icons/lucide/blob/main/icons/sparkles.svg). 2184 SVG.
- Покрытие: **45/48** с субститутами. Прямые попадания как у Tabler (salad, beef=steak, footprints, heart-pulse, person-running, person-swimming, mountain, dumbbell, croissant=bread, fish, avocado, carrot, banana, pizza, chart-pie=pie, watch). Через субститут: plate→`utensils`, bike→`person-cycling`. Нет: **kettlebell, rope (jump-rope), meditate (лотос/йога)**.
- Формат: npm `lucide-static` (по SVG на иконку), категории; currentColor-stroke → лёгкий конверт. Brand-логи исключены из набора (BRAND_LOGOS_STATEMENT.md в репо).
- Активность: v0.99.0, push 2026-12-12.

## 3. Phosphor — https://github.com/phosphor-icons/core
- Лицензия: **MIT** — https://github.com/phosphor-icons/core/blob/main/LICENSE.
- Стиль: 256×256 viewBox, 6 весов (Thin/Light/Regular/Bold/Fill/Duotone; regular 1512 шт), fill-пути (не stroke-параметр) `fill="currentColor"` → tint работает; вес «зашит» в геометрию.
- Покрытие: **43/48**. Есть: chat, gear, barcode, user, egg, bowl-food=salad, apple?? (нет фруктового яблока — только `apple-logo` бренд ❌), plus, footprints/steps, scales=весы ✅, cpu, magic-wand/sparkle, moon, flame=fire, target, chart-line, chart-bar, heart, heartbeat=heart_ecg, person-simple-run, camera, calendar, bell, timer, battery, trophy+medal, drop, coffee=cup, clock/watch, map-pin, mountains, barbell=dumbbell, bicycle, swimming-pool, flower-lotus=meditate, bread, fish, avocado, pizza. Нет: **plate, steak, apple(фрукт), kettlebell, rope**; glass-стакан только через wine/coffee-субституты (44 с субститутами).
- Формат: `assets/<weight>/*.svg` в git + npm; viewBox 256 требует нормализации к 24 (тривиально в конвертере).
- Активность: v2.1.1, push 2026-01-06 (живая, темп медленнее Tabler/Lucide).

## 4. Solar Icons (maintained port) — https://github.com/saoudi-h/solar-icons
- Лицензия: **код MIT, оригинальная графика CC BY 4.0** — https://github.com/saoudi-h/solar-icons/blob/main/LICENSE (явный пункт про CC BY) и https://github.com/saoudi-h/solar-icons/blob/main/LICENSE-THIRD-PARTY (Solar by 480 Design, attribution required). Подтверждение: https://solar-icons.dev/docs/v2/community/license и метаданные Iconify https://github.com/iconify/icon-sets/blob/master/collections.md (prefix `solar`, CC BY 4.0).
- ⚠️ Минное поле: оригинальный репо 480-Design/Solar-Icon-Set вообще без LICENSE-файла (https://github.com/480-Design/Solar-Icon-Set); npm-пакет `solar-icon-set` (сторонний) распространяется под **GPL-3.0** — ставить в закрытое приложение нельзя. Брать только `saoudi-h/solar-icons` или `@iconify-json/solar`.
- Стиль: 24×24, 6 стилей (Linear/Bold/Broken/Outline/LineDuotone/BoldDuotone), stroke-width 1.5 в Linear, скруглённые «воздушные» формы — стилистически ближе всех к доктрине «воздух + стекло». 1692 иконок × 6 = 10152 SVG. Минус: stroke="black" захардкожен (пример: packages/core/svgs/sports/Linear/running.svg) — нужна механическая замена на currentColor.
- Покрытие: **~39/48**. Есть: plate ✅, chat, gear (file-cog и т.п.), barcode, user, plus, footprints, scale, cpu, sparkles, moon, flame, target, linechart=chart-2, heart (file-favorite), heart-pulse, running, camera, calendar, bell, alarm, stopwatch, battery, kettlebell ✅, bicycle, swimming, jump-rope ✅, meditation ✅, cup/cup-hot, watch-round, mountains, dumbbell, wineglass≈glass, medal≈trophy, water=drop, pizza, fish, pie-chart. Нет: **egg, salad, steak, bread, avocado, carrot, banana, bar-chart (нет колончатого!), map-pin, trophy(прямой), glass(прямой), stopwatch есть, cup есть** — фактические дыры: egg, salad, steak, bread, avocado, carrot, banana, barchart, mappin (9).
- Формат: npm `@solar-icons-icons`/svg в git, Figma-комьюнити-файл 480 Design; конвертация ОК (кроме перебивки цвета).
- Активность: v2.3.0, push 2026-12-12.

## 5. Iconoir — https://github.com/iconoir-icons/iconoir
- Лицензия: **MIT** — https://github.com/iconoir-icons/iconoir/blob/main/LICENSE.
- Стиль: stroke 24×24, stroke-width 1.5, round (пример icons/regular/heart.svg); regular+solid; 1671 SVG. Очень «воздушные», тонкий штрих — близко к доктрине.
- Покрытие: **~35/48**. Нет: **plate, salad, steak, steps, linechart (только candlestick), barchart, mountain, dumbbell, kettlebell, rope, avocado, carrot, banana** + glass/fire только косвенно (fire-flame ✅, glass-empty).
- Формат: SVG в git `icons/`, npm; currentColor-совместимы.
- Активность: v7.12.2, push 2026-11-21.

## 6. Heroicons — https://github.com/tailwindlabs/heroicons
- Лицензия: **MIT** — https://github.com/tailwindlabs/heroicons/blob/main/LICENSE.
- Стиль: outline (stroke 1.5, 24×24) + solid; всего 324 на стиль — набор для веб-UI, не для предметки.
- Покрытие: **~19/48**. Нет всей еды, спорта, весов, штрихкода, шагов и т.д. Для myfit не годится как база.
- Активность: v2.2.0, push 2026-05 (замедлилась).

## 7. Bootstrap Icons — https://github.com/twbs/icons
- Лицензия: **MIT** — https://github.com/twbs/icons/blob/main/LICENSE.
- Стиль: преимущественно fill, сетка **16×16** (не 24!) — пропорции и оптический вес отличаются от «воздушного» 24-сеточного стека; есть line+fill пары. 2078 SVG.
- Покрытие: **~28/48** (нет: barcode ❌? — в текущем релизе barcode-иконки нет, только `upc`-подобные... проверено: barcode*.svg отсутствуют; нет salade, steak, run, dumbbell, kettlebell, swim, rope, meditate, mountain, fish, pizza, scale...).
- Формат: SVG + icon font; 16-grid усложняет унификацию с остальными.
- Активность: v1.13.x, push 2026-12-07.

## 8. Material Symbols — https://github.com/marella/material-symbols (зеркало официального Google; исходник fonts.google.com/icons, та же Apache-2.0)
- Лицензия: **Apache-2.0** — https://github.com/marella/material-symbols/blob/main/LICENSE (полный текст Apache 2.0; официальный Google-шрифт Material Symbols тоже Apache 2.0).
- Стиль: 5 весов + grade + fill; SVG ~7898 outline-вариантов (svg/400/outlined), viewBox «0 -960 960 960», пути-заливки. Системный Android-стиль, узнаваемый, но «не воздух»: плотнее, казённее.
- Покрытие: **44/48**. Сильна именно в фитнесе: ecg_heart ✅, cardiology ✅, monitor_weight ✅, fitness_center/exercise ✅, pool, directions_run/bike/swim-ish (rowing, surfing), self_improvement (медитация), bakery_dining, local_pizza, egg, water_drop, local_fire_department, dark_mode, battery_full, trophy, military_tech, qr/barcode_reader, memory (chip), monitoring/show_chart/bar_chart, favorite. Нет: **steak, apple (фрукта), avocado, banana** (pie=pie_chart, plate≈meal/dinner_dining субститут).
- Формат: var-шрифт + SVG; в Android это нативный путь (Material Icons Extended / Material3 auto-icons), но кастомный вид myfit потеряется; конверт viewBox/offset — лишний шаг.
- Активность: зеркало обновлено 2026-12-11; Google релизит регулярно.

## 9. Font Awesome Free — https://github.com/FortAwesome/Font-Awesome
- Лицензия: **иконки CC BY 4.0, шрифты SIL OFL 1.1, код MIT** — https://github.com/FortAwesome/Font-Awesome/blob/7.x/LICENSE.txt и шапка каждого SVG (пример svgs/solid/dumbbell.svg: "License - https://fontawesome.com/license/free (Icons: CC BY 4.0, Fonts: SIL OFL 1.1, Code: MIT License)"). Атрибуция обязательна (экран «О приложении»).
- Стиль: fill, разноразмерные viewBox (0 0 512 512, 0 0 448 512...) — сетка НЕ единая; solid 2001 SVG.
- Покрытие: **44/48**: + weight-scale, person-biking, running, shoe-prints, plate-wheat≈plate, magic-wand-sparkles; нет: **steak, kettlebell, rope, avocado, banana** (apple = apple-whole ✅).
- Формат: SVG + webfonts + официальный Android-пакет (com.fa... Free for Android). Конверт ОК, но нормализация viewBox нужна.
- Активность: v7.3.1 (ветка 7.x), push 2026-07.

## 10. Simple Icons — https://github.com/simple-icons/simple-icons
- Лицензия: **CC0 1.0** — https://github.com/simple-icons/simple-icons/blob/develop/LICENSE.md. ⚠️ CC0 снимает копирайт, но НЕ товарные знаки: логотипы брендов (Strava, Apple…) используются в узкой «ссылочной» роли.
- Стиль/покрытие: только брендовые логотипы (3478 шт), для 48 концептов myfit покрывает ~0–1 (apple там — это логотип Apple, не фрукт). Не конкурент, а дополнение для «подключить Strava/Google Fit» в будущем.
- Активность: v16.41.0, push 2026-12-13.

## 11. Game Icons — https://github.com/game-icons/icons
- Лицензия: **CC-BY-3.0 (по авторам) / часть CC0** — https://github.com/game-icons/icons/blob/master/license.txt («Icons provided under the Creative Commons 3.0 BY or CC0 if mentioned below», атрибуция по каждому автору-подпапке).
- Стиль: ~4239 SVG, viewBox 512×512, иллюстративный фэнтези-стиль, часто контур-на-заливке с белыми деталями (пример lorc/ace.svg — чёрный фон + белый силуэт) → НЕ tintable-монохром, сетки не унифицированы между авторами.
- Покрытие по именам широкое (steak ✅, avocado ✅, banana ✅, carrot ✅, jumping-rope ✅, meditation ✅, weight-scale, kettlebell ❌, salad ❌), но стилистически несовместимо с UI. Не рекомендую; только как донор формы для перерисовки (с атрибуцией).
- Активность: push 2026-04.

## 12. Streamline (free/open-source sets) — https://www.streamlinehq.com/free (лицензия: https://help.streamlinehq.com/en/articles/5354376-streamline-free-license)
- Лицензия: open-source-наборы Core (8 стилей × ~998 иконок), Guidance, Nasty, Logos — **CC BY 4.0**, обязательный credit-линк на Streamline; остальные free-наборы — «Streamline Free License» с лимитом **50 иконок на проект** (это уже не годится как база).
- Стиль: Core — единые, сетка 14px базовая (легендарная «плотная» школа), Line/Solid.
- Покрытие: базовых ~1000 иконок хватает на UI-концепты (~30/48), еда/спорт латочные.
- Формат: скачивание с сайта/иконифай (`streamline-core-*` в https://github.com/iconify/icon-sets/blob/master/collections.md, CC BY 4.0), нет единого canonical git-репо с полным набором → pipeline хуже.
- Вывод: вариант «если захотим премиум-look» с покупкой лицензии; на free-условиях — attribution + организационный шум, не окупается.

## 13. Material Design Icons (community, Pictogrammers) — https://github.com/templarian/MaterialDesign
- Лицензия: **Apache-2.0** (Pictogrammers Free License: «Icons: Apache 2.0») — https://github.com/templarian/MaterialDesign/blob/master/LICENSE.
- Стиль: fill 24×24 viewBox, outline+filled пары, 7447 SVG; от сотен контрибьюторов → разный оптический вес, «скучнее» и пестрее, чем Tabler/Lucide.
- Покрытие: **44/48**: уникально закрывает **kettlebell ✅, jump-rope ✅, meditation/yoga ✅** (этих трёх нет у Lucide!), moon-full/weather-night, food-steak ✅, fruit-watermelon/cherries (banana ❌, avocado ❌, plate → silverware-fork-knife, salad → food-variant субститут).
- Формат: SVG в git (svg-дерево), @mdi/* npm; fill-пути → tint ОК.
- Активность: этот репо последний push 2025-01 (SVG переехали в MaterialDesignIcons/svgs, там релиз 7.4.x идут) — темп ниже Tabler.

## 14. Iconify — https://github.com/iconify/icon-sets (каталог-агрегатор)
- Это не набор, а 200+ коллекций в IconifyJSON с машиночитаемыми лицензиями (https://github.com/iconify/icon-sets/blob/master/collections.md — там же подтверждение лицензий Solar CC BY 4.0, Streamline CC BY 4.0, bootstrap MIT, mdi Apache 2.0 и т.д.). Идеален как источник для build-time пайплайна (иконка → SVG по имени), но лицензионная ответственность остаётся per-set. Иконифай — не «выбор библиотеки», а инструмент доставки.

---

## Сводная таблица покрытий (проверено скриптом по именам SVG + ручная сверка; субституты помечены *)

| Библиотека | Лицензия (проверено по LICENSE в репо) | Покрытие 48 | Стиль | Формат | Версия/активность |
|---|---|---|---|---|---|
| Tabler | MIT | 46 прямых + plate* = 47 | stroke 24/2.0/round | SVG git+npm | v3.58, 2026-12 |
| Lucide | ISC | 43 прямых + plate*/bike* = 45 | stroke 24/2.0/round | SVG git+npm | v0.99, 2026-12 |
| Phosphor | MIT | 42–43 (44 с glass*) | fill 256, 6 весов | SVG git+npm | v2.1.1, 2026-01 |
| Mingcute | Apache-2.0 (LICENSE в репо) | 43 (cup/glass=teacup) | line+fill 24, скруглённые | SVG git+npm | v3.1.0, 2026-11 |
| Solar | MIT код + CC BY 4.0 арты | ~39 | stroke 1.5 «воздушные», stroke="black" | SVG git+npm | v2.3.0, 2026-12 |
| Iconoir | MIT | ~35 | stroke 24/1.5 | SVG git+npm | v7.12, 2026-11 |
| Material Symbols | Apache-2.0 | 44 | var-weight fill, 960-grid | шрифт+SVG | 2026-12 |
| MDI community | Apache-2.0 | 43 + 2 субст. = 45 | fill 24, outline-пары | SVG git+npm | 7.4.x |
| Font Awesome Free | CC BY 4.0 (иконки) | 44 | fill, разнобой viewBox | SVG+font+Android lib | 7.3.1, 2026-07 |
| Bootstrap Icons | MIT | ~28 | fill 16-grid | SVG+font | 1.13, 2026-12 |
| Heroicons | MIT | ~19 | stroke 1.5 + solid | SVG+npm | 2.2.0, 2026-05 |
| Game Icons | CC-BY-3.0/CC0 per-author | ~26 | 512, иллюстр., нет tint | SVG zip | 2026-04 |
| Streamline free | CC BY 4.0 (Core) | ~30 | Line/Solid, 14-grid | сайт/Iconify | живой SaaS |
| Simple Icons | CC0 (не ТЗ!) | ~0 | бренд-логи 24 | SVG+npm | 16.41, 2026-12 |

Mingcute отдельно (не был в сводке выше по скрипту): https://github.com/mingcute-design/mingcute-icons/blob/main/LICENSE — чистый Apache-2.0 текст; packages/svg/core-regular + core-filled, 24×24, `fill="currentColor"`, очень скруглённые — стильный кандидат под «стекло»; дыры: salad, kettlebell, rope, avocado, plate, literal cup (есть glass-cup/teacup).

---

## FROZEN VERDICT

Веса: покрытие 40 / лицензия 25 / единообразие 20 / pipeline 15. Лицензия: MIT/ISC/Apache=25, CC BY 4.0=21 (обязательная атрибуция), Solar-микс с GPL-пакетами=18, CC-BY-3.0 per-author=19.

| Ранг | Библиотека | Покрытие(40) | Лицензия(25) | Единообразие(20) | Pipeline(15) | Σ |
|---|---|---|---|---|---|---|
| 1 | **Tabler** | 39 | 25 | 19 | 15 | **98** |
| 2 | **Lucide** | 37 | 25 | 20 | 15 | **97** |
| 3 | **Phosphor** | 36 | 25 | 20 | 14 | **95** |
| 4 | Material Symbols | 37 | 25 | 20 | 12 | 94 |
| 5 | Mingcute | 36 | 25 | 19 | 13 | 93 |
| 6 | MDI community | 37 | 25 | 16 | 13 | 91 |
| 7 | Font Awesome Free | 37 | 21 | 18 | 14 | 90 |
| 8 | Iconoir | 29 | 25 | 19 | 13 | 86 |
| 9 | Solar | 32 | 18 | 18 | 12 | 80 |
| 10 | Bootstrap Icons | 23 | 25 | 18 | 14 | 80 |
| 11 | Heroicons | 16 | 25 | 20 | 14 | 75 |
| 12 | Streamline free | 25 | 21 | 19 | 8 | 73 |
| 13 | Game Icons | 22 | 19 | 10 | 10 | 61 |
| 14 | Simple Icons | 1 | 25 | 15 | 13 | 54 (нишевая, бренды) |

**Рекомендация: гибрид «Tabler (база) + 1–2 иконки-костыла».**
- База — Tabler: покрывает 47/48 (46 прямых + plate как `tools-kitchen`), MIT без атрибуции, stroke-24/2.0 — эталон для tintable монохрома и «воздуха», SVG конвертятся в VectorDrawable без плясок, репо активнейший.
- Дыра ровно одна: **kettlebell**. Заимствовать `kettlebell(-outline)` из MDI (Apache-2.0, совместима с MIT; https://github.com/templarian/MaterialDesign/blob/master/LICENSE), либо нарисовать вручную по сетке Tabler (24/2.0/round) — 30 минут работы, лицензионно чище всего.
- Пайплайн: держать в `assets/icons/` только вырезанные SVG ~60 штук (не всю библиотеку), конверт svg2vectordrawable / Android Studio import; при апдейте — сверка по aliases.json.

**3 запасных варианта:**
1. **Lucide** — самое единое stroke-ядро (97 баллов); потребует дозаимствовать kettlebell + jump-rope + meditate из MDI outline (Apache-2.0) — три чужих стиля в одном ряду заметнее, чем один у Tabler.
2. **Phosphor Regular** — MIT, 6 весов (Regular для light-темы, Bold для акцентов), но viewBox 256 и fill-стиль чуть «плотнее» доктрины.
3. **Mingcute** (Apache-2.0) — если захочется более скруглённый «стеклянный» характер; готовность к Android ниже (нет устоявшихся пакетов), дыры: salad/avocado/kettlebell/rope.

**Antirecommend:** Solar (CC BY атрибуция + GPL-пакет-ловушка `solar-icon-set`, дыры в еде/barchart/map-pin), Font Awesome (CC BY + разнобой viewBox), Material Symbols (убьёт авторский вид), Heroicons/Bootstrap/Iconoir (покрытие <40%), Game Icons (нет tint), Streamline free (лимиты/attribution).

**Лицензионные грабли (itog):**
- `solar-icon-set` на npm — GPL-3.0, оригинальный репо 480 Design — без LICENSE; легальны только saoudi-h/solar-icons (код MIT, арты CC BY 4.0) и @iconify-json/solar.
- Font Awesome: иконки CC BY 4.0 → экран attribution обязателен; шрифты OFL.
- CC BY в Android: credit в About/credits-экране со ссылкой на автора и лицензию («Icons by 480 Design, CC BY 4.0»).
- Simple Icons CC0 ≠ разрешение на товарные знаки.
- ISC (Lucide) эквивалентна MIT — требование «сохранить copyright notice» выполняется встраиванием NOTICE в репозиторий.
- Lucide не содержит брендовых логотипов (BRAND_LOGOS_STATEMENT.md) — бренды (Strava и пр.) только через Simple Icons с учётом ТЗ.
