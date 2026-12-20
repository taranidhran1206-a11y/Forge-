// Today: the day's labors by time of day, the week strip, and the cards into Focus, Gym, Fuel and the rest.
import * as S from "../store.js";
import * as L from "../logic.js";
import * as F from "../focus-state.js";
import { h, icon, label, secondary, card, bar, dialog, confirm, toast, input, chip, chips } from "../ui.js";
import { openVerdict, saved as savedVerdict } from "./verdict.js";
import { fuelLine, fuelToday } from "./fuel.js";
import { openAccount } from "./rank.js";
import * as Sync from "../sync.js";

export const tables = ["labors", "xp_events", "daily_stats", "meals", "workouts", "kv"];

/** Your initial when signed in, a person when not; opens sign-in and sync. */
function accountButton() {
  const btn = h("button.acct", { type: "button", onclick: () => openAccount() });
  const draw = () => {
    const u = Sync.state().user;
    btn.classList.toggle("on", !!u);
    btn.setAttribute("aria-label", u ? `Account: ${u.email}` : "Sign in to sync");
    btn.title = u ? u.email : "Sign in to sync";
    btn.replaceChildren(u
      ? (u.photo ? h("img", { src: u.photo, alt: "", referrerPolicy: "no-referrer" }) : (u.name || u.email || "?").trim().slice(0, 1).toUpperCase())
      : h("span", { html: '<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><circle cx="12" cy="8" r="4"/><path d="M4.5 20.5c.9-3.6 3.9-5.5 7.5-5.5s6.6 1.9 7.5 5.5"/></svg>' }));
  };
  draw();
  const stop = Sync.watch(draw);
  const obs = new MutationObserver(() => { if (!btn.isConnected) { stop(); obs.disconnect(); } });
  setTimeout(() => obs.observe(document.body, { childList: true, subtree: true }), 0);
  return btn;
}

