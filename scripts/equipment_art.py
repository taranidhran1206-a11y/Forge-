#!/usr/bin/env python3
"""Forge's equipment pictures for the gym log's Explore tab, drawn in the same style as the muscle
pictures: flat yellow, orange and salmon shapes with thick black outlines.

One drawing per kind of equipment, written out twice from the same shapes:
  android/app/src/main/res/drawable/eq_<kind>.xml   (vector drawables)
  web/js/gym-icons.js                               (SVG strings for the website)
Run: python3 scripts/equipment_art.py [--preview]   (preview: build/equipment/preview.html)
"""
import math
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
Y, O, S, K, G = "#FFC857", "#FE640A", "#FF8564", "#000000", "#FFE3A3"
LINE = 3.6  # outline width on the 120 x 120 grid


def f(v):
    v = round(v, 2)
    return str(int(v)) if v == int(v) else str(v)


def pt(p):
    return f"{f(p[0])},{f(p[1])}"


# ── shapes: each is (path, fill, stroke, width) ──

def shape(d, fill, stroke=K, width=LINE):
    return (d, fill, stroke, width)


def rect(x, y, w, h, r, fill):
    r = min(r, w / 2, h / 2)
    if r <= 0:
        d = f"M{pt((x, y))}h{f(w)}v{f(h)}h{f(-w)}z"
    else:
        d = (f"M{pt((x + r, y))}h{f(w - 2 * r)}a{f(r)},{f(r)} 0 0,1 {f(r)},{f(r)}v{f(h - 2 * r)}"
             f"a{f(r)},{f(r)} 0 0,1 {f(-r)},{f(r)}h{f(-(w - 2 * r))}a{f(r)},{f(r)} 0 0,1 {f(-r)},{f(-r)}"
             f"v{f(-(h - 2 * r))}a{f(r)},{f(r)} 0 0,1 {f(r)},{f(-r)}z")
    return shape(d, fill)


def circle(cx, cy, r, fill, width=LINE):
    return shape(f"M{pt((cx - r, cy))}a{f(r)},{f(r)} 0 1,0 {f(2 * r)},0a{f(r)},{f(r)} 0 1,0 {f(-2 * r)},0z", fill, width=width)


def ellipse(cx, cy, rx, ry, fill, rot=0):
    a = math.radians(rot)
    p1 = (cx - rx * math.cos(a), cy - rx * math.sin(a))
    p2 = (cx + rx * math.cos(a), cy + rx * math.sin(a))
    return shape(f"M{pt(p1)}A{f(rx)},{f(ry)} {f(rot)} 1,0 {pt(p2)}A{f(rx)},{f(ry)} {f(rot)} 1,0 {pt(p1)}z", fill)


def poly(points, fill):
    return shape("M" + "L".join(pt(p) for p in points) + "z", fill)


def capsule(p1, p2, r, fill):
    """A rounded bar from p1 to p2, r thick on each side."""
    dx, dy = p2[0] - p1[0], p2[1] - p1[1]
    n = math.hypot(dx, dy) or 1
    nx, ny = -dy / n * r, dx / n * r
    a, b = (p1[0] + nx, p1[1] + ny), (p2[0] + nx, p2[1] + ny)
    c, d = (p2[0] - nx, p2[1] - ny), (p1[0] - nx, p1[1] - ny)
    return shape(f"M{pt(a)}L{pt(b)}A{f(r)},{f(r)} 0 0,0 {pt(c)}L{pt(d)}A{f(r)},{f(r)} 0 0,0 {pt(a)}z", fill)


def hexagon(cx, cy, r, fill, rot=0):
    return poly([(cx + r * math.cos(math.radians(rot + 60 * i)), cy + r * math.sin(math.radians(rot + 60 * i))) for i in range(6)], fill)


def tube(d, fill, width=7):
    """A rope, cable or band: a thick black line with a coloured line inside it."""
    return [(d, "none", K, width + LINE * 1.6), (d, "none", fill, width)]


