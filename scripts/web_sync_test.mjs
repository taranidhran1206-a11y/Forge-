// Tests the website's sync engine (web/js/sync.js) against an in-memory stand-in for Firestore,
// with documents shaped the way the phone's SyncEngine writes them.
// Run: node scripts/web_sync_test.mjs
const mem = new Map();
globalThis.localStorage = { getItem: (k) => (mem.has(k) ? mem.get(k) : null), setItem: (k, v) => mem.set(k, String(v)), removeItem: (k) => mem.delete(k) };
globalThis.document = { addEventListener() {}, visibilityState: "visible" };
const S = await import(new URL("../web/js/store.js", import.meta.url));
const L = await import(new URL("../web/js/logic.js", import.meta.url));
const Y = await import(new URL("../web/js/sync.js", import.meta.url));
import { createHash } from "crypto";
let fails = 0;
const ok = (c, m) => { if (!c) { fails++; console.log("FAIL", m); } else console.log("ok  ", m); };
const nat = (t, cols) => "n_" + createHash("sha1").update(t + "|" + cols.map((x) => String(x ?? "").trim().toLowerCase()).join("|")).digest("hex").slice(0, 24);

// The cloud, as the phone left it
const cloud = {}; // table -> Map(id -> data)
const put = (t, id, v, d = false, u = 1000) => (cloud[t] ||= new Map()).set(id, { v, u, d, dev: "phone" });
const backend = {
  async pull(t, since) { return [...(cloud[t] || new Map()).entries()].filter(([, d]) => d.u >= since).map(([id, data]) => ({ id, data })); },
  async commit(t, writes) { writes.forEach(([id, data]) => (cloud[t] ||= new Map()).set(id, data)); },
};
let clock = 5000;
const now = () => (clock += 1000);

await S.open();
const day = L.today();
// Phone has today's labors: Meditate done, plus a custom one; and deleted "Admin" today
put("labors", nat("labors", [day, "Meditate"]), { name: "Meditate", emoji: "", description: "10 minutes mindfulness", time: "06:30", timeOfDay: "MORNING", xpReward: 15, done: 1, date: day, sortOrder: 1 });
put("labors", nat("labors", [day, "Guitar"]), { name: "Guitar", emoji: "", description: "", time: "12:00", timeOfDay: "AFTERNOON", xpReward: 10, done: 0, date: day, sortOrder: 9 });
put("labors", nat("labors", [day, "Admin"]), {}, true);
put("xp_events", "x1", { amount: 15, source: "reflection", description: "Daily reflection", timestamp: 1, date: "2026-12-01" });
put("routines", nat("routines", ["Push"]), { name: "Push", notes: "", sortOrder: 1, updatedAt: 5 });
put("routine_items", nat("routine_items", [nat("routines", ["Push"]), "Barbell Bench Press - Medium Grip", 0]), { routineId: nat("routines", ["Push"]), exercise: "Barbell Bench Press - Medium Grip", bodyPart: "Chest", sets: 4, repsLow: 6, repsHigh: 10, restSec: 150, sortOrder: 0, superset: 0, notes: "" });
put("workouts", "w-phone", { name: "Push", date: "2026-12-07", startedAt: 100, endedAt: 200, routineId: nat("routines", ["Push"]) });
put("gym_sets", "s-phone", { workoutId: "w-phone", exercise: "Barbell Bench Press - Medium Grip", bodyPart: "Chest", weightKg: 60.5, reps: 8, timestamp: 150, setType: "normal", durationSec: 0, done: 1, position: 0, rpe: 8.5, superset: 0 });
(cloud.kv ||= new Map()).set("fuel_goals", { s: JSON.stringify({ fuel_kcal: { t: "Integer", v: "2810" }, fuel_weight: { t: "Float", v: "65.0" } }), u: 1000, dev: "phone" });

// Web opened before signing in: starter labors for today stay local
L.ensureTodayLabors();
ok(L.laborsOn(day).length === 9, "web made 9 starter labors");
ok(L.laborsOn(day).every((l) => l._local), "starter labors are local-only");
ok(L.laborsOn(day)[0].id === nat("labors", [day, "Morning Brief"]), "labor id matches the phone's natural id");

