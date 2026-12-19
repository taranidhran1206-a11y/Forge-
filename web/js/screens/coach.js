// Coach: Hercules, through Gemini, with the day's real numbers.
import * as S from "../store.js";
import * as L from "../logic.js";
import * as G from "../gemini.js";
import * as Sync from "../sync.js";
import { fuelToday, goals as fuelGoals } from "./fuel.js";
import { h, icon, prompt, confirm, clear } from "../ui.js";

export const tables = ["coach_messages", "meals", "workouts"];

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

// Coach, terminal style (CoachFragment.kt): Hercules' lines as hercules>, yours as you>, a $ prompt to ask.
const termChip = (text, onClick, aria) => h("button.term-chip", { type: "button", onclick: onClick, "aria-label": aria || text }, text);

export function render(main) {
  const wrap = h("div.coach.term");
  main.append(wrap);
  main.style.overflow = "hidden";
  wrap.append(h("div.coach-head",
    h("span.coach-logo", h("img", { src: "web/img/coach_hercules.png", alt: "" })),
    h("div.grow", h("h1.title", "Hercules"), h("div.status", "hercules@forge · ", h("span.on", { title: "online" }, "●", h("span.wide", " online")), h("span.wide", " · reads your day"))),
    termChip("[key]", () => prompt("Coach API key", { value: G.savedKey(), placeholder: "Paste your Gemini API key", message: "Leave empty to use Forge's own key." }, (k) => G.saveKey(k)), "Coach API key"),
    termChip("[clear]", () => confirm("Clear chat", "Delete all messages? This cannot be undone.", "Clear", () => messages().forEach((m) => S.remove("coach_messages", m.id))), "Clear chat")));
  msgsEl = h("div.msgs");
  wrap.append(msgsEl);
  const field = h("input.term-input", { placeholder: "ask hercules…", "aria-label": "Message Hercules", autocomplete: "off" });
  const send = () => { const t = field.value.trim(); if (!t) return; field.value = ""; ask(t); };
  field.addEventListener("keydown", (e) => { if (e.key === "Enter") { e.preventDefault(); send(); } });
  chipsEl = h("div.chips");
  wrap.append(h("div.coach-bottom", chipsEl,
    h("label.term-row", h("span.dollar", { "aria-hidden": "true" }, "$"), field, h("button.send", { type: "button", "aria-label": "Send", onclick: send }, icon("send")))));
  update();
  const blink = setInterval(() => msgsEl?.querySelector(".cursor")?.classList.toggle("off"), 500);
  return () => { clearInterval(blink); main.style.overflow = ""; msgsEl = null; };
}

const youPrompt = () => {
  const first = (Sync.state().user?.name || "").trim().split(" ")[0].toLowerCase().replace(/[^a-z0-9]/g, "");
  return `${first || "you"}>`;
};
const dayKey = (t) => L.iso(new Date(t));
const stamp = (t) => { const d = new Date(t); return `${L.fmtShort(d).replace(",", "").toLowerCase()} ${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`; };

/** Gemini sometimes answers in Markdown; on a terminal that reads as plain text with "-" bullets. */
export function plain(text) {
  return String(text).replace(/\*\*|__/g, "").split("\n").map((line) => {
    const t = line.trimStart();
    if (t.startsWith("* ")) return line.slice(0, line.length - t.length) + "- " + t.slice(2);
    if (t.startsWith("#")) return t.replace(/^#+\s*/, "");
    return line;
  }).join("\n").trim();
}

export function update() {
  if (!msgsEl) return;
  const list = messages();
  const inner = h("div.session");
  if (!list.length && !typing) {
    inner.append(h("div.coach-empty",
      h("img", { src: "web/img/coach_hercules.png", alt: "" }),
      ...["Ready when you are.", "I can see your labors, focus, training and food.", "Ask me anything, or pick a prompt below."]
        .map((t) => h("div.line", h("span.him", "hercules> "), t))));
  }
  list.forEach((m, i) => {
    if (i === 0 || dayKey(list[i - 1].timestamp) !== dayKey(m.timestamp)) inner.append(h("div.divider", `── session ${stamp(m.timestamp)} ──`));
    inner.append(m.isUser
      ? h("div.msg.me", h("div.who", youPrompt()), h("div.text", m.text))
      : h("div.msg.him", h("div.who", "hercules>"), h("div.text", plain(m.text))));
  });
  if (typing) inner.append(h("div.typing", "hercules is typing", h("span.cursor", "_")));
  clear(msgsEl).append(inner);
  msgsEl.scrollTop = msgsEl.scrollHeight;
  clear(chipsEl).append(...suggestions().map((t) => termChip(`[${t.toLowerCase()}]`, () => ask(t), t)));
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
- Food today: ${foodLine()}
- Training: ${gymLine()}
- Current time: ${now.getHours()}:${String(now.getMinutes()).padStart(2, "0")}`;
}

function foodLine() {
  try {
    const f = fuelToday();
    if (!f.goal) return "no calorie goal set";
    const protein = S.where("meals", (m) => m.date === L.today()).reduce((t, m) => t + (m.protein || 0), 0);
    return `${Math.round(f.eaten)} of ${f.goal} kcal eaten, ${Math.max(0, Math.round(fuelGoals().protein - protein))} g protein still to eat`;
  } catch { return "unknown"; }
}
function gymLine() {
  const active = S.first("workouts", (w) => w.endedAt == null);
  if (active) return `a workout (${active.name}) is in progress`;
  const last = S.where("workouts", (w) => w.endedAt != null).sort((a, b) => b.startedAt - a.startedAt)[0];
  return last ? `last workout: ${last.name} on ${last.date}` : "no workouts logged yet";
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
