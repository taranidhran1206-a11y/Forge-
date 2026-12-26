// The gym log: Train, Exercises and Progress tabs, and the workout logger (GymFragment.kt).
import * as S from "../store.js";
import * as L from "../logic.js";
import * as D from "../gym-data.js";
import { muscleMap, showFills, heatFills, GROUP_REGIONS } from "../musclemap.js";
import { equipmentIcon } from "../gym-icons.js";
import { h, label, sub, body, card, primary, secondary, accent, quiet, chip, input, dialog, confirm, toast, tabs, statsCard, stat, twoColumn, sectionHead, dot, num, mono, icon, linkCard, prompt, C } from "../ui.js";
import { thumb, badge, pickType, pickRpe, plateCalculator, editNote } from "./gym-kit.js";
import { setsOf, setOrder, finishedSets, historyOf, lastSession, saveNote, showExercise, pick, resultRow, pinnedNote, sessionNote } from "./exercise.js";
import { openRoutine, routines, routineItems, seedStarters } from "./routine.js";
import { reportData, showReport, heatOf } from "./report.js";
import { spark } from "./charts.js";
import { keyFor as formCheckKey, openFormCheck } from "../formcheck.js";

export const tables = ["workouts", "gym_sets", "routines", "routine_items", "body_weights", "exercise_notes"];

const SUPERSET_COLOURS = ["#E53935", "#64B5F6", "#B388FF", "#4DB6AC", "#FFB300"];
// The muscle pictures in Explore, and the muscle groups each one opens.
const MUSCLE_TILES = [
  ["Chest", "chest", ["Chest"]], ["Back", "back", ["Back", "Traps", "Lower back"]], ["Shoulders", "shoulders", ["Shoulders"]],
  ["Biceps", "biceps", ["Biceps"]], ["Triceps", "triceps", ["Triceps"]], ["Forearms", "forearms", ["Forearms"]],
  ["Core", "core", ["Abs"]], ["Legs", "legs", ["Quads", "Hamstrings", "Glutes", "Calves", "Hips"]],
];
let seq = 0;
const nextSeq = () => Date.now() * 100 + (seq++ % 100);

const active = () => S.all("workouts").filter((w) => w.endedAt == null).sort((a, b) => b.startedAt - a.startedAt)[0] || null;

export function render(main, { go }) {
  const page = h("div.page");
  main.append(page);
  if (!D.catalogue().length) {
    page.append(label("Gym log"), h("h1.title", "Workouts"), sub("Loading the exercise list…"));
    D.loadCatalogue().then(() => { if (document.body.contains(page)) { main.replaceChildren(); render(main, { go }); } });
    return null;
  }
  seedStarters();
  const w = active();
  page.append(h("div.head", h("div.grow", label("Gym log"), h("h1.title", w ? "Workout in progress" : "Workouts")),
    h("button.close", { type: "button", onclick: () => go("today") }, "Back")));
  if (w) return activeView(page, w);
  const tab = S.prefs.get("gym_tab", 0);
  page.append(tabs(["Train", "Exercises", "Progress"], tab, (i) => { S.prefs.set("gym_tab", i); main.replaceChildren(); render(main, { go }); }));
  if (tab === 0) trainTab(page, () => { S.prefs.set("gym_tab", 2); main.replaceChildren(); render(main, { go }); });
  else if (tab === 1) exploreTab(page);
  else progressTab(page);
  return null;
}

// ═════════════ Train ═════════════

function summaries() {
  return S.where("workouts", (w) => w.endedAt != null).sort((a, b) => b.startedAt - a.startedAt).map((w) => {
    const sets = S.where("gym_sets", (s) => s.workoutId === w.id && s.done);
    return { ...w, sets: sets.length, volume: sets.reduce((a, s) => a + s.weightKg * s.reps, 0), list: sets.sort(setOrder) };
  });
}

function daysAgo(t) {
  const start = L.dayStart(L.today());
  if (t >= start) return "Today";
  if (t >= start - 86400000) return "1 day";
  return `${Math.floor((start - t) / 86400000) + 1} days`;
}