def line(d, width=LINE, color=K):
    return (d, "none", color, width)


# ── the pictures ──

def barbell():
    out = [rect(6, 56, 108, 8, 3, Y)]
    for side in (-1, 1):
        cx = 60 + side * 34
        out += [rect(cx - 5 - side * 7, 26, 10, 68, 4, O), rect(cx - 4 + side * 6, 34, 8, 52, 3, O),
                rect(cx - 3 - side * 15, 50, 6, 20, 2, K)]
    return out


def dumbbell():
    out = []
    for oy, ox in ((44, 6), (80, -6)):
        cx = 60 + ox
        out += [rect(cx - 22, oy - 5, 44, 10, 4, Y),
                hexagon(cx - 28, oy, 16, O, 30), hexagon(cx - 28, oy, 8, S, 30),
                hexagon(cx + 28, oy, 16, O, 30), hexagon(cx + 28, oy, 8, S, 30)]
    return out


def bodyweight():
    # A push-up: hands under the shoulders, body in one line, feet on the floor
    return [line("M6,98H114", LINE),
            capsule((22, 88), (52, 70), 6.5, S),           # legs
            capsule((54, 70), (86, 56), 10, O),             # body
            capsule((84, 58), (86, 92), 5.5, Y),            # arm
            circle(98, 48, 10, Y),                          # head
            rect(10, 86, 16, 8, 3, K)]                      # shoes


def kettlebell():
    handle = shape("M34,74C24,6 96,6 86,74L74,74C80,26 40,26 46,74Z", Y)
    return [handle, circle(60, 80, 28, O), shape("M42,74A19,19 0 0,1 58,60", "none", S, 5),
            rect(42, 102, 36, 8, 3, K)]


def ezbar():
    bar = "M8,60L30,60L40,52L50,66L60,52L70,66L80,52L90,60L112,60"
    out = tube(bar, Y, 6)
    for side in (-1, 1):
        cx = 60 + side * 40
        out += [rect(cx - 4, 34, 8, 52, 3, O), rect(cx - 3 + side * 9, 40, 6, 40, 3, O)]
    return out


def trapbar():
    out = [hexagon(60, 60, 34, Y, 0), hexagon(60, 60, 22, K, 0)]
    out += [rect(44, 52, 7, 16, 2, S), rect(69, 52, 7, 16, 2, S)]
    out += [rect(4, 56, 22, 8, 3, Y), rect(94, 56, 22, 8, 3, Y)]
    out += [rect(8, 34, 9, 52, 4, O), rect(103, 34, 9, 52, 4, O)]
    return out


def cable():
    out = [rect(16, 104, 88, 8, 3, K), rect(20, 10, 10, 96, 3, Y), rect(64, 10, 10, 96, 3, Y), rect(20, 8, 54, 10, 3, Y),
           rect(34, 54, 26, 46, 3, K)]
    out += [line(f"M36,{y}H58", 2.2, Y) for y in (62, 70, 78, 86, 94)]
    out += [circle(84, 22, 7, S)]
    out += [line("M78,18L47,18L47,54", 2.4), line("M88,26L98,74", 2.4)]
    out += [capsule((90, 80), (108, 72), 4.5, O)]
    return out


def machine():
    # A seated press: frame, seat, back pad and a lever arm with a handle
    return [rect(14, 102, 92, 8, 3, K), rect(70, 20, 12, 84, 4, Y), rect(30, 72, 40, 10, 4, O),
            rect(46, 82, 8, 22, 2, Y), rect(58, 36, 12, 38, 4, O),
            capsule((76, 30), (104, 54), 5, Y), capsule((98, 52), (98, 70), 4.5, K),
            circle(76, 30, 6, S)]


