// Forge's rules, the same as the phone: labors and their XP cap, ranks, streaks, day totals.
import * as S from "./store.js";

export const DAILY_LABOR_XP_CAP = 150;

// ── dates ──
const pad = (n) => String(n).padStart(2, "0");
export const iso = (d = new Date()) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
export const today = () => iso();
export function parseIso(s) { const [y, m, d] = s.split("-").map(Number); return new Date(y, m - 1, d); }
export function addDays(s, n) { const d = parseIso(s); d.setDate(d.getDate() + n); return iso(d); }
export function dayOfYear(d = new Date()) {
  return Math.round((new Date(d.getFullYear(), d.getMonth(), d.getDate()) - new Date(d.getFullYear(), 0, 0)) / 86400000);
}
const DAYS = ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"];
const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
export const fmtLong = (d = new Date()) => `${DAYS[d.getDay()]}, ${MONTHS[d.getMonth()]} ${d.getDate()}`;
export const fmtShort = (d) => `${DAYS[d.getDay()].slice(0, 3)}, ${MONTHS[d.getMonth()]} ${d.getDate()}`;
export const fmtMonthDay = (d) => `${MONTHS[d.getMonth()]} ${d.getDate()}`;
export const fmtYear = (d) => `${fmtShort(d)} ${d.getFullYear()}`;
export const weekday = (d) => DAYS[d.getDay()];
export function fmtTime(d) {
  let h = d.getHours(); const m = pad(d.getMinutes()); const ap = h >= 12 ? "PM" : "AM";
  h = h % 12 || 12;
  return `${h}:${m} ${ap}`;
}
export function prettyDate(s) {
  if (s === today()) return "Today";
  if (s === addDays(today(), -1)) return "Yesterday";
  return fmtShort(parseIso(s));
}
export function dayStart(s) { return parseIso(s).getTime(); }

// ── ranks (RankSystem.kt) ──
export const RANKS = [
  ["IRON", 0, "#78909C"], ["BRONZE", 300, "#A1887F"], ["SILVER", 900, "#B0BEC5"], ["GOLD", 2000, "#FFD54F"],
  ["PLATINUM", 4000, "#80DEEA"], ["DIAMOND", 7000, "#CE93D8"], ["TITAN", 11000, "#448AFF"],
  ["MYTHIC", 16000, "#FF5252"], ["APEX", 21000, "#FFD700"], ["LEGEND", 27000, "#E53935"],
].map(([title, minXp, color], i) => ({ title, minXp, color, level: i + 1, i }));

export function rankOf(xp) { let r = RANKS[0]; for (const k of RANKS) if (xp >= k.minXp) r = k; return r; }
export function nextRank(r) { return RANKS[r.i + 1] || null; }
export function rankProgress(xp) {
  const r = rankOf(xp); const n = nextRank(r);
  if (!n) return 1;
  return Math.max(0, Math.min(1, (xp - r.minXp) / (n.minXp - r.minXp)));
}
export const pretty = (r) => r.title[0] + r.title.slice(1).toLowerCase();

// ── labors ──
export const DEFAULT_LABORS = [
  ["Morning Brief", "Review today's plan", "06:00", "MORNING", 10],
  ["Meditate", "10 minutes mindfulness", "06:30", "MORNING", 15],
  ["Exercise", "Workout session", "07:00", "MORNING", 20],
  ["Deep Work Block", "Main task focus", "09:00", "AFTERNOON", 25],
  ["Learn", "Study or read", "14:00", "AFTERNOON", 20],
  ["Admin", "Emails and comms", "16:00", "AFTERNOON", 10],
  ["Evening Reflection", "Journal and reflect", "20:00", "EVENING", 15],
  ["Shield Wall", "Review and plan tomorrow", "21:00", "EVENING", 15],
  ["Wind Down", "Prepare for rest", "22:00", "EVENING", 10],
];

export const laborsOn = (date) => S.where("labors", (l) => l.date === date).sort((a, b) => a.sortOrder - b.sortOrder || String(a.id).localeCompare(String(b.id)));

/**
 * Labors are kept per day. On a new day the latest day's list comes forward unticked, or the
 * starter list on a first visit. These stay in this browser until one is used, so a visit
 * before the first sync never adds a second copy of the day to the phone.
 */