export function render(main, { go }) {
  const page = h("div.page.wide");
  main.append(page);
  const d = L.today();
  L.refileOldLabors();
  const labors = L.laborsOn(d);

  // Header: axe, a shell prompt over the date (the light terminal touch), streak
  const who = (Sync.state().user?.name || "").trim().split(" ")[0].toLowerCase().replace(/[^a-z0-9]/g, "");
  page.append(h("div.today-head",
    h("img", { src: "web/img/forge_axe.png", alt: "" }),
    h("div.grow", h("div.prompt", `${who ? who + "@" : ""}forge:`, h("span", "~/today"), " $"), h("h1.title", L.fmtLong())),
    h("div.streak", { title: "Streak" }, icon("flame"), String(L.streak())),
    accountButton()));

  const left = h("div");
  const right = h("div");
  page.append(h("div.panes", left, right));

  // Week strip, Monday first
  const week = L.weekActivity();
  const todayIndex = (new Date().getDay() + 6) % 7;
  left.append(h("div.week", ["M", "T", "W", "T", "F", "S", "S"].map((l, i) =>
    h("div", { class: i === todayIndex ? "today" : "" }, h("span.l", l),
      week[i] && i !== todayIndex ? icon("check_done") : h("span.ring")))));

  // Labors summary
  const done = labors.filter((l) => l.done).length;
  const earned = L.xpOn(d);
  const open = labors.filter((l) => !l.done).reduce((s, l) => s + l.xpReward, 0);
  left.append(card({ class: "labor-sum" },
    h("div.hrow", h("div.grow.cmd", "$ labors --today"), h("span.count", `${done}/${labors.length}`)),
    bar(labors.length ? done / labors.length : 0, "#4CAF50"),
    h("div.sub.mono-sub", !labors.length ? "No labors yet. Add your first one below."
      : done === labors.length ? `All done. +${earned} XP earned today.`
        : `+${earned} XP earned · +${open} XP on the table`)));

  // Labors by time of day; the first open one is up next
  const order = ["MORNING", "AFTERNOON", "EVENING"];
  const known = labors.filter((l) => order.includes(l.timeOfDay.toUpperCase()));
  const other = labors.filter((l) => !order.includes(l.timeOfDay.toUpperCase()));
  const ordered = [...order.flatMap((s) => known.filter((l) => l.timeOfDay.toUpperCase() === s)), ...other];
  const nextId = ordered.find((l) => !l.done)?.id;
  const section = (name, list) => {
    if (!list.length) return;
    left.append(h("div.labor-header", `# ${name}`));
    list.forEach((l) => left.append(laborRow(l, l.id === nextId, go)));
  };
  order.forEach((s) => section(s, known.filter((l) => l.timeOfDay.toUpperCase() === s)));
  section("ANYTIME", other);
  left.append(secondary("Add labor", () => laborDialog(null)));

  // Shortcuts: two columns of terminal tiles that light up in their colour when something is live (TodayTiles.kt)
  const grid = h("div.shortcuts");
  right.append(grid);
  const T = {
    focus: tile("Focus", "./focus", icon("focus"), TILE.focus, () => go("focus")),
    gym: tile("Gym log", "./gym", icon("tile_gym"), TILE.gym, () => go("gym")),
    fuel: tile("Fuel", "./fuel", icon("tile_fuel"), TILE.fuel, () => go("fuel")),
    verdict: tile("Hercules' verdict", "./verdict", icon("tile_verdict"), TILE.verdict, () => openVerdict()),
    plan: tile("Plan", "./plan", icon("plan"), TILE.plan, () => go("plan")),
    physique: tile("Physique", "./physique", cameraIcon(), TILE.physique, async () => (await import("./physique.js")).openPhysique()),
  };
  Object.values(T).forEach((t) => grid.append(t.el));

  const drawFocus = (st) => T.focus.show(st.active ? (st.running ? st.label || "Session running" : "Paused") : "Ready when you are", F.mmss(st.remaining), st.active);
  drawFocus(F.get());
  const tick = F.onChange(drawFocus);

  const drawGym = () => {
    const w = S.first("workouts", (x) => x.endedAt == null);
    if (w) {
      const sets = S.where("gym_sets", (x) => x.workoutId === w.id);
      const m = Math.floor((Date.now() - w.startedAt) / 60000);
      T.gym.show(`Running · ${sets.filter((x) => x.done).length} of ${sets.length} sets`, m >= 60 ? `${Math.floor(m / 60)}:${String(m % 60).padStart(2, "0")}` : `${m}m`, true);
    } else {
      const last = S.where("workouts", (x) => x.endedAt != null).sort((a, b) => b.startedAt - a.startedAt)[0];
      T.gym.show(last ? `Last: ${last.name} · ${ago(last.startedAt)}` : "Log today's workout");
    }
  };
  drawGym();
  const gymClock = setInterval(drawGym, 30_000);

  const fuel = fuelToday();
  T.fuel.show(fuelLine(), "", fuel.eaten > 0, fuel.goal ? fuel.eaten / fuel.goal : null);
  const v = savedVerdict(L.today());
  if (v) T.verdict.show(v.verdict, String(v.score), true);
  else T.verdict.show("Score today and get tomorrow's fixes");
  T.plan.show("Battle plan and weekly rules");
  T.physique.show("Progress photos and Hercules' read");

  right.append(card(h("div.cmd.small", "> shield_wall"), h("div.shield-text", L.SHIELD_QUOTES[L.dayOfYear() % L.SHIELD_QUOTES.length])));
  right.append(h("div.sub.center.faint", { style: { padding: "4px 0 8px" } }, "Alarm, time tracker and app nudges live in the Forge app on your phone."));

  return () => { tick(); clearInterval(gymClock); };
}

/** Each tile's colour: [accent, live glow top, live glow bottom] (TodayTiles.Kind). */
const TILE = {
  focus: ["#E53935", "#B8433F", "#8C2C29"],
  gym: ["#3FA58F", "#5E9E90", "#457F72"],
  fuel: ["#D9893F", "#C98B4E", "#A96D34"],
  verdict: ["#4E95B3", "#5F98AE", "#467A90"],
  plan: ["#7D8A99", "#6F7B89", "#56606C"],
  physique: ["#C153D4", "#9A5BAE", "#76438A"],
};

function tile(name, path, ic, [accent, top, bottom], onClick) {
  const value = h("span.value");
  const tag = h("span.tag", path);
  const detail = h("span.detail");
  const fill = h("i");
  const barEl = h("span.tbar", fill);
  const el = h("button.shortcut", { type: "button", onclick: onClick, style: { "--accent": accent, "--top": top, "--bottom": bottom } },
    h("span.top", h("span.circle", ic), tag, value), h("span.name", name), detail, barEl);
  return {
    el,
    show(text, val = "", live = false, fraction = null) {
      detail.textContent = text;
      value.textContent = val;
      value.hidden = !val;
      tag.hidden = !!val;
      el.classList.toggle("live", live);
      barEl.hidden = fraction == null;
      if (fraction != null) fill.style.width = Math.max(0, Math.min(1, fraction)) * 100 + "%";
      el.setAttribute("aria-label", [name, val, text].filter(Boolean).join(". "));
    },
  };
}

