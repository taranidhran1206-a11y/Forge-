// The exercise page (summary, history, how-to) and the exercise picker (ExerciseUi.kt), plus gym queries.
import * as S from "../store.js";
import * as L from "../logic.js";
import * as D from "../gym-data.js";
import { muscleMap, showFills, MAIN, ALSO } from "../musclemap.js";
import { h, label, sub, body, card, accent, chip, chips, input, twoColumn, tabs, sheet, dot, icon, nextZ, layerClosed, C } from "../ui.js";
import { thumb, badge, editNote } from "./gym-kit.js";
import { lineChart } from "./charts.js";

// ── queries ──

/** Sets in order inside a workout: by exercise position, then the order they were added. */
export const setOrder = (a, b) => a.position - b.position || (a._seq ?? a.timestamp) - (b._seq ?? b.timestamp);
export const setsOf = (workoutId) => S.where("gym_sets", (s) => s.workoutId === workoutId).sort(setOrder);

/** Done sets of finished workouts, with when the workout started. */
export function finishedSets(test = () => true) {
  const ws = new Map(S.where("workouts", (w) => w.endedAt != null).map((w) => [w.id, w]));
  return S.where("gym_sets", (s) => s.done && ws.has(s.workoutId) && test(s)).map((s) => ({ ...s, startedAt: ws.get(s.workoutId).startedAt }));
}
export const historyOf = (name) => finishedSets((s) => s.exercise === name).sort((a, b) => b.startedAt - a.startedAt || setOrder(a, b)).slice(0, 300);

/** The sets from the most recent finished workout that had this exercise. */
export function lastSession(name, excludeWorkout) {
  const sets = finishedSets((s) => s.exercise === name && s.workoutId !== excludeWorkout);
  if (!sets.length) return [];
  const latest = sets.reduce((a, b) => (b.startedAt > a.startedAt ? b : a)).workoutId;
  return sets.filter((s) => s.workoutId === latest).sort(setOrder);
}
export const notesOn = (name) => S.where("exercise_notes", (n) => n.exercise === name).sort((a, b) => b.updatedAt - a.updatedAt);
export const pinnedNote = (name) => S.first("exercise_notes", (n) => n.exercise === name && n.workoutId == null);
export const sessionNote = (name, wid) => S.first("exercise_notes", (n) => n.exercise === name && n.workoutId === wid);

/** Saves a note: pinned when workoutId is null. An empty note deletes it. */
export function saveNote(exercise, workoutId, text) {
  const existing = workoutId == null ? pinnedNote(exercise) : sessionNote(exercise, workoutId);
  if (!text && existing) S.remove("exercise_notes", existing.id);
  else if (!text) return;
  else if (existing) S.update("exercise_notes", existing.id, { text, updatedAt: Date.now() });
  else S.insert("exercise_notes", { exercise, workoutId: workoutId ?? null, text, updatedAt: Date.now() });
}

const cap = (s) => (s ? s[0].toUpperCase() + s.slice(1) : "");

// ── pieces ──

export function musclesCard(ex, height = 250) {
  const [main, also] = D.regions(ex, ex.group);
  const el = card(h("div", { style: { height: height + "px", marginBottom: "10px" }, html: muscleMap({ fills: showFills(main, also), side: "both", label: "Muscles worked: " + [...ex.primary, ...ex.secondary].join(", ") }) }));
  const key = (color, lbl, value) => value && el.append(h("div.hrow", { style: { padding: "3px 0" } }, dot(color, 10), h("span.sub", { style: { width: "92px", flexShrink: 0 } }, lbl), h("div.grow.body", value)));
  key(MAIN, "Main", ex.primary.map(cap).join(", ") || ex.group);
  key(ALSO, "Also works", ex.secondary.map(cap).join(", "));
  return el;
}

export function resultRow(ex, onClick) {
  return h("button.ex-row", { type: "button", onclick: onClick, "aria-label": ex.name }, thumb(ex, 48), h("div.grow", h("div.body", ex.name), sub(D.subtitle(ex))));
}

