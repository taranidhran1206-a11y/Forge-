// Rank, game style (ProgressFragment.kt): badge and block XP bar, stats, daily quests, the rank road, badges,
// the week as columns, where XP came from, and the sync card.
import * as S from "../store.js";
import * as L from "../logic.js";
import * as Sync from "../sync.js";
import * as A from "../achievements.js";
import { hasProfile, goals as fuelGoals } from "./fuel.js";
import { h, icon, label, sub, card, bar, accent, secondary, quiet, dialog, input, toast, fmtInt, sheet } from "../ui.js";

export const tables = ["labors", "xp_events", "daily_stats", "time_tracks", "reflections", "workouts", "meals"];

const fmtXp = (xp) => (xp >= 1e6 ? (xp / 1e6).toFixed(1) + "M" : xp >= 1e5 ? (xp / 1e3).toFixed(1) + "k" : fmtInt(xp));
const SOURCE = { labor: "Labors", focus: "Focus sessions", time_track: "Time tracking", reflection: "Reflections" };
const CATEGORY = { general: "Tracked time", deep_work: "Deep work", social_media: "Social media", youtube: "YouTube" };
const nice = (s, map) => map[s] || (s.replace(/_/g, " ").replace(/^./, (c) => c.toUpperCase()));

export function render(main) {
  const page = h("div.page.wide.rank-page");
  main.append(page);
  const xp = L.totalXp();
  const rank = L.rankOf(xp);
  const next = L.nextRank(rank);
  const progress = L.rankProgress(xp);
  const pct = Math.floor(progress * 100);
  const facts = factsNow(xp);
  const left = h("div");
  const right = h("div");
  page.append(h("div.panes", left, right));

  // Hero: the badge glowing in your rank's colour, the rank, a block XP bar
  const hero = h("div.card.rank-hero", { style: { "--rank": rank.color } },
    h("div.badge", { style: { color: rank.color } }, h("span.glow"), icon("rank_hex"), h("img", { src: "web/img/forge_axe.png", alt: "" })),
    h("div.label.center", { style: { margin: "0" } }, `Level ${rank.level} of ${L.RANKS.length}`),
    h("div.rank-name", { style: { color: rank.color } }, rank.title),
    h("div.blocks", { role: "img", "aria-label": `${pct} percent to the next rank` },
      Array.from({ length: 10 }, (_, i) => h("i", h("b", { style: { width: Math.max(0, Math.min(1, progress * 10 - i)) * 100 + "%", background: rank.color } })))),
    h("div.hrow.xp-line", h("span.grow.mono", next ? `${fmtInt(xp - rank.minXp)} / ${fmtInt(next.minXp - rank.minXp)} XP` : `${fmtInt(xp)} XP`),
      h("span.mono", { style: { color: rank.color, fontWeight: 700 } }, `${pct}%`)),
    h("div.to-next", next ? `${fmtInt(next.minXp - xp)} XP to ${L.pretty(next)}` : "Top rank reached. Legend."));
  left.append(hero);

  // Total XP, this week, streak
  let week = 0;
  for (let i = 0; i < 7; i++) week += L.xpOn(L.addDays(L.today(), -i));
  left.append(h("div.stat3",
    card(label("Total XP"), h("div.num", fmtXp(xp))),
    card(label("This week"), h("div.num", { style: { color: "#00E676" } }, `+${fmtXp(week)}`)),
    card(label("Streak"), h("div.num.streak-num", icon("flame"), String(L.streak())), facts.bestStreak ? h("div.mono.tiny", `best ${facts.bestStreak}d`) : null)));

  // Today's quests
  const qs = A.quests(facts);
  left.append(h("div.hrow.section", label("Daily quests", { margin: 0 }), h("span.mono.count-green", `${qs.filter((q) => q.done).length}/${qs.length} done`)));
  left.append(h("div.card.quests", qs.map((q) => h("div.quest", { class: q.done ? "done" : "" },
    icon(q.done ? "check_done" : "check_pending", "qcheck"),
    h("div.grow", h("div.qt", q.title), h("div.mono.tiny", q.progress)),
    h("span.reward", { class: q.xp ? "xp" : "toward", title: q.xp ? "" : `Counts toward the ${q.reward} badge` }, q.reward.toUpperCase())))));

  // The road through all ten ranks
  left.append(label("Rank road"));
  left.append(h("div.card.road", L.RANKS.map((r, i) => {
    const reached = r.i <= rank.i, here = r === rank;
    return h("div.step", { class: (reached ? "reached " : "") + (here ? "here" : ""), style: { "--c": r.color } },
      h("span.rail", h("i.up", { hidden: i === 0 }), h("span.gem", icon("rank_hex")), h("i.down", { class: r.i < rank.i ? "lit" : "", hidden: i === L.RANKS.length - 1 })),
      h("div.grow", h("div.n", L.pretty(r)),
        h("div.mono.tiny.st", here ? (next ? `you are here · ${pct}%` : "you are here · top rank") : reached ? "cleared" : `${fmtInt(Math.max(0, r.minXp - xp))} XP to go`)),
      h("span.mono.x", fmtInt(r.minXp)));
  })));

  // Badges
  const bs = A.badges(facts);
  right.append(h("div.hrow.section", label("Badges", { margin: 0 }), h("span.mono.count-gold", `${bs.filter((b) => b.unlocked).length}/${bs.length}`)));
  right.append(h("div.badges", bs.map((b) => h("div.bdg", { class: b.unlocked ? "on" : "", title: b.about, "aria-label": `${b.name}: ${b.about}. ${b.unlocked ? "Unlocked" : `${Math.min(b.have, b.need)} of ${b.need}`}` },
    h("span.hex", icon("rank_hex"), h("b", b.mark)),
    h("div.bn", b.name), h("div.ba", b.about),
    b.unlocked ? h("div.mono.unlocked", "UNLOCKED") : h("div", bar(b.fraction, "#808080", 4), h("div.mono.tiny", `${Math.min(b.have, b.need)}/${b.need}`))))));

  // Last seven days, as columns
  right.append(label("Last 7 days"));
  const days = [];
  for (let i = 6; i >= 0; i--) { const d = L.addDays(L.today(), -i); days.push([d, L.xpOn(d)]); }
  const max = Math.max(1, ...days.map(([, v]) => v));
  right.append(h("div.card.cols", days.map(([d, v]) => h("div.col", { "aria-label": `${L.parseIso(d).toLocaleDateString("en-US", { weekday: "long" })}: ${v} XP` },
    h("span.v", v ? String(v) : ""),
    h("span.track", h("i", { class: d === L.today() ? "today" : v ? "" : "zero", style: { height: v ? Math.max(4, (v / max) * 100) + "%" : "4px" } })),
    h("span.d", L.parseIso(d).toLocaleDateString("en-US", { weekday: "narrow" }))))));

  // XP breakdown
  const sources = L.xpBySource();
  const total = sources.reduce((t, x) => t + x.total, 0);
  right.append(label("XP breakdown"));
  right.append(card(sources.length ? sources.map((x) => barRow(nice(x.source, SOURCE), `${x.total} XP`, x.total / Math.max(1, total), "#E53935"))
    : sub("No XP yet. Complete a labor to start.")));

  // Time tracked today (from the phone's time tracker)
  const tracks = S.all("time_tracks").filter((t) => t.date === L.today());
  if (tracks.length) {
    const byCat = new Map();
    tracks.forEach((t) => byCat.set(t.category, (byCat.get(t.category) || 0) + (t.durationMinutes || 0)));
    const sum = [...byCat.values()].reduce((a, b) => a + b, 0);
    right.append(label("Time tracked today"));
    right.append(card([...byCat.entries()].map(([cat, m]) => barRow(nice(cat, CATEGORY), m >= 60 ? `${Math.floor(m / 60)}h ${m % 60}m` : `${m}m`, m / Math.max(1, sum), "#FF5252"))));
  }

  right.append(label("Sync with your phone"));
  const account = card();
  right.append(account);
  const stop = Sync.watch(() => drawAccount(account));
  drawAccount(account);

  right.append(label("This website"));
  right.append(card(
    h("div.body", "Forge on the web keeps everything in this browser and, once you sign in, in step with the Forge app on your phone."),
    h("div.sub", { style: { marginTop: "8px" } }, "Install it from your browser menu (Install app or Add to Home screen) to open it like an app."),
    oldDataButton()));
  return stop;
}

