// The focus session, kept in this browser so it survives a reload (FocusService + FocusState).
import { prefs } from "./store.js";
import * as L from "./logic.js";

const KEY = "focus_session";
const listeners = new Set();
let ticker = 0;

/** {active, running, total (s), endAt (ms, while running), left (s, while paused), label} */
export function get() {
  const s = prefs.get(KEY, null);
  const idle = prefs.get("focus_minutes", 25) * 60;
  if (!s || !s.active) return { active: false, running: false, total: idle, remaining: idle, label: "" };
  const remaining = s.running ? Math.max(0, Math.round((s.endAt - Date.now()) / 1000)) : s.left;
  return { ...s, remaining, elapsed: s.total - remaining };
}
function save(s) { prefs.set(KEY, s); tell(); }
export function onChange(fn) { listeners.add(fn); return () => listeners.delete(fn); }
function tell() { const s = get(); listeners.forEach((fn) => fn(s)); }

export function setIdleMinutes(m) { prefs.set("focus_minutes", m); tell(); }

export function start(label = "") {
  const minutes = prefs.get("focus_minutes", 25);
  save({ active: true, running: true, total: minutes * 60, endAt: Date.now() + minutes * 60_000, left: minutes * 60, label, startedAt: Date.now() });
  askNotifications();
  loop();
}
export function pause() {
  const s = get();
  if (!s.active || !s.running) return;
  save({ ...prefs.get(KEY), running: false, left: s.remaining });
}
export function resume() {
  const s = get();
  if (!s.active || s.running) return;
  save({ ...prefs.get(KEY), running: true, endAt: Date.now() + s.remaining * 1000 });
  loop();
}
export function addFive() {
  const raw = prefs.get(KEY);
  if (!raw?.active) return;
  if (raw.running) save({ ...raw, total: raw.total + 300, endAt: raw.endAt + 300_000 });
  else save({ ...raw, total: raw.total + 300, left: raw.left + 300 });
}
export function stop() {
  const s = get();
  if (!s.active) return;
  addDay({ sessions: s.elapsed >= 60 ? 1 : 0, focusSeconds: s.elapsed });
  prefs.remove(KEY);
  tell();
}

function complete() {
  const s = get();
  const minutes = Math.round(s.total / 60);
  addDay({ sessions: 1, focusSeconds: s.total });
  prefs.remove(KEY);
  const d = L.today();
  L.patchStats(d, { focusMinutes: (L.statsOn(d)?.focusMinutes || 0) + minutes });
  notify("Focus session complete", `${minutes} min done. Nice work.`);
  completedListeners.forEach((fn) => fn(minutes));
  tell();
}
const completedListeners = new Set();
export function onComplete(fn) { completedListeners.add(fn); return () => completedListeners.delete(fn); }

/** Keeps time while any page is open; finishes the session when it runs out. */
export function loop() {
  clearInterval(ticker);
  ticker = setInterval(() => {
    const s = get();
    if (!s.active || !s.running) { clearInterval(ticker); return; }
    if (s.remaining <= 0) { clearInterval(ticker); complete(); return; }
    tell();
  }, 1000);
}

// ── the shield wall: leaving the tab during a session counts as a drift ──

export function day() {
  const d = prefs.get("focus_day", null);
  return d && d.date === L.today() ? d : { date: L.today(), sessions: 0, focusSeconds: 0, drifts: 0, nudges: 0, awaySeconds: 0 };
}
function addDay(delta) {
  const d = day();
  Object.entries(delta).forEach(([k, v]) => (d[k] = (d[k] || 0) + v));
  prefs.set("focus_day", d);
}

let leftAt = 0;
let nudgeTimer = 0;
document.addEventListener("visibilitychange", () => {
  const s = get();
  if (document.visibilityState === "hidden") {
    if (!s.active || !s.running) return;
    leftAt = Date.now();
    nudgeTimer = setTimeout(() => {
      addDay({ nudges: 1 });
      notify(s.label || "Deep work block", "Your focus session is still running. Back to it.");
    }, 15_000);
  } else {
    clearTimeout(nudgeTimer);
    if (leftAt) {
      const away = Math.round((Date.now() - leftAt) / 1000);
      leftAt = 0;
      if (away >= 15) { addDay({ drifts: 1, awaySeconds: away }); driftListeners.forEach((fn) => fn(away)); }
    }
    tell();
  }
});
const driftListeners = new Set();
export function onDrift(fn) { driftListeners.add(fn); return () => driftListeners.delete(fn); }

function askNotifications() {
  try { if ("Notification" in window && Notification.permission === "default") Notification.requestPermission(); } catch { /* not offered */ }
}
function notify(title, body) {
  try {
    if ("Notification" in window && Notification.permission === "granted") new Notification(title, { body, icon: "web/img/icon-192.png", tag: "forge-focus" });
  } catch { /* some browsers only allow this from a service worker */ }
}

export const mmss = (s) => `${String(Math.floor(s / 60)).padStart(2, "0")}:${String(s % 60).padStart(2, "0")}`;

if (get().active && get().running) loop();
