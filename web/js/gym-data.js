// The gym log's knowledge: the exercise list, muscle groups, recovery, strength maths and set types
// (GymCatalogue.kt, Training.kt, GymKit.SetTypes).
import { SHAPES } from "./muscle-shapes.js";

// ── the exercise list (Free Exercise DB and ExerciseDB, see web/data/exercises-licence.txt) ──

let list = null;
let byName = new Map();
let loading = null;

// ── the 3D exercises (TalktoFit 3D Exercises, MIT; see web/data/exercises3d.json and scripts/exercises3d.py) ──

/** The data at one commit of Forge's exercises-3d branch, so the files never change under the site. */
export const DATA_3D = "https://raw.githubusercontent.com/taranidhran1206-a11y/Forge-/e27a0e304742f72e45713c8d91be6fab2654a097/data";
let ex3d = new Map(); // id → {id, name, muscles, mistakes}
let forge3d = new Map(); // Forge name (lower case) → id
let byName3d = new Map(); // 3D name (lower case) → id

/** A still of each 3D exercise for the lists (male body, its muscles in red), drawn by scripts/render_thumbs.mjs. */
export const still3d = (id) => `https://raw.githubusercontent.com/taranidhran1206-a11y/Forge-/1f9d921362666626fd9bc0520d7ce95271dc4a56/thumbs/${id}.jpg`;

/** The 3D exercise for one of Forge's exercises, or null. */
export const find3d = (name) => ex3d.get(forge3d.get(String(name).toLowerCase()) || byName3d.get(String(name).toLowerCase())) || null;

const CARDIO = ["run", "cycling", "bike", "rowing", "jump rope", "jumping jack", "treadmill", "elliptical", "stair"];
const muscle3d = (n) => ({ core: "abs", tibialis: "shins" })[n.toLowerCase()] || n.toLowerCase();
function group3d(m) {
  const n = (m || "").toLowerCase();
  if (n === "chest") return "Chest";
  if (n === "lats" || n === "upper back") return "Back";
  if (n.endsWith("delts")) return "Shoulders";
  if (["biceps", "triceps", "forearms", "glutes", "quads", "hamstrings"].includes(n)) return n === "quads" ? "Quads" : n[0].toUpperCase() + n.slice(1);
  if (n === "traps" || n === "neck") return "Traps";
  if (n === "core" || n === "obliques") return "Abs";
  if (n === "lower back") return "Lower back";
  if (n === "calves" || n === "tibialis") return "Calves";
  if (["adductors", "abductors", "hip flexors"].includes(n)) return "Hips";
  return "Other";
}
function equipment3d(name) {
  const n = name.toLowerCase();
  if (n.includes("smith")) return "smith machine";
  if (n.includes("ez bar") || n.includes("ez-bar")) return "ez barbell";
  if (n.includes("trap bar") || n.includes("barbell")) return "barbell";
  for (const k of ["dumbbell", "kettlebell", "cable"]) if (n.includes(k)) return k;
  if (n.includes("machine") || n.includes("lever") || n.includes("selectorized")) return "machine";
  if (n.includes("band")) return "band";
  return "body weight";
}

