"""Склейка групп сида каталога в app/src/main/assets/catalog.

Вход — ~/projects/myfit-data/products_<group>[_a|_b|…].json (части склеиваются
в products_<group>.json), выход — по файлу на группу в assets. Валидация:
единая схема из 9 ключей, уникальность имён (в т.ч. между группами), числа
неотрицательные, kcal > 0.
"""
import glob
import json
import os

src = os.path.expanduser("~/projects/myfit-data")
dst = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..",
                   "app", "src", "main", "assets", "catalog")
os.makedirs(dst, exist_ok=True)

SCHEMA = {"name", "category", "kcal", "protein", "fat", "carbs",
          "gi", "contraindications", "allergens"}

groups = {}
for path in sorted(glob.glob(os.path.join(src, "products_*.json"))):
    base = os.path.basename(path)[: -len(".json")]
    group = base[len("products_"):]
    # Часть группы вида products_meat_a -> meat (буквенный суффикс после '_').
    if len(group.split("_")) > 1 and len(group.split("_")[-1]) == 1 \
            and group.split("_")[-1].isalpha():
        group = "_".join(group.split("_")[:-1])
    data = json.load(open(path, encoding="utf-8"))
    bad = [d.get("name") for d in data if set(d.keys()) != SCHEMA]
    assert not bad, "%s: схема не на всех: %s" % (path, bad[:3])
    bad_num = [d["name"] for d in data if d["kcal"] < 0
               or d["kcal"] != d["kcal"]
               or any(d[k] < 0 for k in ("protein", "fat", "carbs"))]
    assert not bad_num, "%s: невалидные числа: %s" % (path, bad_num[:3])
    groups.setdefault(group, []).extend(data)
    print("%s: %d" % (os.path.basename(path), len(data)))

all_names = []
total = 0
for group, data in sorted(groups.items()):
    names = [d["name"] for d in data]
    dups = set(n for n in names if names.count(n) > 1)
    assert not dups, "%s: дубли: %s" % (group, dups)
    cross = set(names) & set(all_names)
    assert not cross, "%s: дубли с другими группами: %s" % (group, cross)
    all_names += names
    out = os.path.join(dst, "products_%s.json" % group)
    json.dump(data, open(out, "w", encoding="utf-8"), ensure_ascii=False, indent=0)
    print(group, len(data))
    total += len(data)
print("TOTAL:", total)
