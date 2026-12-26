#!/usr/bin/env python3
"""Builds exercises3d.json for the app and the website from TalktoFit 3D Exercises' catalog.json.

It holds the 680 3D exercises (name, muscles, mistakes) and which of Forge's exercises plays which clip.
Exercises with a clip but no Forge entry are added to Forge's list under their own name.

    python3 scripts/exercises3d.py <path to talktofit data/catalog.json>
"""
import json, re, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
catalog = json.load(open(sys.argv[1]))
forge = json.load(open(ROOT / "android/app/src/main/assets/exercises.json"))

JOIN = [("push up", "pushup"), ("pull up", "pullup"), ("chin up", "chinup"), ("sit up", "situp"), ("step up", "stepup"),
        ("pull down", "pulldown"), ("push down", "pushdown"), ("t bar", "tbar"), ("e z", "ez"), ("good morning", "goodmorning"),
        ("dead lift", "deadlift"), ("kick back", "kickback"), ("jumping jack", "jumpingjack")]
SYN = {"bicep": "biceps", "tricep": "triceps", "lever": "machine", "leverage": "machine", "db": "dumbbell", "bb": "barbell",
       "kb": "kettlebell", "military": "overhead", "rdl": "romanian deadlift", "skullcrusher": "skull crusher", "crunche": "crunch",
       "flye": "fly", "flie": "fly", "fli": "fly", "raises": "raise", "extensions": "extension", "rows": "row", "curls": "curl",
       "lunges": "lunge", "squats": "squat", "presses": "press", "dips": "dip", "shrugs": "shrug", "pushups": "pushup",
       "pullups": "pullup", "chinups": "chinup", "situps": "situp", "stepups": "stepup", "bodyweight": "", "body": "", "weight": ""}
STOP = {"with", "the", "a", "on", "of", "to", "and", "medium", "exercise", "movement", "version"}
# Words that don't change which movement it is, so two names may differ by them
NEUTRAL = {"standing", "two", "arm", "both", "attachment", "lat", "grip", "regular", "flat", "full"}
EQUIP = {"barbell": "barbell", "ez": "ez", "dumbbell": "dumbbell", "cable": "cable", "smith": "smith", "machine": "machine",
         "sled": "machine", "kettlebell": "kettlebell", "band": "band", "banded": "band", "resistance": None}


def words(name):
    s = name.lower().replace("&", " and ")
    s = re.sub(r"\(.*?\)", " ", s)
    s = re.sub(r"[^a-z0-9]+", " ", s).strip()
    for a, b in JOIN:
        s = re.sub(rf"\b{a}s?\b", b, s)
    out = []
    for w in s.split():
        w = SYN.get(w, w)
        for x in w.split():
            if len(x) > 3 and x.endswith("s") and not x.endswith("ss") and x not in ("biceps", "triceps", "abs"):
                x = SYN.get(x[:-1], x[:-1])
            if len(x) > 1 and x not in STOP:
                out.append(x)
    return out


def split(name):
    """(equipment class, other words) for a name."""
    ws = words(name)
    found = [EQUIP[w] for w in ws if EQUIP.get(w)]
    core = frozenset(w for w in ws if w not in EQUIP)
    kind = "smith" if "smith" in found else ("ez" if "ez" in found else (found[0] if found else "bodyweight"))
    return kind, core


def forge_kind(e):
    e = (e or "").lower()
    if e in ("barbell", "olympic barbell"): return "barbell"
    if e in ("ez barbell", "ez bar"): return "ez"
    if e in ("dumbbell",): return "dumbbell"
    if e in ("cable",): return "cable"
    if e in ("smith machine",): return "smith"
    if e in ("leverage machine", "machine", "sled machine"): return "machine"
    if e in ("kettlebell",): return "kettlebell"
    if e in ("band", "resistance band"): return "band"
    if e in ("body weight", "assisted"): return "bodyweight"
    return None  # anything else: equipment doesn't decide


