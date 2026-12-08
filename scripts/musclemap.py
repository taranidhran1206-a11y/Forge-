#!/usr/bin/env python3
"""
Forge's muscle map: an original, flat-shaded body drawn front and back, with each muscle
as its own shape. This script is the source of truth. It writes

  android/app/src/main/java/com/forge/app/gym/MuscleShapes.kt  (path data for MuscleMapView)
  web/js/muscle-shapes.js                                     (the same shapes for the website)
  build/musclemap/preview.png                                  (with --preview, to look at it)

Shapes are written for the figure's right half (x >= 100 in a 200 x 420 box) and mirrored.
Run:  python3 scripts/musclemap.py [--preview chest,biceps]
"""
import os
import re
import sys

W = 200

# ── shared silhouette ──────────────────────────────────────────────────────────────────────
# One half of the trunk and leg, drawn down the outside and back up the inside.
TRUNK = """M100 46 C104 46 108 47 110 50 C112 55 113 59 114 62 C124 66 136 68 146 72
C150 74 152 80 150 88 C147 98 143 106 141 114 C139 140 132 172 131 198
C131 212 138 224 141 236 C145 262 144 294 135 322 C133 328 132 332 132 336
C138 350 137 372 129 392 C128 398 129 402 132 406 C134 411 128 414 120 414
C114 414 109 413 109 409 C109 404 111 399 111 392 C108 376 106 352 110 337
C110 330 110 326 109 320 C106 300 103 270 101 246 L100 246 Z"""

ARM = """M144 72 C161 68 174 79 176 98 C177 116 176 140 176 162 C177 168 178 172 179 178
C183 196 183 216 180 236 C184 246 185 262 178 271 C173 276 165 275 162 268
C159 258 161 246 164 236 C159 216 155 196 154 178 C153 172 154 168 154 164
C150 146 146 128 143 112 C146 100 148 88 147 74 Z"""

# Drawn in muscle grey but never lit: kneecaps on the front.
DETAILS_FRONT = ["M114 324 C119 321 125 322 128 327 C129 333 125 337 120 337 C115 337 112 333 114 324 Z"]

HEAD = "M100 10 C111 10 117 19 117 32 C117 45 110 54 100 54 C90 54 83 45 83 32 C83 19 89 10 100 10 Z"

# ── muscles, front ─────────────────────────────────────────────────────────────────────────
FRONT = {
    "neck": ["M106 47 C111 53 113 60 108 69 C105 64 104 56 106 47 Z"],
    "traps": ["M112 57 C120 63 132 67 143 71 C131 72 119 71 111 67 C112 64 112 61 112 57 Z"],
    "chest": ["M102 79 C115 73 133 73 145 81 C148 92 146 104 140 113 C131 121 114 125 102 121 Z"],
    "front_delts": ["M139 73 C146 69 153 68 158 70 C160 84 160 104 161 128 C156 121 150 112 146 104 C142 97 140 88 139 80 Z"],
    "side_delts": ["M158 70 C167 72 174 83 175 98 C176 110 171 121 161 128 C160 104 160 84 158 70 Z"],
    "biceps": ["M149 117 C157 112 168 118 171 134 C173 150 169 164 162 170 C156 162 151 146 150 130 C149 125 149 120 149 117 Z"],
    "forearms": ["M156 171 C166 169 177 173 179 187 C181 205 180 222 178 233 L166 233 C161 214 157 195 155 178 C155 175 155 173 156 171 Z"],
    "serratus": ["M129 117 L139 114 L139 120 L131 123 L139 123 L138 129 L130 130 L138 131 L136 136 L128 135 Z"],
    "abs": [
        "M102 125 C108 124 116 124 120 126 C121 131 121 137 120 142 C115 143 108 143 102 142 Z",
        "M102 145 C108 144 116 144 121 145 C122 151 122 157 121 162 C115 163 108 163 102 162 Z",
        "M102 165 C108 164 116 164 121 165 C122 171 122 177 121 182 C115 183 108 183 102 182 Z",
        "M102 185 C108 184 116 184 121 185 C122 192 122 198 121 204 C115 205 108 205 102 204 Z",
        "M102 207 C109 206 117 207 121 208 C120 221 113 234 102 242 Z",
    ],
    "obliques": ["M124 136 C130 136 136 139 138 145 C136 166 132 186 131 200 C132 214 130 224 124 234 C124 206 123 166 124 136 Z"],
    "abductors": ["M134 226 C140 230 143 238 143 251 C138 245 134 237 134 226 Z"],
    "adductors": ["M102 247 C108 245 116 249 121 257 C119 273 113 292 108 303 C104 292 102 270 102 247 Z"],
    "quads": [
        "M133 240 C142 251 143 280 138 306 C135 316 131 321 126 323 C128 300 128 270 133 240 Z",
        "M126 240 C132 251 131 285 126 312 C123 318 119 318 116 312 C114 285 117 258 126 240 Z",
        "M112 287 C118 295 123 306 122 318 C118 326 112 326 110 320 C108 306 109 295 112 287 Z",
    ],
    "shins": ["M117 340 C123 342 127 352 127 366 C127 376 125 384 123 390 L119 390 C118 376 116 360 117 340 Z"],
    "calves": [
        "M129 338 C135 346 136 362 132 380 C130 384 129 386 128 386 C129 370 130 354 129 338 Z",
        "M113 338 C107 348 106 364 110 380 C112 384 114 384 115 380 C115 364 116 350 113 338 Z",
    ],
}