function trainTab(page, seeAll) {
  page.append(primary("Start empty workout", () => startWorkout(null)));
  // Rep grader inside Forge: film a set, every rep gets graded
  page.append(secondary("Check my form", () => openFormCheck()));
  const recent = summaries();
  const now = new Date();
  const monday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - ((now.getDay() + 6) % 7)).getTime();
  const week = recent.filter((w) => w.startedAt >= monday);
  page.append(statsCard([String(week.length), "This week"], [String(week.reduce((a, w) => a + w.sets, 0)), "Sets"], [recent[0] ? daysAgo(recent[0].startedAt) : "–", "Last trained"]));
  page.append(sectionHead("Routines", "New routine", () => openRoutine(null)));
  const rs = routines();
  if (!rs.length) page.append(h("div.sub", { style: { paddingBottom: "12px" } }, "Make a routine for each gym day, then start it in one tap."));
  rs.forEach((r) => {
    const items = routineItems(r.id);
    const regions = new Set(items.flatMap((it) => [...D.regions(D.find(it.exercise), it.bodyPart)[0]]));
    const groups = [...new Set(items.map((it) => D.find(it.exercise)?.group || it.bodyPart).filter(Boolean))].slice(0, 4);
    const supersets = new Set(items.filter((i) => i.superset > 0).map((i) => i.superset)).size;
    page.append(h("div.card.hrow.tap", { style: { marginBottom: "8px" }, role: "button", tabIndex: 0, onclick: () => openRoutine(r.id) },
      h("div", { style: { width: "34px", height: "64px", flexShrink: 0 }, html: muscleMap({ fills: showFills(regions), side: "auto", detail: false }) }),
      h("div.grow", h("div.row-text", r.name), sub(`${items.length} exercise${items.length === 1 ? "" : "s"}` + (groups.length ? ` · ${groups.join(", ")}` : "") + (supersets ? ` · ${supersets} superset${supersets === 1 ? "" : "s"}` : ""))),
      h("button.chip.on", { type: "button", "aria-label": `Start ${r.name}`, onclick: (e) => { e.stopPropagation(); startWorkout(r); } }, "Start")));
  });
  page.append(h("div", { style: { height: "6px" } }));
  page.append(sectionHead("Recent workouts", "See all", seeAll));
  if (!recent.length) page.append(h("div.sub", { style: { padding: "6px 0 12px" } }, "No workouts yet. Start one when you get to the gym."));
  recent.slice(0, 3).forEach((w) => page.append(historyCard(w)));
}

function historyCard(w) {
  const minutes = Math.floor(((w.endedAt || w.startedAt) - w.startedAt) / 60000);
  const names = [...new Set(w.list.map((s) => s.exercise))];
  const levels = D.heat(w.list.map((s) => s.exercise));
  const c = h("div.card.tap", { style: { marginBottom: "8px", paddingTop: "12px", paddingBottom: "12px" }, role: "button", tabIndex: 0, onclick: () => { const d = reportData(w.id); if (d) showReport(d); } },
    h("div.hrow",
      h("div.grow", twoColumn(w.name, `${minutes} min`, { bold: true }), sub(`${L.fmtShort(new Date(w.startedAt))} · ${w.sets} set${w.sets === 1 ? "" : "s"} · ${D.kg(w.volume)}`)),
      h("div", { style: { width: "58px", height: "62px", flexShrink: 0 }, html: muscleMap({ fills: heatFills(levels), side: "both", detail: false }) })));
  if (names.length) {
    const lines = h("div", { style: { paddingTop: "6px" } });
    names.slice(0, 4).forEach((n) => {
      const sets = w.list.filter((s) => s.exercise === n);
      const best = Math.max(...sets.map((s) => s.weightKg));
      lines.append(twoColumn(`${sets.length} × ${n}`, best > 0 ? D.kg(best) : ""));
    });
    if (names.length > 4) lines.append(sub(`+ ${names.length - 4} more`));
    c.append(lines);
  }
  return c;
}

function startWorkout(routine) {
  if (active()) return;
  const now = Date.now();
  const date = L.today();
  const w = S.insert("workouts", { name: routine?.name || `${L.weekday(new Date(now))} workout`, date, startedAt: now, endedAt: null, routineId: routine?.id || null });
  if (routine) {
    routineItems(routine.id).forEach((item, i) => {
      const last = lastSession(item.exercise, w.id);
      const ex = D.find(item.exercise);
      const next = D.suggestion(last, item.repsLow, item.repsHigh, ex?.equipment || "");
      const work = last.filter((s) => s.setType !== "warmup");
      for (let k = 0; k < item.sets; k++) {
        const prev = work[k];
        S.insert("gym_sets", {
          workoutId: w.id, exercise: item.exercise, bodyPart: ex?.group || item.bodyPart,
          weightKg: next ? next[0] : prev?.weightKg || 0, reps: next ? next[1] : prev?.reps || item.repsLow,
          setType: prev && prev.setType !== "normal" ? prev.setType : "normal", done: 0, position: i, superset: item.superset, timestamp: now, _seq: nextSeq(),
        });
      }
      if (item.notes && !pinnedNote(item.exercise)) saveNote(item.exercise, null, item.notes);
    });
  }
}

// ═════════════ Exercises ═════════════

