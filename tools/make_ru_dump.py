#!/usr/bin/env python3
"""Заглушка M1 (ТЗ §8.1/§15): генератор RU-дампа Open Food Facts для myfit.

Реальная генерация — M2. Формат артефакта (заморожен ТЗ §8.1):
  myfit-ru-YYYYMM.jsonl.gz  — JSON Lines, по одной записи slim-поля на товар;
  фильтр: countries_tags=russia AND nutriments.energy-kcal_100g != null;
  поля: code, product_name, brands, nutriments(energy-kcal_100g,
  proteins_100g, fat_100g, carbohydrates_100g, sugars_100g, fat_100g_saturated?
  no — saturated-fat_100g), nutriscore_grades, image_url, last_modified_t,
  serving_quantity.
Источник: HF parquet openfoodfacts/product-database food.parquet (или JSONL-дамп
static.openfoodfacts.org). Публикация — GitHub Release mikkato/myfit; версия
среза кладётся в mf_settings.dump_version. Лицензия данных — ODbL (атрибуция обязательна).

Запуск (M2):  python tools/make_ru_dump.py --month 202612 --out myfit-ru-202612.jsonl.gz
"""

import sys


def main() -> int:
    print("make_ru_dump.py: реальная генерация подключается на M2 (ТЗ §8.1).", file=sys.stderr)
    print(__doc__)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
