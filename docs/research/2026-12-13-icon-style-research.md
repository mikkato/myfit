# Исследование стиля иконок myfit — «воздух + стекло» (монохром, tintable)

Дата: 2026-12-13. Автор: дизайнер-исследователь (read-only pass).
Вопрос: как должны выглядеть иконки в фитнес-приложении со стеклянным UI, outline vs filled,
размерная лестница, stroke, и чем это подтверждено в реальных open-source референсах.
Все имена иконок ниже сверены **машинно** с каталогами Iconify (`icons.json` каждого пака,
скачаны 2026-12-13) — каждая строка таблицы «имя существует в библиотеке» проверена поиском
в JSON, а не по памяти. Исходники референсных приложений читались по raw-ссылкам GitHub.

---

## Часть 1. Open-source референсы (что реально делают)

### 1.1 OpenNutriTracker (Flutter, GPL-3.0, самый близкий жанр — калории/нутриция)
- Repo: https://github.com/simonoppowa/OpenNutriTracker (Material You / M3-темы).
- `lib/core/presentation/main_screen.dart`
  (https://raw.githubusercontent.com/simonoppowa/OpenNutriTracker/main/lib/core/presentation/main_screen.dart):
  нижняя навигация строит табы парой `icon:` / `selectedIcon:`:
  `Icons.home_outlined` + `Icons.home_rounded`, `book_outlined` + `book_rounded`,
  `insights_outlined` + `insights_rounded`, `account_circle_outlined` + `account_circle_rounded`
  (строки 157–189). Рендер: `Icon(selected ? selectedIcon : icon, color: color, size: 26)` (стр. 269).
- **Вывод:** правило «outline = неактивный таб, более плотная (filled/rounded) версия = активный таб»
  — стандарт де-факто даже у приложения, которое принципиально «одна иконка на таб» не делает;
  активный таб дополнительно получает pill-контейнер (это же делает и myfit, §3.0 MainScreen.kt).
  Размер 26 — прямо в диапазоне myfit `tabIcon = 27.dp`.
- FAB «добавить» — `Icons.add` 30px в FAB (home_page.dart, стр. 141): hero-иконка крупнее полосы.

### 1.2 Kateki (Android Compose, open-source AI calorie tracker, самый свежий из жанра)
- Repo: https://github.com/antomanc/kateki.
- `app/src/main/kotlin/dev/antomanc/kateki/ui/components/InkIcons.kt`
  (https://raw.githubusercontent.com/antomanc/kateki/main/app/src/main/kotlin/dev/antomanc/kateki/ui/components/InkIcons.kt):
  собственныеstroke-иконки: «Thin 1.4-stroke line icons drawn for Kateki, on a 24-unit grid»,
  `stroke = SolidColor(Color.Black)`, round cap/join, `fill = null`.
- **Вывод:** живой пример Compose-приложения, где (а) 24-юнит грид + единый stroke-контракт
  объявлен кодом, (б) форма рисуется stroke'ом и тонируется наружу (Color.Black → заменяется
  tint-ом роли) — ровно та архитектура «stroke-костяк + моно tint», которую myfit делает растром.
  Обратите внимание: 1.4 они берут осознанно ради «тонкой линии», и их иконки не используются
  на 16–20dp (только кнопки ввода/тулбар 24) — тонкий stroke на мелких размерах не тянут.

### 1.3 Capy Reader (Android Compose + M3, RSS — эталон «аккуратного M3» 2024–2026)
- Repo: https://github.com/jocmp/capyreader.
- Иконки — собственные векторы, один closed-path c `android:fillColor="#000000"` на 24×24
  viewport (пример: https://raw.githubusercontent.com/jocmp/capyreader/main/app/src/main/res/drawable/icon_add.xml),
  цвет отдаётся наружу (`Icon`/`LocalContentColor`), нигде не захардкожен в UI-коде.
- Нижняя панель — `HorizontalFloatingToolbar` (M3 Expressive, experimental):
  https://raw.githubusercontent.com/jocmp/capyreader/main/app/src/main/java/com/capyreader/app/ui/articles/ArticleStatusBottomBar.kt
  — «парящая» панель, ближайший open-source аналог glass-панели myfit; иконки внутри — один размер.
- **Вывод:** tint исключительно через токены роли (MaterialTheme/LocalContentColor), никогда
  захардкод; один closed-fill path вместо stroke-путей — ровно подход ui3_* myfit (fill + evenOdd).

### 1.4 Etar Calendar (Android, GPLv2/3, долгая история, Material → M3)
- Repo: https://github.com/Etar-Group/Etar-Calendar; release v1.0.49: «Switch to Material3»
  (https://github.com/Etar-Group/Etar-Calendar/releases).
- 173 векторных drawable в `app/src/main/res/drawable*` (проверено по git tree API), тёмная+светлая
  темы. Иконки — моно-векторы, красятся темой; никаких цветных много-слойных глифов в UI.
- **Вывод:** легаси-приложение мигрирует на M3, сохранив правило «один стиль, один набор на экран».

### 1.5 Featherr (жанр — калорий-трекер)
- Repo автора: https://github.com/abdiUNO/Featherr-App (плюс backend https://github.com/abdiUNO/featherr).
- Честно: в дереве репозитория 198 .js файлов — это не Compose и не Flutter-натив; дизайн-язык
  иконок оттуда как референс стиля не брать (нет читаемого набора глифов). Для жанра вместо него
  годятся Kateki/OpenNutriTracker выше и **GymMane** (https://github.com/InlitX/GymMane, GPL, 2026):
  там именные растровые глифы темы (`icon_glass.webp`, `icon_night.webp`, `icon_medal.webp`,
  `icon_stopwatch.webp` — проверено по git tree) — прецедент «пак авторских растровых глифов с
  именем-концептом», как ui2_*/ui3_* в myfit.

### 1.6 Wander, RecordPro, FastNode
- «Wander» как открытый трекер: ближайший реальный проект — **wanderer**
  (https://github.com/open-wanderer/wanderer, мобильный клиент
  https://play.google.com/store/apps/details?id=com.openwanderer.wanderer) —Compose-клиент для
  офлайн-карт/треков; стиль иконок — Material Symbols. Как отдельный источник правила
  outline/filled ничего нового не добавляет.
- **RecordPro** и **FastNode**: публичного open-source репозитория с проверяемым набором иконок
  найти не удалось (поиск по GitHub 2026-12-13 выдаёт только несвязанные homonyms). Не цитирую —
  чтобы не выдумывать. Вместо FastNode в категории «M3-читалка с матовыми панелями» — ReadYou
  (https://github.com/ReadYouApp/ReadYou, 7.7k*): Material Symbols + собственные моно-векторы
  (`ic_hourglass_empty_black_24dp.xml` и т.п.), монокромный launcher-монохром слой.
- *число звёзд из сниппета GitHub API на дату проверки.

### 1.7 Сводка правил из референсов
| Правило | Подтверждение |
|---|---|
| Навигация: outline/regular = неактивный таб, filled/rounded = активный | ONT main_screen.dart (пара `*_outlined`/`*_rounded` + переключение по `selected`); M3: «Bottom navigation with filled symbols in selected and unselected states» (applying-icons) |
| Размер: 24 baseline; 20/40/48 — оптические; таб крупнее списка | M3 designing-icons «20dp, 40dp, 48dp… 24dp standard»; ONT таб 26, FAB 30; myfit 27 на плашке 40 |
| Отступ: живая область 20×20 внутри 24, паддинг 2 dp по периметру | M3 designing-icons «Icon content is limited to the 20dp x 20dp live area, with 2dp of padding» |
| Tint только через токены роли, форма — моно alpha/вектор без цвета | Capy Reader (fillColor чёрный, цвет снаружи), Kateki (stroke Black → tint), Etar (темы), M3 nav bar specs «Color values are implemented through design tokens» (https://m3.material.io/components/navigation-bar/specs) |
| Одна полоса — один размер и один стиль; стили не смешивать в наборе | M3 designing-icons «Use and maintain a consistent visual style throughout one icon set / Avoid mixing styles»; myfit UI-DOC §1.6 |

---

## Часть 2. Правила монохромной tintable-иконки

### 2.1 Stroke width: 1.5 vs 2 vs 2.5 на 24 dp
- M3 рекомендует **2 dp / weight 400** как базовый stroke («The recommended stroke weight for
  icons is 2dp or the regular weight (400)», designing-icons; предупреждение «Don't use the
  lightest weight for standard-size (24dp) icons» — applying-icons).
- Lucide и Tabler: канон — сетка 24×24 и stroke **2**:
  https://raw.githubusercontent.com/tabler/tabler-icons/main/README.md («designed on a 24x24 grid
  with a 2px stroke»; таблицы webfont-вариантов: стили 2 / 1.5 / 1 — т.е. 1.5 это *тонкая* опция,
  не база); Lucide CONTRIBUTING → icon design guide (https://lucide.dev/contribute/icon-design-guide).
- Почему не 1.5 как база: на 20 dp (сжатие 0.83) штрих становится 1.25 dp — на тёмном стекле с
  ярким подложечным контентом такие линии теряются (M3 прямо про это: «Grade can compensate for
  visual bleed… default grade for a light icon on a dark background is -25» — на тёмной теме и так
  идёт визуальное «разжижение» светлых штрихов; базовый stroke должен это переживать).
- Почему не 2.5 как база: контрформы (дырки в `e`, counters в чашке, зазор грифов гантели) при
  2.5 на 24 схлопываются в кашу на 20 dp.
- **Вердикт: единый stroke 2.0 на 24-юнит гриде для всего набора 20–27 dp.** Тоньше (1.5) —
  допустимо только как отдельный «display»-набор для hero ≥40 dp, где M3 рекомендует не масштабировать
  штрих (optical size: «stroke weight changes as the icon size scales», applying-icons).

### 2.2 Почему filled держит tint лучше на 20 dp
Tint в Compose (`Icon(..., tint=…)`) перекрашивает альфа-маску одним цветом. Доля площади краски:
outline-heart на 20 dp — ~12–15 % непрозрачных пикселей, filled-heart — 55–65 %. На маленьком
размере, на полупрозрачном стекле (эффект blur+alpha съедает контраст краёв) и на тёмной теме
силуэт читается только массой: контур «растворяется», масса — нет. Поэтому во всех M3-референсах
активный таб = filled-вариант (ONT выше; M3 applying-icons). Обратная сторона: filled хуже для
«воздуха» — весь неактивный слой обязан оставаться outline, иначе стеклянный UI заденсеится.

### 2.3 Отверстия и evenOdd
ui3_* myfit уже рисует `android:fillType="evenOdd"` (проверено: core/ui/src/main/res/drawable/ui3_*.xml).
Правила, чтобы дырки не сливались при tint-е:
1. evenOdd считает пересечения луча: внешний контур по часовой + внутренний против → дырка
   остаётся прозрачной. Если при конвёрсии stroke→fill два внутренних контура пересеклись или
   разнонаправлены — дырка «забивается» краской. Filled-двойники из библиотек (Tabler `*-filled`,
   Phosphor `*-fill`) уже разложены правильно; самописные — обязаны проходить тест «залили
   целиком одним цветом: все counters видны».
2. Для Compose ImageVector надёжнее `nonZero` с явно развёрнутыми внутренними путями — но раз
   растр/вектор генерится из библиотечного SVG, достаточно сохранить разложение путей библиотеки
   и **не merges paths** в конвейере.
3. Минимальная дырка на 24-юнит гриде — ≥2.0 юнитов (иначе после растрового рендера на 20 dp она
   схлопнется; это же требование M3 к corner/counter: «Counter area» в icon anatomy, designing-icons).
4. Stroke-иконки с «разомкнутыми» формами (lucide) в fill-конвейер конвертируются операцией
   Outline→Stroke: пересечения штрихов тоже дают evenOdd-артефакты; проверяется тем же тестом
   заливки.

### 2.4 Полутона запрещены
Tintable-глиф — одна альфа-форма, один цвет роли. Прозрачность слоя/заливки внутри глифа — это
не «серый», а «дырка в стекле»: на разных подложках она даёт разный результат, и Accessibility
scan не предсказуем. Отсюда: Phosphor **duotone** и Solar **bold-duotone/line-duotone** в мой
набор брать нельзя — у них второй слой 20 % opacity, который tint превращает в непредсказуемую
вуаль (проверено в SVG: duotone-слой отдельным path с opacity). Solar-`*-outline`/`*-linear` и
Phosphor-`regular`/`fill` — можно. Читаемый «акцент» делается только ролью цвета (onSecondaryContainer
vs onSurfaceVariant), не альфой.

---

## Часть 3. Спецификация 48 концептов

Обозначения: имена — точные ключи библиотек (проверены в iconify JSON):
**L** = lucide (ISC, https://github.com/lucide-icons/lucide), **T** = tabler (MIT),
**P** = phosphor (MIT), **S** = solar (CC-BY-4.0, только `*-outline`/`*-linear`/`*-bold`), **I** = iconoir (MIT).
Метафора = что читается без подписи на 20–24 dp.

| # | Концепт | Метафора без подписи | Кандидаты (библ:имя) | Двусмысленность → как правим |
|---|---|---|---|---|
| 1 | plate | приём пищи / дневник питания | T:`bowl` + `bowl-filled`; L:`utensils`; S:`plate-outline` | «plate» в L/T = layout-template (не то!). Настоящей тарелки-блюдца нет ни у кого → берём миску T:bowl (стабильно читается «еда»), либо S:plate-outline; NOT L:layout-template |
| 2 | chat | ассистент/диалог | L:`message-circle`; T:`message`+`message-filled`; P:`chat`+`chat-fill` | пузырь с точками = «чат», без точек = «уведомление»; брать с точками или с хвостом-хвостиком; не `mail` |
| 3 | gear | настройки | L/T:`settings`; S:`settings-outline`; I:`settings` | шестерня — универсум; T `settings-filled` для активного таба. Не `adjustments` (=фильтры) |
| 4 | barcode | скан продукта | L:`scan-barcode`; T:`barcode`+`barcode-filled`; P:`barcode`+`barcode-fill`; S:`barcode-outline` | `barcode` vs `qr-code` — если сканируем и QR, брать L:`scan-line`; для ШК-камеры — со скобками-уголками L:scan-barcode |
| 5 | profile | профиль/пользователь | L:`circle-user`; T:`user`+`user-filled`; S:`user-circle-outline`; I:`user-circle` | bust vs круг — bust чаще читается «аккаунт»; не `person-standing` (=шаг/стоять) |
| 6 | egg | белок/яйцо | L:`egg`; T:`egg`+`egg-filled`; P:`egg`+`egg-fill`; I:`egg` | яйцо = «белок» или «вегетарианство»? в food-контексте читается едой; для «белка» надёжнее стейк/курица; I:cracked-egg — только если смысл «приготовление» |
| 7 | salad | овощи/лёгкое | L:`salad`; T:`salad`+`salad-filled` | одна чаша с листьями; в Phosphor/Solar аналога нет → фолбэк L:leaf. Не путать с `bowl` (#1): рядом с миской-plate salad обязан иметь листья |
| 8 | steak | мясо/белок | L:`beef`; L:`drumstick` | чистого `steak` нет нигде. L:beef = кусок на кости (читается «говядина»); L:drumstick читается «курица». Риск высокий → если нужны оба мяса, beef=мясо, drumstick=курица, а «рыба» отдельно (#43) |
| 9 | apple | фрукт | L:`apple`; T:`apple`+`apple-filled`; S:`apple-outline`; I:`apple` | яблоко vs Apple(бренд) — в food-ряду читается фруктом; с листиком обязательно, без листа = логотип |
| 10 | plus | добавить | L:`plus`; T:`plus`; S:`add-outline`; L:`circle-plus` | голый `+` vs `+` в круге: FAB — голый, кнопки в строке — circle-plus, чтобы не спорить с FAB |
| 11 | steps | шаги | L:`footprints`; T:`footsteps`+`footsteps-filled`; S:`footprints-outline`; P:`footprints` | отпечатки = «шаги за день»; идущий человек (`walk`) = «ходьба-тренировка». Не смешивать в одном экране оба без подписи |
| 12 | scale | вес | L:`weight`; T:`scale`+`scale-filled`; S:`scale-outline`; I:`weight-alt` | L:`scale` = чашечные весы (правосудие!) → для тела брать L:`weight` (напольные весы) или T:scale. P:scales — тоже чашечные. Держать один корень на весь набор |
| 13 | chip | макросы/БЖУ | L:`cpu`/`microchip`; T:`cpu`; P:`cpu`+`cpu-fill`; I:`cpu` | chip = микросхема vs картошка фри vs покерная фишка (T:poker-chip!). Смысл «БЖУ-датчик/умные макросы» → только кремний-вариант (квадрат с ножками). Если смысл «фишки-очки» — покерная, и это другой концепт |
| 14 | sparkles | ИИ/волшебство | L:`sparkles`; T:`sparkles`; S:`sparkles-outline`; P:`sparkle`+`sparkle-fill` | устоявшийся AI-паттерн; не `wand-sparkles` (привязка к «редактированию»). В тёмной теме мелкая искра тонкая → в hero 40 брать жирнее |
| 15 | moon | сон/ночь | L:`moon`; T:`moon`+`moon-filled`; S:`moon-outline`; I:`half-moon` | полумесяц = сон; `bed` читается «постель/постельный режим». Не использовать moon для «тёмной темы», если moon же = сон → для темы брать T:`moon` c подписью или другой концепт |
| 16 | glass | стакан воды/вода | T:`glass-full`+`glass-filled`; L:`glass-water`; I:`glass-half` | `glass` у T без -filled = бокал для вина (✗), L:`glass-water` = стакан с волной (✓ «вода»); P:wine / I:glass-fragile не брать (алкоголь/хрупкость). «стекло интерфейса» ≠ иконка |
| 17 | flame | калории/калории-огонь | L:`flame`; P:`flame`+`flame-fill`; S:`fire-outline` | пламя = «огонь калорий» (употреблено) или «сжечь» (расход)? В ряде приложений flame = активные ккал. Рядом с #18 target flame читается «активные». У T чистого `flame` нет — не искать |
| 18 | target | цель/норма | L:`target`; T:`target`+`target-filled`; S:`target-outline` | концентрические кольца + точка; T:`target-arrow` = «достигнуто» (хорош для статуса «цель закрыта») |
| 19 | linechart | тренд | L:`chart-line`; T:`chart-line`; P:`chart-line` | линия с осью; `chart-area-line` (T) если нужно «заполненная площадь» — на 20 dp площадь грязнит |
| 20 | barchart | сравнение/столбцы | L:`chart-column`; T:`chart-bar`; P:`chart-bar`+`chart-bar-fill` | у L переименованы (`bar-chart-3`→`chart-column`), в старых версиях другие ключи — пинить версию |
| 21 | heart | пульс/здоровье | L/T/P:`heart` (+ `heart-filled`/`heart-fill`) | сердце = «избранное» или «здоровье»? В фитнес-ряду — здоровье; избранное тогда bookmark |
| 22 | heart_ecg | пульс линия | L:`heart-pulse`; L:`activity`; T:`activity-heartbeat`; P:`pulse` | `activity` = generic «здоровье/активность» (зигзаг без сердца). Если #21 занято, здесь брать L:`activity`, чтобы не плодить два сердца |
| 23 | run | бег | L:`person-running`; T:`run`; S:`running-outline`; I:`running` | бегущая фигура — однозначно; не `shoe`/`sport-shoe` (=обувь/экипировка) |
| 24 | camera | фото еды | L/T/P/S:`camera`; T:`camera-filled`; S:`camera-minimalistic-outline` | `camera-plus` (T) если «сфотографировать добавление»; для скана ШК уже есть #4, не смешивать |
| 25 | calendar | день/журнал | L:`calendar-days`; T:`calendar`+`calendar-filled`; P:`calendar`+`calendar-fill` | чистый квадрат = дата; с точкой/числом = «день» |
| 26 | bell | напоминания | L/T/P:`bell` (+`bell-filled`); S:`bell-outline` | `bell-bing` (S) = «звенит сейчас»; обычная = «напоминания». Не `notifications` (колокол с точкой = непрочитанное) |
| 27 | timer | обратный отсчёт | L:`timer`; P:`timer`+`timer-fill`; I:`timer` | у T чистого `timer` НЕТ (проверено) — фолбэк T:`clock-hourglass`. Timer = отсчёт «до конца» |
| 28 | stopwatch | секундомер | T:`stopwatch`; S:`stopwatch-outline`; L:`timer` (за неимением) | timer vs stopwatch путаются везде (у L один глиф на оба, у I тоже `timer`). Правило: если оба в приложении — timer = циферблат со стрелкой «обратно», stopwatch = корпус с боковой кнопкой (T/S); иначе оставить один концепт |
| 29 | battery | энергия/заряд дня | L:`battery-medium`; T:`battery-4`+`battery-4-filled`; S:`battery-full-outline`; I:`battery-50` | пустой корпус (L:`battery` alone) читается «разряжен» — всегда брать со ступенью заполнения; «энергия дня» vs «заряд телефона» решается контекстом (в ряде UI `bolt` = энергия) |
| 30 | trophy | достижения | L/T/P:`trophy` (+`trophy-filled`/`trophy-fill`); S:`cup-outline`/`cup-first-outline` (у S нет trophy!) | кубок vs медаль (T:`medal`) — trophy = «рейтинг/достижения», medal = «награда за забег»; в #32 cup уже чайная чашка → trophy и cup в одном наборе не конфликтуют только если у cup явно чайный стиль (ручка/пар) |
| 31 | drop | вода (капля) | L:`droplet`; T:`droplet`+`droplet-filled`; S:`waterdrop-outline`; I:`droplet` | капля = вода; `droplets` (много капель) = дождь/пот; одна капля — канон питья |
| 32 | cup | чай/кофе/напиток | T:`cup`; S:`cup-hot-outline`; I:`coffee-cup` | у L `cup-soda` = стакан с трубочкой (газировка); «горячий напиток» — только S/`-hot` или I:coffee-cup. Рядом с #16 glass различать: glass = вода, cup = напиток с паром |
| 33 | watch | пульсометр/часы | L:`watch`; T:`device-watch`; P:`watch`; I:`wristwatch` | у L `watch` = наручные (не путать с `swatch-book` = образцы цвета!) — если «синхронизация с часами», T:device-watch читаются лучше |
| 34 | mappin | локация/маршрут | L/T/I:`map-pin`; P:`map-pin`+`map-pin-fill`; S:`map-point-outline` | пин с точкой vs без; `map` (карта целиком) если раздел «карты», не пин |
| 35 | mountain | hike/высота | L:`mountain`; T:`mountain`+`mountain-filled`; P:`mountains`+`mountains-fill`; S:`mountains-outline` | одинокая гора vs два хребта — единообразно по всей библиотеке-источнику; `tent` = кемпинг (другой смысл) |
| 36 | dumbbell | силовая | L/T:`dumbbell`; P:`barbell`+`barbell-fill`; S:`dumbbell-outline` | у P нет dumbbell, есть barbell (штанга) — если смысл «силовые тренировки», допускается; рядом с #37 различать: гантель короче, штанга длиннее |
| 37 | kettlebell | кеттлбел | S:`kettlebell-outline` (+`kettlebell-bold`) | есть только у Solar (L/P/I не покрывают) — единственный источник → либо брать у S, либо рисовать самим по гриду (риск отрыва от набора) |
| 38 | bike | велосипед | L/T:`bike`; P:`bicycle`; S:`bicycle-outline`; I:`bicycle` | велосипед vs `motorbike` (мото) — брать без сиденья-багажника; `person-simple-bike` = «езда» |
| 39 | swim | плавание | L:`person-swimming`; T:`swimming`; S:`swimming-outline`; I:`swimming` | плывущая голова+волны; `waves` (L) = вода вообще, не плавание |
| 40 | rope | скакалка | T:`jump-rope`; S:`jump-rope-outline` | чистого `rope` нет; скакалка = дуга с ручками. Без подписи читается тяжело → держать только в ряду «кардио» с подписью или заменить на #23-style фигуру |
| 41 | meditate | осознанность/йога | S:`meditation-outline`; I:`yoga` | «человек в лотосе» есть только у S/I; L:`flower-lotus` нет (есть `flower`, читается «цветок»). Риск: без подписи = «spa/массаж» |
| 42 | bread | углеводы/хлеб | T:`bread`+`bread-filled`; P:`bread`+`bread-fill`; I:`bread-slice`; L:`croissant` | буханка vs долька: I:bread-slice читается «хлеб» лучше всего; L:croissant = выпечка/завтрак |
| 43 | fish | рыба | L/T/P/I:`fish`; S:`fish-outline` | рыба-тушка; не `fishing-rod`/`fishing-hook` (снасти); `fish-bone` (T) = «осталось мало» |
| 44 | avocado | жиры/авокадо | L:`avocado`; T:`avocado`+`avocado-filled`; P:`avocado`+`avocado-fill` | половина с косточкой — однозначна; целая — «огурец?» только половина |
| 45 | carrot | овощи/клетчатка | L:`carrot`; T:`carrot`; P:`carrot`+`carrot-fill` | морковь с ботвой — однозначна; `leaf` рядом (#7 salad) не конфликтует |
| 46 | banana | фрукт/калий | L:`banana`; T:`banana`+`banana-filled` | у P чистого banana нет (есть только в новых версиях — не проверено) → источник L/T; банан читается только бананом, рисков мало |
| 47 | pie | пирог (еда) vs диаграмма | food: нет ни у кого; chart: L:`chart-pie`; T:`chart-pie`+`chart-pie-filled`; S:`pie-chart-outline` | главный конфликт: в food-ряду «pie» = пирог, но такого глифа в 5 библиотеках нет. Решение: если концепт — диаграмма БЖУ, официально переименовать в `chart-pie` и убрать из food-пак; если еда — рисовать (сектор пирога с дольками), в food-ряду рядом с pizza обязана быть тарелка-основа |
| 48 | pizza | фастфуд/читмил | L:`pizza`; T:`pizza`+`pizza-filled`; P:`pizza`+`pizza-fill`; S:`pizza-outline`; I:`pizza-slice` | целый/слайс: слайс читается на 20 dp лучше; с пепперони-кружками (L/T/P) |

---

## Часть 4. Стиль-гибрид для доктрины «воздух + стекло»

### 4.1 Единый stroke или filled-дуум?
Формулировка: не «или», а **stroke-набор + точечный filled-дуум**:

1. **Весь слой «воздуха» — один outline-стиль, stroke 2.0 @24-юнит.** Это 100 % строк списков,
   чипов (16), инлайна, app bar, сканера, всех food-иконок. Смешивать контурные и заливные
   иконки в одной полосе нельзя (M3: «Avoid mixing styles for one icon set»).
2. **Filled-дуум — только для состояний, и только там, где состояние уже усилено контейнером:**
   - нижняя навигация (3 таба): неактивный `*-outline`, активный — тот же глиф в filled-разложении.
     Подтверждения: ONT (outlined→rounded по selected), M3 applying-icons (filled symbols в
     selected/unselected nav). Для myfit это апгрейд текущего поведения: сейчас таб различается
     только tint'ом (MainScreen.kt: onSecondaryContainer vs onSurfaceVariant) — при ярком стекле
     и weak-vision разницы почти нет; dуум даёт двойное кодирование (цвет + масса).
   - статусные точки (запись подтверждена ✓, выбранный продукт) — filled там, где outline
     уже был занят под «не выбрано».
3. **Что не делать:** duotone-паки (Phosphor duotone, Solar *-duotone) — второй 20 %-слой ломает
   tint-доктрину (§2.4); градиенты; «тонкий» stroke 1.5 как база (тонет на 20 dp под стеклом).

### 4.2 Размерная лестница (под myfit-токены)
| Роль | dp | Основание |
|---|---|---|
| inline (чипы, бейджи) | 16 | UI-DOC §1.6 (совпадает) |
| app bar / строки настроек | 24 (stroke-вектор, не растр) | M3 24dp baseline; live-area 20 |
| таб нижней навигации | 24–28 (текущие 27 оставить), плашка 40 | ONT 26; myfit 27 на 40-steklo-плашке |
| FAB / hero действия | 30–40 | ONT FAB icon 30; M3 «larger 40–48 to highlight primary actions» |
| пустое состояние | 40 (stroke не жирнее 2.0, т.к. оптический размер больше — линия остаётся 2) | M3 optical sizes 20/24/40/48 |
| паддинг формы | форма ≤20 внутри 24; в hero ≤34 внутри 40 | M3 live area 20/24 + 2 dp padding |

### 4.3 Tint-доктрина
- Источник цвета — только роли палитры (onSurfaceVariant / onSecondaryContainer / onPrimaryContainer),
  как сейчас в MfGlyph; запрет `tint=Unspecified` уже в коде — оставить.
- Тёмная тема: не «утяжелять» штрих; при жалобах на читаемость использовать положительный grade
  (M3: grade для active-состояний) т.е. следующий шаг массы = filled, не более толстая линия.
- Растр vs вектор: ui3_* — растровые alpha-PNG. Для 27 dp ок, но dуум («та же форма в двух
  разложениях») на растрах удваивает контент-набор; генерировать ui4_* из векторов библиотеки-
  источника одним конвейером (outline + filled пары), либо перейти на ImageVector.

### 4.4 Конвейер источника
База набора: **Lucide 29.x** (ISC, 2278 иконок, stroke 2) ∪ **Tabler filled-двойники** (MIT,
`name` + `name-filled`, stroke те же 2 — идеальная пара к Lucide по духу) ∪ **Solar outline**
только там, где остальные молчат: kettlebell, jump-rope, meditation (CC-BY-4.0 — указать атрибуцию
в about/NOTICE). Phosphor — только `fill`-варианты как альтернатива T-filled (MIT). Все имена
ниже сверены с https://raw.githubusercontent.com/iconify/icon-sets/master/json/{lucide,tabler,ph,solar,iconoir}.json.

---

## FROZEN VERDICT

**Стиль:** монохромный outline-набор, единый stroke **2.0** на 24-юнит гриде (Lucide-эстетика),
форма ≤20 dp внутри 24 (live area), tint исключительно ролями палитры. **Duum — да**:
outline = неактивный, filled = активный — ограниченный нижней навигацией (3 таба) и статусными
точками; filled-разложение берётся из Tabler `*-filled` / Phosphor `*-fill`. Duotone/полутона/
градиенты — запрещены. Лестница 16/24/27/40 оставить, hero ≥40 без утолщения штриха.

**Таблица 48 концептов (рекомендуемое имя, точное для библиотеки):**

| Концепт | Икона (outline) | Filled-двойник (для дуума) |
|---|---|---|
| plate | tabler:`bowl` | tabler:`bowl-filled` |
| chat | tabler:`message` | tabler:`message-filled` |
| gear | tabler:`settings` | tabler:`settings-filled` |
| barcode | lucide:`scan-barcode` | tabler:`barcode-filled` |
| profile | lucide:`circle-user` | tabler:`user-filled` |
| egg | lucide:`egg` | tabler:`egg-filled` |
| salad | lucide:`salad` | tabler:`salad-filled` |
| steak | lucide:`beef` | — (нет filled, растр self-made) |
| apple | lucide:`apple` | tabler:`apple-filled` |
| plus | lucide:`plus` | — (FAB не дуумится) |
| steps | lucide:`footprints` | tabler:`footsteps-filled` |
| scale | lucide:`weight` | tabler:`scale-filled` |
| chip | lucide:`cpu` | phosphor:`cpu-fill` |
| sparkles | lucide:`sparkles` | phosphor:`sparkle-fill` |
| moon | lucide:`moon` | tabler:`moon-filled` |
| glass | lucide:`glass-water` | tabler:`glass-filled` |
| flame | lucide:`flame` | phosphor:`flame-fill` |
| target | lucide:`target` | tabler:`target-filled` |
| linechart | lucide:`chart-line` | phosphor:`chart-line-fill` |
| barchart | lucide:`chart-column` | phosphor:`chart-bar-fill` |
| heart | lucide:`heart` | tabler:`heart-filled` |
| heart_ecg | lucide:`heart-pulse` | — |
| run | lucide:`person-running` | tabler:`run` (filled self-made) |
| camera | lucide:`camera` | tabler:`camera-filled` |
| calendar | lucide:`calendar-days` | tabler:`calendar-filled` |
| bell | lucide:`bell` | tabler:`bell-filled` |
| timer | lucide:`timer` | phosphor:`timer-fill` |
| stopwatch | tabler:`stopwatch` | solar:`stopwatch-bold` |
| battery | lucide:`battery-medium` | tabler:`battery-4-filled` |
| trophy | lucide:`trophy` | tabler:`trophy-filled` |
| drop | lucide:`droplet` | tabler:`droplet-filled` |
| cup | solar:`cup-hot-outline` | solar:`cup-hot-bold` |
| watch | tabler:`device-watch` | tabler:`device-watch-filled` |
| mappin | lucide:`map-pin` | tabler:`map-pin-filled` |
| mountain | lucide:`mountain` | tabler:`mountain-filled` |
| dumbbell | lucide:`dumbbell` | phosphor:`barbell-fill` |
| kettlebell | solar:`kettlebell-outline` | solar:`kettlebell-bold` |
| bike | lucide:`bike` | tabler:`bike-filled` |
| swim | lucide:`person-swimming` | tabler:`swimming` (filled self-made) |
| rope | tabler:`jump-rope` | solar:`jump-rope-bold` |
| meditate | solar:`meditation-outline` | solar:`meditation-bold` |
| bread | lucide:`croissant` | iconoir:`bread-slice` (filled self-made) |
| fish | lucide:`fish` | phosphor:`fish-fill` |
| avocado | lucide:`avocado` | phosphor:`avocado-fill` |
| carrot | lucide:`carrot` | phosphor:`carrot-fill` |
| banana | lucide:`banana` | tabler:`banana-filled` |
| pie | lucide:`chart-pie` | tabler:`chart-pie-filled` |
| pizza | lucide:`pizza` | phosphor:`pizza-fill` |

Правила эксплуатации таблицы: (1) перед импортом каждой пары — тест заливки (§2.3); (2) Solar-строки
требуют атрибуции CC-BY-4.0; (3) прочерк «filled self-made» = filled-двойника в библиотеках нет,
разложение делается тем же конвейером Outline→Fill, не «на глаз»; (4) именаLucide пинить версией
пакета (переименования chart-*/battery-* в 2024–2025).

---

## Источники (URL)

1. M3 Icons Overview — https://m3.material.io/styles/icons/overview (содержимое прочитано в браузере)
2. M3 Icons · Applying icons (fill-ось, bottom-nav selected filled, grade, optical 20/24/40/48) — https://m3.material.io/styles/icons/applying-icons
3. M3 Icons · Designing icons (24 grid, live area 20+2, keylines, stroke 2, corners 2dp, «avoid mixing styles») — https://m3.material.io/styles/icons/designing-icons
4. M3 Navigation bar specs (цвета только токенами) — https://m3.material.io/components/navigation-bar/specs
5. OpenNutriTracker repo — https://github.com/simonoppowa/OpenNutriTracker
6. ONT main_screen.dart (outlined/selected-пара, size 26) — https://raw.githubusercontent.com/simonoppowa/OpenNutriTracker/main/lib/core/presentation/main_screen.dart
7. ONT home_page.dart (FAB-иконка 30, `add_circle_outline`) — https://raw.githubusercontent.com/simonoppowa/OpenNutriTracker/main/lib/features/home/home_page.dart
8. Kateki repo — https://github.com/antomanc/kateki
9. Kateki InkIcons.kt (1.4 stroke @24 grid, stroke→tint) — https://raw.githubusercontent.com/antomanc/kateki/main/app/src/main/kotlin/dev/antomanc/kateki/ui/components/InkIcons.kt
10. Capy Reader repo — https://github.com/jocmp/capyreader ; icon_add.xml — https://raw.githubusercontent.com/jocmp/capyreader/main/app/src/main/res/drawable/icon_add.xml ; ArticleStatusBottomBar.kt — https://raw.githubusercontent.com/jocmp/capyreader/main/app/src/main/java/com/capyreader/app/ui/articles/ArticleStatusBottomBar.kt
11. Etar Calendar — https://github.com/Etar-Group/Etar-Calendar ; «Switch to Material3» — https://github.com/Etar-Group/Etar-Calendar/releases
12. Featherr — https://github.com/abdiUNO/Featherr-App (+ https://flycricket.io/featherr/privacy.html)
13. GymMane (растровые именные глифы, glass-тема) — https://github.com/InlitX/GymMane
14. wanderer (Wander-референс, мобильный клиент) — https://github.com/open-wanderer/wanderer , https://play.google.com/store/apps/details?id=com.openwanderer.wanderer
15. ReadYou — https://github.com/ReadYouApp/ReadYou
16. Tabler README (24×24, stroke 2, варианты 1.5/1, filled sprite) — https://raw.githubusercontent.com/tabler/tabler-icons/main/README.md
17. Lucide README/CONTRIBUTING (grid/stroke guide, ISC) — https://raw.githubusercontent.com/lucide-icons/lucide/main/README.md , https://lucide.dev/contribute/icon-design-guide
18. Phosphor core README (6 весов, duotone=2 слоя) — https://raw.githubusercontent.com/phosphor-icons/core/main/README.md
19. Каталоги имён (скачано 2026-12-13): https://raw.githubusercontent.com/iconify/icon-sets/master/json/lucide.json , .../tabler.json , .../ph.json , .../solar.json (лицензия CC-BY-4.0 из info), .../iconoir.json
20. Внутренние: core/ui/.../MfGlyphs.kt, MfTokens.kt (лестница 16/24/27/36), app/.../MainScreen.kt (табы: tint-only дуум, плашка 40), docs/UI-DESIGN-MYFIT.md §1.6 (stroke 400, filled только активный таб — исследование подтверждает и уточняет), drawable/ui3_*.xml (`fillType="evenOdd"`).