function exploreTab(page) {
  const search = input("Search exercises…", "", { label: "Search exercises" });
  const results = h("div.card.flat", { hidden: true });
  const grids = h("div");
  page.append(search, results, grids);
  const [byGroup, byKit] = D.counts();
  grids.append(label("By muscle"));
  grids.append(h("div.grid3", MUSCLE_TILES.map(([name, pic, groups]) => {
    const count = groups.reduce((n, g) => n + (byGroup[g] || 0), 0);
    return tile(`<img src="web/img/muscles/${pic}.webp" alt="" loading="lazy">`, name, `${count} exercises`, () => pick(name, { groups, browse: true }));
  })));
  grids.append(label("By equipment"));
  grids.append(h("div.grid3", D.EQUIPMENT.map((k) => tile(equipmentIcon(k.key), k.label, `${byKit[k.key] || 0} exercises`, () => pick(k.label, { equipment: k.key, browse: true })))));
  grids.append(linkCard("Physique check", "Progress photos and Hercules' read", async () => (await import("./physique.js")).openPhysique()));
  grids.append(quiet("Exercises: Free Exercise DB, ExerciseDB and TalktoFit 3D Exercises", async () => {
    const read = (f) => fetch(`web/data/${f}`).then((r) => r.text()).catch(() => "Licence text missing");
    const text = (await read("exercises-licence.txt")) +
      "\n\n──────────\n\n3D exercises: TalktoFit 3D Exercises (github.com/cihataykas/talktofit-3d-exercises), data at commit f28f0b3, used unchanged. " +
      "The TalktoFit name and logo aren't part of its license. Its web player is bundled with three.js (MIT).\n\n" + (await read("talktofit-3d-exercises-licence.txt")) +
      "\n\n──────────\n\nGym machines and benches in the 3D exercises: gym3d (github.com/devteamdrew/gym3d)\n\n" + (await read("gym3d-licence.txt"));
    dialog({ title: "Exercise list", content: h("div.sub", { style: { whiteSpace: "pre-wrap" } }, text), cancel: "Close" });
  }, { style: { fontSize: "var(--t-small)" } }));
  search.addEventListener("input", () => {
    const q = search.value.trim();
    results.replaceChildren();
    grids.hidden = !!q;
    results.hidden = !q;
    if (!q) return;
    const found = D.search(q, null, 40);
    if (!found.length) results.append(h("div.sub", { style: { padding: "8px 0" } }, `Nothing matches "${q}"`));
    found.forEach((ex) => results.append(resultRow(ex, () => showExercise(ex.name))));
  });
}

function tile(svg, name, count, onClick) {
  return h("button.tile", { type: "button", onclick: onClick, "aria-label": name }, h("div.pic", { html: svg }), h("div.body", name), sub(count));
}

// ═════════════ Progress ═════════════

const RECOVERY = { WORKED: "#FE640A", RECOVERING: "#FF8564", FRESH: "#4CC38A", IDLE: "#555555" };

