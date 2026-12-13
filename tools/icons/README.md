# tools/icons — пачка иконок ui3_*/ui3f_*

Генерация монохромных VectorDrawable пакета `core/ui/.../drawable-nodpi/ui3_*.xml`
из SVG открытых библиотек по замороженному пайплайну
(`docs/research/2026-12-13-icon-pipeline.md`): stroke→fill через skia-pathops,
растер 24×24, `fillColor=#FFFFFFFF`, `fillType=evenOdd`, без `<group>`,
байт-детерминированный вывод. `svg2vectordrawable`/`cairosvg` — БРАК, не использовать.

## Состав

| Файл | Роль |
|---|---|
| `manifest.json` | концепт → библиотека → исходный файл → лицензия (+status kept_old) |
| `downloads/` | скачанные/самописные SVG-исходники (input пакета) |
| `fetch.sh` | перекачать библиотечные SVG (curl, raw.githubusercontent/unpkg) |
| `stroke2vd.py` | конвертер SVG → VectorDrawable (skia-pathops) |
| `verify_iou.js` | гейт: IoU альфа-масок оригинал↔VD через @resvg/resvg-js (порог 0.90) |
| `montage.js` | контактный лист SVG в PNG (визуальная проверка читаемости) |
| `build_pack.py` | драйвер: конверсия всех записей манифеста + гейты + укладка в res |
| `gates.log` | журнал последнего прогона гейтов + сводка |
| `gen_attribution.py` | генерация `assets/attribution/icons.md` из манифеста |
| `out/` | артефакты VD (пре instal-копий в drawable-nodpi) |

## Пересборка одной командой

Нужны: git-bash, uv, node, Android build-tools 36.0.0 в `C:/DevStack/Android/Sdk`.

```bash
cd tools/icons
uv venv .venv && uv pip install --python .venv/Scripts/python.exe skia-pathops svgelements pillow numpy
npm install @resvg/resvg-js
bash fetch.sh                                        # исходники SVG (опционально)
.venv/Scripts/python.exe build_pack.py               # конверсия + гейты + укладка
.venv/Scripts/python.exe gen_attribution.py          # assets/attribution/icons.md
```

`build_pack.py` для каждой записи манифеста: `stroke2vd.py` → гейт
**aapt2 compile+link** (минимальный манифест в `.gate/`; ловит `currentColor`
и битый `d`) → гейт **IoU ≥ 0.90** (`verify_iou.js`, растер 512 px) → гейт
**детерминизма** (повторный прогон + побайтовое сравнение). 2 попытки; не
прошёл — в `manifest.json` ставится `status=kept_old` с причиной, старый
`ui3_*.xml` НЕ трогается. Полный журнал — `gates.log`.

## Добавление/замена глифа

1. Положить SVG в `downloads/` (или дописать URL в `fetch.sh`), обновить
   `manifest.json` (lib/file/dl/license; при самоделке — пометить и написать
   причину в `note`).
2. Опционально проверить читаемость: `node montage.js out/sheet.png 120 black downloads/<файл>.svg ...`
3. `build_pack.py --only <концепт>` — одиночный прогон с гейтами.
4. `gen_attribution.py` — обновить атрибуцию.

## Правила стиля (из docs/research/2026-12-13-icon-style-research.md)

- Outline stroke 2.0 на 24-гриде, форма ≤20 live-area, round cap/join.
- Filled — только дуум нижней навигации (`ui3f_*`: plate/chat/gear).
- Никаких полутонов/duotone/градиентов; tint только ролями темы (MfGlyph).
- Спорные концепты: plate=tabler bowl (НЕ lucide layout-template),
  scale=lucide weight (напольные), chip=lucide cpu (кремний),
  timer=lucide timer / stopwatch=tabler stopwatch, cup=tabler coffee (пар).
- Самоделки (egg, kettlebell, rope, meditate) рисуются по тому же гриду и
  логируются в `manifest.json.note`.

## Лицензии

Tabler MIT, Lucide ISC — см. `assets/attribution/icons.md` (автогенерация).
