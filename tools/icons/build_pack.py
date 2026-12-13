#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""build_pack.py — сборка пачки ui3_*/ui3f_* по manifest.json + гейты (пайплайн §4/FROZEN).

Гейты для каждого файла:
  1) aapt2 compile + aapt2 link минимальным манифестом (ловит currentColor/битый d);
  2) IoU против исходного SVG через @resvg/resvg-js (verify_iou.js), порог 0.90;
  3) детерминизм: повторный прогон stroke2vd + cmp — байт-в-байт.
Прошёл — кладём в out/ и (для ui3_) в core/ui/.../drawable-nodpi/. Не прошёл после
2 попыток — статус kept_old, старый файл не трогаем. Лог: gates.log.

Запуск (из tools/icons): .venv/Scripts/python.exe build_pack.py [--only имя ...]
"""
import argparse
import json
import os
import shutil
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent          # репозиторий myfit
DL = HERE / "downloads"
OUT = HERE / "out"
RES = ROOT / "core/ui/src/main/res/drawable-nodpi"
SCRATCH = HERE / ".gate"           # служебные файлы aapt2 (не артефакт)
AAPT2 = Path(r"C:/DevStack/Android/Sdk/build-tools/36.0.0/aapt2.exe")
ANDROID_JAR = Path(r"C:/DevStack/Android/Sdk/platforms/android-36/android.jar")
PY = str(HERE / ".venv/Scripts/python.exe")

MANIFEST_XML = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="ru.myfit.icontest" android:versionCode="1" android:versionName="1">
    <uses-sdk android:minSdkVersion="31"/>
    <application/>
</manifest>
"""


def sh(cmd, **kw):
    r = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8",
                       errors="replace", **kw)
    return r.returncode, (r.stdout or "") + (r.stderr or "")


def gate_aapt2(name, xml_path):
    """compile + link каждого файла отдельно. aapt2 требует parent-каталог
    res/drawable*/ и Windows-пут с backslash (в git-bash forward-slate даёт
    'bad resource path'). Возвращает (ok, сообщение)."""
    resd = SCRATCH / "res" / "drawable"
    resd.mkdir(parents=True, exist_ok=True)
    comp = SCRATCH / "compiled"
    comp.mkdir(parents=True, exist_ok=True)
    staged = resd / f"{name}.xml"
    shutil.copyfile(xml_path, staged)
    for f in comp.glob(f"drawable_{name}.xml.flat"):
        f.unlink()
    rc, out = sh([str(AAPT2), "compile", str(staged).replace("/", "\\"),
                  "-o", str(comp).replace("/", "\\")])
    if rc != 0:
        return False, "compile: " + out.strip()[:300]
    flat = comp / f"drawable_{name}.xml.flat"
    if not flat.exists():
        return False, "compile: нет .flat на выходе"
    (SCRATCH / "AndroidManifest.xml").write_text(MANIFEST_XML, encoding="utf-8")
    apk = SCRATCH / f"{name}.apk"
    rc, out = sh([str(AAPT2), "link", "-o", str(apk).replace("/", "\\"),
                  "-I", str(ANDROID_JAR).replace("/", "\\"),
                  "--manifest", str(SCRATCH / "AndroidManifest.xml").replace("/", "\\"),
                  "-R", str(flat).replace("/", "\\")])
    if rc != 0:
        return False, "link: " + out.strip()[:300]
    return True, "aapt2 ok"


def gate_iou(svg_path, xml_path):
    """IoU оригинал↔VD. Возвращает (ok|None, iou, сообщение)."""
    rc, out = sh(["node", str(HERE / "verify_iou.js"), str(svg_path), str(xml_path)])
    line = out.strip().splitlines()[-1] if out.strip() else ""
    try:
        iou = float(line.split()[1])
    except (IndexError, ValueError):
        return None, 0.0, "IoU: сбой resvg: " + line[:200]
    return line.endswith("PASS"), iou, line


