// Hercules' verdict: the day's score from real numbers (no network), with Gemini writing the words (Verdict.kt).
import * as S from "../store.js";
import * as L from "../logic.js";
import * as G from "../gemini.js";
import * as F from "../focus-state.js";
import { h, label, sub, body, card, primary, secondary, quiet, ring, bar, dot, twoColumn, sheet, C } from "../ui.js";
import { goals, hasProfile } from "./fuel.js";
import { spark } from "./charts.js";

const FOCUS_TARGET_MIN = 120;
const WEIGHTS = { labors: 30, focus: 25, training: 20, fuel: 15, mind: 10 };

export const colorFor = (s) => (s >= 75 ? C.GREEN : s >= 50 ? C.AMBER : C.RED);
const grade = (s) => (s >= 90 ? "Legendary" : s >= 75 ? "Strong day" : s >= 50 ? "Getting there" : s >= 25 ? "Slipping" : "Reset");

export function saved(date) {
  try { const s = S.kvStore.get("verdict_" + date); return s ? JSON.parse(s) : null; } catch { return null; }
}
export function history() {
  return S.kvStore.keys().filter((k) => k.startsWith("verdict_")).map((k) => saved(k.slice(8))).filter(Boolean).sort((a, b) => b.date.localeCompare(a.date));
}
export function verdictLine() {
  const r = saved(L.today());
  return r ? `Today: ${r.score}/100 · ${r.verdict}` : "Score today and get tomorrow's fixes";
}

function overall(parts) {
  const scored = parts.filter((p) => p.score != null);
  const total = scored.reduce((s, p) => s + (WEIGHTS[p.key] || 10), 0);
  return total ? Math.round(scored.reduce((s, p) => s + p.score * (WEIGHTS[p.key] || 10), 0) / total) : 0;
}

/** Reads the whole day from every part of Forge and scores it. */
function gather(date) {
  const parts = [];
  let facts = "";
  const labors = L.laborsOn(date);
  const done = labors.filter((l) => l.done);
  const missed = labors.filter((l) => !l.done).map((l) => l.name);
  if (labors.length) {
    parts.push({ key: "labors", name: "Labors", score: Math.round((done.length * 100) / labors.length), detail: `${done.length} of ${labors.length} done` });
    facts += `Labors: ${done.length}/${labors.length} done.`;
    if (done.length) facts += ` Done: ${done.map((l) => l.name).join(", ")}.`;
    if (missed.length) facts += ` Missed: ${missed.join(", ")}.`;
    facts += "\n";
  } else {
    parts.push({ key: "labors", name: "Labors", score: null, detail: "No labors set" });
    facts += "Labors: none set for the day.\n";
  }

  const here = date === L.today() ? F.day() : null;
  const focusMin = Math.max(L.focusMinutesOn(date), here ? Math.floor(here.focusSeconds / 60) : 0);
  parts.push({ key: "focus", name: "Focus", score: Math.min(100, Math.round((focusMin * 100) / FOCUS_TARGET_MIN)), detail: focusMin > 0 ? `${focusMin} min of deep work` : "No focus time" });
  facts += `Focus: ${focusMin} minutes (target ${FOCUS_TARGET_MIN}).`;
  if (here && here.sessions > 0) facts += ` ${here.sessions} focus sessions, left the tab ${here.drifts} times, ${Math.floor(here.awaySeconds / 60)} min away.`;
  facts += "\n";

  const start = L.dayStart(date), end = start + 86400000;
  const finished = new Map(S.where("workouts", (w) => w.endedAt != null && w.startedAt >= start - 2 * 86400000).map((w) => [w.id, w]));
  const sets = S.where("gym_sets", (s) => s.done && finished.has(s.workoutId)).map((s) => ({ ...s, startedAt: finished.get(s.workoutId).startedAt }));
  const todaySets = sets.filter((s) => s.startedAt >= start && s.startedAt < end);
  const earlier = sets.filter((s) => s.startedAt < start);
  if (todaySets.length) {
    const ex = [...new Set(todaySets.map((s) => s.exercise))];
    const volume = Math.round(todaySets.reduce((s, x) => s + x.weightKg * x.reps, 0));
    parts.push({ key: "training", name: "Training", score: 100, detail: `${todaySets.length} set${todaySets.length === 1 ? "" : "s"}, ${ex.length} exercise${ex.length === 1 ? "" : "s"}` });
    facts += `Training: trained today, ${todaySets.length} working sets across ${ex.join(", ")}; volume ${volume} kg.\n`;
  } else if (earlier.length) {
    parts.push({ key: "training", name: "Training", score: null, detail: "Rest day" });
    facts += "Training: rest day (trained in the last two days).\n";
  } else {
    parts.push({ key: "training", name: "Training", score: 25, detail: "No workout in 3 days" });
    facts += "Training: no workout today or the two days before.\n";
  }

  const meals = S.where("meals", (m) => m.date === date);
  if (meals.length && hasProfile()) {
    const g = goals();
    const kcal = meals.reduce((s, m) => s + m.kcal, 0);
    const protein = Math.round(meals.reduce((s, m) => s + m.protein, 0));
    const pScore = Math.min(1, protein / Math.max(1, g.protein));
    const kScore = Math.max(0, 1 - Math.abs(kcal - g.kcal) / Math.max(1, g.kcal));
    parts.push({ key: "fuel", name: "Fuel", score: Math.round((pScore * 0.5 + kScore * 0.5) * 100), detail: `${kcal} / ${g.kcal} kcal, ${protein}g / ${g.protein}g protein` });
    facts += `Fuel: ${meals.length} meals logged, ${kcal} of ${g.kcal} kcal goal, ${protein} of ${g.protein} g protein. Foods: ${meals.map((m) => m.name).join(", ").slice(0, 300)}.\n`;
  } else if (meals.length) {
    const kcal = meals.reduce((s, m) => s + m.kcal, 0);
    parts.push({ key: "fuel", name: "Fuel", score: null, detail: `${kcal} kcal, no goal set` });
    facts += `Fuel: ${meals.length} meals, ${kcal} kcal, no goal set.\n`;
  } else {
    parts.push({ key: "fuel", name: "Fuel", score: null, detail: "Nothing logged" });
    facts += "Fuel: no meals logged.\n";
  }

  const reflection = S.first("reflections", (r) => r.date === date);
  parts.push({ key: "mind", name: "Reflection", score: reflection ? 100 : 0, detail: reflection ? "Written" : "Not written" });
  facts += reflection ? `Reflection: "${reflection.text.slice(0, 600)}"\n` : "Reflection: not written.\n";
  facts += `Streak: ${L.streak()} days.\n`;
  const y = saved(L.addDays(date, -1));
  if (y?.fixes?.length) facts += `Yesterday's fixes to check: ${y.fixes.join(" | ")}\n`;
  return { date, parts, facts, missed, score: overall(parts) };
}