function progressTab(page) {
  page.append(label("Muscle recovery"));
  const since = Date.now() - 8 * 86400000;
  const sets = finishedSets().filter((s) => s.startedAt >= since);
  const status = D.recovery(sets);
  const fills = {};
  status.filter((s) => s.state !== "IDLE").forEach((s) => (GROUP_REGIONS[s.group] || []).forEach((r) => (fills[r] = RECOVERY[s.state])));
  const rc = card(h("div", { style: { height: "250px" }, html: muscleMap({ fills, side: "both", label: "Muscle recovery map" }) }),
    h("div.hrow", { style: { justifyContent: "center", padding: "10px 0 6px", gap: "8px", flexWrap: "wrap" } },
      [["WORKED", "Worked hard"], ["RECOVERING", "Recovering"], ["FRESH", "Ready"]].map(([k, l]) => h("span.hrow", { style: { gap: "8px", marginRight: "8px" } }, dot(RECOVERY[k], 9), sub(l)))));
  if (!sets.length) rc.append(h("div.sub.center", "Log a workout and the map shows which muscles are fresh, recovering or worked hard."));
  else {
    const on = status.filter((s) => s.state !== "IDLE");
    const grid = h("div", { style: { display: "grid", gridTemplateColumns: "1fr 1fr", gap: "8px 12px", paddingTop: "4px" } });
    on.forEach((s) => grid.append(h("div.hrow", { style: { gap: "8px" } }, dot(RECOVERY[s.state]), h("div", body(s.group, null), sub(`${D.STATE[s.state]} · ${D.plain(s.hardSets)} set${s.hardSets === 1 ? "" : "s"}`)))));
    grid.querySelectorAll(".body").forEach((b) => (b.style.fontWeight = 700));
    rc.append(grid);
    const idle = status.filter((s) => s.state === "IDLE").map((s) => s.group);
    if (idle.length) rc.append(h("div.sub", { style: { color: C.FG3, paddingTop: "8px" } }, `Not trained this week: ${idle.join(", ")}`));
  }
  page.append(rc);

  page.append(label("Best lifts"));
  const all = finishedSets();
  const bestBy = new Map();
  all.forEach((s) => { const b = bestBy.get(s.exercise); if (!b || s.weightKg > b.weightKg || (s.weightKg === b.weightKg && s.timestamp > b.timestamp)) bestBy.set(s.exercise, s); });
  const bests = [...bestBy.values()].sort((a, b) => b.timestamp - a.timestamp).slice(0, 8);
  page.append(card({ class: "flat" }, bests.length ? bests.map((b) => twoColumn(b.exercise, `${D.kg(b.weightKg)} × ${b.reps}`, { onClick: () => showExercise(b.exercise) }))
    : h("div.sub", { style: { padding: "6px 0" } }, "Finish a workout to see your best lifts here.")));

  page.append(label("Body weight"));
  const weights = S.all("body_weights").sort((a, b) => b.date.localeCompare(a.date) || b.timestamp - a.timestamp).slice(0, 60);
  const latest = weights[0];
  const wc = card();
  const top = h("div.hrow", h("div.grow", stat(latest ? D.kg(latest.kg) : "–", "Latest")));
  if (weights.length >= 2) {
    const monthAgo = Date.now() - 30 * 86400000;
    const ref = [...weights].reverse().find((x) => x.timestamp >= monthAgo) || weights[weights.length - 1];
    const diff = latest.kg - ref.kg;
    top.append(mono((diff >= 0 ? "+" : "−") + D.kg(Math.abs(diff)) + " / 30 days"));
  }
  wc.append(top);
  if (weights.length >= 2) wc.append(h("div", { style: { marginTop: "8px" } }, spark(weights.slice(0, 30).reverse().map((x) => x.kg), C.RED, 48)));
  wc.append(accent("Log weight", () => {
    prompt("Today's weight", { value: latest ? D.plain(latest.kg) : "", placeholder: "Weight (kg)", type: "number", mode: "decimal" }, (v) => {
      const kgv = parseFloat(String(v).replace(",", "."));
      if (!kgv || kgv < 20 || kgv > 400) { toast("Enter your weight in kg"); return; }
      const d = L.today();
      const existing = S.first("body_weights", (x) => x.date === d);
      if (existing) S.update("body_weights", existing.id, { kg: kgv, timestamp: Date.now() });
      else S.insert("body_weights", { date: d, kg: kgv, timestamp: Date.now() });
    });
  }, { style: { marginTop: "10px", marginBottom: 0 } }));
  page.append(wc);

  page.append(label("All workouts"));
  const recent = summaries();
  if (!recent.length) page.append(h("div.sub", { style: { padding: "6px 0 12px" } }, "Finished workouts show up here."));
  recent.slice(0, 60).forEach((w) => page.append(historyCard(w)));
}

// ═════════════ the workout ═════════════

function restSeconds(w, name) {
  const saved = S.prefs.get("gym_rest_" + name, null);
  if (saved != null) return saved;
  const item = w.routineId ? routineItems(w.routineId).find((i) => i.exercise === name) : null;
  return item ? item.restSec : 90;
}
const order = (sets) => {
  const min = new Map();
  sets.forEach((s) => min.set(s.exercise, Math.min(min.get(s.exercise) ?? Infinity, s.position)));
  return [...min.keys()].sort((a, b) => min.get(a) - min.get(b));
};
const supersetOf = (sets, name) => Math.max(0, ...sets.filter((s) => s.exercise === name).map((s) => s.superset));