function cameraIcon() {
  const span = document.createElement("span");
  span.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M14.5,4h-5L7,7H4a2,2 0 0,0 -2,2v9a2,2 0 0,0 2,2h16a2,2 0 0,0 2,-2V9a2,2 0 0,0 -2,-2h-3l-2.5,-3zM12,13m-3,0a3,3 0 1,0 6,0a3,3 0 1,0 -6,0" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>';
  return span.firstChild;
}

function ago(t) {
  const start = L.dayStart(L.today());
  if (t >= start) return "today";
  const days = Math.floor((start - t) / 86400000) + 1;
  return days === 1 ? "yesterday" : `${days} days ago`;
}

function laborRow(l, isNext, go) {
  const name = l.name.toLowerCase();
  const focusable = !l.done && (name.includes("deep work") || name.includes("focus") || name.includes("study"));
  const desc = (l.description || "").trim();
  const line = isNext ? (desc ? `Up next · ${desc}` : "Up next") : desc;
  const el = h("div.card.labor.tap", {
    class: (isNext ? "next " : "") + (l.done ? "done" : ""), role: "button", tabIndex: 0,
    "aria-label": `${l.name}, ${l.done ? "done" : "not done"}, ${l.xpReward} XP`,
    onclick: () => tickLabor(l),
    onkeydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); tickLabor(l); } },
    oncontextmenu: (e) => { e.preventDefault(); options(l, go); },
  },
  h("span.check", icon(l.done ? "check_done" : "check_pending")),
  h("div.grow", h("div.name", l.name), line ? h("div.sub", line) : null),
  focusable ? h("button.focus-pill", { type: "button", onclick: (e) => { e.stopPropagation(); startFocus(l.name, go); } }, "Focus") : null,
  h("span.xp", `+${l.xpReward}`),
  h("button", { type: "button", "aria-label": `More for ${l.name}`, onclick: (e) => { e.stopPropagation(); options(l, go); } }, icon("chevron", "chev" + (l.done ? " gone" : ""))));
  // Long-press on touch screens
  let timer = 0;
  el.addEventListener("touchstart", () => { timer = setTimeout(() => { timer = -1; options(l, go); }, 550); }, { passive: true });
  el.addEventListener("touchend", (e) => { if (timer === -1) e.preventDefault(); clearTimeout(timer); });
  el.addEventListener("touchmove", () => clearTimeout(timer), { passive: true });
  return el;
}

function tickLabor(l) {
  const oldRank = L.rankOf(L.totalXp());
  const gained = L.toggleLabor(l);
  if (gained > 0) toast(`+${gained} XP · ${l.name}`, { xp: true });
  const rank = L.rankOf(L.totalXp());
  if (rank.i > oldRank.i) toast(`Rank up: ${rank.title}`, { long: true });
}

function startFocus(label, go) {
  if (F.get().active) toast("A focus session is already running.");
  else F.start(label);
  go("focus");
}

function options(l, go) {
  dialog({
    title: l.name,
    items: [
      ["Start focus session", () => startFocus(l.name, go)],
      ["Edit", () => laborDialog(l)],
      ["Delete", () => confirm("Delete labor", `Remove "${l.name}"?`, "Delete", () => L.deleteLabor(l))],
    ],
  });
}

function laborDialog(l) {
  const name = input("Labor name", l?.name || "");
  const desc = input("Description (optional)", l?.description || "");
  // When in the day, so it lands under the right heading; a new labor's name can give it away until you pick
  let part = l && L.PARTS.includes(String(l.timeOfDay).toUpperCase()) ? String(l.timeOfDay).toUpperCase() : L.partForHour(new Date().getHours());
  let byHand = !!l;
  const row = h("div");
  const draw = () => row.replaceChildren(chips(L.PARTS.map((p) => chip(L.partTitle(p), p === part, () => { part = p; byHand = true; draw(); })), true));
  draw();
  if (!l) name.addEventListener("input", () => { if (!byHand) { const g = L.partGuess(name.value); if (g !== part) { part = g; draw(); } } });
  const save = () => {
    const n = name.value.trim();
    if (!n) return;
    if (l) L.editLabor(l, n, desc.value.trim(), part); else L.addLabor(n, desc.value.trim(), part);
  };
  const d = dialog({ title: l ? "Edit labor" : "Add labor", content: h("div", name, desc, label("When", { margin: "14px 0 8px" }), row), buttons: [{ text: l ? "Save" : "Add", fn: save }] });
  [name, desc].forEach((f) => f.addEventListener("keydown", (e) => { if (e.key === "Enter") { e.preventDefault(); d.close(); save(); } }));
}
