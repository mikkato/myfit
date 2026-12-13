# Пайплайн «SVG-библиотека → Android VectorDrawable» для myfit

Дата: 2026-12-13. Статус: read-only исследование; создан только этот файл, репозиторий не менялся (git write не выполнялся, gradle не запускался). Эксперименты — в scratch: `%TEMP%\icon-pipeline-research` (venv на uv + node-модули, репозиторий не трогали).

Все числа и примеры ниже получены прогоном инструментов 2026-12-13 на реальном железе; где инструмент не смог — написано честно.

---

## 0. Постановка и контекст myfit

- Целевой ресурс: `core/ui/src/main/res/drawable(-nodpi)/ui3_*.xml`, монохромные глифы, tint от MaterialTheme через `MfGlyph` (`core/ui/src/main/kotlin/ru/myfit/ui/MfGlyphs.kt`: «белая форма на прозрачном», `Icon` тонирует, tint=Unspecified запрещён).
- minSdk = 31 (`app/build.gradle.kts`, `core/ui/build.gradle.kts`) → всеmodern-фичи VectorDrawable (strokeColor, fillType evenOdd, gradient) доступны без compat-оговорок.
- Текущий пак `ui3_*` (48 XML в `core/ui/src/main/res/drawable/`) — другой, рукописно-векторный провенанс: `viewportWidth="145"`, `fillColor="#FF000000"`, evenOdd. Новый пайплайн по ТЗ: **viewport 24×24, fillColor #FFFFFFFF, evenOdd где есть отверстия, без <group>, детерминированный вывод**.
- объём: десятки иконок (инвентарь 48 из `docs/research/2026-12-13-icon-libraries.md`), повторяемо ⇒ скрипт, не ручная работа в Android Studio.

## 1. Инструменты конверсии — что реально проверено

### 1.1 npm `svg2vectordrawable` (v2.9.1, с2022-06 не обновлялся, CLI `s2v`)

```
npm install svg2vectordrawable
npx s2v -f icons/ -o vd/
```

Прогон на 5 SVG (Lucide flame/heart/settings, Tabler heart-filled, Tabler home-outline). Результат — **непригоден как есть**:

- **stroke теряется**. `flame-lucide.svg` → path только со `strokeWidth`, без `strokeColor` и `fillColor`:

```xml
<path android:pathData="M12 3q1 4 4 6.5t3 5.5a1 1 0 0 1-14 0 5 5 0 0 1 1-3 1 1 0 0 0 5 0c0-2-1.5-3-1.5-5q0-2 2.5-4"/>
```

(в выводе был `android:strokeWidth="1"` без цвета → невидимый ресурс), stroke-икона Lucide превращается в пустышку. Для Tabler filled выход приемлем (один path без атрибутов цвета — тоже невидим без fillColor). Групп/трансформаций не появилось, pathData читается. **Вердикт: не использовать.**

### 1.2 «svg-to-vd» (python)

Пакета с таким именем **нет ни на PyPI, ни на npm** (проверено: `npm view svg-to-vd` → E404; `uv pip install svg-to-vd` → not found; PyPI JSON → 404). Ближайшие реальные: `leso-kn/svg2vd` (XSLT-таблицa для xsltproc, java-free, поддерживает stroke как android:strokeColor), `Shopify/svg2vd` (Java-CLI, требует сборки gradle-ом — у нас gradle запрещён, не проверяли). Ручной путь через XSLT для промышленных объёмом неудобен (stroke остаётся stroke-ом, <group> из групп сохраняется).

### 1.3 npm `svg-vectordrawable` (v1.1.1, изменён 2026-11-14) — лучший из готовых

```
npm install svg-vectordrawable
node -e "const {convert}=require('svg-vectordrawable'); ..."  # API: convert(svgString, {optimize:true, currentColor:'#FFFFFFFF'})
```

Выход корректен и для fill, и для stroke (stroke сохраняется как VD-обводка):

```xml
<!-- flame-lucide.svg -->
<vector ... android:viewportWidth="24" android:viewportHeight="24">
    <path android:pathData="M12 3q1 4 4 6.5t3 5.5a1 1 0 0 1 -14 0 5 5 0 0 1 1-3 1 1 0 0 0 5 0c0-2-1.5-3-1.5-5q0-2 2.5-4"
        android:strokeColor="#FFFFFFFF" android:strokeWidth="2"
        android:strokeLineCap="round" android:strokeLineJoin="round" />
</vector>
```