const SYSTEM = `You are Hercules, the performance coach inside the Forge discipline app, giving the user their end-of-day verdict.
You get the day's real numbers and a score Forge already worked out. Do not change the score.
Be direct and specific: name the actual labors, minutes, sets and foods. Push the user, never insult them, never moralise.
If yesterday's fixes are listed, say plainly whether today shows they were followed.
Fixes must be concrete actions for tomorrow, each under 14 words, starting with a verb.
If the day isn't over yet, judge what's done so far and say what can still be done today; don't treat meals or labors that can still happen as missed.
Talk about food only as fuel for training and recovery. Never shame eating, never call eating little "starving", and never suggest eating less.
Never give medical advice, body-fat guesses or extreme diet targets.
Reply with JSON only: {"verdict": "one or two sentences, under 40 words", "wins": ["..."], "fixes": ["..."]}
Give 1-3 wins (only real ones; if there are none, an empty list) and 2-3 fixes.`;

const strings = (a) => (Array.isArray(a) ? a.map((x) => String(x).trim()).filter(Boolean) : []);

async function judge(day) {
  let result;
  try {
    const over = day.date !== L.today() || new Date().getHours() >= 20;
    const clock = day.date === L.today() ? L.fmtTime(new Date()) : "end of day";
    const prompt = `Date: ${day.date}\nTime now: ${clock} (${over ? "the day is basically over" : "the day isn't over yet"})\nForge score: ${day.score}/100\nPart scores: ` +
      day.parts.map((p) => `${p.name} ${p.score ?? "n/a"}`).join(", ") + "\n\n" + day.facts;
    const o = JSON.parse(G.jsonOf(await G.ask(SYSTEM, [prompt], { json: true, maxTokens: 2000, temperature: 0.5 })));
    result = { date: day.date, score: day.score, verdict: String(o.verdict || "").trim() || fallbackLine(day), wins: strings(o.wins).slice(0, 3), fixes: strings(o.fixes).slice(0, 3), parts: day.parts, createdAt: Date.now(), offline: false };
  } catch {
    result = { date: day.date, score: day.score, verdict: fallbackLine(day), wins: [], fixes: fallbackFixes(day), parts: day.parts, createdAt: Date.now(), offline: true };
  }
  // Stored exactly as the phone stores it, so both show the same verdict.
  const parts = result.parts.map((p) => (p.score == null ? { key: p.key, name: p.name, detail: p.detail } : { key: p.key, name: p.name, detail: p.detail, score: p.score }));
  S.kvStore.set("verdict_" + day.date, JSON.stringify({ date: result.date, score: result.score, verdict: result.verdict, wins: result.wins, fixes: result.fixes, parts, createdAt: result.createdAt, offline: result.offline }));
}
function fallbackLine(d) {
  return d.score >= 85 ? "A strong day. Do it again tomorrow." : d.score >= 65 ? "Solid, with room left on the table." : d.score >= 40 ? "Half a day's work. Tomorrow needs more." : "This one slipped. Reset and start early tomorrow.";
}
function fallbackFixes(d) {
  const out = [];
  if (d.missed.length) out.push(`Do ${d.missed[0]} first thing tomorrow.`);
  if (d.parts.some((p) => p.key === "focus" && (p.score ?? 100) < 60)) out.push("Book one 50-minute focus block before noon.");
  if (d.parts.some((p) => p.key === "mind" && p.score === 0)) out.push("Write tonight's reflection before bed.");
  if (d.parts.some((p) => p.key === "training" && p.score === 25)) out.push("Get a workout in, even a short one.");
  return out.slice(0, 3).length ? out.slice(0, 3) : ["Set tomorrow's labors tonight."];
}