/** What the quests and badges are worked out from (Achievements.facts). */
function factsNow(xp) {
  const d = L.today();
  const labors = L.laborsOn(d);
  const stats = S.all("daily_stats");
  const workouts = S.where("workouts", (w) => w.endedAt != null);
  const meals = S.all("meals");
  const g = hasProfile() ? fuelGoals() : null;
  return {
    laborsDone: labors.filter((l) => l.done).length,
    laborsTotal: labors.length,
    laborXp: Math.min(L.DAILY_LABOR_XP_CAP, labors.reduce((t, l) => t + (l.xpReward || 0), 0)),
    reflectedToday: S.all("reflections").some((r) => r.date === d),
    focusedToday: L.focusMinutesOn(d) > 0,
    trainedToday: S.all("workouts").some((w) => w.date === d),
    proteinEaten: Math.round(meals.filter((m) => m.date === d).reduce((t, m) => t + (m.protein || 0), 0)),
    proteinGoal: g ? g.protein : 0,
    everDidALabor: stats.some((x) => x.laborsCompleted > 0) || S.all("labors").some((l) => l.done),
    bestStreak: A.bestStreak(stats.filter((x) => x.laborsCompleted > 0).map((x) => x.date)),
    focusMinutes: stats.reduce((t, x) => t + (x.focusMinutes || 0), 0),
    workouts: workouts.length,
    fuelDays: new Set(meals.filter((m) => m.kcal > 0).map((m) => m.date)).size,
    reflections: S.all("reflections").length,
    totalXp: xp,
  };
}

function barRow(name, value, fraction, color) {
  return h("div.barrow", h("span.n", name), bar(fraction, color), h("span.v", value));
}

