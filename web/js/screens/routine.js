// Make or change a routine: name, exercises with sets, rep range, rest, supersets and notes (RoutineEditor.kt).
import * as S from "../store.js";
import * as D from "../gym-data.js";
import * as Sync from "../sync.js";
import { h, label, sub, card, primary, secondary, quiet, input, dialog, confirm, toast, mono, sheet, C } from "../ui.js";
import { pick } from "./exercise.js";

export const routineItems = (routineId) => S.where("routine_items", (i) => i.routineId === routineId).sort((a, b) => a.sortOrder - b.sortOrder);
export const routines = () => S.all("routines").sort((a, b) => a.sortOrder - b.sortOrder || a.name.localeCompare(b.name));

export function openRoutine(routineId) {
  const routine = routineId ? S.get("routines", routineId) : null;
  const items = routine ? routineItems(routine.id) : [];
  const lines = items.map((it, i) => ({
    exercise: it.exercise, bodyPart: it.bodyPart, sets: it.sets, low: it.repsLow, high: it.repsHigh, rest: it.restSec,
    linkNext: it.superset > 0 && items[i + 1]?.superset === it.superset, notes: it.notes,
  }));
  const sh = sheet("Routine", routine ? "Edit routine" : "New routine");
  const name = input("Name, e.g. Full body A", routine?.name || "", { label: "Routine name" });
  const list = h("div");
  sh.page.append(name, label("Exercises"), list);
  const draw = () => {
    list.replaceChildren();
    if (!lines.length) list.append(h("div.sub", { style: { paddingBottom: "12px" } }, "Add the exercises you do on this day."));
    lines.forEach((line, i) => {
      const inSuperset = line.linkNext || lines[i - 1]?.linkNext;
      list.append(h("div.card.hrow.tap", { style: { marginBottom: line.linkNext ? "2px" : "8px" }, role: "button", tabIndex: 0, onclick: () => editLine(line, () => { lines.splice(lines.indexOf(line), 1); draw(); }, draw) },
        inSuperset ? h("span", { style: { width: "3px", height: "40px", background: C.RED, borderRadius: "2px" } }) : null,
        h("div.grow", h("div.row-text", line.exercise), sub(`${line.sets} × ${line.low}–${line.high} reps · ` + (line.linkNext ? "superset, no rest" : `rest ${line.rest}s`) + (line.notes ? ` · “${line.notes}”` : ""))),
        i > 0 ? h("button", { type: "button", "aria-label": "Move up", style: { padding: "6px 10px", color: C.FG2 }, onclick: (e) => { e.stopPropagation(); lines.splice(i - 1, 0, lines.splice(i, 1)[0]); draw(); } }, mono("↑", C.FG2)) : null));
      if (i < lines.length - 1) {
        list.append(h("button.sub", { type: "button", style: { display: "block", width: "100%", textAlign: "center", padding: "2px 0 8px", color: line.linkNext ? C.RED_TEXT : C.FG3 }, onclick: () => { line.linkNext = !line.linkNext; draw(); } },
          line.linkNext ? "Superset ✓  ·  tap to split" : "+ Superset with the next one"));
      }
    });
  };
  draw();
  sh.page.append(secondary("Add exercise", () => pick("Add to routine", { onPick: (ex) => { lines.push({ exercise: ex.name, bodyPart: ex.group, sets: 3, low: 8, high: 12, rest: 90, linkNext: false, notes: "" }); draw(); } })));
  sh.page.append(primary("Save routine", () => {
    const title = name.value.trim();
    if (!title) { toast("Give the routine a name"); return; }
    if (!lines.length) { toast("Add at least one exercise"); return; }
    let id;
    if (routine) {
      S.update("routines", routine.id, { name: title, updatedAt: Date.now() });
      routineItems(routine.id).forEach((it) => S.remove("routine_items", it.id));
      id = routine.id;
    } else {
      id = S.insert("routines", { name: title, notes: "", sortOrder: routines().length, updatedAt: Date.now() }).id;
    }
    // Linked runs of exercises share a superset number
    let group = 0, open = false;
    lines.forEach((l, i) => {
      const linked = l.linkNext && i < lines.length - 1;
      if (linked && !open) { group++; open = true; }
      S.insert("routine_items", { routineId: id, exercise: l.exercise, bodyPart: l.bodyPart, sets: l.sets, repsLow: l.low, repsHigh: l.high, restSec: l.rest, sortOrder: i, superset: open ? group : 0, notes: l.notes });
      if (!linked) open = false;
    });
    sh.close();
  }));
  if (routine) {
    sh.page.append(quiet("Delete routine", () => confirm(`Delete ${routine.name}?`, "Past workouts stay in your history.", "Delete", () => {
      routineItems(routine.id).forEach((it) => S.remove("routine_items", it.id));
      S.remove("routines", routine.id);
      sh.close();
    }, "Keep")));
  }
}

function editLine(line, onRemove, onDone) {
  const n = (ph, v) => input(ph, String(v), { type: "number", mode: "numeric", label: ph });
  const sets = n("Sets", line.sets), low = n("Fewest reps", line.low), high = n("Most reps", line.high), rest = n("Rest (seconds)", line.rest);
  const notes = input("e.g. seat on 4, slow on the way down", line.notes);
  dialog({
    title: line.exercise,
    content: h("div", sub("Sets"), sets, sub("Rep range"), h("div.two", low, high), sub("Rest between sets"), rest, sub("Note"), notes),
    buttons: [
      { text: "Remove", left: true, fn: onRemove },
      { text: "Done", fn: () => {
        const v = (e, d, lo, hi) => { const x = parseInt(e.value, 10); return Number.isFinite(x) ? Math.max(lo, Math.min(hi, x)) : d; };
        line.sets = v(sets, line.sets, 1, 12);
        line.low = v(low, line.low, 1, 100);
        line.high = v(high, line.high, line.low, 100);
        line.rest = v(rest, line.rest, 0, 900);
        line.notes = notes.value.trim();
        onDone();
      } },
    ],
  });
}

/** The starter routines, the first time the gym log opens (and only once the phone's routines had a chance to arrive). */
export function seedStarters() {
  if (S.prefs.get("gym_routines_seeded", false)) return;
  const st = Sync.state();
  if (st.wanted && !st.lastSync) return;
  if (!S.all("routines").length) {
    D.STARTERS.forEach(([title, items], order) => {
      const rid = S.naturalId("routines", { name: title });
      if (S.tombstoned("routines", rid)) return;
      const r = S.insert("routines", { name: title, notes: "", sortOrder: order, updatedAt: Date.now() });
      items.forEach(([exercise, sets, low, high, rest = 90], i) => {
        S.insert("routine_items", { routineId: r.id, exercise, bodyPart: D.find(exercise)?.group || "", sets, repsLow: low, repsHigh: high, restSec: rest, sortOrder: i, superset: 0, notes: "" });
      });
    });
  }
  S.prefs.set("gym_routines_seeded", true);
}