let r = await Y.syncWith(backend, { now });
const labs = L.laborsOn(day).map((l) => l.name).sort();
ok(JSON.stringify(labs) === JSON.stringify(["Guitar", "Meditate"]), "phone's list for today replaces the untouched starters: " + labs);
ok(!cloud.labors.has(nat("labors", [day, "Morning Brief"])), "starters never went up");
ok(L.totalXp() === 30, "XP = 15 reflection + 15 derived labor XP, got " + L.totalXp());
ok(S.all("routine_items")[0].routineId === S.all("routines")[0].id, "routine item points at the routine doc");
ok(S.get("gym_sets", "s-phone").weightKg === 60.5, "set pulled");
ok(JSON.parse(S.kvStore.get("fuel_goals")).fuel_kcal.v === "2810", "kv fuel goals pulled");
ok(cloud.daily_stats?.get(nat("daily_stats", [day]))?.v.laborsCompleted === 1, "web pushed today's daily_stats with the phone's id");
ok(cloud.daily_stats.get(nat("daily_stats", [day])).v.id === undefined, "no id column in remote form");
ok(!("_rev" in cloud.daily_stats.get(nat("daily_stats", [day])).v), "no bookkeeping in remote form");

// Web ticks Guitar, adds a meal, runs a workout (in progress), then finishes it
const g = L.laborsOn(day).find((l) => l.name === "Guitar");
ok(L.toggleLabor(g) === 10, "ticking Guitar adds 10 XP");
const meal = S.insert("meals", { date: day, time: 5, meal: "lunch", name: "Nasi lemak", kcal: 650, protein: 20.5, carbs: 80, fat: 25, source: "text" });
const w = S.insert("workouts", { name: "Pull", date: day, startedAt: 1000 });
S.insert("gym_sets", { workoutId: w.id, exercise: "Face Pull", weightKg: 20, reps: 12, done: 1 });
r = await Y.syncWith(backend, { now });
ok(cloud.labors.get(g.id).v.done === 1, "tick went up");
ok(cloud.meals.has(meal.id), "meal went up");
ok(!cloud.workouts?.has(w.id) && ![...(cloud.gym_sets || new Map()).values()].some((d) => d.v.workoutId === w.id), "running workout and its sets stay here");
S.update("workouts", w.id, { endedAt: 2000 });
r = await Y.syncWith(backend, { now });
ok(cloud.workouts.has(w.id) && [...cloud.gym_sets.values()].some((d) => d.v.workoutId === w.id), "finished workout and sets went up");

// Phone edits the meal; web deletes the routine item; phone deletes a set
put("meals", meal.id, { ...cloud.meals.get(meal.id).v, kcal: 700 }, false, clock + 5000);
S.remove("routine_items", S.all("routine_items")[0].id);
put("gym_sets", "s-phone", {}, true, clock + 5000);
r = await Y.syncWith(backend, { now });
ok(S.get("meals", meal.id).kcal === 700, "phone's meal edit came down");
ok(cloud.routine_items.get(nat("routine_items", [nat("routines", ["Push"]), "Barbell Bench Press - Medium Grip", 0])).d === true, "web delete went up as a tombstone");
ok(!S.get("gym_sets", "s-phone"), "phone's delete came down");
ok(!S.rawGet("routine_items", nat("routine_items", [nat("routines", ["Push"]), "Barbell Bench Press - Medium Grip", 0])), "pushed tombstone cleared locally");

// Both edit the same labor: web's pending edit wins
put("labors", g.id, { ...cloud.labors.get(g.id).v, description: "phone text" }, false, clock + 5000);
L.editLabor(S.get("labors", g.id), "Guitar", "web text");
r = await Y.syncWith(backend, { now });
ok(S.get("labors", g.id).description === "web text" && cloud.labors.get(g.id).v.description === "web text", "this browser's pending edit wins");

// Verdict kv up
S.kvStore.set("verdict_" + day, JSON.stringify({ date: day, score: 50 }));
r = await Y.syncWith(backend, { now });
ok(cloud.kv.get("verdict_" + day)?.s.includes('"score":50'), "verdict went up as kv");
// Nothing pending: a quiet sync pushes nothing
r = await Y.syncWith(backend, { now });
ok(r.pushed === 0, "quiet sync pushes nothing (pushed " + r.pushed + ")");
console.log(fails ? `${fails} FAILED` : "all passed");
process.exit(fails ? 1 : 0);