function photoBox(ex) {
  const img = h("img.howto", { alt: ex.name });
  let frame = 0;
  img.src = D.photoUrl(ex.imageId, 0);
  const wait = h("div.sub.center", { style: { padding: "90px 0" } }, "Loading photos…");
  const wrap = h("div", { style: { position: "relative" } }, img);
  img.hidden = true;
  wrap.prepend(wait);
  img.onload = () => { img.hidden = false; wait.remove(); };
  img.onerror = () => { wait.textContent = "Photos need a connection the first time"; };
  const t = setInterval(() => { if (!document.body.contains(img)) { clearInterval(t); return; } frame = 1 - frame; img.src = D.photoUrl(ex.imageId, frame); }, 1100);
  return wrap;
}

/**
 * The exercise in 3D (TalktoFit 3D Exercises): drag to turn, scroll or pinch to zoom, click a muscle to see only
 * that one, and each common mistake next to the good form. The player (three.js) loads only when it's needed.
 */
function player3d(entry, controls = true) {
  let sex = localStorage.getItem("ex3d_sex") === "female" ? "female" : "male";
  let playing = true, slow = false, mistake = null, wrong = true, muscle = 0, player = null;
  const canvas = h("canvas", { style: { width: "100%", height: "100%", display: "block", touchAction: "none" }, "aria-label": `${entry.name} in 3D` });
  const status = h("div.sub.center", { style: { position: "absolute", inset: "0", display: "flex", alignItems: "center", justifyContent: "center", background: "#000" } }, "Loading the 3D model…");
  const stage = h("div", { style: { position: "relative", height: "340px", background: "#000", borderRadius: "14px", overflow: "hidden", marginBottom: "10px" } }, canvas, status);
  const buttons = h("div"), muscles = h("div"), mistakes = h("div");
  const el = controls
    ? card(stage, buttons, muscles, mistakes, h("div.sub", { style: { paddingTop: "4px", color: C.FG2 } }, "3D: TalktoFit 3D Exercises (MIT). Drag to turn, scroll to zoom, tap a muscle."))
    : card(stage, h("div.sub", { style: { paddingTop: "4px", color: C.FG2 } }, "Drag to turn, scroll to zoom. Summary has the muscles and the common mistakes."));
  const shares = entry.muscles.map((m) => 0.8 * m.share);
  async function load() {
    status.hidden = false;
    status.textContent = "Loading the 3D model…";
    status.onclick = null;
    try {
      if (!player) {
        const { ExercisePlayer } = await import("../vendor/exercise3d.js");
        player = new ExercisePlayer(canvas, { data: D.DATA_3D, accent: 0xe53935, background: 0x000000, onMuscle: (m) => { muscle = m; render(); } });
        // Stop drawing once the sheet is gone
        const t = setInterval(() => { if (!document.body.contains(canvas)) { clearInterval(t); player.dispose(); } }, 2000);
      }
      await player.load(entry.id, sex, shares);
      player.speed = slow ? 0.5 : 1;
      if (!playing) player.pause?.();
      if (mistake) player.compare(mistake, wrong);
      status.hidden = true;
    } catch (e) {
      status.textContent = "The 3D model needs a connection the first time · tap to try again";
      status.onclick = load;
    }
  }
  function render() {
    buttons.replaceChildren(chips([
      chip(playing ? "Pause" : "Play", !playing, () => { playing = !playing; if (player) playing ? player.play?.() : player.pause?.(); render(); }),
      chip("Slow", slow, () => { slow = !slow; if (player) player.speed = slow ? 0.5 : 1; render(); }),
      chip("Male", sex === "male", () => { if (sex !== "male") { sex = "male"; localStorage.setItem("ex3d_sex", sex); load(); render(); } }),
      chip("Female", sex === "female", () => { if (sex !== "female") { sex = "female"; localStorage.setItem("ex3d_sex", sex); load(); render(); } }),
    ]));
    muscles.replaceChildren(chips([chip("All muscles", muscle === 0, () => { muscle = 0; player?.select(0); render(); }),
      ...entry.muscles.map((m, i) => chip(m.name, muscle === i + 1, () => { muscle = muscle === i + 1 ? 0 : i + 1; player?.select(muscle); render(); }))]));
    mistakes.replaceChildren();
    if (entry.mistakes.length) {
      mistakes.append(h("div.sub", { style: { padding: "8px 0 6px", color: C.FG2 } }, "Common mistakes"));
      mistakes.append(chips([chip("Whole body", !mistake, () => { mistake = null; player?.compare(null); render(); }),
        ...entry.mistakes.map((m) => chip(m.label, mistake?.id === m.id, () => { mistake = m; wrong = true; player?.compare(m, true); render(); }))]));
      if (mistake) mistakes.append(chips([chip("Wrong form", wrong, () => { wrong = true; player?.compare(mistake, true); render(); }),
        chip("Good form", !wrong, () => { wrong = false; player?.compare(mistake, false); render(); })]));
    }
  }
  render();
  load();
  return el;
}

