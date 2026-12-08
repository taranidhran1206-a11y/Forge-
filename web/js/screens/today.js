// Today: the day's labors by time of day, the week strip, and the cards into Focus, Gym, Fuel and the rest.
import * as S from "../store.js";
import * as L from "../logic.js";
import * as F from "../focus-state.js";
import { h, icon, label, linkCard, secondary, card, bar, dialog, confirm, toast, input } from "../ui.js";
import { openVerdict, verdictLine } from "./verdict.js";
import { fuelLine } from "./fuel.js";

export const tables = ["labors", "xp_events", "daily_stats", "meals", "workouts", "kv"];

export function render(main, { go }) {
  const page = h("div.page.wide");
  main.append(page);
  const d = L.today();
  const labors = L.laborsOn(d);

  // Header: axe, date, streak
  page.append(h("div.today-head",
    h("img", { src: "web/img/forge_axe.png", alt: "" }),
    h("div.grow", label("Today's plan"), h("h1.title", L.fmtLong())),
    h("div.streak", { title: "Streak" }, icon("flame"), String(L.streak()))));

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
    h("div.hrow", h("div.grow.row-text", "Labors"), h("span.count", `${done}/${labors.length}`)),
    bar(labors.length ? done / labors.length : 0, "#4CAF50"),
    h("div.sub", !labors.length ? "No labors yet. Add your first one below."
      : done === labors.length ? `All done. Nice work. ${earned} XP earned today.`
        : `${earned} XP earned today · ${open} XP still on the table`)));

  // Labors by time of day; the first open one is up next
  const order = ["MORNING", "AFTERNOON", "EVENING"];
  const known = labors.filter((l) => order.includes(l.timeOfDay.toUpperCase()));
  const other = labors.filter((l) => !order.includes(l.timeOfDay.toUpperCase()));
  const ordered = [...order.flatMap((s) => known.filter((l) => l.timeOfDay.toUpperCase() === s)), ...other];
  const nextId = ordered.find((l) => !l.done)?.id;
  const section = (name, list) => {
    if (!list.length) return;
    left.append(h("div.labor-header", name));
    list.forEach((l) => left.append(laborRow(l, l.id === nextId, go)));
  };
  order.forEach((s) => section(s, known.filter((l) => l.timeOfDay.toUpperCase() === s)));
  section("ANYTIME", other);
  left.append(secondary("Add labor", () => laborDialog(null)));

  // Focus mini card
  const fs = F.get();
  const mini = h("button.card.link-card.mini-focus", { type: "button", onclick: () => go("focus") },
    h("div.grow", label("Focus"), h("div.row-text", fs.active ? (fs.running ? fs.label || "Session running" : "Paused") : "Ready when you are")),
    h("span.time", F.mmss(fs.remaining)), icon("chevron", "chev"));
  right.append(mini);
  const tick = F.onChange((s) => {
    mini.querySelector(".time").textContent = F.mmss(s.remaining);
    mini.querySelector(".row-text").textContent = s.active ? (s.running ? s.label || "Session running" : "Paused") : "Ready when you are";
  });

  const activeWorkout = S.first("workouts", (w) => w.endedAt == null);
  right.append(linkCard("Gym log", activeWorkout ? "Workout in progress" : "Log today's workout", () => go("gym")));
  right.append(linkCard("Fuel", fuelLine(), () => go("fuel")));
  right.append(linkCard("Hercules' verdict", verdictLine(), () => openVerdict()));
  right.append(linkCard("Plan", "Battle plan and weekly rules", () => go("plan")));
  right.append(card(label("Shield wall"), h("div.shield-text", L.SHIELD_QUOTES[L.dayOfYear() % L.SHIELD_QUOTES.length])));
  right.append(h("div.sub.center.faint", { style: { padding: "4px 0 8px" } }, "Alarm, time tracker and app nudges live in the Forge app on your phone."));

  return () => tick();
}

function laborRow(l, isNext, go) {
  const name = l.name.toLowerCase();
  const focusable = !l.done && (name.includes("deep work") || name.includes("focus") || name.includes("study"));
  const desc = l.description || "Complete this task";
  const el = h("div.card.labor.tap", {
    class: (isNext ? "next " : "") + (l.done ? "done" : ""), role: "button", tabIndex: 0,
    "aria-label": `${l.name}, ${l.done ? "done" : "not done"}, ${l.xpReward} XP`,
    onclick: () => tickLabor(l),
    onkeydown: (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); tickLabor(l); } },
    oncontextmenu: (e) => { e.preventDefault(); options(l, go); },
  },
  h("span.check", icon(l.done ? "check_done" : "check_pending")),
  h("div.grow", h("div.name", l.name), h("div.sub", isNext ? `Up next · ${desc}` : desc)),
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
  const save = () => {
    const n = name.value.trim();
    if (!n) return;
    if (l) L.editLabor(l, n, desc.value.trim()); else L.addLabor(n, desc.value.trim());
  };
  const d = dialog({ title: l ? "Edit labor" : "Add labor", content: h("div", name, desc), buttons: [{ text: l ? "Save" : "Add", fn: save }] });
  [name, desc].forEach((f) => f.addEventListener("keydown", (e) => { if (e.key === "Enter") { e.preventDefault(); d.close(); save(); } }));
}
