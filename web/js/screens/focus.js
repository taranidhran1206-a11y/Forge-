// Focus: the deep work timer, and the shield wall that notices when you leave the tab.
import * as F from "../focus-state.js";
import * as L from "../logic.js";
import { h, icon, label, sub, card, chip, toast } from "../ui.js";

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
  right.append(sub("The time tracker and app nudges need the phone: they watch Instagram, YouTube and the rest from Android.", "#555"));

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
  ];
  return () => offs.forEach((f) => f());
}

function fmtAway(s) {
  if (s < 60) return `${s}s`;
  const m = Math.floor(s / 60);
  return m < 60 ? `${m}m` : `${Math.floor(m / 60)}h ${m % 60}m`;
}