// ── the exercise page ──

export function showExercise(name, { swapLabel, onSwap } = {}) {
  const ex = D.find(name) || D.custom(name);
  const sh = sheet(ex.group, ex.name);
  const page = sh.page;
  if (onSwap) page.append(accent(swapLabel || "Use this exercise", () => { sh.close(); onSwap(ex); }));
  const tabsBox = h("div");
  const box = h("div");
  page.append(tabsBox, box);
  let tab = 0, metric = 0;
  const draw = () => {
    tabsBox.replaceChildren(tabs(["Summary", "History", "How to"], tab, (i) => { tab = i; draw(); }));
    box.replaceChildren();
    const history = historyOf(ex.name);
    const notes = notesOn(ex.name);
    if (tab === 0) summary(history, notes); else if (tab === 1) historyTab(history, notes); else howTo();
  };

  function summary(history, notes) {
    const in3d = D.find3d(ex.name);
    if (in3d) box.append(player3d(in3d));
    box.append(musclesCard(ex));
    const facts = card();
    [["Equipment", cap(ex.equipment)], ["Type", cap(ex.mechanic)], ["Level", cap(ex.level)]].forEach(([k, v]) => v && facts.append(twoColumn(k, v)));
    if (facts.childElementCount) box.append(facts);
    const pinned = notes.find((n) => n.workoutId == null);
    box.append(h("button.card.link-card", { type: "button", onclick: () => editNote(`Note for ${ex.name}`, pinned?.text || "", "Seat height, grip, cues…", (t) => { saveNote(ex.name, null, t); draw(); }) },
      h("div.grow", label("Pinned note", { margin: 0 }), body(pinned?.text || "Add a note that shows every time you do this", pinned ? null : C.FG2)), icon("chevron", "chev")));
    const work = history.filter((s) => s.setType !== "warmup" && s.reps > 0);
    if (!work.length) {
      box.append(label("Your records"), card(sub("Log this exercise and your records, chart and history show up here.")));
      return;
    }
    const sessions = [...groupBy(work, (s) => s.workoutId).values()].sort((a, b) => a[0].startedAt - b[0].startedAt);
    const max = (arr, f) => arr.reduce((a, b) => (f(b) > f(a) ? b : a));
    const md = (t) => L.fmtMonthDay(new Date(t));
    const heaviest = max(work, (s) => s.weightKg), bestE = max(work, (s) => D.e1rm(s.weightKg, s.reps)), bestSet = max(work, (s) => s.weightKg * s.reps), mostReps = max(work, (s) => s.reps);
    const vol = (ss) => ss.reduce((a, s) => a + s.weightKg * s.reps, 0);
    const bestSession = max(sessions, vol);
    box.append(label("Records"), card(
      twoColumn("Heaviest weight", `${D.kg(heaviest.weightKg)} × ${heaviest.reps}  ·  ${md(heaviest.startedAt)}`),
      twoColumn("Best est. 1RM", `${D.kg(D.e1rm(bestE.weightKg, bestE.reps))}  ·  ${md(bestE.startedAt)}`),
      twoColumn("Best set volume", `${D.kg(bestSet.weightKg * bestSet.reps)}  ·  ${md(bestSet.startedAt)}`),
      twoColumn("Most reps", `${mostReps.reps} at ${D.kg(mostReps.weightKg)}  ·  ${md(mostReps.startedAt)}`),
      twoColumn("Best session", `${D.kg(vol(bestSession))}  ·  ${md(bestSession[0].startedAt)}`),
      twoColumn("Sessions logged", String(sessions.length))));
    const metrics = ["Est. 1RM", "Heaviest", "Session volume", "Best reps"];
    const chipRow = h("div");
    const chart = lineChart([], (v) => (metric === 3 ? String(Math.round(v)) : D.plain(v)));
    const plot = () => {
      chipRow.replaceChildren(chips(metrics.map((m, i) => chip(m, i === metric, () => { metric = i; plot(); }))));
      chart.set(sessions.map((s) => [s[0].startedAt, metric === 0 ? Math.max(...s.map((x) => D.e1rm(x.weightKg, x.reps))) : metric === 1 ? Math.max(...s.map((x) => x.weightKg)) : metric === 2 ? vol(s) : Math.max(...s.map((x) => x.reps))]).slice(-40));
    };
    box.append(label("Progress"), card(chipRow, chart));
    plot();
    const seen = new Set();
    const repRows = [1, 2, 3, 4, 5, 6, 8, 10, 12, 15, 20].map((r) => {
      const c = work.filter((s) => s.reps >= r);
      return c.length ? [r, max(c, (s) => s.weightKg)] : null;
    }).filter((x) => x && !seen.has(x[1].weightKg + "x" + x[1].reps) && seen.add(x[1].weightKg + "x" + x[1].reps));
    if (repRows.length) box.append(label("Rep records"), card(repRows.map(([r, s]) => twoColumn(`${r} rep${r === 1 ? "" : "s"}`, `${D.kg(s.weightKg)}  ·  ${md(s.startedAt)}`))));
  }

  function historyTab(history, notes) {
    if (!history.length) { box.append(card(sub(`No sets of ${ex.name} yet.`))); return; }
    [...groupBy(history, (s) => s.workoutId).values()].sort((a, b) => b[0].startedAt - a[0].startedAt).slice(0, 60).forEach((s) => {
      const best = s.filter((x) => x.setType !== "warmup").reduce((a, b) => (!a || D.e1rm(b.weightKg, b.reps) > D.e1rm(a.weightKg, a.reps) ? b : a), null);
      const c = card(twoColumn(L.fmtYear(new Date(s[0].startedAt)), best ? `e1RM ${D.kg(D.e1rm(best.weightKg, best.reps))}` : "", { bold: true }));
      let n = 0;
      s.forEach((set) => {
        const t = D.setType(set.setType);
        const lbl = t.key === "normal" ? String(++n) : (t.key !== "warmup" && n++, t.short);
        c.append(h("div.hrow", { style: { padding: "3px 0" } }, badge(lbl, t.color, 28), h("span.grow.mono", { style: { color: C.FG } }, `${D.plain(set.weightKg)} kg × ${set.reps}`), set.rpe > 0 ? h("span.mono", { style: { color: C.FG2 } }, `RPE ${D.plain(set.rpe)}`) : null));
      });
      const note = notes.find((x) => x.workoutId === s[0].workoutId);
      if (note) c.append(h("div.sub", { style: { paddingTop: "6px" } }, `“${note.text}”`));
      box.append(c);
    });
  }

  function howTo() {
    // The 3D model shows the movement; the photos are for exercises without one
    const in3d = D.find3d(ex.name);
    if (in3d) box.append(player3d(in3d, false));
    else if (ex.imageId) box.append(photoBox(ex));
    if (ex.instructions.length) {
      box.append(card(ex.instructions.map((step, i) => h("div.hrow", { style: { alignItems: "flex-start", padding: "5px 0" } }, h("span.mono", { style: { color: C.RED_TEXT, minWidth: "22px" } }, String(i + 1)), h("div.grow.body", step)))));
    }
    const watch = D.find3d(ex.name)?.mistakes || [];
    if (watch.length) {
      box.append(card(h("div.sub", { style: { paddingBottom: "4px", color: C.FG2 } }, "Watch out for"),
        watch.map((m) => h("div.hrow", { style: { alignItems: "flex-start", padding: "5px 0" } }, h("span.mono", { style: { color: C.AMBER || "#FFB300", minWidth: "22px" } }, "!"), h("div.grow.body", m.label))),
        h("div.sub", { style: { paddingTop: "6px", color: C.FG2 } }, "The 3D model on Summary shows each one next to the good form.")));
    }
    if (!ex.instructions.length && !ex.imageId && !watch.length) box.append(card(sub("No how-to for this one yet. The muscles it works are on the Summary tab.")));
    const vars = D.variations(ex);
    if (vars.length) {
      box.append(label("Variations"));
      box.append(card({ class: "flat" }, vars.map((v) => resultRow(v, () => { sh.close(); showExercise(v.name, { swapLabel, onSwap }); }))));
    }
    if (ex.imageId) box.append(h("div.sub.center", "Photos and how-to: Free Exercise DB (public domain)"));
  }
  draw();
}

