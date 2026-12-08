// Plan: the battle plan log for today, with a few commands (PlanViewModel.kt).
import * as S from "../store.js";
import * as L from "../logic.js";
import { h, label, sub, card, icon } from "../ui.js";

export const tables = ["plan_entries"];

const RULES = `[FORGE WEEKLY PROTOCOL]
================================
1. Complete all daily labors
2. Maintain streak - no zero days
3. Minimum 2hr deep work daily
4. Reflect every evening
5. Track all time categories
6. Push rank progression
7. Shield wall: no excuses
================================
STATUS: ACTIVE`;
const REPLIES = ["Roger that. Mission logged. Execute with precision.", "Target acquired. Stay locked in, soldier.", "Acknowledged. The battlefield favors the prepared.",
  "Command received. No retreat, no surrender.", "Intel registered. Time to move, warrior.", "Objective set. Failure is not in the protocol.",
  "Copy that. Your future self will thank you.", "Directive logged. Now go earn those XP.", "Battle plan updated. The grind never stops.", "Mission parameters set. Execute or be executed."];

function answer(input) {
  const lower = input.toLowerCase();
  const d = L.today();
  if (lower === "status") {
    const labors = L.laborsOn(d);
    const stats = L.statsOn(d);
    return `[FORGE STATUS REPORT]\nDate: ${d}\nLabors: ${labors.filter((l) => l.done).length}/${labors.length}\nFocus: ${L.focusMinutesOn(d)} min\nStreak: ${L.streak()} days\nReflection: ${stats?.reflectionDone ? "DONE" : "PENDING"}\nStatus: ${labors.some((l) => l.done) ? "ENGAGED" : "STANDBY"}`;
  }
  if (lower === "rules") return RULES;
  if (lower.startsWith("add ")) {
    const task = input.slice(4).trim();
    return task ? `Task added to battle plan: "${task}"\nExecute with intent. No half measures.` : "Error: Empty task. Specify your mission objective.";
  }
  if (lower === "clear") return "Battle plan entries cleared for today.\nFresh slate. New ops. Let's move.";
  if (lower === "help") return "[FORGE TERMINAL COMMANDS]\nstatus  - View today's battle report\nrules   - Display weekly protocol\nadd <t> - Add task to battle plan\nclear   - Clear today's entries\nhelp    - Show this command list\n\nOr type anything to log a directive.";
  return REPLIES[Math.floor(Math.random() * REPLIES.length)];
}

export function render(main, { go }) {
  const page = h("div.page");
  main.append(page);
  page.append(h("div.head", h("div.grow", label("Plan"), h("h1.title", "Battle plan")), h("button.close", { type: "button", onclick: () => go("today") }, "Back")));
  page.append(card(label("Weekly rules"), h("pre.mono", { style: { margin: 0, whiteSpace: "pre-wrap", color: "#C4C4C4" } }, RULES)));
  const entries = S.where("plan_entries", (e) => e.date === L.today()).sort((a, b) => a.timestamp - b.timestamp);
  if (!entries.length) page.append(sub("Type a directive, or a command: status, rules, add <task>, help."));
  entries.forEach((e) => page.append(card(h("div.mono", { style: { color: "#FF8A80" } }, "> " + e.input), h("pre.mono", { style: { margin: "8px 0 0", whiteSpace: "pre-wrap" } }, e.output))));
  const field = h("input.input", { placeholder: "Add a rule or type a command", "aria-label": "Command", autocomplete: "off" });
  const send = () => {
    const t = field.value.trim();
    if (!t) return;
    field.value = "";
    S.insert("plan_entries", { input: t, output: answer(t), timestamp: Date.now(), date: L.today() });
  };
  field.addEventListener("keydown", (e) => { if (e.key === "Enter") { e.preventDefault(); send(); } });
  page.append(h("div.send-row", { style: { marginTop: "6px" } }, field, h("button.send", { type: "button", "aria-label": "Send", onclick: send }, icon("send"))));
}
