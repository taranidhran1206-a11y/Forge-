// Rank: the ladder, XP, this week, where XP came from, and the sync card.
import * as S from "../store.js";
import * as L from "../logic.js";
import * as Sync from "../sync.js";
import { h, icon, label, sub, card, bar, accent, secondary, quiet, dialog, input, toast, fmtInt, sheet } from "../ui.js";

export const tables = ["labors", "xp_events", "daily_stats", "time_tracks", "reflections"];

const fmtXp = (xp) => (xp >= 1e6 ? (xp / 1e6).toFixed(1) + "M" : xp >= 1e5 ? (xp / 1e3).toFixed(1) + "k" : fmtInt(xp));
const SOURCE = { labor: "Labors", focus: "Focus sessions", time_track: "Time tracking", reflection: "Reflections" };
const CATEGORY = { general: "Tracked time", deep_work: "Deep work", social_media: "Social media", youtube: "YouTube" };
const nice = (s, map) => map[s] || (s.replace(/_/g, " ").replace(/^./, (c) => c.toUpperCase()));

export function render(main) {
  const page = h("div.page.wide");
  main.append(page);
  const xp = L.totalXp();
  const rank = L.rankOf(xp);
  const next = L.nextRank(rank);
  const pct = Math.floor(L.rankProgress(xp) * 100);
  const left = h("div");
  const right = h("div");
  page.append(h("div.panes", left, right));

  left.append(h("div.label.center", "Rank ladder"));
  const badge = h("div.badge", { style: { color: rank.color } }, icon("rank_hex"), h("img", { src: "web/img/forge_axe.png", alt: "" }));
  left.append(badge, h("div.label.center", { style: { margin: "0" } }, `Level ${rank.level}`),
    h("div.rank-name", { style: { color: rank.color } }, rank.title));

  // Current XP and this week (the last seven days)
  let week = 0;
  for (let i = 0; i < 7; i++) week += L.xpOn(L.addDays(L.today(), -i));
  left.append(h("div.two", { style: { marginBottom: "12px" } },
    card({ style: { margin: 0 } }, label("Current XP"), h("div.num", fmtXp(xp))),
    card({ style: { margin: 0 } }, label("This week"), h("div.num", { style: { color: "#00E676" } }, `+${fmtXp(week)}`))));

  left.append(card(
    h("div.hrow", h("div.grow.row-text", next ? `${fmtInt(next.minXp - xp)} XP to ${L.pretty(next)}` : "Top rank reached"),
      h("span.mono", { style: { color: rank.color } }, `${pct}%`)),
    h("div", { style: { marginTop: "12px" } }, bar(pct / 100, rank.color))));

  // Ladder: this rank, the next three, then one line for the rest
  const shown = L.RANKS.filter((r) => r.i >= rank.i).slice(0, 4);
  const rest = L.RANKS.filter((r) => r.i > shown[shown.length - 1].i);
  const ladder = h("div.card.ladder", shown.map((r) =>
    h("div.r", { class: r === rank ? "here" : "" }, h("span.gem", { style: { background: r.color } }), h("span.n", L.pretty(r)),
      h("span.x", { style: r === rank ? { color: r.color } : null }, r === rank ? "YOU ARE HERE" : `${fmtInt(r.minXp)} XP`))));
  if (rest.length) {
    const names = rest.map(L.pretty);
    const list = names.length === 1 ? names[0] : names.slice(0, -1).join(", ") + " and " + names[names.length - 1];
    ladder.append(h("div.sub", { style: { padding: "12px var(--card-pad)" } }, `Then ${list} at ${fmtInt(rest[rest.length - 1].minXp)} XP`));
  }
  left.append(ladder);

  // XP breakdown
  const sources = L.xpBySource();
  const total = sources.reduce((s, x) => s + x.total, 0);
  right.append(label("XP breakdown"));
  right.append(card(sources.length ? sources.map((s) => barRow(nice(s.source, SOURCE), `${s.total} XP`, s.total / Math.max(1, total), "#E53935"))
    : sub("No XP yet. Complete a labor to start.")));

  // Last seven days
  right.append(label("Last 7 days"));
  const days = [];
  for (let i = 6; i >= 0; i--) { const d = L.addDays(L.today(), -i); days.push([d, L.xpOn(d)]); }
  const max = Math.max(1, ...days.map(([, v]) => v));
  right.append(card(days.map(([d, v]) => barRow(L.parseIso(d).toLocaleDateString("en-US", { weekday: "short" }), `${v} XP`, v / max, "#00E676"))));

  // Time tracked today (from the phone's time tracker)
  const tracks = S.all("time_tracks").filter((t) => t.date === L.today());
  if (tracks.length) {
    const byCat = new Map();
    tracks.forEach((t) => byCat.set(t.category, (byCat.get(t.category) || 0) + (t.durationMinutes || 0)));
    const sum = [...byCat.values()].reduce((a, b) => a + b, 0);
    right.append(label("Time today"));
    right.append(card([...byCat.entries()].map(([c, m]) => barRow(nice(c, CATEGORY), m >= 60 ? `${Math.floor(m / 60)}h ${m % 60}m` : `${m}m`, m / Math.max(1, sum), "#FF5252"))));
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
