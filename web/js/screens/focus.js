// Focus: the deep work timer, and the shield wall that notices when you leave the tab.
import * as F from "../focus-state.js";
import * as L from "../logic.js";
import * as S from "../store.js";
import { h, icon, label, sub, card, chip, toast, bar, C } from "../ui.js";

export const tables = [];

export function render(main) {
  const page = h("div.page.wide");
  main.append(page);
  const chipEl = h("div.status-chip", h("span.dot"), h("span", "Ready"));
  const titleEl = h("h1.title", "Deep work block");
  page.append(h("div.head", h("div.grow", label("Focus"), titleEl), chipEl));

  const left = h("div");
  const right = h("div");
  page.append(h("div.panes", left, right));

  const R = 100, len = 2 * Math.PI * R;
  const ringSvg = `<svg viewBox="0 0 220 220"><circle cx="110" cy="110" r="${R}" fill="none" stroke="#1E1E1E" stroke-width="12"/>` +
    `<circle class="arc" cx="110" cy="110" r="${R}" fill="none" stroke="#E53935" stroke-width="12" stroke-linecap="round" stroke-dasharray="0 ${len}" transform="rotate(-90 110 110)"/></svg>`;
  const timeEl = h("div.t", "25:00");
  const stateEl = h("div.label", { style: { margin: "0 0 4px" } }, "Ready");
  const ofEl = h("div.of", "of 25 minutes");
  left.append(h("div.ring-wrap", { html: ringSvg }, h("div.mid", stateEl, timeEl, ofEl)));

  const chipsRow = h("div.btns", { style: { marginBottom: "18px" } });
  left.append(chipsRow);

  const stopBtn = h("button.round", { type: "button", "aria-label": "Stop", onclick: () => F.stop() }, icon("stop"));
  const playBtn = h("button.round.big", { type: "button", "aria-label": "Start", onclick: () => {
    const s = F.get();
    if (!s.active) F.start(""); else if (s.running) F.pause(); else F.resume();
  } }, icon("play"));
  const plusBtn = h("button.round", { type: "button", "aria-label": "Add five minutes", onclick: () => F.addFive() }, "+5");
  left.append(h("div.controls", stopBtn, playBtn, plusBtn));

  // Shield wall: the browser's version of the phone's nudges
  const statsBox = h("div.focus-stats");
  right.append(card(
    h("div.hrow", { style: { alignItems: "flex-start" } }, h("span", { style: { color: "#4CAF50", width: "24px" } }, icon("shield_check")),
      h("div.grow", h("div.row-text", "Shield wall is up"), sub("Leave this tab for 15 seconds during a session and it counts as a drift. Allow notifications and Forge calls you back."))),
    statsBox));
  right.append(card(label("Today"), h("div.today-focus")));
  // Screen time from Forge's time tracker on your phone and tablet, through sync
  const screenBox = h("div");
  right.append(screenBox);
  const drawScreen = () => screenBox.replaceChildren(screenCard());
  drawScreen();

  function draw(s) {
    const remaining = Math.max(0, s.remaining);
    timeEl.textContent = F.mmss(remaining);
    ofEl.textContent = `of ${Math.round(s.total / 60)} minutes`;
    const frac = s.active ? (s.total - remaining) / Math.max(1, s.total) : 0;
    const arc = left.querySelector(".arc");
    arc.setAttribute("stroke-dasharray", `${len * frac} ${len}`);
    arc.style.opacity = frac > 0 ? 1 : 0;
    const status = !s.active ? "Ready" : s.running ? "Running" : "Paused";
    stateEl.textContent = s.active && s.running ? "Remaining" : status;
    chipEl.lastChild.textContent = status;
    chipEl.classList.toggle("on", s.active && s.running);
    titleEl.textContent = s.active ? s.label || "Focus session" : "Deep work block";
    playBtn.replaceChildren(icon(s.active && s.running ? "pause" : "play"));
    playBtn.setAttribute("aria-label", !s.active ? "Start" : s.running ? "Pause" : "Resume");
    stopBtn.disabled = !s.active;
    plusBtn.disabled = !s.active;
    chipsRow.hidden = s.active;
    if (!s.active) {
      chipsRow.replaceChildren(...[25, 45, 90].map((m) => {
        const c = chip(`${m} min`, Math.round(s.total / 60) === m, () => F.setIdleMinutes(m));
        c.classList.add("btn");
        c.style.margin = "0";
        return c;
      }));
    }
    const day = F.day();
    const live = s.active ? s.elapsed : 0;
    const focused = day.focusSeconds + live;
    const pct = focused + day.awaySeconds > 0 ? Math.round((focused / (focused + day.awaySeconds)) * 100) : 100;
    statsBox.replaceChildren(
      ...[[day.nudges, "Nudges"], [day.drifts, "Drifts"], [fmtAway(day.awaySeconds), "Away"], [pct + "%", "Focused"]].map(([v, l]) =>
        h("div", h("div.num", String(v)), label(l))));
    const mins = Math.floor(focused / 60);
    const stats = L.statsOn(L.today());
    right.querySelector(".today-focus").replaceChildren(
      h("div.twocol", h("div.l", "Focus here"), h("span.r", `${mins} min`)),
      h("div.twocol", h("div.l", "Sessions"), h("span.r", String(day.sessions))),
      h("div.twocol", h("div.l", "Focus logged today (all devices)"), h("span.r", `${stats?.focusMinutes || 0} min`)));
  }

  draw(F.get());
  const offs = [
    F.onChange(draw),
    F.onComplete((m) => toast(`Focus session complete · ${m} min`, { long: true })),
    F.onDrift((s) => toast(`Away ${fmtAway(s)}. Back to it.`)),
    S.onChange((t) => { if (t.has("kv")) drawScreen(); }),
  ];
  return () => offs.forEach((f) => f());
}

