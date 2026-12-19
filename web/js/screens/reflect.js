// Reflect: a daily reflection. Today's prompt, one entry a day for 15 XP, and Hercules' insight on it.
// The phone app reminds you at a time you choose (ReflectReminder.kt).
import * as S from "../store.js";
import * as L from "../logic.js";
import * as G from "../gemini.js";
import { h, label, card, primary, toast } from "../ui.js";

export const tables = ["reflections"];

const PROMPTS = [
  "What battle did you win today?", "Where did you waste ammo?", "What's your mission tomorrow?", "What fear did you face?",
  "What would your future self thank you for?", "What pattern are you stuck in?", "What distraction did you eliminate?",
  "Who did you help level up today?", "What skill did you sharpen?", "Where did you show discipline?", "What system broke down today?",
  "What did you learn the hard way?", "What's the one thing you must do tomorrow?", "Rate your focus today. Why?", "What's holding you back right now?",
];
export const todayPrompt = () => PROMPTS[L.dayOfYear() % PROMPTS.length];
let draft = "";

export function render(main) {
  const page = h("div.page");
  main.append(page);
  const d = L.today();
  const prompt = todayPrompt();
  const mine = S.first("reflections", (r) => r.date === d);
  page.append(label("Reflect"), h("h1.title", "Daily reflection"));
  page.append(h("div.sub", { style: { margin: "-6px 0 12px" } }, "Forge on your phone reminds you every day at the time you set in Reflect there."));
  page.append(h("div.card", label("Today's prompt"), h("div.row-text", prompt)));

  const field = h("textarea.input", { placeholder: "Write a few honest lines", rows: 4, "aria-label": "Your reflection", oninput: () => (draft = field.value) });
  field.value = mine ? mine.text : draft;
  field.disabled = !!mine;
  page.append(field);
  page.append(primary(mine ? "Saved" : "Save reflection", () => save(field.value), { disabled: !!mine }));
  if (mine) page.append(h("div.ok-line", "Reflection logged for today"));

  page.append(label("Past entries"));
  S.all("reflections").sort((a, b) => b.timestamp - a.timestamp).forEach((r) => {
    page.append(card({ class: "entry" },
      label(L.fmtShort(L.parseIso(r.date))),
      r.promptUsed ? h("div.p", r.promptUsed) : null,
      h("div.body", r.text),
      r.aiResponse ? h("div.insight", r.aiResponse) : null));
  });
}

async function save(text) {
  const t = text.trim();
  if (!t) return;
  const d = L.today();
  if (S.first("reflections", (r) => r.date === d)) return;
  const prompt = todayPrompt();
  const row = S.insert("reflections", { text: t, aiResponse: null, promptUsed: prompt, date: d, timestamp: Date.now() });
  draft = "";
  L.addXp(15, "reflection", "Daily reflection");
  L.patchStats(d, { reflectionDone: 1 });
  toast("+15 XP · Reflection logged", { xp: true });
  try {
    const insight = await G.generate(
      "You are the coach in the Forge discipline app. Reply to the user's evening reflection with one honest observation and one concrete step for tomorrow. Two or three sentences, no preamble.",
      [{ fromUser: true, text: `Prompt: ${prompt}\nMy reflection: ${t}` }], 1200);
    S.update("reflections", row.id, { aiResponse: insight });
  } catch { /* the reflection is saved either way */ }
}