function activeView(page, w) {
  const sets = setsOf(w.id);
  const done = sets.filter((s) => s.done);
  const names = order(sets);
  const volume = done.reduce((a, s) => a + s.weightKg * s.reps, 0);
  const clock = num("00:00");
  clock.style.fontFamily = "var(--mono)";
  page.append(h("div.card.next.hrow.tap", { role: "button", tabIndex: 0, onclick: () => editNote("Workout name", w.name, "e.g. Push day", (n) => n && S.update("workouts", w.id, { name: n })) },
    h("div.grow", h("div.row-text", w.name), sub(sets.length ? `${names.length} exercise${names.length === 1 ? "" : "s"} · ${done.length}/${sets.length} sets · ${D.kg(volume)}` : "Add your first exercise")),
    clock));

  // Rest timer
  const restLabel = label("Rest", { margin: 0 });
  const restTime = num("0:00", C.GREEN);
  restTime.style.fontFamily = "var(--mono)";
  const restCard = h("div.card.hrow.rest-card", { hidden: true },
    h("div.grow", restLabel, restTime),
    chip("−15s", false, () => bumpRest(-15)), chip("+15s", false, () => bumpRest(15)), chip("Skip", true, clearRest));
  page.append(restCard);

  const box = h("div");
  page.append(box);
  let letter = 0;
  for (let i = 0; i < names.length;) {
    const group = supersetOf(sets, names[i]);
    if (group <= 0) { box.append(exerciseCard(w, sets, names[i], null, C.FG)); i++; continue; }
    const members = [];
    while (i < names.length && supersetOf(sets, names[i]) === group) members.push(names[i++]);
    const tag = String.fromCharCode(65 + letter);
    const colour = SUPERSET_COLOURS[letter % SUPERSET_COLOURS.length];
    letter++;
    if (members.length === 1) { box.append(exerciseCard(w, sets, members[0], null, C.FG)); continue; }
    box.append(h("div", { style: { marginBottom: "4px" } }, label(`Superset ${tag} · one after another, then rest`, { color: colour, marginBottom: "6px" }),
      h("div.superset", h("span.stripe", { style: { background: colour } }), h("div.grow", members.map((n, j) => exerciseCard(w, sets, n, `${tag}${j + 1}`, colour))))));
  }
  page.append(secondary("Add exercise", () => addExercise(w)));
  page.append(primary("Finish workout", () => finishWorkout(w)));
  page.append(quiet("Discard workout", () => confirm("Discard workout", "Remove this workout and its sets?", "Discard", () => {
    setsOf(w.id).forEach((s) => S.remove("gym_sets", s.id));
    S.where("exercise_notes", (n) => n.workoutId === w.id).forEach((n) => S.remove("exercise_notes", n.id));
    S.remove("workouts", w.id);
    clearRest();
  }, "Keep")));

  function bumpRest(delta) {
    const until = S.prefs.get("gym_rest_until", 0);
    if (until <= Date.now()) return;
    S.prefs.set("gym_rest_until", Math.max(Date.now() + 1000, until + delta * 1000));
    tick();
  }
  function clearRest() { S.prefs.set("gym_rest_until", 0); restCard.hidden = true; }
  function tick() {
    const s = Math.floor((Date.now() - w.startedAt) / 1000);
    clock.textContent = s >= 3600 ? `${Math.floor(s / 3600)}:${String(Math.floor((s % 3600) / 60)).padStart(2, "0")}:${String(s % 60).padStart(2, "0")}` : `${String(Math.floor(s / 60)).padStart(2, "0")}:${String(s % 60).padStart(2, "0")}`;
    const until = S.prefs.get("gym_rest_until", 0);
    if (!until) { restCard.hidden = true; return; }
    const left = Math.ceil((until - Date.now()) / 1000);
    if (left <= 0) {
      S.prefs.set("gym_rest_until", 0);
      restCard.hidden = true;
      try { navigator.vibrate?.([0, 250, 120, 250]); } catch { /* not offered */ }
      beep();
      toast("Rest's over. Next set!");
      return;
    }
    restCard.hidden = false;
    restLabel.textContent = "Rest · after " + S.prefs.get("gym_rest_after", "");
    restTime.textContent = D.mmss(left);
  }
  tick();
  const timer = setInterval(tick, 1000);
  return () => clearInterval(timer);
}

function beep() {
  try {
    const a = new (window.AudioContext || window.webkitAudioContext)();
    [0, 0.22].forEach((t) => {
      const o = a.createOscillator(), g = a.createGain();
      o.frequency.value = 880; g.gain.value = 0.15;
      o.connect(g); g.connect(a.destination);
      o.start(a.currentTime + t); o.stop(a.currentTime + t + 0.15);
    });
  } catch { /* no sound */ }
}