function groupBy(list, key) {
  const m = new Map();
  list.forEach((x) => { const k = key(x); if (!m.has(k)) m.set(k, []); m.get(k).push(x); });
  return m;
}

// ── the picker ──

/** Full-screen list: search, muscle and equipment chips. With browse, tapping opens the page instead of picking. */
export function pick(heading, { first = [], firstLabel = "Suggested", group = null, groups = null, equipment = null, browse = false, onPick = () => {} } = {}) {
  // A picture can stand for several groups (Legs: quads, hamstrings, glutes…); a chip then narrows it.
  let muscle = groups && groups.length === 1 ? groups[0] : group, kit = equipment, query = "";
  let within = groups && groups.length > 1 ? groups : null;
  const close = () => { el.remove(); layerClosed(); };
  const search = input("Search exercises, e.g. bench or chest", "", { label: "Search exercises" });
  const chipBox = h("div"), eqBox = h("div");
  const listBox = h("div");
  const el = h("div.pick", { role: "dialog", "aria-modal": "true", "aria-label": heading, style: { zIndex: nextZ() } },
    h("div.top",
      h("div.head", { style: { marginBottom: "12px" } }, h("div.grow", label("Exercises", { margin: 0 }), h("h1.title", heading)), h("button.close", { type: "button", onclick: close }, "Close")),
      search, chipBox, eqBox),
    h("div.list", listBox));
  el._close = close;
  document.body.append(el);
  const chosen = (ex) => { if (browse) showExercise(ex.name); else { close(); onPick(ex); } };
  const refresh = () => {
    const q = query.trim();
    const rows = [];
    if (!q && !muscle && !kit && first.length) { rows.push(label(firstLabel)); first.forEach((e) => rows.push(resultRow(e, () => chosen(e)))); rows.push(label("All exercises")); }
    const results = within && !muscle
      ? D.search(q, null, 2000, kit).filter((e) => within.includes(e.group)).slice(0, q ? 100 : 200)
      : D.search(q, muscle, q ? 100 : 200, kit);
    if (!browse && q.length >= 2 && !results.some((e) => e.name.toLowerCase() === q.toLowerCase())) {
      const nm = D.titleCase(q);
      rows.push(h("button.ex-row", { type: "button", onclick: () => { close(); onPick(D.custom(nm, muscle || "Other")); } },
        h("div.grow", h("div.body", `Add "${nm}"`), sub("Your own exercise"))));
    }
    if (!q && (muscle || kit)) rows.push(label(`${results.length}${results.length >= 200 ? "+" : ""} exercises`));
    results.forEach((e) => rows.push(resultRow(e, () => chosen(e))));
    if (!results.length && q) rows.push(label(browse ? "Nothing matches" : "Nothing matches. Add it as your own exercise above."));
    listBox.replaceChildren(...rows);
    el.querySelector(".list").scrollTop = 0;
  };
  const drawChips = () => {
    const list = within || [...D.GROUPS, "Neck", "Cardio"];
    chipBox.replaceChildren(chips([chip(within ? `All ${heading.toLowerCase()}` : "All muscles", !muscle, () => { muscle = null; drawChips(); refresh(); }),
      ...list.map((g) => chip(g, muscle === g, () => { muscle = muscle === g ? null : g; drawChips(); refresh(); }))]));
    eqBox.replaceChildren(chips([chip("All equipment", !kit, () => { kit = null; drawChips(); refresh(); }),
      ...D.EQUIPMENT.map((k) => chip(k.label, kit === k.key, () => { kit = kit === k.key ? null : k.key; drawChips(); refresh(); }))]));
  };
  drawChips();
  refresh();
  search.addEventListener("input", () => { query = search.value; refresh(); });
  setTimeout(() => search.focus(), 50);
}