export function openVerdict() {
  let shown = L.today();
  const sh = sheet("Hercules' verdict", "Today");
  const box = h("div");
  sh.page.append(box);
  const point = (text, color) => h("div.point", dot(color), h("div.grow.body", text));

  const run = async () => {
    box.replaceChildren(h("div.card.next", h("div.row-text", "Hercules is going over your day…"), sub("Labors, focus, training, fuel and your reflection.")));
    await judge(gather(shown));
    draw();
  };

  const draw = () => {
    box.replaceChildren();
    sh.setTitle(L.prettyDate(shown) === "Yesterday" ? L.fmtShort(L.parseIso(shown)) : L.prettyDate(shown));
    const r = saved(shown);
    const isToday = shown === L.today();
    if (!r) {
      box.append(card(h("div.row-text", isToday ? "No verdict yet today" : "No verdict for this day"),
        sub("Best near the end of the day, after your reflection. You can judge again any time; the newest one is kept.")));
      if (isToday) box.append(primary("Judge today", run));
    } else {
      box.append(h("div.card.next.verdict-top",
        ring({ fraction: r.score / 100, big: String(r.score), small: "of 100", color: colorFor(r.score), size: 104, stroke: 9 }),
        h("div.grow", label(grade(r.score), { color: colorFor(r.score), marginBottom: "4px" }), body(r.verdict))));
      box.append(label("Breakdown"));
      box.append(card(r.parts.map((p) => h("div.part",
        twoColumn(p.name, p.score != null ? String(p.score) : "—", { rightColor: p.score != null ? colorFor(p.score) : C.FG3 }),
        bar((p.score || 0) / 100, p.score != null ? colorFor(p.score) : C.TRACK), sub(p.detail)))));
      if (r.wins?.length) { box.append(label("What went right")); box.append(card(r.wins.map((w) => point(w, C.GREEN)))); }
      if (r.fixes?.length) { box.append(label("Fix tomorrow")); box.append(card(r.fixes.map((w) => point(w, C.RED)))); }
      if (r.offline) box.append(h("div.sub", { style: { paddingBottom: "12px" } }, "Hercules couldn't be reached, so these are Forge's own notes. Judge again when you're online."));
      if (isToday) box.append(secondary("Judge again", run));
    }
    const hist = history();
    if (hist.length >= 2) {
      box.append(h("div", { style: { height: "8px" } }), label(`Last ${Math.min(14, hist.length)} verdicts`));
      box.append(card(spark(hist.slice(0, 14).reverse().map((x) => x.score), C.RED, 64),
        sub(`7-day average ${Math.floor(hist.slice(0, 7).reduce((s, x) => s + x.score, 0) / Math.min(7, hist.length))}`)));
    }
    if (hist.length) {
      box.append(label("Past days"));
      box.append(card(hist.slice(0, 30).map((x) => twoColumn(L.prettyDate(x.date), String(x.score), { bold: x.date === shown, rightColor: colorFor(x.score), onClick: () => { shown = x.date; draw(); } }))));
      if (!isToday) box.append(quiet("Back to today", () => { shown = L.today(); draw(); }));
    }
  };
  draw();
}