# Forge names whose closest 3D clip has a different name; checked by hand
ALIAS = {
    "Dumbbell Bicep Curl": "Dumbbell Curl", "Seated Cable Rows": "Machine Seated Cable Row", "Plank": "Front Plank on Elbows",
    "Cable Crossover": "Cable High-to-Low Fly", "Butterfly": "Machine Pec Fly", "Side Lateral Raise": "Dumbbell Lateral Raise",
    "Triceps Pushdown": "Cable Bar Pushdown", "Triceps Pushdown - Rope Attachment": "Cable Rope Pushdown",
    "Dips - Triceps Version": "Parallel Bar Dips", "Standing Calf Raises": "Standing Calf Raise (Machine)",
    "Face Pull": "Cable Rope Face Pulls", "EZ-Bar Skullcrusher": "EZ Bar Skullcrusher", "Lying Triceps Press": "EZ Bar Skullcrusher",
    "Running, Treadmill": "Treadmill Run", "Bicycling, Stationary": "Indoor Cycling (Spin Bike)",
    "Rowing, Stationary": "Steady-State Rowing Machine", "Dumbbell Flyes": "Dumbbell Chest Fly",
    "Incline Dumbbell Flyes": "Dumbbell Incline Chest Fly", "Reverse Flyes": "Dumbbell Rear Delt Fly",
    "Incline Dumbbell Press": "Dumbbell Incline Bench Press", "Seated Dumbbell Press": "Dumbbell Seated Overhead Press",
    "Dumbbell Shoulder Press": "Dumbbell Seated Overhead Press", "Standing Dumbbell Press": "Standing Dumbbell Overhead Press",
    "One-Arm Dumbbell Row": "Dumbbell Row Unilateral", "Bent Over Two-Dumbbell Row": "Dumbbell Row Bilateral",
    "Good Morning": "Good Mornings", "Superman": "Supermans", "Sit-Up": "Sit-Up", "Farmer's Walk": "Dumbbell Farmer Carry",
    "Romanian Deadlift With Dumbbells": "Deficit Dumbbell Romanian Deadlift", "Seated Calf Raise": "Seated Calf Raise",
    "Mountain Climbers": "Mountain Climber", "Russian Twist": "Bodyweight Russian Twist", "Walking Lunge": "Walking Lunge",
    "Dumbbell Lunges": "Dumbbell Reverse Lunge", "Bodyweight Walking Lunge": "Walking Lunge", "Box Jump (Multiple Response)": "Box Jump",
    "Rope Jumping": "Jump Rope", "Jumping Jacks": "Jumping Jack", "Preacher Curl": "EZ Bar Preacher Curl",
    "Machine Preacher Curls": "Machine Preacher Curl", "T-Bar Row with Handle": "Chest-Supported T-Bar Row",
    "Upright Barbell Row": "Barbell Upright Row", "Barbell Glute Bridge": "Barbell Glute Bridge",
    "Butt Lift (Bridge)": "Glute Bridge", "Dead Bug": "Dead Bug", "Hanging Leg Raise": "Hanging Leg Raise",
    "Flat Bench Lying Leg Raise": "Lying Straight Leg Raise", "Arnold Dumbbell Press": "Arnold Press",
}
# Close names that are a different movement
NOT = {"Reverse Band Bench Press"}

cat = []
for e in catalog:
    kind, core = split(e["name"])
    cat.append((e, kind, core))

by_core = {}
for e, kind, core in cat:
    by_core.setdefault((kind, core), e)

by_name = {e["name"]: e for e in catalog}
forge_set = {f["n"] for f in forge}
missing = [k for k, v in ALIAS.items() if v not in by_name]
assert not missing, f"aliases to clips that don't exist: {missing}"
mapping, fuzzy = {k: by_name[v]["id"] for k, v in ALIAS.items() if k in forge_set}, []
for f in forge:
    if f["n"] in mapping or f["n"] in NOT:
        continue
    fk, fcore = split(f["n"])
    k = forge_kind(f.get("e")) or fk
    hit = by_core.get((k, fcore)) or by_core.get((fk, fcore))
    if not hit:
        best, score = None, 0.0
        for e, kind, core in cat:
            if kind != k and kind != fk:
                continue
            if not core or not fcore:
                continue
            j = len(core & fcore) / len(core | fcore)
            # The names may only differ by words that don't change the movement
            if j > score and (core ^ fcore) <= NEUTRAL:
                best, score = e, j
        if best and score >= 0.5:
            hit = best
            fuzzy.append((round(score, 2), f["n"], best["name"]))
    if hit:
        mapping[f["n"]] = hit["id"]

used = set(mapping.values())
forge_names = {f["n"].lower() for f in forge}
added = [e for e in catalog if e["id"] not in used and e["name"].lower() not in forge_names]
for e in catalog:
    if e["id"] not in used and e["name"].lower() in forge_names:
        name = next(f["n"] for f in forge if f["n"].lower() == e["name"].lower())
        mapping[name] = e["id"]

out = {
    "source": "TalktoFit 3D Exercises by Mustafa Cihat Aykaş, MIT License, data at f28f0b3",
    "exercises": [{"id": e["id"], "name": e["name"], "frames": e["frames"], "fps": e["fps"],
                   "muscles": e["muscles"], "mistakes": e["mistakes"]} for e in catalog],
    "forge": dict(sorted(mapping.items())),
}
for path in (ROOT / "android/app/src/main/assets/exercises3d.json", ROOT / "web/data/exercises3d.json"):
    path.write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")))
print(f"{len(mapping)} Forge exercises play a 3D clip ({len(fuzzy)} by close name); "
      f"{len(set(mapping.values()))} of {len(catalog)} clips used; {len(added)} new exercises from the 3D library")
if "-v" in sys.argv:
    for s, a, b in sorted(fuzzy):
        print(f"  {s}  {a}  ->  {b}")