function ago(ms) {
  if (!ms) return "never";
  const m = Math.round((Date.now() - ms) / 60000);
  if (m < 1) return "just now";
  if (m < 60) return `${m} min ago`;
  const hr = Math.round(m / 60);
  return hr < 24 ? `${hr} h ago` : new Date(ms).toLocaleDateString();
}

/** Today's account button opens this: the same sign-in and sync card, as a sheet. */
export function openAccount() {
  const sh = sheet("Account", "Sync across devices");
  const box = card();
  sh.page.append(box, sub("Signed in, Forge keeps your plan, focus, screen time, workouts, meals and rank the same on your phone, tablet and here. Photos stay on the device that took them.", "#555"));
  const stop = Sync.watch(() => drawAccount(box));
  const el = sh.el;
  const obs = new MutationObserver(() => { if (!el.isConnected) { stop(); obs.disconnect(); } });
  obs.observe(document.body, { childList: true });
  drawAccount(box);
}

function drawAccount(box) {
  const s = Sync.state();
  box.replaceChildren();
  if (s.user) {
    box.append(h("div.hrow",
      s.user.photo ? h("img", { src: s.user.photo, alt: "", referrerPolicy: "no-referrer", style: { width: "36px", height: "36px", borderRadius: "50%" } }) : null,
      h("div.grow", h("div.row-text", s.user.name || "Signed in"), h("div.sub", s.user.email || ""))));
    box.append(h("div.sub", { style: { margin: "10px 0" } }, s.busy ? "Syncing…" : `Last synced ${ago(s.lastSync)}`));
    if (s.error) box.append(h("div.sub", { style: { color: "#FFB300", marginBottom: "10px" } }, s.error));
    box.append(accent(s.busy ? "Syncing…" : "Sync now", async () => {
      const r = await Sync.syncNow();
      if (r) toast(r.pulled + r.pushed ? `Synced · ${r.pulled} in, ${r.pushed} out` : "Already up to date");
    }, { disabled: s.busy }));
    box.append(quiet("Sign out", () => Sync.signOut()));
  } else {
    if (!s.ready) Sync.preload();
    box.append(h("div.row-text", "Sign in with Google"));
    box.append(h("div.sub", { style: { margin: "4px 0 12px" } }, "Use the same Google account as Forge on your phone. Labors, XP, reflections, coach chat, the gym log, Fuel and verdicts stay in step both ways."));
    if (s.error) box.append(h("div.sub", { style: { color: "#FFB300", marginBottom: "10px" } }, s.error));
    box.append(accent(s.wanted && !s.ready ? "Connecting…" : "Sign in with Google", () => Sync.signIn()));
    box.append(quiet("Sync settings", settings));
  }
}

function settings() {
  const cur = S.prefs.get("firebase_config", null);
  const field = input('{"apiKey": "...", "authDomain": "...", "projectId": "...", "appId": "..."}', cur ? JSON.stringify(cur) : "", { multi: true, rows: 5 });
  dialog({
    title: "Sync settings",
    content: h("div", sub("Forge uses the phone's Firebase project. If Google turns this website down, register a web app in the Firebase console and paste its config here. Leave it empty to use the phone's."), h("div", { style: { height: "10px" } }), field),
    buttons: [{ text: "Save", fn: () => {
      const t = field.value.trim();
      if (!t) { S.prefs.remove("firebase_config"); toast("Using the phone's settings"); return; }
      try {
        // Takes the snippet the Firebase console shows (const firebaseConfig = { apiKey: "…", … }) or plain JSON.
        const json = {};
        for (const m of t.matchAll(/["']?(\w+)["']?\s*:\s*["']([^"']+)["']/g)) json[m[1]] = m[2];
        if (!json.apiKey || !json.projectId) throw new Error("missing apiKey or projectId");
        S.prefs.set("firebase_config", json);
        toast("Saved. Reload the page to use it.", { long: true });
      } catch (e) { toast("That doesn't look like a Firebase config: " + e.message, { long: true }); }
    } }],
  });
}

/** The old Forge website kept reflections in this browser; bring them over once, if they're here. */
function oldDataButton() {
  let old = [];
  try { old = JSON.parse(localStorage.getItem("forge_refEntries") || "[]"); } catch { old = []; }
  if (!Array.isArray(old) || !old.length || S.prefs.get("imported_classic", false)) return null;
  return secondary(`Bring in ${old.length} reflection${old.length === 1 ? "" : "s"} from the old Forge website`, () => {
    let n = 0;
    old.forEach((e) => {
      if (!e?.t || !e?.d) return;
      const t = new Date(e.d);
      const date = L.iso(t);
      if (S.all("reflections").some((r) => r.date === date && r.text === e.t)) return;
      S.insert("reflections", { text: e.t, aiResponse: null, promptUsed: e.p || "", date, timestamp: t.getTime() });
      n++;
    });
    S.prefs.set("imported_classic", true);
    toast(`Brought in ${n} reflection${n === 1 ? "" : "s"}`);
  }, { style: { marginTop: "14px", marginBottom: "0" } });
}