Замечания: Tabler-служебку `<path stroke="none" d="M0 0h24v24H0z" fill="none"/>` он пропускает в выход с `strokeWidth="1"` (мусорный path, надо вырезать); градиенты с gradientTransform трактует лучше старого svg2vectordrawable (заявлено и видно по changelog). `<group>` не создаёт. **Годен, если устраивает stroke-вариант VD (см. §3).**

### 1.4 npm `vd-tool` (v4.0.2) = AOSP-импортёр Android Studio из коробки (jar в пакете)

```
npm install vd-tool
npx vd-tool -c -in icons/flame-lucide.svg -out vd-aosp
```

Прогон: экспорт класса `com.android.ide.common.vectordrawable.VdCommandLineTool` из `cmdline-tools/latest/lib/sdk-common` напрямую не работает (ClassNotFoundException в текущей поставке SDK), но npm-обёртка `vd-tool` тащит рабочий jar и вызывает тот же AOSP-код, что и GUI «Vector Asset». Выход совпадает с 1.3 по смыслу (stroke → `strokeColor`/`strokeWidth`/`lineCap`/`lineJoin`, `fillColor="#00000000"`), но:

- **`strokeColor="currentColor"` остаётся как есть → ресурс не линкуется**: `aapt2 link` падает с `error: 'currentColor' is incompatible with attribute strokeColor (attr) color` (проверено локально, build-tools 36.0.0). Обязателен препроцессинг currentColor→#FFFFFFFF.
- Выход с CRLF и `<group>` при группах во входе; pathData с запятыми `M12,3` — валидно, но шрифт вывода не детерминирован по стилю.

### 1.5 Headless-автоматизация Android Studio Vector Asset

GUI-импортёр (File → New → Vector Asset → Local file) headless не запускается: нет Action/CLI-ключа, плагинов-обёрток нет. Официальная headless-альтернатива — тот же `VdCommandLineTool` (статья A. Lockwood «svg to vd cli», сборки Alex Lockwood / Google Drive, или npm `vd-tool`, что и проверено). Для CI myfit: npm-обёртка или собственный конвертер (§2), Android Studio не нужен.

## 2. Прямой путь: SVG path data → `android:pathData` + stroke→fill

### 2.1 pathData 1-в-1

Синтаксис `android:pathData` = SVG `d` (M/L/H/V/C/S/Q/T/A/Z, abs/rel). Проверено: все 5 подопытных SVG сконвертировались «переносом d» и **проликовались aapt2 без ошибок**; CairoSVG/resvg понимает тот же d — пиксельная сверка честная (§4). Оговорки переноса: `currentColor` → явный цвет; атрибуты-наследники (`stroke` на `<svg>`) надо разрешить руками; `A`-дуги VD умеет; конические кривые у VD нет (и в SVG их нет).

### 2.2 stroke-икона → заливка (ключевой вопрос)

Два честных варианта:

**(A) Оставить stroke-ом в VD** (`android:strokeColor` + `strokeWidth` + lineCap/lineJoin). minSdk 31 — всё поддерживается (strokeColor/strokeWidth с API 21, fillType/gradient с 24). Композитный рендер: `painterResource` → `VectorPainter` рисует и fill, и stroke кисти и применяет `ColorFilter` (tint) ко всем path-операциям, поэтому `Icon(ui3_x, tint = ...)` тонирует stroke-версию корректно; View-путь (`ImageView` tint / `app:tint`) тоже (ColorFilter по всему drawable). **Теряется**: (1) любые сторонние рендереры/конвертеры «fill-only» (иконко-шрифты, vd2svg-обратка, png-превью у части тулз, часть svg-лоадеров — рисуют только fillColor); (2) `strokeColor="currentColor"` невалиден в ресурсе (§1.4) — только явный цвет; (3) если понадобится анимация цвета path — animated vector не перекрашивает stroke на старых ОС (нас не касается, minSdk 31); (4) смешивание fill+stroke слоёв с alpha даёт удвоение цвета на перекрытиях — при монохроме неактуально. Минус для myfit: доктрина пакета — «залитая белая форма»; stroke-Vd чувствителен к точному strokeWidth, а сторонние либы дают 1.5/2 разные — визуально пакет «прыгает» по весу. Fill-вариант унифицирует.

**(B) Перевести stroke в контур-заливку (outline) без Inkscape** — рабочий способ найден и проверен: `skia-pathops` (Python, тот же Skia, что в Android):