/** Each device's day from the time tracker (sync/CrossDevice.kt): kv screen_<date>_<device>. */
function screenDays(date) {
  return S.kvStore.keys()
    .filter((k) => k.startsWith(`screen_${date}_`))
    .map((k) => { try { return JSON.parse(S.kvStore.get(k)); } catch { return null; } })
    .filter(Boolean);
}

const total = (d) => Object.values(d.apps || {}).reduce((a, b) => a + b, 0);

function screenCard() {
  const today = L.today();
  const days = screenDays(today);
  if (!days.length && !S.kvStore.keys().some((k) => k.startsWith("screen_"))) {
    return sub("Screen time comes from Forge's time tracker on your phone and tablet. Turn it on there and today's numbers show up here.", "#555");
  }
  const apps = {}, labels = {};
  let nudges = 0, walked = 0;
  days.forEach((d) => {
    Object.entries(d.apps || {}).forEach(([pkg, s]) => { apps[pkg] = (apps[pkg] || 0) + s; });
    Object.assign(labels, d.labels || {});
    nudges += d.nudges || 0;
    walked += d.walked || 0;
  });
  const sum = Object.values(apps).reduce((a, b) => a + b, 0);
  const top = Object.entries(apps).sort((a, b) => b[1] - a[1]).slice(0, 5);
  const longest = top[0]?.[1] || 1;
  // The last 7 days, all devices together
  const week = [];
  for (let i = 6; i >= 0; i--) {
    const date = L.addDays(today, -i);
    week.push([date, screenDays(date).reduce((a, d) => a + total(d), 0)]);
  }
  const weekMax = Math.max(1, ...week.map(([, s]) => s));
  return card(
    label("Screen time today · all devices"),
    h("div.focus-stats", { style: { marginTop: "6px" } },
      ...[[minutes(sum), "Distracted"], [String(nudges), "Nudges"], [String(walked), "Walked away"]].map(([v, l]) =>
        h("div", h("div.num", v), label(l)))),
    days.length
      ? sub(days.sort((a, b) => total(b) - total(a)).map((d) => `${d.name || "Device"} ${minutes(total(d))}`).join(" · "))
      : null,
    ...top.map(([pkg, s]) => h("div.barrow", h("span.n", labels[pkg] || pkg.split(".").pop()), bar(s / longest, C.RED), h("span.v", minutes(s)))),
    !top.length ? sub("Nothing tracked yet today.", "#555") : null,
    h("div", { style: { marginTop: "14px" } }, label("Last 7 days")),
    h("div.week-bars", ...week.map(([date, s]) =>
      h("div", { title: `${date} · ${minutes(s)}` },
        h("i", { style: { height: (s > 0 ? Math.max(6, (s / weekMax) * 100) : 0) + "%" } }),
        h("span", new Date(date + "T12:00").toLocaleDateString(undefined, { weekday: "narrow" }))))),
  );
}

function minutes(s) {
  const m = Math.round(s / 60);
  return m < 60 ? `${m}m` : `${Math.floor(m / 60)}h ${m % 60}m`;
}

function fmtAway(s) {
  if (s < 60) return `${s}s`;
  const m = Math.floor(s / 60);
  return m < 60 ? `${m}m` : `${Math.floor(m / 60)}h ${m % 60}m`;
}