export function ensureTodayLabors() {
  const d = today();
  if (laborsOn(d).length) return;
  const dates = [...new Set(S.all("labors").map((l) => l.date))].filter((x) => x < d).sort();
  const prev = dates.length ? laborsOn(dates[dates.length - 1]) : null;
  const list = prev && prev.length
    ? prev.map((l) => ({ name: l.name, emoji: l.emoji, description: l.description, time: l.time, timeOfDay: l.timeOfDay, xpReward: l.xpReward, sortOrder: l.sortOrder }))
    : DEFAULT_LABORS.map(([name, description, time, timeOfDay, xpReward], i) => ({ name, emoji: "", description, time, timeOfDay, xpReward, sortOrder: i }));
  list.forEach((l) => {
    const row = { ...l, done: 0, date: d };
    if (S.tombstoned("labors", S.naturalId("labors", row))) return;
    S.insert("labors", row, { local: true });
  });
}

/** The first time a day's starter labors are used, all of them become real and sync. */
export function promoteDay(date) {
  S.rawRows("labors").filter((l) => l._local && l.date === date).forEach((l) => S.promote("labors", l.id));
}

/** Untouched starter labors for a day the cloud already has: drop ours. */
export function dropLocalDay(date) {
  S.rawRows("labors").filter((l) => l._local && l.date === date).forEach((l) => S.dropRemote("labors", l.id));
}

export function laborXpOn(date) {
  const earned = laborsOn(date).filter((l) => l.done).reduce((s, l) => s + (l.xpReward || 0), 0);
  return Math.min(earned, DAILY_LABOR_XP_CAP);
}

/** XP from labors is worked out from the ticked labors (capped per day), like each phone does. */
export function totalXp() {
  let xp = S.all("xp_events").filter((e) => e.source !== "labor").reduce((s, e) => s + (e.amount || 0), 0);
  const dates = new Set(S.all("labors").map((l) => l.date));
  dates.forEach((d) => (xp += laborXpOn(d)));
  return xp;
}
export function xpOn(date) {
  return S.all("xp_events").filter((e) => e.date === date && e.source !== "labor").reduce((s, e) => s + (e.amount || 0), 0) + laborXpOn(date);
}
export function xpBySource() {
  const map = new Map();
  S.all("xp_events").filter((e) => e.source !== "labor").forEach((e) => map.set(e.source, (map.get(e.source) || 0) + e.amount));
  let labor = 0;
  new Set(S.all("labors").map((l) => l.date)).forEach((d) => (labor += laborXpOn(d)));
  if (labor) map.set("labor", labor);
  return [...map.entries()].filter(([, v]) => v !== 0).map(([source, total]) => ({ source, total })).sort((a, b) => b.total - a.total);
}

export function addXp(amount, source, description) {
  const d = today();
  S.insert("xp_events", { amount, source, description, timestamp: Date.now(), date: d });
  refreshDay(d);
}

/** Keeps a day's totals in daily_stats current, as SyncEngine.derive does on the phone. */
export function refreshDay(date) {
  const labors = laborsOn(date);
  const stats = statsOn(date);
  const want = {
    laborsCompleted: labors.filter((l) => l.done).length,
    laborsTotal: labors.length,
    totalXp: xpOn(date),
  };
  if (!stats) {
    if (!labors.length || labors.every((l) => l._local)) return;
    S.insert("daily_stats", { date, ...want });
  } else {
    S.update("daily_stats", stats.id, want);
  }
}
export const statsOn = (date) => S.first("daily_stats", (s) => s.date === date);
export function patchStats(date, patch) {
  const s = statsOn(date);
  if (s) S.update("daily_stats", s.id, patch);
  else S.insert("daily_stats", { date, ...patch });
  refreshDay(date);
}

/** Ticks or unticks; returns the XP the tick actually added (0 once the day's cap is reached). */
export function toggleLabor(labor) {
  promoteDay(labor.date);
  const before = laborXpOn(labor.date);
  S.update("labors", labor.id, { done: labor.done ? 0 : 1 });
  refreshDay(labor.date);
  return laborXpOn(labor.date) - before;
}