```
Path.stroke(width, cap, join, miter)  # обводка → замкнутые контуры-заливка (SkPath::stroke, in-place)
pathops.op(a, b, UNION)               # склейка соседних штрихов без швов
Path.simplify()                       # разрезает самопересечения, чинит winding
```

Inkscape (`potrace`/«object to path») не нужен; `svgpathtools`/`svg-path-properties` дают только метрики, не outline — не нужны. Нюансы реализации, найденные болью (зафиксированы в скрипте):
- `pathops.stroke()` порождает **conic** (round cap/join); `pathops.op` и итератор `segments` на conic падают с `UnsupportedVerbError: CONIC` → перед op вызывать `convertConicsToQuads(tolerance=1e-4)` для каждого пути;
- итератор `Path.segments` врёт на poly-quad цепочках (выдаёт `None`-точки и склеенные сегменты — первый прогон дал мусор, IoU 0.01) → выводить d через **`Path.verbs` + `Path.points`** (точный низкоуровневый список);
- служебный `<path fill="none" stroke="none" d="M0 0h24v24H0z"/>` из Tabler фильтровать по alpha цвета, а не по имени;
- `rect rx`, `circle`, `polygon` разворачивать в d (Lucide calendar содержит rect rx=2 — первый прогон упал, после поддержки rx — IoU 0.9996).

Готовый скрипт (в scratch, ~350 строк, stdlib + pathops): `stroke2vd.py`. Конвейт: SVG → разбор d/наследование атрибутов → (stroke→SkStroke|fill) → union → simplify → один `<path fillColor="#FFFFFFFF" fillType="evenOdd">` в `<vector 24×24>`, числа до 2 знаков, line endings LF.

### 2.3 Результаты прогона (stroke→fill, скрипт)