function exerciseCard(w, allSets, name, tag, tagColour) {
  const ex = D.find(name);
  const list = allSets.filter((s) => s.exercise === name);
  const c = card({ style: { marginBottom: "10px" } });
  const titleCol = h("button", { type: "button", style: { textAlign: "left", flex: 1, minWidth: 0 }, onclick: () => showExercise(name) }, h("div.row-text", name),
    (() => { const s = [tag && `Superset ${tag}`, ex?.group, ex?.equipment].filter(Boolean).join(" · "); return s ? sub(s, tag ? tagColour : C.FG2) : null; })());
  c.append(h("div.hrow", h("button", { type: "button", onclick: () => showExercise(name), "aria-label": `${name} page` }, thumb(ex, 40)), titleCol,
    h("button.more", { type: "button", "aria-label": `More for ${name}`, onclick: () => exerciseMenu(w, allSets, name) }, "•••")));
  const pinned = pinnedNote(name);
  if (pinned) c.append(h("button.sub", { type: "button", style: { color: C.AMBER, textAlign: "left", paddingTop: "8px", display: "block" }, onclick: () => noteFor(w, name, true) }, `Pinned: ${pinned.text}`));
  const today = sessionNote(name, w.id);
  if (today) c.append(h("button.sub", { type: "button", style: { color: C.SOFT, textAlign: "left", paddingTop: "6px", display: "block" }, onclick: () => noteFor(w, name, false) }, `“${today.text}”`));

  const last = lastSession(name, w.id);
  const item = w.routineId ? routineItems(w.routineId).find((i) => i.exercise === name) : null;
  const sug = D.suggestion(last, item?.repsLow || 8, item?.repsHigh || 12, ex?.equipment || "");
  let hint = "";
  if (last.length) hint = "Last time: " + last.filter((s) => s.setType !== "warmup").slice(0, 4).map((s) => `${D.plain(s.weightKg)}×${s.reps}`).join(", ");
  if (sug) hint += (hint ? " · " : "") + (sug[0] > 0 ? `Try ${D.kg(sug[0])} × ${sug[1]}` : `Try ${sug[1]} reps`);
  c.append(h("div.sub", { style: { padding: "8px 0 6px" } }, hint || "First time logging this one"));

  const rest = restSeconds(w, name);
  const kind = D.equipmentOf(ex?.equipment || "", name).key;
  c.append(h("div.chips", { style: { marginBottom: "8px" } },
    chip(rest === 0 ? "Rest off" : `Rest ${D.mmss(rest)}`, false, () => pickRest(name)),
    ["barbell", "smith", "ezbar", "trapbar"].includes(kind) ? chip("Plates", false, () => plateCalculator(Math.max(0, ...list.map((s) => s.weightKg)))) : null,
    formCheckKey(name) ? chip("Form check", false, () => openFormCheck(name, w.id)) : null));

  c.append(h("div.set-head", ["Set", "Previous", "Kg", "Reps", "RPE", ""].map((t) => label(t))));
  let n = 0;
  const work = last.filter((s) => s.setType !== "warmup");
  list.forEach((s) => {
    const t = D.setType(s.setType);
    const lbl = t.key === "warmup" ? "W" : t.key === "normal" ? String(++n) : (n++, t.short);
    const prev = t.key === "warmup" ? last.find((x) => x.setType === "warmup") : work[n - 1];
    c.append(setRow(w, allSets, s, lbl, t.color, prev));
  });
  c.append(accent("Add set", () => {
    const after = list[list.length - 1];
    const type = ["top", "backoff"].includes(after.setType) ? "backoff" : after.setType === "drop" ? "drop" : "normal";
    S.insert("gym_sets", { workoutId: w.id, exercise: name, bodyPart: after.bodyPart, weightKg: after.weightKg, reps: after.reps, done: 0, position: after.position, setType: type, superset: after.superset, timestamp: Date.now(), _seq: nextSeq() });
  }, { style: { marginTop: "8px", marginBottom: 0 } }));
  return c;
}

function setRow(w, allSets, s, lbl, colour, prev) {
  const cell = (v, ph, decimal) => {
    const e = h("input.cell", { type: "text", inputMode: decimal ? "decimal" : "numeric", placeholder: ph, "aria-label": ph, enterKeyHint: "done" });
    e.value = v;
    e.addEventListener("focus", () => e.select());
    e.addEventListener("keydown", (ev) => { if (ev.key === "Enter") e.blur(); });
    return e;
  };
  const kgEl = cell(s.weightKg > 0 || s.done ? D.plain(s.weightKg) : "", "kg", true);
  const repsEl = cell(s.reps > 0 ? String(s.reps) : "", "reps", false);
  const read = () => [parseFloat(kgEl.value.replace(",", ".")) || 0, parseInt(repsEl.value, 10) || 0];
  // Saved as you type, quietly, so the list doesn't redraw under your fingers
  const save = () => { const [wt, r] = read(); S.update("gym_sets", s.id, { weightKg: wt, reps: r }, { silent: true }); };
  kgEl.addEventListener("input", save);
  repsEl.addEventListener("input", save);
  kgEl.addEventListener("contextmenu", (e) => { e.preventDefault(); plateCalculator(read()[0], (loaded) => { kgEl.value = D.plain(loaded); save(); }); });
  const row = h("div.set-row", { class: s.done ? "done" : "" },
    h("button", { type: "button", "aria-label": `${D.setType(s.setType).label}, tap to change`, onclick: () => pickType(s.setType, (t) => S.update("gym_sets", s.id, { setType: t })) }, badge(lbl, colour)),
    h("button.set-prev", { type: "button", onclick: () => { if (prev && !s.done) S.update("gym_sets", s.id, { weightKg: prev.weightKg, reps: prev.reps }); } }, prev ? `${D.plain(prev.weightKg)}×${prev.reps}` : "—"),
    kgEl, repsEl,
    h("button.rpe", { type: "button", class: s.rpe > 0 ? "on" : "", "aria-label": s.rpe > 0 ? `RPE ${D.plain(s.rpe)}, tap to change` : "Add RPE", onclick: () => pickRpe(s.rpe, (v) => S.update("gym_sets", s.id, { rpe: v })) }, s.rpe > 0 ? D.plain(s.rpe) : "–"),
    h("button.tick", { type: "button", "aria-label": s.done ? "Set done" : "Mark set done", onclick: () => toggleDone(w, allSets, s, ...read()) }, icon(s.done ? "check_circle_done" : "check_circle_empty")));
  row.addEventListener("contextmenu", (e) => {
    if (e.target.tagName === "INPUT") return;
    e.preventDefault();
    confirm("Delete this set?", null, "Delete", () => S.remove("gym_sets", s.id));
  });
  let press = 0;
  row.addEventListener("touchstart", (e) => { if (e.target.tagName !== "INPUT") press = setTimeout(() => confirm("Delete this set?", null, "Delete", () => S.remove("gym_sets", s.id)), 600); }, { passive: true });
  ["touchend", "touchmove"].forEach((ev) => row.addEventListener(ev, () => clearTimeout(press), { passive: true }));
  return row;
}