// ── When in the day a labor belongs (LaborTime.kt) ──
export const PARTS = ["MORNING", "AFTERNOON", "EVENING", "ANYTIME"];
export const partTitle = (p) => ({ MORNING: "Morning", AFTERNOON: "Afternoon", EVENING: "Evening" })[p] || "Anytime";
export const partTime = (p) => ({ MORNING: "08:00", AFTERNOON: "13:00", EVENING: "19:00" })[p] || "";
const PART_WORDS = [
  ["MORNING", ["morning", "breakfast", "wake", "sunrise", "brief"]],
  ["EVENING", ["evening", "night", "dinner", "sleep", "bed", "wind down", "reflect", "journal"]],
  ["AFTERNOON", ["afternoon", "lunch"]],
];
/** The part of the day a labor's name gives away ("Morning prep"), or null. */
export function partFromName(name) {
  const n = String(name || "").toLowerCase();
  for (const [part, words] of PART_WORDS) if (words.some((w) => n.includes(w))) return part;
  return null;
}
export const partForHour = (hr) => (hr >= 4 && hr <= 11 ? "MORNING" : hr >= 12 && hr <= 16 ? "AFTERNOON" : "EVENING");
export const partGuess = (name, hr = new Date().getHours()) => partFromName(name) || partForHour(hr);
/** Before 2.5 every labor added was filed under Afternoon at 12:00; those whose name says otherwise move once. */
export function misfiledPart(l) {
  if (l.timeOfDay !== "AFTERNOON" || l.time !== "12:00") return null;
  const p = partFromName(l.name);
  return p && p !== "AFTERNOON" ? p : null;
}
export function refileOldLabors() {
  if (S.prefs.get("labors_refiled_v25", false)) return;
  const list = laborsOn(today()).filter((l) => !l._local);
  if (!list.length) return;
  list.forEach((l) => { const p = misfiledPart(l); if (p) S.update("labors", l.id, { timeOfDay: p, time: partTime(p) }); });
  S.prefs.set("labors_refiled_v25", true);
}

export function addLabor(name, description, part = partGuess(name)) {
  const d = today();
  promoteDay(d);
  S.insert("labors", { name, emoji: "", description, time: partTime(part), timeOfDay: part, xpReward: 10, date: d, sortOrder: laborsOn(d).length + 1 });
  refreshDay(d);
}
export function editLabor(labor, name, description, part = labor.timeOfDay) {
  promoteDay(labor.date);
  const moved = part !== labor.timeOfDay;
  S.update("labors", labor.id, { name, description, timeOfDay: part, time: moved ? partTime(part) : labor.time });
}
export function deleteLabor(labor) {
  promoteDay(labor.date);
  S.remove("labors", labor.id);
  refreshDay(labor.date);
}

/** Days in a row with a labor done, counting back from today (or yesterday if today is still open). */
export function streak() {
  const doneDates = new Set(S.all("labors").filter((l) => l.done).map((l) => l.date));
  S.all("daily_stats").forEach((s) => { if (s.laborsCompleted > 0) doneDates.add(s.date); });
  let d = today();
  if (!doneDates.has(d)) d = addDays(d, -1);
  let n = 0;
  while (doneDates.has(d)) { n++; d = addDays(d, -1); }
  return n;
}

/** Monday-first week: which days had a labor done. */
export function weekActivity() {
  const now = new Date();
  const monday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - ((now.getDay() + 6) % 7));
  const out = [];
  for (let i = 0; i < 7; i++) {
    const d = new Date(monday); d.setDate(monday.getDate() + i);
    const s = iso(d);
    out.push(laborsOn(s).some((l) => l.done) || (statsOn(s)?.laborsCompleted || 0) > 0);
  }
  return out;
}

export function focusMinutesOn(date) {
  const tracked = S.all("time_tracks").filter((t) => t.date === date).reduce((s, t) => s + (t.durationMinutes || 0), 0);
  return Math.max(tracked, statsOn(date)?.focusMinutes || 0);
}

export const SHIELD_QUOTES = [
  "The battlefield rewards those who show up.",
  "Discipline is choosing between what you want now and what you want most.",
  "Your enemies are comfort, distraction, and self-doubt.",
  "Every rep, every page, every line of code compounds.",
  "The shield wall holds when each warrior does their part.",
  "You're not tired. You're uninspired. Find the mission.",
  "Pain is temporary. Quitting lasts forever.",
  "The forge burns hottest before the blade is ready.",
  "Victory belongs to the most tenacious.",
  "Today's discipline is tomorrow's freedom.",
];