5 подопытных + батч 19Lucide-иконок (flame, heart, settings, activity, moon, bell, calendar, camera, clock, coffee, droplet, dumbbell, fish, footprints, pizza, sparkles, trophy, utensils, watch): **24/24 сконвертировались, 24/24 прошли IoU-сверку (min 0.958, типично 0.97–0.999)**, все вышедшие XML компилируются и линкуются aapt2 36.0.0. Детерминизм: повторные прогоны одного входа дают байт-в-байт идентичный файл (проверено `cmp`). `fill-rule: evenOdd` сохраняется (у Lucide/Tabler отверстия возникают после outline'а — дырка flame, кольцо settings); `<group>` в выводе нет никогда (выход — всегда один path). Кириллицы в именах нет (имена файлов = имена иконок либы, транслитерация не нужна).

Визуальная выверка (vision): flame-выход читается как пламя Lucide с характерным левым завитком; на левом завитке заметен лёгкий offset-артефакт (кривизна завитка ≈ половине толщины штриха; SkStroke честно следует round-join, «перехлёст» срезан simplify-ем). IoU 0.978. Для глифа 24dp на плотном экране не видно; при критичности — брать fill-вариант либы (Tabler filled) или `--precision 3`.

### 2.4 Рабочий пример полный текст: Lucide flame → ui3_flame.xml

Вход `icons/flame.svg` (ISC, stroke=currentColor width=2 round, viewBox 24):

```xml
<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24"
  fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
  <path d="M12 3q1 4 4 6.5t3 5.5a1 1 0 0 1-14 0 5 5 0 0 1 1-3 1 1 0 0 0 5 0c0-2-1.5-3-1.5-5q0-2 2.5-4" />
</svg>
```

Выход `stroke2vd.py` (скомпилирован и слинкован aapt2 36.0.0; IoU 0.9784 против оригинала, area-diff 0.13%):

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FFFFFFFF"
        android:fillType="evenOdd"
        android:pathData="M12.97 2.76Q13.89 6.44 16.64 8.73Q20 11.53 20 15Q20 19.62 16 21.93Q12 24.24 8 21.93Q4 19.62 4 15Q4 13 5.2 11.4Q5.23 11.36 5.26 11.32Q5.3 11.29 5.33 11.26Q5.37 11.22 5.41 11.19Q5.45 11.16 5.49 11.14Q5.53 11.11 5.58 11.09Q5.62 11.07 5.67 11.06Q5.71 11.04 5.76 11.03Q5.81 11.02 5.86 11.01Q5.91 11 5.96 11Q6.01 11 6.05 11Q6.1 11 6.15 11.01Q6.2 11.02 6.25 11.03Q6.3 11.04 6.34 11.06Q6.39 11.08 6.43 11.1Q6.48 11.12 6.52 11.15Q6.56 11.17 6.6 11.2Q6.65 11.23 6.69 11.27Q6.73 11.31 6.77 11.36Q6.8 11.4 6.84 11.45Q6.87 11.5 6.89 11.55Q6.92 11.6 6.94 11.66Q6.96 11.71 6.97 11.77Q6.99 11.83 6.99 11.88Q7 11.94 7 12Q7 12.87 7.75 13.3Q8.5 13.73 9.25 13.3Q10 12.87 10 12Q10 11.24 9.36 9.95Q8.5 8.24 8.5 7Q8.5 4.52 11.37 2.22L12.87 2.51Q12.88 2.53 12.89 2.54Q12.89 2.55 12.9 2.56Q12.9 2.57 12.9 2.57Q12.92 2.6 12.93 2.63Q12.94 2.65 12.94 2.66Q12.96 2.71 12.97 2.76ZM11.51 4.81Q10.5 5.95 10.5 7Q10.5 7.76 11.14 9.05Q12 10.76 12 12Q12 14.02 10.25 15.03Q8.5 16.04 6.75 15.03Q6.34 14.8 6.03 14.5Q6 14.75 6 15Q6 18.46 9 20.2Q12 21.93 15 20.2Q18 18.46 18 15Q18 12.47 15.36 10.27Q12.72 8.07 11.51 4.81Z" />
</vector>
```

## 3. Требования myfit — выполнение выходом скрипта

| Требование | Как выполнено |
|---|---|
| viewport 24×24 | нормализация на входе: масштаб с viewBox → 24 (работает и для 256×256 Phosphor) |
| white-форма `#FFFFFF` | параметр `--color`, дефолт `#FFFFFFFF` (ARGB, tint-ом MaterialTheme перекрашивается через ColorFilter — alpha-маска сохраняется) |
| evenOdd где отверстия | всегда `fillType="evenOdd"` — безопасно: simplify() даёт корректный winding, evenOdd не ломает простые контуры и спасает вложенные (проверено на flame/settings/календаре) |
| отсутствие `<group>` | вывод — ровно один `<path>`, групп нет по построению |
| детерминированность | фикс. точность (2 знака), LF, без timestamp/id; повторный прогон = байт-в-байт тот же файл (`cmp` OK) |
| имена | латиница (имя иконки либы), `ui3_<name>.xml` |

Замечание: существующие `ui3_*` в репо — чёрные 145×145; при переезде на новый пак MfGlyph не меняется (тонировка всё съедает), но проверять контраст по §1.1 доктрины надо на белых формах.

## 4. Пиксельная верификация (что можно, что нельзя)

- **Растеризовать VD «как Android» без Android — нельзя** честно: layoutlib лежит в Android Studio и headless-хука нет; Android-эмулятор/устройство запрещены задачами. Это ограничение остаётся: финальная правда — только прогон aapt2 (синтаксис/линковка) + визуальная выборка в Studio/на устройстве.
- **Но геометрию проверить можно полностью, и мы проверили.** android:pathData синтаксически = SVG d → оборачиваем выходной VD обратно в `<svg>` (pathData→d, fillType→fill-rule) и растеризуем **тем же движком**, что и оригинал. Движок: **resvg** (`@resvg/resvg-js`, Rust, prebuilt бинарь, ставится за секунды). **cairosvg не годится на Windows из коробки**: pip-пакет требует `libcairo-2.dll`, которой в системе нет (проверено — ctypes find_library падает); возиться с GTK-рантаймами не стали, resvg покрывает и SVG 1.1, и наш pathData.
- Метрика: **IoU alpha-масок** (`alpha>127`, растер 512px) + area-diff. Пороги: OK ≥ 0.90, WARN ≥ 0.80, FAIL < 0.80. Скрипт `verify_iou.py` (+`render_both.js`) в scratch; на 24 иконках min IoU 0.958.
- Что проверяется таким IoU: эквивалентность геометрии (stroke→outline не уехал, дырки на месте, d-парсер не ошибся). Что НЕ проверяется: поведение Android-растра (антиалиасинг Skia ≈ resvg/Skia, но не идентичен) и tint — они вне пиксельной сверки.
- Команда-гейт для CI: `aapt2 compile` + `aapt2 link` каждого файла (ловит currentColor, битый d, битые цвета) и IoU-сверка против исходного SVG как регрессия пайплайна.

## 5. Итоговое сравнение путей

| Путь | stroke-икона | детерминизм | myfit-совместимость | вердикт |
|---|---|---|---|---|
| Android Studio GUI импортёр | stroke→strokeColor (currentColor! битый линк) | ручной труд | нужен препроцессинг, не CI | нет |
| VdCommandLineTool / npm vd-tool (тот же AOSP-код) | strokeColor (+currentcolor битый) | CRLF, group | CI возможен, доработки | опционально |
| npm svg2vectordrawable | **теряет stroke совсем** | — | невидимые иконки | нет |
| npm svg-vectordrawable | strokeColor явно, белый цвет | хороший | stroke-Vd (см. §2.2A) | запасной |
| **skia-pathops скрипт (stroke→fill)** | **outline-заливка** | байт-детерминирован | все 6 требований | **основной** |

---

## FROZEN VERDICT

Рекомендуемый пайплайн «скачал SVG либы → ui3_*.xml в core/ui». Шаг за шагом, команды рабочие (scratch-корень `S=%TEMP%\icon-pipeline-research`; в проекте myfit положить `stroke2vd.py`, `verify_iou.py`, `render_both.js` в `tools/icons/` и закоммитить — этот отчёт их не переносит, файлы в scratch):

**Шаг 1. Сходник источников** (raw, без git-клонов):
```bash
curl -sfL -o icons/flame.svg https://raw.githubusercontent.com/lucide-icons/lucide/main/icons/flame.svg
curl -sfL -o icons/heart.svg  "https://unpkg.com/@tabler/icons@latest/icons/filled/heart.svg"
```

**Шаг 2. Один раз поднять окружение (вне репозитория):**
```bash
uv venv %TEMP%\icon-venv && uv pip install --python <venv-py> skia-pathops svgelements pillow numpy
cd tools/icons && npm install @resvg/resvg-js
```

**Шаг 3. Конверсия батчем** (stroke→fill, white, evenOdd, 24×24, без group, детерминированно):
```bash
for f in icons/*.svg: python tools/icons/stroke2vd.py $f core/ui/src/main/res/drawable-nodpi/ui3_<name>.xml --color #FFFFFFFF --precision 2
```

**Шаг 4. Гейты (не-interactive, перед мержем):**
```bash
# а) компиляция/линковка (ловит currentColor/битый d):
"C:\DevStack\Android\Sdk\build-tools\36.0.0\aapt2.exe" compile "res\\drawable\\ui3_<name>.xml" -o out
aapt2 link -o out/t.apk -I <sdk>/platforms/android-36/android.jar --manifest t/AndroidManifest.xml -R out
# б) пиксельная IoU-сверка оригинал↔VD:
python tools/icons/verify_iou.py icons/<name>.svg .../ui3_<name>.xml   # порог OK>=0.90
# в) детерминизм: повторный запуск шага 3 + cmp с предыдущим артефактом
```

**Шаг 5. Выкладка:** файлы в `core/ui/src/main/res/drawable-nodpi/ui3_*.xml`; в `MfGlyph` добавить константы (`UiR.drawable.ui3_<name>`); рендер только через `MfGlyph`/`Icon(tint=role)`; выборочно — один скриншот в Studio/на устройстве (последняя миля, чем не покрыт Android-растр).

**Stroke-икона в VD: ДА, но как?** Два рабочих ответа: (1) коротко — оставить `android:strokeColor`+`android:strokeWidth` (API21+, minSdk 31 позволяет; Compose `painterResource`/`Icon(tint)` и View-tint тонируют stroke корректно, теряется только на fill-only рендерерах и при `currentColor` — aapt2 link падает, обязателен препроцессинг цвета); (2) для myfit правильно — **перевести stroke в заливку вне Inkscape через Skia (`skia-pathops`: Path.stroke → union → simplify)**, что и делает рекомендуемый скрипт: на выходе белая залитая форма evenOdd 24×24, тонировка гарантирована, вес штриха унифицирован по пакету.

**Проверено вживую:** 24 SVG (Lucide stroke + Tabler filled/outline) → 24 валидных VD; aapt2 compile+link OK; IoU ≥ 0.958 все; повторный прогон байт-идентичен; svg2vectordrawable забракован (теряет stroke), cairosvg забракован (нет libcairo на Win), VdCommandLineTool из SDK jar не запускается (использовать npm vd-tool), GUI-импортёр не headless.