def sledmachine():
    # A 45-degree leg press: the rail, the sled with a plate on it, the seat at the bottom
    return [rect(8, 100, 104, 8, 3, K),
            capsule((40, 98), (104, 30), 5, Y),
            poly([(66, 46), (92, 72), (80, 84), (54, 58)], O),
            circle(96, 40, 13, K), circle(96, 40, 5, S),
            capsule((12, 64), (20, 92), 6, O), rect(18, 84, 34, 9, 4, O), rect(30, 93, 7, 8, 2, Y)]


def smith():
    out = [rect(18, 8, 10, 100, 3, Y), rect(92, 8, 10, 100, 3, Y), rect(18, 6, 84, 9, 3, Y),
           rect(6, 44, 108, 7, 3, Y), rect(34, 40, 5, 15, 2, K), rect(81, 40, 5, 15, 2, K),
           rect(8, 30, 9, 36, 4, O), rect(103, 30, 9, 36, 4, O),
           rect(34, 80, 52, 10, 4, O), rect(42, 90, 6, 16, 2, K), rect(72, 90, 6, 16, 2, K),
           rect(10, 104, 100, 7, 3, K)]
    return out


def powersled():
    return [poly([(10, 96), (102, 96), (110, 86), (110, 104), (10, 104)], K),
            rect(26, 82, 66, 12, 3, Y), rect(42, 18, 9, 66, 3, Y), rect(70, 18, 9, 66, 3, Y),
            ellipse(60, 76, 22, 8, O), ellipse(60, 70, 22, 8, O), rect(56, 60, 8, 14, 2, K)]


def weighted():
    return [circle(48, 66, 34, Y), circle(48, 66, 22, G), circle(72, 56, 34, O),
            circle(72, 56, 22, S), circle(72, 56, 7, K)]


def resistanceband():
    return [rect(14, 26, 92, 18, 9, S), rect(10, 52, 92, 18, 9, Y), rect(18, 78, 92, 18, 9, O)]


def band():
    out = tube("M34,40C34,96 50,104 60,104C70,104 86,96 86,40", Y, 7)
    for cx in (34, 86):
        out += [shape(f"M{cx - 14},14L{cx + 14},14L{cx + 6},38L{cx - 6},38Z", K), rect(cx - 9, 16, 18, 8, 3, O)]
    return out


def suspension():
    out = [rect(50, 4, 20, 10, 3, K)]
    out += tube("M56,14L34,84", Y, 6) + tube("M64,14L86,84", Y, 6)
    out += [rect(52, 40, 16, 6, 2, O)]
    for cx in (30, 90):
        out += [circle(cx, 96, 12, O), circle(cx, 96, 5, K)]
    return out


def medball():
    return [circle(60, 60, 46, O), shape("M24,34C44,52 76,52 96,34", "none", K, 6),
            shape("M24,86C44,68 76,68 96,86", "none", K, 6), rect(40, 52, 40, 16, 6, Y),
            shape("M34,30A34,34 0 0,1 54,20", "none", S, 5)]


def battlerope():
    out = []
    for rx, ry in ((46, 22), (36, 16), (26, 11), (16, 7)):
        out += tube(f"M{60 - rx},70A{rx},{ry} 0 1,0 {60 + rx},70A{rx},{ry} 0 1,0 {60 - rx},70", Y, 6)
    out += tube("M106,70C112,56 104,40 88,34", Y, 6)
    out += [rect(80, 26, 14, 14, 3, O)]
    return out


def abroller():
    return [capsule((6, 60), (114, 60), 6, Y), rect(4, 52, 22, 16, 6, O), rect(94, 52, 22, 16, 6, O),
            circle(60, 60, 30, K), circle(60, 60, 20, O), circle(60, 60, 7, Y)]


def ball():
    return [circle(60, 62, 48, S), shape("M60,14C40,40 40,84 60,110", "none", K, 3),
            shape("M60,14C80,40 80,84 60,110", "none", K, 3), shape("M30,32A40,40 0 0,1 52,20", "none", Y, 6)]


def foamroll():
    return [rect(20, 38, 84, 44, 22, O), ellipse(26, 60, 12, 22, Y),
            circle(26, 60, 5, K)] + [circle(x, y, 2.6, S, 2) for x in (48, 64, 80, 94) for y in (50, 60, 70)]


