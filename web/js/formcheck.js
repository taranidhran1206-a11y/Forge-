// Form check: Tarani's Rep grader (taranidhran1206-a11y.github.io/rep-grader) inside Forge's Gym.
// The page grades a set from a video in the browser; "Save to Forge" posts the result back here and Forge keeps
// it as a "Form check …" line in that exercise's note. Matches android/…/gym/FormCheck.kt.
import * as S from "./store.js";
import { h, sheet, toast } from "./ui.js";
import { pinnedNote, sessionNote } from "./screens/exercise.js";

export const ORIGIN = "https://taranidhran1206-a11y.github.io";
const PAGE = ORIGIN + "/rep-grader/";

// Rep grader's eight lifts, how Forge's exercise names match them, and the name used when nothing matches.
// Order matters: bench and push-ups before "press", pull-ups before rows.
const KINDS = [
  ["bench", /bench press|floor press/, null, "Barbell Bench Press - Medium Grip"],
  ["pushup", /push-?\s?ups?\b|pushups?/, null, "Pushups"],
  ["pullup", /pull-?\s?ups?\b|pullups?|chin-?\s?ups?/, /assisted|band/, "Pullups"],
  ["deadlift", /deadlift/, null, "Barbell Deadlift"],
  ["squat", /squat/, /jump|sissy|pistol|hack|machine|smith|leg press/, "Barbell Squat"],
  ["press", /military press|overhead press|shoulder press|push press/, /machine|seated|band/, "Standing Military Press"],
  ["curl", /curl/, /leg|hamstring|wrist|nordic|lying|cable|machine|preacher|concentration/, "Barbell Curl"],
  ["row", /\brows?\b/, /upright|machine|cable|seated|inverted/, "Bent Over Barbell Row"],
];

/** Rep grader's lift for a Forge exercise, or null when it can't grade that one. */
export function keyFor(exercise) {
  const n = String(exercise || "").toLowerCase();
  const k = KINDS.find(([, m, skip]) => m.test(n) && !(skip && skip.test(n)));
  return k ? k[0] : null;
}

export const url = (key) => PAGE + "?embed=forge" + (key ? "&ex=" + key : "");

/** "Form check 20 Dec · 8 reps · 82/100 Solid form · fix: Knees cave in" */
export function noteLine(r, day = new Date()) {
  const date = day.toLocaleDateString("en-GB", { day: "numeric", month: "short" });
  const grade = String(r.grade || "").trim();
  const tail = r.fixes && r.fixes[0] && r.fixes[0].label ? "fix: " + r.fixes[0].label : "clean set";
  return `Form check ${date} · ${r.reps} rep${r.reps === 1 ? "" : "s"} · ${r.score}/100${grade ? " " + grade : ""} · ${tail}`;
}

/** The note with its form check line swapped for `line`, or `line` added on its own line; the rest is kept. */
export function merge(existing, line) {
  const kept = String(existing || "").split("\n").filter((l) => l.trim() && !l.trimStart().startsWith("Form check"));
  return [...kept, line].join("\n");
}

function recentMatch(key) {
  const seen = new Set();
  for (const s of S.all("gym_sets").filter((x) => x.done !== 0).sort((a, b) => b.timestamp - a.timestamp)) {
    if (seen.has(s.exercise)) continue;
    seen.add(s.exercise);
    if (keyFor(s.exercise) === key) return s.exercise;
  }
  return null;
}

/** Saves a Rep grader result: on the running workout's note for the exercise, else on its pinned note. */
export function save(r, exercise, workoutId) {
  const kind = KINDS.find((k) => k[0] === r.ex);
  if (!kind || !(r.reps > 0)) return "Forge couldn't read that result.";
  const name = (exercise && keyFor(exercise) === r.ex && exercise) || recentMatch(r.ex) || kind[3];
  const running = (workoutId != null && S.first("workouts", (w) => w.id === workoutId && w.endedAt == null))
    || S.all("workouts").filter((w) => w.endedAt == null).sort((a, b) => b.startedAt - a.startedAt)[0] || null;
  const line = noteLine(r);
  const existing = running ? sessionNote(name, running.id) : pinnedNote(name);
  if (existing) S.update("exercise_notes", existing.id, { text: merge(existing.text, line), updatedAt: Date.now() });
  else S.insert("exercise_notes", { exercise: name, workoutId: running ? running.id : null, text: line, updatedAt: Date.now() });
  return running ? `Saved to ${name} in this workout` : `Saved to ${name}'s notes`;
}

/** Opens Form check, for `exercise` when given (then Rep grader starts on that lift). */
export function openFormCheck(exercise = null, workoutId = null, onSaved = null) {
  const sh = sheet(exercise ? `Form check · ${exercise}` : "Gym", "Form check", { onClose: () => window.removeEventListener("message", onMessage) });
  sh.page.append(h("div.sub", { style: { margin: "-6px 0 12px" } }, "Rep grader grades every rep from a video, right in this browser. Your video never leaves your device."));
  const frame = h("iframe.formcheck", {
    src: url(keyFor(exercise)),
    title: "Rep grader",
    allow: "fullscreen; autoplay; clipboard-write",
    allowfullscreen: "",
  });
  sh.page.append(frame);
  function onMessage(e) {
    if (e.origin !== ORIGIN || e.source !== frame.contentWindow) return;
    const d = e.data;
    if (!d || d.type !== "repgrader:result") return;
    const text = save(d, exercise, workoutId);
    try { frame.contentWindow.postMessage({ type: "forge:saved", text }, ORIGIN); } catch (_) {}
    toast(text);
    onSaved && onSaved();
  }
  window.addEventListener("message", onMessage);
  return sh;
}