/** Loads the list once; everything else can then be used without waiting. */
export function loadCatalogue() {
  if (list) return Promise.resolve(list);
  if (!loading) {
    const three = fetch("web/data/exercises3d.json").then((r) => r.json()).catch(() => ({ exercises: [], forge: {} }));
    loading = Promise.all([fetch("web/data/exercises.json").then((r) => r.json()), three]).then(([arr, d3]) => {
      list = arr.map((o) => ({
        name: o.n, group: o.g || "Other", primary: (o.m || []).filter(Boolean), secondary: (o.s || []).filter(Boolean),
        equipment: o.e || "", level: o.l || "", category: o.c || "", imageId: o.i || "", instructions: o.x || [],
        mechanic: o.k && o.k !== "null" ? o.k : "",
      }));
      ex3d = new Map(d3.exercises.map((e) => [e.id, e]));
      forge3d = new Map(Object.entries(d3.forge).map(([k, v]) => [k.toLowerCase(), v]));
      byName3d = new Map(d3.exercises.map((e) => [e.name.toLowerCase(), e.id]));
      // The 3D exercises the list above doesn't have join it under their own names
      const known = new Set(list.map((e) => e.name.toLowerCase()));
      const used = new Set(forge3d.values());
      d3.exercises.filter((e) => !used.has(e.id) && !known.has(e.name.toLowerCase())).forEach((e) => {
        const ms = [...e.muscles].sort((a, b) => b.share - a.share);
        let primary = ms.filter((m) => m.share >= 0.6).map((m) => muscle3d(m.name));
        if (!primary.length) primary = ms.slice(0, 1).map((m) => muscle3d(m.name));
        list.push({
          name: e.name, group: group3d(ms[0]?.name), primary, secondary: ms.map((m) => muscle3d(m.name)).filter((m) => !primary.includes(m)),
          equipment: equipment3d(e.name), level: "", category: CARDIO.some((k) => e.name.toLowerCase().includes(k)) ? "cardio" : "strength",
          imageId: "", instructions: [], mechanic: "",
        });
      });
      byName = new Map(list.map((e) => [e.name.toLowerCase(), e]));
      return list;
    }).catch(() => { list = []; return list; });
  }
  return loading;
}
export const catalogue = () => list || [];
export const find = (name) => byName.get(String(name).toLowerCase()) || null;
export const subtitle = (e) => [e.group, e.equipment].filter(Boolean).join(" · ");
export const photoUrl = (id, frame) => `https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/exercises/${id}/${frame}.jpg`;
export const custom = (name, group = "Other") => ({ name, group, primary: [], secondary: [], equipment: "", level: "", category: "strength", imageId: "", instructions: [], mechanic: "" });
export const titleCase = (s) => s.split(" ").map((w) => w.charAt(0).toUpperCase() + w.slice(1)).join(" ");

// The equipment tiles in Explore, with the catalogue's equipment names each one covers.
export const EQUIPMENT = [
  ["barbell", "Barbell", ["barbell", "olympic barbell"]], ["dumbbell", "Dumbbell", ["dumbbell"]],
  ["bodyweight", "Bodyweight", ["body weight", "assisted"]], ["kettlebell", "Kettlebell", ["kettlebell"]],
  ["ezbar", "EZ bar", ["ez barbell", "ez bar"]], ["trapbar", "Trap bar", []], ["cable", "Cable", ["cable"]],
  ["machine", "Machine", ["leverage machine", "machine", "upper body ergometer", "skierg machine", "stationary bike", "elliptical machine", "stepmill machine"]],
  ["sledmachine", "Sled machine", ["sled machine"]], ["smith", "Smith machine", ["smith machine"]], ["powersled", "Power sled", []],
  ["weighted", "Weighted", ["weighted"]], ["resistanceband", "Resistance band", ["resistance band"]], ["band", "Band", ["band"]],
  ["suspension", "Suspension", []], ["medball", "Medicine ball", ["medicine ball"]], ["battlerope", "Battle rope", ["rope"]],
  ["abroller", "Ab roller", ["wheel roller"]], ["ball", "Stability ball", ["stability ball", "exercise ball", "bosu ball"]],
  ["foamroll", "Foam roller", ["foam roll", "roller"]], ["other", "Other", ["other", "hammer", ""]],
].map(([key, label, names]) => ({ key, label, names }));
const byKey = Object.fromEntries(EQUIPMENT.map((k) => [k.key, k]));
/** An exercise's equipment tile: by name first for kit the catalogue lumps in with others (trap bar, sled, TRX…). */
export function equipmentOf(equipment, name = "") {
  const n = String(name).toLowerCase();
  if (/trap bar|hex bar/.test(n)) return byKey.trapbar;
  if (/\bsled (push|pull|drag)|prowler|power sled/.test(n)) return byKey.powersled;
  if (/suspension|\btrx\b|suspended/.test(n)) return byKey.suspension;
  if (/battl(e|ing) rope/.test(n)) return byKey.battlerope;
  if (/ab (roller|wheel)/.test(n)) return byKey.abroller;
  return EQUIPMENT.find((k) => k.names.includes(String(equipment).toLowerCase())) || byKey.other;
}
const kitOf = (e) => equipmentOf(e.equipment, e.name).key;