def other():
    # A rolled exercise mat
    return [rect(10, 74, 100, 18, 4, Y), rect(30, 40, 64, 36, 18, S), ellipse(34, 58, 12, 18, O),
            shape("M34,58m-6,0a6,8 0 1,0 12,0a4,5 0 1,0 -8,0", "none", K, 2.4)]


KINDS = {
    "barbell": barbell, "dumbbell": dumbbell, "bodyweight": bodyweight, "kettlebell": kettlebell, "ezbar": ezbar,
    "trapbar": trapbar, "cable": cable, "machine": machine, "sledmachine": sledmachine, "smith": smith,
    "powersled": powersled, "weighted": weighted, "resistanceband": resistanceband, "band": band,
    "suspension": suspension, "medball": medball, "battlerope": battlerope, "abroller": abroller,
    "ball": ball, "foamroll": foamroll, "other": other,
}


def flat(items):
    out = []
    for it in items:
        if isinstance(it, list):
            out += it
        else:
            out.append(it)
    return out


def svg(kind):
    body = ""
    for d, fill, stroke, width in flat(KINDS[kind]()):
        body += f'<path d="{d}" fill="{fill}"'
        if stroke:
            body += f' stroke="{stroke}" stroke-width="{f(width)}" stroke-linejoin="round" stroke-linecap="round"'
        body += "/>"
    return f'<svg viewBox="-4 -4 128 128" aria-hidden="true">{body}</svg>'


def vector(kind):
    rows = []
    for d, fill, stroke, width in flat(KINDS[kind]()):
        attrs = [f'android:pathData="{d}"', f'android:fillColor="{"#00000000" if fill == "none" else fill}"']
        if stroke:
            attrs += [f'android:strokeColor="{stroke}"', f'android:strokeWidth="{f(width)}"',
                      'android:strokeLineJoin="round"', 'android:strokeLineCap="round"']
        rows.append("        <path " + " ".join(attrs) + " />")
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            f'<!-- {kind}: drawn by scripts/equipment_art.py. Edit the script, not this file. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="120dp" android:height="120dp"\n'
            '    android:viewportWidth="128" android:viewportHeight="128">\n'
            '    <group android:translateX="4" android:translateY="4">\n'
            + "\n".join(rows) + "\n    </group>\n</vector>\n")


def main():
    import json
    drawable = os.path.join(ROOT, "android/app/src/main/res/drawable")
    for k in KINDS:
        with open(os.path.join(drawable, f"eq_{k}.xml"), "w") as fh:
            fh.write(vector(k))
    with open(os.path.join(ROOT, "web/js/gym-icons.js"), "w") as fh:
        fh.write("// Equipment pictures, drawn by scripts/equipment_art.py. Edit the script, not this file.\n")
        fh.write("const PICTURES = " + json.dumps({k: svg(k) for k in KINDS}, indent=1) + ";\n\n")
        fh.write("export const equipmentIcon = (key) => PICTURES[key] || PICTURES.other;\n")
    print("wrote", len(KINDS), "pictures")
    if "--preview" in sys.argv:
        out = os.path.join(ROOT, "build/equipment")
        os.makedirs(out, exist_ok=True)
        cells = "".join(f'<div><div class="p">{svg(k)}</div><b>{k}</b></div>' for k in KINDS)
        with open(os.path.join(out, "preview.html"), "w") as fh:
            fh.write('<meta charset="utf-8"><style>body{background:#0A0A0A;color:#eee;font:14px sans-serif;margin:16px}'
                     '.g{display:grid;grid-template-columns:repeat(4,150px);gap:12px}.g>div{background:#171717;border-radius:18px;'
                     'padding:10px;text-align:center}.p svg{width:120px;height:120px}</style><div class="g">' + cells + "</div>")
        print("wrote", os.path.join(out, "preview.html"))


if __name__ == "__main__":
    main()