def gate_determinism(svg_path, xml_path):
    """Повторный прогон → cmp с артефактом."""
    again = SCRATCH / f"again_{os.path.basename(xml_path)}"
    SCRATCH.mkdir(parents=True, exist_ok=True)
    rc, out = sh([PY, str(HERE / "stroke2vd.py"), str(svg_path), str(again)])
    if rc != 0:
        return False, "повторный прогон упал: " + out[-200:]
    a = Path(xml_path).read_bytes()
    b = again.read_bytes()
    return (a == b), ("cmp: идентично" if a == b else "cmp: РАСХОЖДЕНИЕ байтов")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--only", nargs="*", default=None, help="собрать только эти концепты")
    ap.add_argument("--no-install", action="store_true", help="не писать в drawable-nodpi")
    args = ap.parse_args()

    man = json.loads((HERE / "manifest.json").read_text(encoding="utf-8"))
    OUT.mkdir(exist_ok=True)
    SCRATCH.mkdir(exist_ok=True)
    log_lines = []
    results = {}

    for name, e in man["icons"].items():
        if args.only and name not in args.only:
            continue
        svg = DL / e["dl"]
        filled = e.get("status") == "filled"
        res_name = ("ui3f_" if filled else "ui3_") + name.replace("_filled", "")
        xml = OUT / f"{res_name}.xml"
        log_lines.append(f"=== {name} ← {e['lib']}:{e['file']} → {res_name}.xml")
        if not svg.exists():
            log_lines.append(f"  ПРОПУСК: нет {svg.name} → kept_old")
            results[name] = ("kept_old", "нет исходника")
            continue

        status = "kept_old"
        reason = ""
        for attempt in (1, 2):
            # 1) конверсия
            rc, out = sh([PY, str(HERE / "stroke2vd.py"), str(svg), str(xml)])
            if rc != 0:
                reason = f"stroke2vd (попытка {attempt}): " + out.strip().splitlines()[-1][:200]
                log_lines.append("  " + reason)
                continue
            # 2) aapt2
            ok, msg = gate_aapt2(res_name, xml)
            log_lines.append(f"  гейт aapt2: {msg}")
            if not ok:
                reason = msg
                continue
            # 3) IoU
            ok, iou, msg = gate_iou(svg, xml)
            log_lines.append(f"  гейт IoU: {msg}")
            if ok is not True:
                reason = f"IoU {iou:.4f} < 0.90" if ok is False else msg
                continue
            # 4) детерминизм
            ok, msg = gate_determinism(svg, xml)
            log_lines.append(f"  гейт cmp: {msg}")
            if not ok:
                reason = msg
                continue
            status = "filled" if filled else "replaced"
            reason = ""
            break
        if status in ("replaced", "filled") and not args.no_install:
            shutil.copyfile(xml, RES / xml.name)
        results[name] = (status, reason)
        log_lines.append(f"  ИТОГ: {status}" + (f" ({reason})" if reason else ""))

    # сводка
    ok_n = sum(1 for s, _ in results.values() if s == "replaced")
    fill_n = sum(1 for s, _ in results.values() if s == "filled")
    old_n = sum(1 for s, _ in results.values() if s == "kept_old")
    log_lines.append("")
    log_lines.append(f"СВОДКА: заменено outline = {ok_n}, filled = {fill_n}, "
                     f"kept_old = {old_n}, всего записей = {len(results)}")
    for n, (s, r) in sorted(results.items()):
        if s == "kept_old":
            log_lines.append(f"  kept_old {n}: {r}")
    (HERE / "gates.log").write_text("\n".join(log_lines) + "\n", encoding="utf-8")
    print("\n".join(log_lines[-6:]))
    # помечаем kept_old в манифесте (не теряя остальные записи)
    changed = False
    for n, (s, r) in results.items():
        if s == "kept_old" and man["icons"][n].get("status") != "kept_old":
            man["icons"][n]["status"] = "kept_old"
            man["icons"][n]["reason"] = r
            changed = True
        elif s in ("replaced",) and man["icons"][n].get("status") == "kept_old":
            del man["icons"][n]["status"]
            man["icons"][n].pop("reason", None)
            changed = True
    if changed:
        (HERE / "manifest.json").write_text(
            json.dumps(man, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
