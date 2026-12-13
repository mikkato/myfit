#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""stroke2vd.py — SVG (stroke или fill) → Android VectorDrawable (заливка).

Замороженный пайплайн из docs/research/2026-12-13-icon-pipeline.md:
  SVG → разбор (svgelements) → отсев невидимых путей (alpha, а не имя:
  Tabler-служебка M0 0h24v24H0z проходит сюда с fill=none stroke=none) →
  stroke-пути: Path.stroke(width, cap, join, miter) в контур-заливку →
  convertConicsToQuads ДО op (pathops на conic падает UnsupportedVerbError) →
  union всех путей → simplify() (режет самопересечения, чинит winding) →
  ровно один <path fillColor="#FFFFFFFF" fillType="evenOdd"> в <vector 24x24>.
Вывод d — через Path.verbs + Path.points (итератор Path.segments врёт на
poly-quad цепочках — см. пайплайн-док §2.2). Числа до --precision знаков,
хвостовые нули срезаются, LF, без id/timestamp → повторный прогон байт-идентичен.

Использование:
  python stroke2vd.py input.svg output.xml [--color #FFFFFFFF] [--precision 2]
"""
import argparse
import io
import re
import sys

from svgelements import SVG, Path as SvgPath, Rect, Circle, Line, SimpleLine, Shape, Color
import pathops
from pathops import Path as SkPath, PathVerb, PathOp, LineCap, LineJoin

VIEW = 24.0  # целевой грид


def color_visible(c):
    """Виден ли цвет (fill/stroke): none / alpha=0 → невидим.
    Нюанс svgelements: Color('None') имеет value=255, но alpha=None —
    признак «none» именно по alpha (None или 0), не по value."""
    if c is None:
        return False
    try:
        if c.value is None:
            return False
    except AttributeError:
        return False
    try:
        if c.alpha is None or c.alpha == 0:
            return False
    except AttributeError:
        pass
    return True


def fmt_num(v, prec):
    """Число для pathData: фикс. точность, хвостовые нули прочь."""
    s = f"{v:.{prec}f}"
    if "." in s:
        s = s.rstrip("0").rstrip(".")
    return s if s not in ("-0", "") else "0"


def svg_to_skpath(sp):
    """svgelements-фигура (абсолютные сегменты, трансформации применены
    svgelements при парсинге) → pathops.Path. Дуги → кубические."""
    p = SkPath()
    segs = sp if isinstance(sp, SvgPath) else sp.segments()
    for seg in segs:
        t = type(seg).__name__
        if t == "Move":
            p.moveTo(seg.end.x, seg.end.y)
        elif t == "Line":
            p.lineTo(seg.end.x, seg.end.y)
        elif t == "CubicBezier":
            p.cubicTo(seg.control1.x, seg.control1.y, seg.control2.x,
                      seg.control2.y, seg.end.x, seg.end.y)
        elif t == "QuadraticBezier":
            p.quadTo(seg.control.x, seg.control.y, seg.end.x, seg.end.y)
        elif t == "Arc":
            if abs(seg.sweep) >= 6.28318:
                raise ValueError("бесконечная дуга (полный эллипс?)")
            for cb in seg.as_cubic_curves():
                p.cubicTo(cb.control1.x, cb.control1.y, cb.control2.x,
                          cb.control2.y, cb.end.x, cb.end.y)
        elif t == "Close":
            p.close()
        else:
            raise ValueError(f"неизвестный сегмент {t}")
    return p


def parse_svg(path_in):
    """Разбор SVG. Возвращает (fill_paths, stroked, cap, join, miter).
    масштаб — множитель от viewBox до 24."""
    with open(path_in, encoding="utf-8") as f:
        text = f.read()
    # Iconify-обёртка width/height="1em" ломает viewbox_transform в svgelements
    text = re.sub(r'\b(width|height)="1em"', r'\1="24"', text)
    svg = SVG.parse(io.StringIO(text), reify=True)
    vb = svg.viewbox
    if vb is None or vb.width <= 0 or vb.height <= 0:
        raise ValueError("нет валидного viewBox")
    scale = VIEW / max(vb.width, vb.height)
    offx, offy = vb.x, vb.y
    cap_map = {"round": LineCap.ROUND_CAP, "square": LineCap.SQUARE_CAP}
    vals = getattr(svg, "values", {}) or {}
    cap = cap_map.get(str(vals.get("stroke-linecap", "butt")).lower(),
                      LineCap.BUTT_CAP)
    join_map = {"round": LineJoin.ROUND_JOIN, "bevel": LineJoin.BEVEL_JOIN}
    join = join_map.get(str(vals.get("stroke-linejoin", "miter")).lower(),
                        LineJoin.MITER_JOIN)
    miter = float(vals.get("stroke-miterlimit", 4) or 4)
    stroke_w = float(vals.get("stroke-width", 1) or 1)
    root_stroke = getattr(svg, "stroke", None)
    root_fill = getattr(svg, "fill", None)

    fills, strokes = [], []
    for el in svg.elements():
        # circle/rect/line/polygon тоже разворачиваем в path-сегменты
        # (svgelements: у всех Shape есть .segments(); пайплайн-док §2.2)
        if not isinstance(el, (SvgPath, Rect, Circle, SimpleLine, Line)):
            continue
        # reify=True: svgelements уже применил все transform к геометрии
        if len(list(el.segments())) == 0:
            continue
        sp = el  # все Shape итерируются сегментами в svg_to_skpath
        stroke = el.stroke if color_visible(el.stroke) else (
            root_stroke if color_visible(root_stroke) else None)
        fill = el.fill if color_visible(el.fill) else (
            root_fill if color_visible(root_fill) else None)
        # Tabler-служебка и любые невидимые пути: ни видимого fill, ни stroke
        if not color_visible(stroke) and not color_visible(fill):
            continue
        sk = svg_to_skpath(sp)
        # нормализация к 24-гриду (сдвиг viewBox + масштаб)
        sk.transform(scale, 0, 0, scale, -offx * scale, -offy * scale)
        if color_visible(stroke):
            w = float(getattr(el, "stroke_width", None) or stroke_w)
            strokes.append((sk, w * scale))
        if color_visible(fill):
            fills.append(sk)
    return fills, strokes, cap, join, miter


def emit(path, color, precision):
    """pathops.Path → строка pathData через verbs+points (сегменты врут)."""
    path.convertConicsToQuads(1e-4)
    verbs, pts = path.verbs, path.points
    out, i = [], 0
    for v in verbs:
        if v == PathVerb.MOVE:
            x, y = pts[i]; i += 1
            out.append("M%s %s" % (fmt_num(x, precision), fmt_num(y, precision)))
        elif v == PathVerb.LINE:
            x, y = pts[i]; i += 1
            out.append("L%s %s" % (fmt_num(x, precision), fmt_num(y, precision)))
        elif v == PathVerb.QUAD:
            (cx, cy), (x, y) = pts[i], pts[i + 1]; i += 2
            out.append("Q%s %s %s %s" % tuple(fmt_num(t, precision) for t in (cx, cy, x, y)))
        elif v == PathVerb.CUBIC:
            vals = [xy for pt in pts[i:i + 3] for xy in pt]; i += 3
            out.append("C" + " ".join(fmt_num(t, precision) for t in vals))
        elif v == PathVerb.CONIC:
            raise RuntimeError("conic дожил до вывода — convertConicsToQuads не отработал")
        elif v == PathVerb.CLOSE:
            out.append("Z")
        else:
            raise RuntimeError(f"неизвестный verb {v}")
    d = "".join(out)
    return (
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:width="24dp"\n'
        '    android:height="24dp"\n'
        '    android:viewportWidth="24"\n'
        '    android:viewportHeight="24">\n'
        '    <path\n'
        f'        android:fillColor="{color}"\n'
        '        android:fillType="evenOdd"\n'
        f'        android:pathData="{d}" />\n'
        "</vector>\n"
    )


def convert(path_in, path_out, color="#FFFFFFFF", precision=2):
    fills, strokes, cap, join, miter = parse_svg(path_in)
    if not fills and not strokes:
        raise RuntimeError("нет ни одного видимого пути")
    out = SkPath()
    for sk, w in strokes:
        s = SkPath()
        s.addPath(sk)
        s.stroke(w, cap, join, miter)
        s.convertConicsToQuads(1e-4)  # до op — иначе UnsupportedVerbError
        out.addPath(s)
    for sk in fills:
        sk.convertConicsToQuads(1e-4)
        out.addPath(sk)
    # union склеивает перекрывающиеся штрихи без швов; simplify режет
    # самопересечения и чинит winding (evenOdd в выводе безопасен).
    # На части геометрически вырожденных штрихов (lucide flame — завиток
    # радиусом ≈ половине толщины) op падает PathOpsError; для одного
    # контура union тождественен, а simplify делает то же самое — фолбэк.
    try:
        merged = pathops.op(out, out, PathOp.UNION)
    except pathops.PathOpsError:
        merged = SkPath()
        merged.addPath(out)
    merged.simplify()
    if len(merged.verbs) == 0:
        raise RuntimeError("после union/simplify путь пуст")
    xml = emit(merged, color, precision)
    with open(path_out, "w", encoding="utf-8", newline="\n") as f:
        f.write(xml)
    return xml


def main():
    ap = argparse.ArgumentParser(description="SVG stroke/fill → VectorDrawable (заливка)")
    ap.add_argument("svg")
    ap.add_argument("vd")
    ap.add_argument("--color", default="#FFFFFFFF")
    ap.add_argument("--precision", type=int, default=2)
    a = ap.parse_args()
    convert(a.svg, a.vd, a.color, a.precision)


if __name__ == "__main__":
    main()