# ── muscles, back ──────────────────────────────────────────────────────────────────────────
BACK = {
    "traps": ["M101 50 C106 55 111 60 114 63 C124 67 136 69 145 73 C133 80 122 90 116 104 C110 118 105 134 101 150 Z"],
    "rear_delts": ["M141 74 C147 70 153 68 158 70 C160 84 160 104 161 128 C156 120 150 110 145 101 C141 94 139 84 141 74 Z"],
    "side_delts": ["M158 70 C167 72 174 83 175 98 C176 110 171 121 161 128 C160 104 160 84 158 70 Z"],
    "upper_back": ["M119 99 C127 89 138 84 146 88 C149 96 147 106 141 113 C132 115 124 113 116 109 C116 105 117 102 119 99 Z"],
    "middle_back": ["M105 132 C111 123 118 115 124 114 C128 121 128 132 122 141 C116 146 110 146 105 143 Z"],
    "lats": ["M127 116 C134 117 140 116 141 120 C139 142 135 166 131 188 C126 200 118 210 108 215 C109 200 111 182 113 168 C119 151 126 133 127 116 Z"],
    "lower_back": ["M102 156 C106 157 109 163 110 174 C112 192 114 210 113 226 C110 229 105 229 102 228 Z"],
    "triceps": ["M150 118 C159 111 171 116 174 132 C176 148 173 162 166 170 C160 166 155 156 153 144 C151 134 150 125 150 118 Z"],
    "forearms": ["M156 171 C166 169 177 173 179 187 C181 205 180 222 178 233 L166 233 C161 214 157 195 155 178 C155 175 155 173 156 171 Z"],
    "abductors": ["M120 214 C130 213 138 218 141 228 C141 233 140 236 139 238 C133 229 126 224 117 222 C117 219 118 216 120 214 Z"],
    "glutes": ["M101 229 C113 223 130 226 139 239 C143 252 142 266 134 274 C122 280 108 279 101 273 Z"],
    "hamstrings": [
        "M125 283 C135 285 140 293 139 307 C137 321 132 330 126 334 C124 318 122 300 125 283 Z",
        "M104 283 C112 281 119 282 122 286 C121 304 122 320 122 332 C114 332 108 322 106 308 C104 298 104 290 104 283 Z",
    ],
    "calves": [
        "M122 339 C131 343 136 353 134 367 C132 375 127 379 122 379 C121 367 121 351 122 339 Z",
        "M112 339 C118 339 121 345 120 357 C120 369 118 381 113 383 C108 377 106 365 107 353 C108 345 110 341 112 339 Z",
        "M114 386 C120 386 125 384 128 382 C127 390 124 397 122 401 L116 401 C115 395 114 391 114 386 Z",
    ],
}

# Fibre lines drawn over the bigger muscles for a little depth (clipped to the muscle).
FIBRES = {
    "front": {
        "chest": ["M104 84 C118 86 132 86 144 84", "M104 94 C118 97 132 97 145 92", "M104 104 C118 108 130 108 143 101", "M104 114 C116 117 126 116 138 110"],
        "quads": ["M130 250 C133 275 132 300 124 318", "M122 250 C122 280 121 300 119 314"],
        "side_delts": ["M162 76 C168 88 170 104 166 120"],
        "front_delts": ["M146 76 C152 88 156 104 158 120"],
        "biceps": ["M160 120 C165 134 165 152 162 166"],
        "forearms": ["M167 172 C170 195 171 215 172 233"],
    },
    "back": {
        "traps": ["M104 60 C116 70 128 74 142 74", "M103 80 C110 86 116 92 120 98", "M102 110 C106 104 110 98 114 94"],
        "lats": ["M126 122 C124 150 118 180 110 204", "M134 124 C132 150 128 172 122 196"],
        "glutes": ["M104 240 C116 236 128 240 136 250", "M104 256 C116 254 128 258 136 266"],
        "hamstrings": ["M131 290 C132 310 130 322 127 330"],
        "triceps": ["M162 118 C164 134 164 150 162 164"],
        "side_delts": ["M162 76 C168 88 170 104 166 120"],
    },
}