function rank(name, phrase, words) {
  if (!words.length || name === phrase) return 0;
  if (name.startsWith(phrase)) return 1;
  if (name.includes(phrase)) return 2;
  if (words.every((w) => name.split(/[ \-()]/).some((p) => p.startsWith(w)))) return 3;
  if (name.startsWith(words[0])) return 4;
  return 5;
}

/** Every word must match the name, muscles or equipment; photo entries first. */
export function search(query, group = null, limit = 80, equipment = null) {
  const words = query.toLowerCase().split(" ").filter(Boolean);
  const phrase = words.join(" ");
  return catalogue()
    .filter((e) => !group || e.group === group)
    .filter((e) => !equipment || kitOf(e) === equipment)
    .filter((e) => {
      if (!words.length) return true;
      const hay = `${e.name} ${e.group} ${e.primary.join(" ")} ${e.equipment}`.toLowerCase();
      return words.every((w) => hay.includes(w));
    })
    .map((e) => [rank(e.name.toLowerCase(), phrase, words), e.imageId || find3d(e.name) ? 0 : 1, e.name.length, e])
    .sort((a, b) => a[0] - b[0] || a[1] - b[1] || a[2] - b[2])
    .slice(0, limit).map((x) => x[3]);
}

/** Other ways to train the same muscle: same equipment first. */
export function variations(of, limit = 12) {
  const main = of.primary[0];
  return catalogue()
    .filter((e) => e.name !== of.name && e.category !== "stretching")
    .filter((e) => (main ? e.primary[0] === main || e.group === of.group : e.group === of.group))
    .map((e) => [main && e.primary[0] === main ? 0 : 1, e.equipment === of.equipment ? 0 : 1, e.imageId ? 0 : 1, e.name.length, e])
    .sort((a, b) => a[0] - b[0] || a[1] - b[1] || a[2] - b[2] || a[3] - b[3])
    .slice(0, limit).map((x) => x[4]);
}

export function counts() {
  const g = {}, k = {};
  catalogue().forEach((e) => { g[e.group] = (g[e.group] || 0) + 1; const q = kitOf(e); k[q] = (k[q] || 0) + 1; });
  return [g, k];
}

// ── muscles ──

export const GROUPS = ["Chest", "Back", "Shoulders", "Biceps", "Triceps", "Forearms", "Traps", "Abs", "Lower back", "Glutes", "Quads", "Hamstrings", "Calves", "Hips"];
const MAP = {
  abdominals: "Abs", abs: "Abs", quadriceps: "Quads", quads: "Quads", shoulders: "Shoulders", delts: "Shoulders", chest: "Chest", pectorals: "Chest",
  "serratus anterior": "Chest", hamstrings: "Hamstrings", triceps: "Triceps", biceps: "Biceps", lats: "Back", "middle back": "Back", "upper back": "Back",
  calves: "Calves", "lower back": "Lower back", spine: "Lower back", forearms: "Forearms", glutes: "Glutes", traps: "Traps",
  adductors: "Hips", abductors: "Hips", neck: "Traps", "levator scapulae": "Traps",
};
export const groupOf = (m) => MAP[String(m).toLowerCase()] || null;

