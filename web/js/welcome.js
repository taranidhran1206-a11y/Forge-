// First visit: what Forge is and signing in with Google, so this browser shares the phone's and tablet's data.
// The same steps as the phone app's onboarding; skippable, and sign-in stays one tap away on Today.
import * as S from "./store.js";
import * as Sync from "./sync.js";
import { h, label, sub, card, primary, quiet, sheet, toast } from "./ui.js";

const FEATURES = [
  ["Today's plan", "Your labors for the day, XP for each one and a streak to keep."],
  ["Focus and screen time", "Deep work blocks, and your phone and tablet's screen time side by side."],
  ["Gym log and Fuel", "Workouts, muscle recovery, and meals from a photo."],
  ["Hercules", "A coach who reads your day and tells you straight."],
];

export function needed() {
  if (S.prefs.get("onboarded", false)) return false;
  // Signed in before onboarding existed: nothing to show
  if (S.prefs.get("sync_on", false)) { S.prefs.set("onboarded", true); return false; }
  return true;
}

export function showWelcome() {
  const done = () => S.prefs.set("onboarded", true);
  const s = sheet("Welcome", "Forge", { onClose: done });
  s.el.classList.add("welcome");
  const page = s.page;
  page.append(h("div.welcome-hero",
    h("img", { src: "web/img/forge_axe.png", alt: "" }),
    h("div.body", "Plan the day, protect your focus, train and eat right, with Hercules keeping you honest.")));
  page.append(h("div.welcome-features", ...FEATURES.map(([t, line]) => h("div.wf", h("div.row-text", t), sub(line)))));
  const box = card();
  page.append(box);
  const draw = () => {
    const st = Sync.state();
    box.replaceChildren(label("Your Forge on every device"));
    if (st.user) {
      box.append(h("div.row-text", `Signed in as ${st.user.name || st.user.email}`),
        sub(st.busy ? "Bringing in your data…" : "Synced with your phone and tablet."),
        h("div", { style: { height: "12px" } }),
        primary("Start using Forge", () => s.close()));
      return;
    }
    box.append(sub("Sign in with the same Google account as Forge on your phone. Your plan, focus, screen time, workouts and meals stay the same everywhere."),
      h("div", { style: { height: "12px" } }));
    if (st.error) box.append(sub(st.error, "#FFB300"), h("div", { style: { height: "10px" } }));
    box.append(primary(st.wanted && !st.ready ? "Connecting…" : "Sign in with Google", () => Sync.signIn()),
      quiet("Not now", () => { s.close(); toast("You can sign in any time from the account button on Today"); }));
  };
  Sync.preload();
  const stop = Sync.watch(draw);
  const close = s.close;
  s.close = () => { stop(); close(); };
  draw();
}
