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

/** One colour per device, the same on every day: phones red, tablets blue, a PC amber. */
const DEVICE_COLOURS = [C.RED, C.BLUE, C.AMBER, C.GREEN];
function deviceColours() {
  const devs = new Map();
  S.kvStore.keys().filter((k) => k.startsWith("screen_")).sort().forEach((k) => {
    try { const d = JSON.parse(S.kvStore.get(k)); if (d.dev && !devs.has(d.dev)) devs.set(d.dev, d.kind || "phone"); } catch { /* skip */ }
  });
  const order = [...devs.entries()].sort((a, b) => rank(a[1]) - rank(b[1]) || (a[0] < b[0] ? -1 : 1));
  return new Map(order.map(([dev], i) => [dev, DEVICE_COLOURS[i % DEVICE_COLOURS.length]]));
}
const rank = (kind) => ({ phone: 0, tablet: 1, pc: 2 }[kind] ?? 3);
const KIND_ICON = {
  phone: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><rect x="6.5" y="2.5" width="11" height="19" rx="2.5"/><path d="M10.5 18.5h3"/></svg>',
  tablet: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><rect x="3.5" y="3.5" width="17" height="17" rx="2.5"/><path d="M10.5 17.5h3"/></svg>',
  pc: '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><rect x="3.5" y="4.5" width="17" height="11" rx="1.5"/><path d="M2 19.5h20"/></svg>',
};

/** A bar split into each device's share, in its colour. */
function stack(parts, of) {
  const bar = h("div.bar.stack");
  parts.filter(([, s]) => s > 0).forEach(([colour, s]) => bar.append(h("i", { style: { width: (s / Math.max(1, of)) * 100 + "%", background: colour } })));
  return bar;
}

function screenCard() {
  const today = L.today();
  const days = screenDays(today).sort((a, b) => rank(a.kind) - rank(b.kind) || total(b) - total(a));
  if (!days.length && !S.kvStore.keys().some((k) => k.startsWith("screen_"))) {
    return sub("Screen time comes from Forge's time tracker on your phone and tablet. Turn it on there and today's numbers show up here.", "#555");
  }
  const colours = deviceColours();
  const colourOf = (d) => colours.get(d.dev) || C.FG3;
  // Apps are matched by name across devices, so YouTube on the phone, tablet and PC is one row
  const nameOf = (d, pkg) => d.labels?.[pkg] || pkg.split(".").pop();
  const byName = (d) => {
    const out = {};
    Object.entries(d.apps || {}).forEach(([pkg, s]) => { const n = nameOf(d, pkg); out[n] = (out[n] || 0) + s; });
    return out;
  };
  const perDevice = new Map(days.map((d) => [d, byName(d)]));
  const apps = {};
  let nudges = 0, walked = 0;
  days.forEach((d) => {
    Object.entries(perDevice.get(d)).forEach(([n, s]) => { apps[n] = (apps[n] || 0) + s; });
    nudges += d.nudges || 0;
    walked += d.walked || 0;
  });
  const sum = Object.values(apps).reduce((a, b) => a + b, 0);
  const top = Object.entries(apps).sort((a, b) => b[1] - a[1]).slice(0, 6);
  const longest = top[0]?.[1] || 1;

  // Each device's own day: its total and its top apps
  const tiles = h("div.device-tiles", ...days.map((d) => {
    const own = Object.entries(perDevice.get(d)).sort((a, b) => b[1] - a[1]).slice(0, 3);
    return h("div.device-tile", { style: { "--dev": colourOf(d) } },
      h("div.dev-head", h("span.dev-icon", { html: KIND_ICON[d.kind] || KIND_ICON.phone }), h("span.dev-name", d.name || "Device")),
      h("div.dev-total", minutes(total(d))),
      h("div.dev-meta", `${d.nudges || 0} nudges · ${d.walked || 0} walked away`),
      ...own.map(([n, s]) => h("div.dev-app", h("span", n), h("span.v", minutes(s)))),
      !own.length ? h("div.dev-meta", "Nothing tracked yet") : null);
  }));

  // The last 7 days, each bar split by device
  const week = [];
  for (let i = 6; i >= 0; i--) {
    const date = L.addDays(today, -i);
    week.push([date, screenDays(date)]);
  }
  const weekMax = Math.max(1, ...week.map(([, ds]) => ds.reduce((a, d) => a + total(d), 0)));

  return card(
    label("Screen time today · all devices"),
    h("div.focus-stats", { style: { marginTop: "6px" } },
      ...[[minutes(sum), "Distracted"], [String(nudges), "Nudges"], [String(walked), "Walked away"]].map(([v, l]) =>
        h("div", h("div.num", v), label(l)))),
    days.length ? tiles : sub("Nothing tracked yet today.", "#555"),
    top.length ? h("div", { style: { marginTop: "14px" } }, label("Apps · all devices")) : null,
    ...top.map(([n, s]) => h("div.barrow",
      h("span.n", n),
      stack(days.map((d) => [colourOf(d), perDevice.get(d)[n] || 0]), longest),
      h("span.v", minutes(s)))),
    h("div", { style: { marginTop: "14px" } }, label("Last 7 days")),
    h("div.week-bars", ...week.map(([date, ds]) => {
      const t = ds.reduce((a, d) => a + total(d), 0);
      const col = h("div.col", { style: { height: (t > 0 ? Math.max(6, (t / weekMax) * 100) : 0) + "%" } },
        ...ds.sort((a, b) => rank(a.kind) - rank(b.kind)).map((d) => h("i", { style: { flex: String(total(d)), background: colourOf(d) } })));
      return h("div", { title: `${date} · ${minutes(t)}` + ds.map((d) => `\n${d.name}: ${minutes(total(d))}`).join("") },
        col, h("span", new Date(date + "T12:00").toLocaleDateString(undefined, { weekday: "narrow" })));
    })),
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