# Catalogue muscle names → regions. Groups (Muscles.GROUPS) → regions.
MUSCLE_REGIONS = {
    "abdominals": ["abs"], "abs": ["abs"], "obliques": ["obliques"],
    "chest": ["chest"], "pectorals": ["chest"], "serratus anterior": ["serratus"],
    "shoulders": ["front_delts", "side_delts", "rear_delts"], "delts": ["front_delts", "side_delts", "rear_delts"],
    "front delts": ["front_delts"], "side delts": ["side_delts"], "rear delts": ["rear_delts"],
    "biceps": ["biceps"], "triceps": ["triceps"], "forearms": ["forearms"],
    "lats": ["lats"], "middle back": ["middle_back"], "upper back": ["upper_back", "middle_back"],
    "lower back": ["lower_back"], "spine": ["lower_back"], "traps": ["traps"], "neck": ["neck", "traps"],
    "levator scapulae": ["traps", "neck"],
    "glutes": ["glutes"], "abductors": ["abductors"], "adductors": ["adductors"],
    "quadriceps": ["quads"], "quads": ["quads"], "hamstrings": ["hamstrings"],
    "calves": ["calves"], "shins": ["shins"],
}
GROUP_REGIONS = {
    "Chest": ["chest"], "Back": ["lats", "upper_back", "middle_back"], "Shoulders": ["front_delts", "side_delts", "rear_delts"],
    "Biceps": ["biceps"], "Triceps": ["triceps"], "Forearms": ["forearms"], "Traps": ["traps"],
    "Abs": ["abs", "obliques"], "Lower back": ["lower_back"], "Glutes": ["glutes"], "Quads": ["quads"],
    "Hamstrings": ["hamstrings"], "Calves": ["calves"], "Hips": ["adductors", "abductors"], "Neck": ["neck"],
}

TOKEN = re.compile(r"[MCLZ]|-?\d+(?:\.\d+)?")


def mirror(d: str) -> str:
    out, cmd, nums = [], None, []

    def flush():
        if cmd is None:
            return
        pts = []
        for i in range(0, len(nums), 2):
            x, y = nums[i], nums[i + 1]
            pts.append(f"{fmt(W - x)} {fmt(y)}")
        out.append(cmd + (" ".join(pts) if pts else ""))

    for t in TOKEN.findall(d):
        if t in "MCLZ":
            flush()
            cmd, nums = t, []
        else:
            nums.append(float(t))
    flush()
    return " ".join(out)


def fmt(v: float) -> str:
    return str(int(v)) if v == int(v) else f"{v:.1f}"


def clean(d: str) -> str:
    return " ".join(d.split())


def both(d: str):
    return [clean(d), mirror(clean(d))]


def regions(view):
    src = FRONT if view == "front" else BACK
    return {k: [p for d in v for p in both(d)] for k, v in src.items()}


def fibres(view):
    return {k: [p for d in v for p in both(d)] for k, v in FIBRES[view].items()}


def details(view):
    return [p for d in (DETAILS_FRONT if view == "front" else []) for p in both(d)]


def base_shapes():
    return [clean(HEAD)] + both(TRUNK) + both(ARM)


# ── outputs ────────────────────────────────────────────────────────────────────────────────

def kotlin():
    def strlist(items):
        return "listOf(\n" + ",\n".join(f'            "{p}"' for p in items) + "\n        )"

    def mapping(m):
        return "mapOf(\n" + ",\n".join(
            f'        "{k}" to listOf({", ".join(chr(34) + r + chr(34) for r in v)})' for k, v in m.items()) + "\n    )"

    lines = [
        "package com.forge.app.gym",
        "",
        "// Generated by scripts/musclemap.py. Edit the script, not this file.",
        "",
        "/** Path data for Forge's muscle map: a 200 x 420 figure, front and back. */",
        "object MuscleShapes {",
        "    const val WIDTH = 200f",
        "    const val HEIGHT = 420f",
        "",
        "    /** Head, trunk and legs, arms: the body under the muscles. Same for front and back. */",
        "    val BASE = " + strlist(base_shapes()).replace("\n        )", "\n    )").replace("\n            ", "\n        "),
        "",
    ]
    for view in ("front", "back"):
        name = view.upper()
        lines.append(f"    val {name}_DETAILS = " + strlist(details(view)).replace("\n        )", "\n    )").replace("\n            ", "\n        ") if details(view) else f"    val {name}_DETAILS = emptyList<String>()")
        lines.append("")
        lines.append(f"    val {name}: Map<String, List<String>> = mapOf(")
        rs = regions(view)
        for i, (k, ps) in enumerate(rs.items()):
            comma = "," if i < len(rs) - 1 else ""
            lines.append(f'        "{k}" to ' + strlist(ps) + comma)
        lines.append("    )")
        lines.append("")
        lines.append(f"    val {name}_FIBRES: Map<String, List<String>> = mapOf(")
        fs = fibres(view)
        for i, (k, ps) in enumerate(fs.items()):
            comma = "," if i < len(fs) - 1 else ""
            lines.append(f'        "{k}" to ' + strlist(ps) + comma)
        lines.append("    )")
        lines.append("")
    lines.append("    /** Muscle names in the exercise list → regions on the map. */")
    lines.append("    val MUSCLES: Map<String, List<String>> = " + mapping(MUSCLE_REGIONS))
    lines.append("")
    lines.append("    /** Muscle groups (see Muscles.GROUPS) → regions on the map. */")
    lines.append("    val GROUPS: Map<String, List<String>> = " + mapping(GROUP_REGIONS))
    lines.append("}")
    return "\n".join(lines) + "\n"


