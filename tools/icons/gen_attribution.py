#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""gen_attribution.py — assets/attribution/icons.md из tools/icons/manifest.json."""
import json
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
man = json.loads((HERE / "manifest.json").read_text(encoding="utf-8"))

lines = [
    "# Атрибуция иконок",
    "",
    "Пак `ui3_*`/`ui3f_*` (core/ui drawable-nodpi) собран пайплайном `tools/icons/`",
    f"(см. `tools/icons/README.md`) из открытых библиотек. Дата сборки: {man['date']}.",
    "",
    "## Лицензии источников",
    "",
    "| Библиотека | Лицензия | Источник |",
    "|---|---|---|",
    "| Tabler Icons | MIT (c) 2020-2026 Paweł Kuna | https://github.com/tabler/tabler-icons |",
    "| Lucide | ISC (c) Lucide Icons and Contributors | https://github.com/lucide-icons/lucide |",
    "| Самоделки myfit | собственные глифы, заимствований нет | — |",
    "",
    "Tabler (MIT) и Lucide (ISC) не требуют обязательной атрибуции в UI; этот файл",
    "закрывает требование NOTICE для ISC («сохранить copyright notice»).",
    "",
    "## Использованные файлы",
    "",
]

by_lib = {}
for name, e in man["icons"].items():
    if e.get("status") == "kept_old":
        continue
    by_lib.setdefault(e["lib"], []).append((name, e))

titles = {"tabler": "Tabler Icons (MIT)", "lucide": "Lucide (ISC)",
          "selfmade": "Самоделки myfit (без внешних источников)"}
for lib in ("tabler", "lucide", "selfmade"):
    if lib not in by_lib:
        continue
    lines.append(f"### {titles[lib]} — {len(by_lib[lib])} шт.")
    lines.append("")
    for name, e in sorted(by_lib[lib]):
        filled = " *(filled-двойник таба)*" if e.get("status") == "filled" else ""
        lines.append(f"- `{e['file']}` → `ui3{'f' if e.get('status') == 'filled' else ''}_{name.replace('_filled', '')}.xml`{filled}")
    lines.append("")

kept = [(n, e) for n, e in man["icons"].items() if e.get("status") == "kept_old"]
if kept:
    lines.append("## kept_old (старый глиф оставлен, гейты не пройдены)")
    lines.append("")
    for n, e in sorted(kept):
        lines.append(f"- `{n}`: {e.get('reason', '—')}")
    lines.append("")

out = ROOT / "assets/attribution/icons.md"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text("\n".join(lines), encoding="utf-8", newline="\n")
print("wrote", out)