function toggleDone(w, allSets, s, weight, reps) {
  if (s.done) { S.update("gym_sets", s.id, { done: 0, weightKg: weight, reps }); return; }
  if (reps <= 0) { toast("Enter the reps for this set"); return; }
  const before = Math.max(0, ...finishedSets((x) => x.exercise === s.exercise && x.workoutId !== w.id).map((x) => x.weightKg));
  S.update("gym_sets", s.id, { done: 1, weightKg: weight, reps, timestamp: Date.now() });
  if (before > 0 && weight > before && s.setType !== "warmup") toast(`New best on ${s.exercise}: ${D.kg(weight)}`, { long: true });
  if (s.setType === "warmup") return;
  const group = supersetOf(allSets, s.exercise);
  if (group > 0) {
    const members = order(allSets).filter((n) => supersetOf(allSets, n) === group);
    const at = members.indexOf(s.exercise);
    if (at >= 0 && at < members.length - 1) { S.prefs.set("gym_rest_until", 0); toast(`Superset: now ${members[at + 1]}`); return; }
  }
  if (s.setType === "drop") return;
  const secs = restSeconds(w, s.exercise);
  if (secs > 0) { S.prefs.set("gym_rest_until", Date.now() + secs * 1000); S.prefs.set("gym_rest_after", s.exercise); }
}

function addExercise(w) {
  pick("Add exercise", { onPick: (ex) => {
    const last = lastSession(ex.name, w.id);
    const work = last.filter((s) => s.setType !== "warmup");
    const pos = Math.max(-1, ...setsOf(w.id).map((s) => s.position)) + 1;
    const n = Math.max(1, Math.min(work.length, 5));
    for (let i = 0; i < n; i++) {
      const p = work[i] || work[0];
      S.insert("gym_sets", { workoutId: w.id, exercise: ex.name, bodyPart: ex.group, weightKg: p?.weightKg || 0, reps: p?.reps || 0, done: 0, position: pos,
        setType: p && p.setType !== "warmup" ? p.setType : "normal", superset: 0, timestamp: Date.now(), _seq: nextSeq() });
    }
  } });
}

function noteFor(w, name, pinned) {
  const cur = pinned ? pinnedNote(name)?.text : sessionNote(name, w.id)?.text;
  editNote(pinned ? "Pinned note" : "Note for today", cur || "", pinned ? "Shows every time, e.g. seat on 4" : "How it went, e.g. left shoulder tight", (t) => saveNote(name, pinned ? null : w.id, t));
}

function pickRest(name) {
  const options = [0, 30, 45, 60, 90, 120, 150, 180, 240, 300];
  const w = active();
  const cur = w ? restSeconds(w, name) : 90;
  dialog({ title: `Rest after ${name}`, items: options.map((o) => [(o === 0 ? "Off" : D.mmss(o)) + (o === cur ? "  ✓" : ""), () => { S.prefs.set("gym_rest_" + name, o); refresh(); }]) });
}
const refresh = () => window.dispatchEvent(new HashChangeEvent("hashchange"));

function reorder(w, names) { names.forEach((n, i) => setsOf(w.id).filter((s) => s.exercise === n).forEach((s) => S.update("gym_sets", s.id, { position: i }))); }
const setSuperset = (w, name, g) => setsOf(w.id).filter((s) => s.exercise === name).forEach((s) => S.update("gym_sets", s.id, { superset: g }));