/** Regions on the muscle map an exercise works: [main, also]. */
export function regions(ex, bodyPart = "") {
  let main = new Set((ex?.primary || []).flatMap((m) => SHAPES.MUSCLES[m.toLowerCase()] || []));
  if (!main.size) main = new Set(SHAPES.GROUPS[ex?.group || bodyPart] || []);
  const also = new Set((ex?.secondary || []).flatMap((m) => SHAPES.MUSCLES[m.toLowerCase()] || []).filter((r) => !main.has(r)));
  return [main, also];
}

/** How hard each region was worked by a list of exercise names (one per set), 0.25..1 against the most worked. */
export function heat(names, bodyParts = {}) {
  const load = new Map();
  names.forEach((n) => {
    const [main, also] = regions(find(n), bodyParts[n] || "");
    main.forEach((r) => load.set(r, (load.get(r) || 0) + 1));
    also.forEach((r) => load.set(r, (load.get(r) || 0) + 0.5));
  });
  const top = Math.max(0, ...load.values());
  const out = {};
  if (!top) return out;
  load.forEach((v, k) => (out[k] = Math.max(0.25, Math.min(1, v / top))));
  return out;
}

export const STATE = { WORKED: "Worked hard", RECOVERING: "Recovering", FRESH: "Ready", IDLE: "Not trained this week" };

/** Recovery from the last week's sets ({exercise, bodyPart, setType, startedAt}). */
export function recovery(sets, now = Date.now()) {
  const load = {}, last = {}, recent = {};
  sets.forEach((s) => {
    if (s.setType === "warmup") return;
    const ex = find(s.exercise);
    let primary = (ex?.primary || []).map(groupOf).filter(Boolean);
    if (!primary.length) primary = [ex?.group || s.bodyPart].filter(Boolean);
    const secondary = (ex?.secondary || []).map(groupOf).filter(Boolean);
    const add = (g, w) => {
      load[g] = (load[g] || 0) + w;
      if (s.startedAt > (last[g] || 0)) last[g] = s.startedAt;
      if (now - s.startedAt < 48 * 3600000) recent[g] = (recent[g] || 0) + w;
    };
    [...new Set(primary)].forEach((g) => add(g, 1));
    [...new Set(secondary)].filter((g) => !primary.includes(g)).forEach((g) => add(g, 0.5));
  });
  return GROUPS.map((g) => {
    const since = last[g] ? (now - last[g]) / 3600000 : null;
    const state = since == null ? "IDLE" : since < 48 && (recent[g] || 0) >= 6 ? "WORKED" : since < 72 ? "RECOVERING" : "FRESH";
    return { group: g, state, hardSets: load[g] || 0, hoursSince: since };
  });
}

// ── strength ──

