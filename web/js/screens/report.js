// A finished workout: stats, the muscles it hit, records, exercises, and a picture to share (WorkoutReport.kt).
import * as S from "../store.js";
import * as L from "../logic.js";
import * as D from "../gym-data.js";
import { muscleMap, heatFills } from "../musclemap.js";
import { h, label, sub, body, card, primary, secondary, quiet, confirm, statsCard, twoColumn, toast, sheet, C } from "../ui.js";
import { thumb } from "./gym-kit.js";
import { setsOf, historyOf, showExercise } from "./exercise.js";

export function reportData(workoutId, prs = null) {
  const workout = S.get("workouts", workoutId);
  if (!workout) return null;
  const sets = setsOf(workoutId).filter((s) => s.done);
  const notes = S.where("exercise_notes", (n) => n.workoutId === workoutId);
  const names = [...new Set(sets.map((s) => s.exercise))];
  const records = prs || D.prs(sets, Object.fromEntries(names.map((n) => [n, historyOf(n).filter((s) => s.startedAt < workout.startedAt)])));
  const minutes = Math.floor(((workout.endedAt || Date.now()) - workout.startedAt) / 60000);
  const volume = sets.reduce((a, s) => a + s.weightKg * s.reps, 0);
  return { workout, sets, notes, prs: records, minutes, volume, exercises: names };
}

export const heatOf = (sets) => D.heat(sets.filter((s) => s.setType !== "warmup").map((s) => s.exercise), Object.fromEntries(sets.map((s) => [s.exercise, s.bodyPart])));

export function showReport(data, { justFinished = false, extra = null } = {}) {
  const started = new Date(data.workout.startedAt);
  const date = `${L.weekday(started)}, ${L.fmtMonthDay(started)} · ${L.fmtTime(started)}`;
  const sh = sheet(justFinished ? (data.prs.length ? "Workout saved · new records" : "Workout saved") : date, data.workout.name);
  const page = sh.page;
  if (justFinished) page.append(h("div.sub", { style: { paddingBottom: "12px" } }, date));
  page.append(statsCard([`${data.minutes} min`, "Time"], [D.kg(data.volume), "Volume"], [String(data.sets.length), "Sets"]));
  page.append(label("Muscles worked"));
  page.append(card(h("div", { style: { height: "260px" }, html: muscleMap({ fills: heatFills(heatOf(data.sets)), side: "both", label: "Muscles this workout worked" }) }),
    h("div.sub.center", { style: { color: C.FG3, paddingTop: "8px" } }, "Brighter red: more sets for that muscle.")));
  if (data.prs.length) {
    page.append(label("New records"));
    page.append(card(data.prs.map((p) => twoColumn(p.exercise, `${p.kind} ${p.value}`, { rightColor: C.RED_TEXT }))));
  }
  page.append(label("Exercises"));
  page.append(card({ class: "flat" }, data.exercises.map((name) => {
    const sets = data.sets.filter((s) => s.exercise === name);
    const best = bestOf(sets);
    const note = data.notes.find((n) => n.exercise === name);
    return h("button.ex-row", { type: "button", onclick: () => showExercise(name) }, thumb(D.find(name), 40),
      h("div.grow", h("div.body", name), sub(`${sets.length} set${sets.length === 1 ? "" : "s"} · best ${D.plain(best.weightKg)} kg × ${best.reps}` + (sets[0].superset > 0 ? " · superset" : "")),
        note ? sub(`“${note.text}”`, C.SOFT) : null));
  })));
  if (extra) page.append(h("div.sub.center", { style: { paddingBottom: "12px" } }, extra));
  page.append(primary("Share workout", () => share(data)));
  if (justFinished) page.append(secondary("Done", () => sh.close()));
  else page.append(quiet("Delete workout", () => confirm("Delete this workout?", "Its sets and notes go too.", "Delete", () => {
    setsOf(data.workout.id).forEach((s) => S.remove("gym_sets", s.id));
    S.where("exercise_notes", (n) => n.workoutId === data.workout.id).forEach((n) => S.remove("exercise_notes", n.id));
    S.remove("workouts", data.workout.id);
    sh.close();
  }, "Keep")));
}

const bestOf = (sets) => sets.filter((s) => s.setType !== "warmup").reduce((a, b) => (!a || D.e1rm(b.weightKg, b.reps) > D.e1rm(a.weightKg, a.reps) ? b : a), null) || sets[0];

// ── the share picture, drawn on a canvas: Forge's mark, the stats, the heat map and the top lifts ──

