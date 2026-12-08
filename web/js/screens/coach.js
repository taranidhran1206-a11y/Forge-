// Coach: Hercules, through Gemini, with the day's real numbers.
import * as S from "../store.js";
import * as L from "../logic.js";
import * as G from "../gemini.js";
import { h, icon, sub, chip, prompt, confirm, clear } from "../ui.js";

export const tables = ["coach_messages"];

const SYSTEM = "You are Hercules, the performance coach inside the Forge discipline app. Be direct, short and practical. Use the user's real numbers from the context when they help. Keep replies under four sentences unless asked for more. Push the user, but never insult them.";
let typing = false;

function suggestions() {
  const hr = new Date().getHours();
  if (hr >= 5 && hr <= 11) return ["Plan my day", "Show my tasks", "Motivate me", "Morning routine"];
  if (hr >= 12 && hr <= 16) return ["How am I doing?", "Focus tips", "Energy boost", "Midday check"];
  if (hr >= 17 && hr <= 21) return ["Day review", "Tomorrow prep", "Wind down", "Reflect"];
  return ["Can't sleep", "Late night grind", "Tomorrow's plan", "Quick motivation"];
}

const messages = () => S.all("coach_messages").sort((a, b) => a.timestamp - b.timestamp);

let msgsEl = null;
let chipsEl = null;

export function render(main) {
  const wrap = h("div.coach");
  main.append(wrap);
  main.style.overflow = "hidden";
  wrap.append(h("div.coach-head",
    h("img", { src: "web/img/coach_hercules.png", alt: "" }),
    h("h1.title", "Coach"),
    chip("API key", false, () => prompt("Coach API key", { value: G.savedKey(), placeholder: "Paste your Gemini API key", message: "Leave empty to use the built-in key." }, (k) => G.saveKey(k))),
    chip("Clear", false, () => confirm("Clear chat", "Delete all messages? This cannot be undone.", "Clear", () => messages().forEach((m) => S.remove("coach_messages", m.id))))));
  msgsEl = h("div.msgs");
  wrap.append(msgsEl);
  const field = h("input.input", { placeholder: "Ask hercules...", "aria-label": "Message Hercules", autocomplete: "off" });
  const send = () => { const t = field.value.trim(); if (!t) return; field.value = ""; ask(t); };
  field.addEventListener("keydown", (e) => { if (e.key === "Enter") { e.preventDefault(); send(); } });
  chipsEl = h("div.chips");
  wrap.append(h("div.coach-bottom", chipsEl,
    h("div.send-row", field, h("button.send", { type: "button", "aria-label": "Send", onclick: send }, icon("send")))));
  update();
  return () => { main.style.overflow = ""; msgsEl = null; };
}

export function update() {
  if (!msgsEl) return;
  const list = messages();
  const inner = h("div", { style: { maxWidth: "640px", margin: "0 auto", padding: "8px var(--page-pad) 12px", minHeight: "100%" } });
  if (!list.length && !typing) {
    inner.append(h("div.coach-empty",
      h("img", { src: "web/img/coach_hercules.png", alt: "" }),
      h("div.name", "Hercules"),
      sub("Your performance coach."), sub("Tap a prompt below or ask anything.")));
  }
  list.forEach((m) => inner.append(m.isUser
    ? h("div.bubble.me", m.text)
    : h("div.bubble.him", h("div.label", "Hercules"), m.text)));
  if (typing) inner.append(h("div.bubble.him.typing", h("div.label", "Hercules"), "Thinking…"));
  clear(msgsEl).append(inner);
  msgsEl.scrollTop = msgsEl.scrollHeight;
  clear(chipsEl).append(...suggestions().map((t) => chip(t, false, () => ask(t))));
}

function context() {
  const d = L.today();
  const labors = L.laborsOn(d);
  const xp = L.totalXp();
  const stats = L.statsOn(d);
  const open = labors.filter((l) => !l.done).map((l) => l.name).join(", ") || "none";
  const now = new Date();
  return `User context:
- Rank: ${L.rankOf(xp).title} (${xp} XP)
- Streak: ${L.streak()} days
- Today's labors: ${labors.filter((l) => l.done).length}/${labors.length} complete
- Labors still open: ${open}
- Focus time today: ${L.focusMinutesOn(d)} minutes
- Reflection done: ${!!stats?.reflectionDone || S.all("reflections").some((r) => r.date === d)}
- Current time: ${now.getHours()}:${String(now.getMinutes()).padStart(2, "0")}`;
}

async function ask(text) {
  const history = messages();
  S.insert("coach_messages", { text, isUser: 1, timestamp: Date.now() });
  typing = true;
  update();
  let reply;
  try {
    const turns = [...history.slice(-10).map((m) => ({ fromUser: !!m.isUser, text: m.text })), { fromUser: true, text }];
    while (turns.length && !turns[0].fromUser) turns.shift();
    reply = await G.generate(SYSTEM + "\n\n" + context(), turns);
  } catch (e) {
    reply = `Coach is offline (${e.message || "unknown error"}). Until it is back: ` + fallback(text);
  }
  typing = false;
  S.insert("coach_messages", { text: reply, isUser: 0, timestamp: Date.now() });
}

function fallback(input) {
  const lower = input.toLowerCase();
  const map = [
    ["motivat", "You didn't come this far to only come this far. Execute the next task. Now."],
    ["focus", "Lock in. Phone down. Timer on. One task, one mission. 25 minutes of war."],
    ["tired", "Fatigue is the mind's first line of defense against greatness. Push through or recharge smart — no middle ground."],
    ["plan", "Open your battle plan. List 3 targets. Assign XP values. Execute in order of impact."],
    ["help", "I'm your tactical AI. Ask me to plan your day, review your progress, or push you harder."],
    ["review", "Check your progress tab. Numbers don't lie, soldier. Where are the gaps?"],
    ["sleep", "Rest is a weapon. Use it strategically. Set your alarm, prepare tomorrow's plan, then shut down."],
    ["streak", "Every day you show up, the compound interest of discipline grows. Don't break the chain."],
    ["task", "Break it down. What's the smallest next action? Do that first. Then the next. Momentum is everything."],
    ["morning", "Rise. Hydrate. Review your labors. Start the timer. First task within 10 minutes of waking."],
  ];
  for (const [k, r] of map) if (lower.includes(k)) return r;
  const any = ["Copy that, soldier. Let's break this down and attack it systematically.", "Every rep counts. Every task matters. Stay locked in.",
    "The grind doesn't care about your feelings. But I do — now let's channel that into action.", "You're here, asking questions. That's already more than most. Now execute.",
    "Your future self is watching. Make them proud."];
  return any[Math.floor(Math.random() * any.length)];
}