def web():
    import json
    data = {
        "WIDTH": W, "HEIGHT": 420,
        "BASE": base_shapes(),
        "FRONT_DETAILS": details("front"),
        "FRONT": regions("front"), "BACK": regions("back"),
        "FRONT_FIBRES": fibres("front"), "BACK_FIBRES": fibres("back"),
        "MUSCLES": MUSCLE_REGIONS, "GROUPS": GROUP_REGIONS,
    }
    return ("// Generated by scripts/musclemap.py. Edit the script, not this file.\n"
            "export const SHAPES = " + json.dumps(data, separators=(",", ":")) + ";\n")


def svg(primary=(), secondary=(), scale=2.0):
    def figure(view, ox):
        g = [f'<g transform="translate({ox},0)">']
        for d in base_shapes():
            g.append(f'<path d="{d}" fill="#262626"/>')
        for d in details(view):
            g.append(f'<path d="{d}" fill="#303030" stroke="#1B1B1B" stroke-width="1"/>')
        for k, ps in regions(view).items():
            fill = "url(#hot)" if k in primary else ("#8E2A26" if k in secondary else "url(#m)")
            for i, p in enumerate(ps):
                g.append(f'<clipPath id="c{view}{k}{i}"><path d="{p}"/></clipPath>')
                g.append(f'<path d="{p}" fill="{fill}" stroke="#1B1B1B" stroke-width="1"/>')
        rs = regions(view)
        for k, ps in fibres(view).items():
            col = "#FF8A80" if k in primary else "#4A4A4A"
            clip = "".join(f'<path d="{q}"/>' for q in rs[k])
            g.append(f'<clipPath id="f{view}{k}">{clip}</clipPath>')
            for p in ps:
                g.append(f'<path d="{p}" clip-path="url(#f{view}{k})" fill="none" stroke="{col}" stroke-opacity="0.45" stroke-width="0.7"/>')
        g.append("</g>")
        return "\n".join(g)

    w = W * 2 + 20
    body = f'''<svg xmlns="http://www.w3.org/2000/svg" width="{w*scale}" height="{420*scale}" viewBox="0 0 {w} 420">
<defs>
<linearGradient id="m" x1="0" y1="0" x2="0.3" y2="1"><stop offset="0" stop-color="#454545"/><stop offset="1" stop-color="#333333"/></linearGradient>
<linearGradient id="hot" x1="0" y1="0" x2="0.3" y2="1"><stop offset="0" stop-color="#FF5A4E"/><stop offset="1" stop-color="#C62828"/></linearGradient>
</defs>
<rect width="{w}" height="420" fill="#0A0A0A"/>
{figure("front", 0)}
{figure("back", W + 20)}
</svg>'''
    return body


if __name__ == "__main__":
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    out = os.path.join(root, "android/app/src/main/java/com/forge/app/gym/MuscleShapes.kt")
    with open(out, "w") as f:
        f.write(kotlin())
    print("wrote", out)
    web_out = os.path.join(root, "web/js/muscle-shapes.js")
    with open(web_out, "w") as f:
        f.write(web())
    print("wrote", web_out)
    if "--preview" in sys.argv:
        i = sys.argv.index("--preview")
        hot = sys.argv[i + 1].split(",") if len(sys.argv) > i + 1 else []
        warm = sys.argv[i + 2].split(",") if len(sys.argv) > i + 2 else []
        import cairosvg
        os.makedirs(os.path.join(root, "build/musclemap"), exist_ok=True)
        png = os.path.join(root, "build/musclemap/preview.png")
        cairosvg.svg2png(bytestring=svg(hot, warm).encode(), write_to=png)
        print("wrote", png)