function exerciseMenu(w, allSets, name) {
  const names = order(allSets);
  const at = names.indexOf(name);
  const inSuperset = supersetOf(allSets, name) > 0;
  const items = [
    ["Exercise page", () => showExercise(name)],
    [sessionNote(name, w.id) ? "Edit today's note" : "Add a note", () => noteFor(w, name, false)],
    [pinnedNote(name) ? "Edit pinned note" : "Pin a note", () => noteFor(w, name, true)],
    inSuperset ? ["Remove from superset", () => {
      const g = supersetOf(allSets, name);
      const rest = names.filter((n) => n !== name && supersetOf(allSets, n) === g);
      setSuperset(w, name, 0);
      if (rest.length === 1) setSuperset(w, rest[0], 0);
    }] : ["Superset with…", () => {
      const others = names.filter((n) => n !== name);
      if (!others.length) { toast("Add another exercise first"); return; }
      dialog({ title: `Superset ${name} with`, items: others.map((other) => [other, () => {
        const g = supersetOf(allSets, other) || supersetOf(allSets, name) || Math.max(0, ...allSets.map((s) => s.superset)) + 1;
        setSuperset(w, name, g);
        setSuperset(w, other, g);
        const sets = setsOf(w.id);
        const next = names.filter((n) => n !== name);
        const lastMember = next.map((n, i) => [n, i]).filter(([n]) => n === other || supersetOf(sets, n) === g).pop()[1];
        next.splice(lastMember + 1, 0, name);
        reorder(w, next);
      }]) });
    }],
    ["Rest timer", () => pickRest(name)],
    ["Plate calculator", () => plateCalculator(Math.max(0, ...allSets.filter((s) => s.exercise === name).map((s) => s.weightKg)))],
    at > 0 ? ["Move up", () => { const n = [...names]; n.splice(at - 1, 0, n.splice(at, 1)[0]); reorder(w, n); }] : null,
    at >= 0 && at < names.length - 1 ? ["Move down", () => { const n = [...names]; n.splice(at + 1, 0, n.splice(at, 1)[0]); reorder(w, n); }] : null,
    ["Swap for a variation", () => {
      const ex = D.find(name);
      pick(`Swap ${name}`, { first: ex ? D.variations(ex, 15) : [], firstLabel: "Same muscle", onPick: (to) => {
        setsOf(w.id).filter((s) => s.exercise === name).forEach((s) => S.update("gym_sets", s.id, { exercise: to.name, bodyPart: to.group }));
        S.where("exercise_notes", (n) => n.workoutId === w.id && n.exercise === name).forEach((n) => S.update("exercise_notes", n.id, { exercise: to.name }));
      } });
    }],
    ["Remove from workout", () => setsOf(w.id).filter((s) => s.exercise === name).forEach((s) => S.remove("gym_sets", s.id))],
  ].filter(Boolean);
  dialog({ title: name, items });
}

function finishWorkout(w) {
  document.activeElement?.blur?.();
  const all = setsOf(w.id);
  const done = all.filter((s) => s.done);
  if (!done.length) {
    confirm("Discard workout", "Nothing's ticked yet. Remove this workout and its sets?", "Discard", () => {
      all.forEach((s) => S.remove("gym_sets", s.id));
      S.remove("workouts", w.id);
    }, "Keep");
    return;
  }
  const open = all.length - done.length;
  if (open > 0) {
    dialog({ title: `Finish with ${open} set${open === 1 ? "" : "s"} not done?`, message: "Sets you didn't tick are dropped.", buttons: [{ text: "Finish", fn: () => save(w, done) }], cancel: "Keep going" });
  } else save(w, done);
}

function save(w, done) {
  const names = [...new Set(done.map((s) => s.exercise))];
  const history = Object.fromEntries(names.map((n) => [n, historyOf(n)]));
  const records = D.prs(done, history);
  setsOf(w.id).filter((s) => !s.done).forEach((s) => S.remove("gym_sets", s.id));
  S.update("workouts", w.id, { endedAt: Date.now() });
  S.prefs.set("gym_rest_until", 0);
  // Ticks today's gym or exercise labor, if one is still open
  let extra = null;
  const match = /gym|exercise|workout|lift|train|strength/i;
  const labor = L.laborsOn(L.today()).find((l) => !l.done && match.test(l.name));
  if (labor) {
    const gained = L.toggleLabor(labor);
    extra = `Ticked "${labor.name}"` + (gained > 0 ? ` · +${gained} XP` : "");
  }
  S.prefs.set("gym_tab", 0);
  const data = reportData(w.id, records);
  if (data) showReport(data, { justFinished: true, extra });
}

