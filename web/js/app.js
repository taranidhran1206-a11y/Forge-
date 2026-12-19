// Forge on the web: boot, navigation and redrawing screens when their data changes.
import * as S from "./store.js";
import * as L from "./logic.js";
import { h, icon, clear } from "./ui.js";
import * as Sync from "./sync.js";
import * as Welcome from "./welcome.js";

const TABS = [
  ["today", "Today", "today"],
  ["focus", "Focus", "focus"],
  ["coach", "Coach", "coach"],
  ["rank", "Rank", "progress"],
  ["reflect", "Reflect", "reflect"],
];
// Pages opened from Today: the tab they belong to stays lit, like on the phone.
const PAGES = { gym: "today", fuel: "today", plan: "today" };

const loaders = {
  today: () => import("./screens/today.js"),
  focus: () => import("./screens/focus.js"),
  coach: () => import("./screens/coach.js"),
  rank: () => import("./screens/rank.js"),
  reflect: () => import("./screens/reflect.js"),
  gym: () => import("./screens/gym.js"),
  fuel: () => import("./screens/fuel.js"),
  plan: () => import("./screens/plan.js"),
};

const main = document.getElementById("main");
const nav = document.getElementById("nav");
let current = null; // { name, mod, cleanup }
let renderId = 0;

function routeName() {
  const r = location.hash.replace(/^#\/?/, "").split("?")[0];
  return loaders[r] ? r : "today";
}

export function go(name) {
  if (location.hash !== "#/" + name) location.hash = "#/" + name;
  else show();
}

function renderNav(name) {
  const lit = PAGES[name] || name;
  clear(nav);
  nav.append(h("img.brand", { src: "web/img/forge_axe.png", alt: "" }));
  TABS.forEach(([key, text, ic]) => {
    nav.append(h("button", {
      type: "button", "aria-current": key === lit ? "page" : null,
      onclick: () => { if (key === name) main.scrollTo({ top: 0, behavior: "smooth" }); else go(key); },
    }, icon(ic), text));
  });
}

async function show() {
  const name = routeName();
  const id = ++renderId;
  renderNav(name);
  const mod = await loaders[name]();
  if (id !== renderId) return;
  if (current?.cleanup) try { current.cleanup(); } catch (e) { console.error(e); }
  clear(main);
  main.scrollTop = 0;
  current = { name, mod, cleanup: null };
  current.cleanup = mod.render(main, { go, fresh: true }) || null;
  document.title = name === "today" ? "Forge" : `${name[0].toUpperCase() + name.slice(1)} · Forge`;
}

/** Redraws the current screen when data it shows changes, unless someone is typing in it. */
function redraw(tables) {
  if (!current) return;
  const deps = current.mod.tables || [];
  if (!deps.some((t) => tables.has(t))) return;
  if (current.mod.update) { current.mod.update(tables); return; }
  const active = document.activeElement;
  if (active && main.contains(active) && /INPUT|TEXTAREA/.test(active.tagName)) return;
  if (document.querySelector(".sheet, .pick")) { current.stale = true; return; }
  const top = main.scrollTop;
  if (current.cleanup) try { current.cleanup(); } catch (e) { console.error(e); }
  clear(main);
  current.cleanup = current.mod.render(main, { go }) || null;
  main.scrollTop = top;
}

document.addEventListener("forge:layer-closed", () => {
  if (!current?.stale || document.querySelector(".sheet, .pick")) return;
  current.stale = false;
  redraw(new Set(current.mod.tables || []));
});

async function boot() {
  await S.open();
  window.addEventListener("hashchange", show);
  S.onChange(redraw);
  // Signed in: bring the cloud's copy first, so today's list matches the phone's.
  await Sync.start();
  L.ensureTodayLabors();
  // A new day while the page stays open.
  let day = L.today();
  setInterval(() => {
    if (L.today() !== day) { day = L.today(); L.ensureTodayLabors(); }
  }, 60_000);
  show();
  // First visit: the welcome and Google sign-in (the phone app's onboarding, for the web)
  if (Welcome.needed()) Welcome.showWelcome();
  if ("serviceWorker" in navigator && location.protocol === "https:") {
    navigator.serviceWorker.register("sw.js").catch(() => {});
  }
}

boot();