async function share(data) {
  try {
    const blob = await picture(data);
    const file = new File([blob], `forge-workout.png`, { type: "image/png" });
    const text = `${data.workout.name}: ${data.sets.length} sets, ${D.kg(data.volume)} in ${data.minutes} min`;
    if (navigator.canShare?.({ files: [file] })) {
      await navigator.share({ files: [file], text });
      return;
    }
    const a = h("a", { href: URL.createObjectURL(blob), download: "forge-workout.png" });
    document.body.append(a); a.click(); a.remove();
    toast("Saved the picture to your downloads");
  } catch (e) {
    if (e?.name !== "AbortError") toast(`Couldn't make the picture: ${e.message}`, { long: true });
  }
}

async function picture(data) {
  const W = 760, pad = 44;
  const ex = data.exercises.slice(0, 6);
  const H = pad + 30 + 70 + 92 + 560 + ex.length * 44 + (data.exercises.length > 6 ? 36 : 0) + 60;
  const c = document.createElement("canvas");
  c.width = W; c.height = H;
  const g = c.getContext("2d");
  await document.fonts.ready;
  g.fillStyle = "#0A0A0A"; g.fillRect(0, 0, W, H);
  let y = pad + 22;
  g.fillStyle = "#E53935"; g.font = "700 30px Roboto, sans-serif";
  g.letterSpacing = "9px"; g.fillText("FORGE", pad, y); g.letterSpacing = "0px";
  g.fillStyle = "#9E9E9E"; g.font = "400 24px 'Roboto Mono', monospace"; g.textAlign = "right";
  g.fillText(new Date(data.workout.startedAt).toLocaleDateString("en-US", { month: "short", day: "numeric", year: "numeric" }), W - pad, y);
  g.textAlign = "left";
  y += 66;
  g.fillStyle = "#F5F5F5"; g.font = "700 52px Roboto, sans-serif"; g.fillText(data.workout.name.slice(0, 26), pad, y);
  y += 72;
  const stats = [[`${data.minutes}m`, "TIME"], [D.kg(data.volume), "VOLUME"], [String(data.sets.length), "SETS"], ...(data.prs.length ? [[String(data.prs.length), "RECORDS"]] : [])];
  const cw = (W - pad * 2) / stats.length;
  stats.forEach(([v, l], i) => {
    g.fillStyle = "#F5F5F5"; g.font = "700 44px 'Roboto Mono', monospace"; g.fillText(v, pad + i * cw, y);
    g.fillStyle = "#9E9E9E"; g.font = "700 22px Roboto, sans-serif"; g.letterSpacing = "2.6px"; g.fillText(l, pad + i * cw, y + 34); g.letterSpacing = "0px";
  });
  y += 70;
  const svg = muscleMap({ fills: heatFills(heatOf(data.sets)), side: "both" }).replace("<svg ", `<svg xmlns="http://www.w3.org/2000/svg" width="560" height="560" `);
  const defs = document.getElementById("mm-defs").innerHTML;
  const img = new Image();
  img.src = "data:image/svg+xml;charset=utf-8," + encodeURIComponent(svg.replace(/(<svg[^>]*>)/, `$1${defs}`));
  await img.decode();
  g.drawImage(img, (W - 560) / 2, y, 560, 560);
  y += 560 + 30;
  ex.forEach((name) => {
    const sets = data.sets.filter((s) => s.exercise === name);
    const b = bestOf(sets);
    const pr = data.prs.some((p) => p.exercise === name);
    g.fillStyle = "#F5F5F5"; g.font = "400 28px Roboto, sans-serif"; g.textAlign = "left";
    g.fillText(((pr ? "★ " : "") + name).slice(0, 34), pad, y);
    g.fillStyle = pr ? "#FF8A80" : "#C4C4C4"; g.font = "400 24px 'Roboto Mono', monospace"; g.textAlign = "right";
    g.fillText(`${sets.length} × ${D.plain(b.weightKg)}kg×${b.reps}`, W - pad, y);
    y += 44;
  });
  g.textAlign = "left";
  if (data.exercises.length > 6) { g.fillStyle = "#9E9E9E"; g.font = "400 24px Roboto, sans-serif"; g.fillText(`+ ${data.exercises.length - 6} more`, pad, y); y += 36; }
  g.fillStyle = "#555555"; g.font = "400 22px Roboto, sans-serif"; g.textAlign = "right";
  g.fillText("Logged with Forge", W - pad, H - pad + 8);
  return new Promise((r) => c.toBlob(r, "image/png"));
}