export const e1rm = (w, r) => (r <= 0 || w <= 0 ? 0 : r === 1 ? w : w * (1 + r / 30));
export const plain = (w) => { const r = Math.round(w * 10) / 10; return String(r); };
export const kg = (w) => (w >= 1000 ? `${Math.trunc(w).toLocaleString("en-US")} kg` : `${plain(w)} kg`);
export function step(equipment) {
  const e = String(equipment);
  if (e.includes("dumbbell")) return 1;
  if (e.includes("barbell") || e.includes("smith")) return 2.5;
  if (e.includes("body")) return 0;
  return 2.5;
}
/** Double progression: every working set at the top of the range last time → add a step; else one more rep. */
export function suggestion(last, low, high, equipment) {
  const work = last.filter((s) => s.setType !== "warmup" && s.reps > 0);
  if (!work.length) return null;
  const top = Math.max(...work.map((s) => s.weightKg));
  const atTop = work.filter((s) => s.weightKg === top);
  const st = step(equipment);
  if (st > 0 && atTop.every((s) => s.reps >= high)) return [top + st, low];
  return [top, Math.min(Math.min(...atTop.map((s) => s.reps)) + 1, high)];
}
/** New records in a finished workout's sets against everything before it (history: name → sets with workoutId). */
export function prs(done, history) {
  const out = [];
  const by = new Map();
  done.filter((s) => s.setType !== "warmup").forEach((s) => { if (!by.has(s.exercise)) by.set(s.exercise, []); by.get(s.exercise).push(s); });
  by.forEach((sets, name) => {
    const before = (history[name] || []).filter((s) => s.workoutId !== sets[0].workoutId);
    if (!before.length) return;
    const bestW = Math.max(...sets.map((s) => s.weightKg)), prevW = Math.max(...before.map((s) => s.weightKg));
    if (bestW > prevW && bestW > 0) out.push({ exercise: name, kind: "Heaviest", value: kg(bestW) });
    const bestE = Math.max(...sets.map((s) => e1rm(s.weightKg, s.reps))), prevE = Math.max(...before.map((s) => e1rm(s.weightKg, s.reps)));
    if (bestE > prevE + 0.05 && bestW <= prevW && bestE > 0) out.push({ exercise: name, kind: "Best e1RM", value: kg(bestE) });
    const vol = sets.reduce((a, s) => a + s.weightKg * s.reps, 0);
    const sessions = new Map();
    before.forEach((s) => sessions.set(s.workoutId, (sessions.get(s.workoutId) || 0) + s.weightKg * s.reps));
    const prevVol = Math.max(...sessions.values());
    if (vol > prevVol && vol > 0 && bestE <= prevE + 0.05 && bestW <= prevW) out.push({ exercise: name, kind: "Most volume", value: kg(vol) });
  });
  return out;
}

export const SET_TYPES = [
  ["normal", "1", "Working set", "A normal set. Counts toward your records.", "#F5F5F5"],
  ["warmup", "W", "Warm-up", "Light, to get ready. Left out of records.", "#FFB300"],
  ["top", "T", "Top set", "Your heaviest set today. The rest back off from it.", "#B388FF"],
  ["backoff", "B", "Back-off set", "Lighter sets after the top set, for more volume.", "#4DB6AC"],
  ["drop", "D", "Drop set", "Straight after the last set, lighter, no rest.", "#64B5F6"],
  ["failure", "F", "To failure", "Until you can't do another clean rep.", "#FF8A80"],
].map(([key, short, label, about, color]) => ({ key, short, label, about, color }));
export const setType = (k) => SET_TYPES.find((t) => t.key === k) || SET_TYPES[0];

export const STARTERS = [
  ["Full body (machines)", [["Leg Press", 3, 10, 12, 120], ["Leg Extensions", 3, 10, 15], ["Smith Machine Incline Bench Press", 3, 8, 12, 120], ["Wide-Grip Lat Pulldown", 3, 8, 12], ["Seated Cable Rows", 3, 10, 12], ["Seated Dumbbell Press", 3, 8, 12], ["Dumbbell Bicep Curl", 2, 10, 15, 60]]],
  ["Push", [["Barbell Bench Press - Medium Grip", 4, 6, 10, 150], ["Incline Dumbbell Press", 3, 8, 12, 120], ["Seated Dumbbell Press", 3, 8, 12], ["Side Lateral Raise", 3, 12, 15, 60], ["Triceps Pushdown", 3, 10, 15, 60]]],
  ["Pull", [["Wide-Grip Lat Pulldown", 4, 8, 12], ["Seated Cable Rows", 3, 8, 12], ["Face Pull", 3, 12, 15, 60], ["Dumbbell Bicep Curl", 3, 10, 12, 60], ["Hammer Curls", 2, 10, 12, 60]]],
  ["Legs", [["Barbell Squat", 4, 6, 10, 150], ["Romanian Deadlift", 3, 8, 12, 120], ["Leg Press", 3, 10, 12, 120], ["Lying Leg Curls", 3, 10, 15], ["Standing Calf Raises", 3, 12, 20, 60]]],
];

export const mmss = (s) => `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
