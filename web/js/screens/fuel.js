// Fuel: snap, describe or scan what you eat; calories and macros against your goal (Fuel.kt, FuelFragment.kt).
import * as S from "../store.js";
import * as L from "../logic.js";
import * as G from "../gemini.js";
import { h, label, sub, card, primary, secondary, accent, quiet, chip, chips, input, dialog, prompt, waiting, toast, ring, bar, twoColumn, sheet, num, fmtInt, C } from "../ui.js";

export const tables = ["meals", "kv"];

// ── goals, kept like the phone's fuel_* prefs and synced as one setting ──

function goalPrefs() {
  try { return JSON.parse(S.kvStore.get("fuel_goals") || "{}"); } catch { return {}; }
}
function pref(o, k, d) {
  const e = o[k];
  if (!e) return d;
  if (e.t === "Boolean") return e.v === "true";
  const n = Number(e.v);
  return Number.isFinite(n) ? n : d;
}
export const hasProfile = () => "fuel_kcal" in goalPrefs();
export function profile() {
  const o = goalPrefs();
  return { male: pref(o, "fuel_male", true), age: pref(o, "fuel_age", 20), height: pref(o, "fuel_height", 170), weight: pref(o, "fuel_weight", 65), activity: pref(o, "fuel_activity", 2), aim: pref(o, "fuel_aim", 1) };
}
export function goals() {
  const o = goalPrefs();
  const auto = suggest(profile());
  return { kcal: pref(o, "fuel_kcal", auto.kcal), protein: pref(o, "fuel_protein", auto.protein), carbs: pref(o, "fuel_carbs", auto.carbs), fat: pref(o, "fuel_fat", auto.fat) };
}
function saveProfile(p, g) {
  const o = goalPrefs();
  const float = (x) => (Number.isInteger(x) ? x.toFixed(1) : String(x));
  Object.assign(o, {
    fuel_male: { t: "Boolean", v: String(!!p.male) }, fuel_age: { t: "Integer", v: String(p.age) }, fuel_height: { t: "Integer", v: String(p.height) },
    fuel_weight: { t: "Float", v: float(p.weight) }, fuel_activity: { t: "Integer", v: String(p.activity) }, fuel_aim: { t: "Integer", v: String(p.aim) },
    fuel_kcal: { t: "Integer", v: String(g.kcal) }, fuel_protein: { t: "Integer", v: String(g.protein) },
    fuel_carbs: { t: "Integer", v: String(g.carbs) }, fuel_fat: { t: "Integer", v: String(g.fat) },
  });
  S.kvStore.set("fuel_goals", JSON.stringify(o));
}
/** Mifflin-St Jeor maintenance × activity, then a modest surplus or deficit. */
export function suggest(p) {
  const bmr = 10 * p.weight + 6.25 * p.height - 5 * p.age + (p.male ? 5 : -161);
  const maintenance = bmr * [1.2, 1.375, 1.55, 1.725][Math.max(0, Math.min(3, p.activity))];
  const floor = p.male ? 1500 : 1200;
  const kcal = p.aim === -1 ? Math.max(floor, maintenance - 400) : p.aim === 1 ? maintenance + 300 : maintenance;
  const protein = Math.max(50, Math.min(220, 1.8 * p.weight));
  const fat = (kcal * 0.25) / 9;
  const carbs = Math.max(0, (kcal - protein * 4 - fat * 9) / 4);
  return { kcal: Math.round(kcal / 10) * 10, protein: Math.round(protein), carbs: Math.round(carbs), fat: Math.round(fat) };
}

export function mealFor(time = Date.now()) {
  const hr = new Date(time).getHours();
  if (hr >= 4 && hr <= 10) return "breakfast";
  if (hr >= 11 && hr <= 15) return "lunch";
  if (hr >= 18 && hr <= 22) return "dinner";
  return "snack";
}
const MEALS = ["breakfast", "lunch", "dinner", "snack"];
const mealName = (m) => ({ breakfast: "Breakfast", lunch: "Lunch", dinner: "Dinner" })[m] || "Snacks";
const mealsOn = (date) => S.where("meals", (m) => m.date === date).sort((a, b) => a.time - b.time);

/** Today's eaten calories against the goal, for the Today tile's bar. */
export function fuelToday() {
  const eaten = mealsOn(L.today()).reduce((s, m) => s + m.kcal, 0);
  return { eaten, goal: hasProfile() ? goals().kcal : 0 };
}

/** The Today card line. */
export function fuelLine() {
  if (!hasProfile()) return "Snap a meal to log calories";
  const g = goals();
  const m = mealsOn(L.today());
  const left = g.kcal - m.reduce((s, x) => s + x.kcal, 0);
  const p = Math.max(0, g.protein - Math.round(m.reduce((s, x) => s + x.protein, 0)));
  return left >= 0 ? `${fmtInt(left)} kcal left · ${p}g protein to go` : `${fmtInt(-left)} kcal over · ${p}g protein to go`;
}

// ── estimates ──

const r1 = (v) => Math.round(v * 10) / 10;
const nz = (v) => (Number.isFinite(+v) && +v > 0 ? +v : 0);
const plain = (w) => { const r = Math.round(w * 10) / 10; return Number.isInteger(r) ? String(r) : String(r); };
// ref says where an item's numbers come from ("USDA · Bread, paratha" or "Open Food Facts"); empty for an estimate.
// lookup is the USDA search Gemini suggested; it isn't saved.
const itemOf = (o) => ({ name: o.name || "Food", grams: nz(o.grams), kcal: nz(o.kcal), protein: nz(o.protein), carbs: nz(o.carbs), fat: nz(o.fat), fiber: nz(o.fiber),
  ref: String(o.ref || "").trim(), lookup: String(o.usda || "").trim() });
const scaled = (i, f) => ({ ...i, grams: i.grams * f, kcal: i.kcal * f, protein: i.protein * f, carbs: i.carbs * f, fat: i.fat * f, fiber: i.fiber * f });
const sum = (items, k) => items.reduce((s, i) => s + (i[k] || 0), 0);
const itemsJson = (items) => JSON.stringify(items.map((i) => ({ name: i.name, grams: r1(i.grams), kcal: r1(i.kcal), protein: r1(i.protein), carbs: r1(i.carbs), fat: r1(i.fat), fiber: r1(i.fiber), ...(i.ref ? { ref: i.ref } : {}) })));

const SYSTEM = `You estimate nutrition for a calorie tracker used by a young man in Malaysia who lifts weights.
Identify each food and drink, estimate the portion in grams from what you can see or what is described
(plate size, cutlery, packaging), then give calories, protein, carbs, fat and fiber for each item using
standard nutrition data. Know Malaysian and Asian dishes well (nasi lemak, roti canai, mee goreng, chicken rice,
teh tarik, kopi, mamak food, kuih) as well as western food. Count cooking oil, sauces, sambal and sugar in drinks.
Answer ONLY with JSON:
{"name": short meal name, "items": [{"name": "...", "grams": number, "kcal": number, "protein": number,
  "carbs": number, "fat": number, "fiber": number, "usda": "..."}], "health_score": 1-10 (10 = great for a lifter's goals),
 "note": one short sentence on what's good or what to watch, "confidence": "high"|"medium"|"low"}
"grams" is the edible weight of that item as eaten. "usda" is a few plain English words to find that item in
the USDA FoodData Central database, naming the closest generic food as it is cooked (for example "paratha" for
roti canai, "rice white cooked" for plain rice, "rice cooked in coconut milk" for nasi lemak rice, "tea with milk
and sugar" for teh tarik, "chicken drumstick fried"). Split mixed plates into their parts so each part can be found.
If there is no food at all, answer {"name": "", "items": [], "note": "No food found", "confidence": "low"}.`;

function parse(reply, source) {
  const o = JSON.parse(G.jsonOf(reply));
  return {
    name: String(o.name || "").trim(), items: (o.items || []).map(itemOf), healthScore: Math.max(0, Math.min(10, Math.round(+o.health_score || 0))),
    note: String(o.note || "").trim(), confidence: String(o.confidence || ""), source, meal: mealFor(),
  };
}
async function fromPhoto(img) {
  return ground(parse(await G.ask(SYSTEM, [img, "What's in this meal?"], { json: true, temperature: 0.2, maxTokens: 4096, fast: true }), "photo"));
}
async function fromText(text) {
  return ground(parse(await G.ask(SYSTEM, [`I ate: ${text}`], { json: true, temperature: 0.2, maxTokens: 4096, fast: true }), "text"));
}
async function fix(before, correction, img) {
  const prev = JSON.stringify({ name: before.name, items: JSON.parse(itemsJson(before.items)) });
  const parts = [...(img ? [img] : []), `Your earlier estimate was: ${prev}\nCorrection from me: ${correction}\nGive the corrected estimate for the whole meal.`];
  const out = await ground(parse(await G.ask(SYSTEM, parts, { json: true, temperature: 0.2, maxTokens: 4096, fast: true }), before.source));
  out.meal = before.meal;
  return out;
}

// ── nutrition database (USDA FoodData Central, through /api/food; see Fuel.kt) ──

/** A match counts only when its calories per 100 g are within reach of Gemini's own (Fuel.believable). */
export function believable(item, hit) {
  if (item.grams <= 0) return false;
  if (hit.kcal <= 0) return item.kcal <= 5;
  if (item.kcal <= 0) return false;
  const ratio = hit.kcal / (item.kcal / item.grams * 100);
  return ratio >= 0.6 && ratio <= 1.67;
}

async function usda(q) {
  const cache = S.prefs.get("fuel_usda", {}) || {};
  if (q in cache) return cache[q];
  // Lookups run side by side and give up after a few seconds, so a slow site can't hold up a meal
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), 6000);
  let res;
  try { res = await fetch(`/api/food?q=${encodeURIComponent(q)}`, { signal: ctrl.signal }); } finally { clearTimeout(timer); }
  if (!res.ok) throw new Error(`lookup answered ${res.status}`);
  const match = (await res.json()).match || null;
  const next = Object.keys(cache).length > 400 ? {} : cache;
  next[q] = match;
  S.prefs.set("fuel_usda", next);
  return match;
}

/** Each item's calories and macros from USDA where it has the food; Gemini's estimate where it doesn't. Never throws. */
async function ground(est) {
  await Promise.all(est.items.map(async (item) => {
    const q = (item.lookup || "").trim().toLowerCase();
    if (q.length < 2 || item.grams <= 0) return;
    let hit = null;
    try { hit = await usda(q); } catch { return; }
    if (!hit || !(hit.kcal >= 0) || !believable(item, hit)) return;
    const f = item.grams / 100;
    Object.assign(item, { kcal: hit.kcal * f, protein: (hit.protein || 0) * f, carbs: (hit.carbs || 0) * f, fat: (hit.fat || 0) * f, fiber: (hit.fiber || 0) * f });
    const d = String(hit.description || "");
    item.ref = "USDA · " + (d.length <= 60 ? d : d.slice(0, 57).replace(/[,\s]+$/, "") + "…");
  }));
  return est;
}
async function lookup(barcode) {
  const res = await fetch(`https://world.openfoodfacts.org/api/v2/product/${barcode.replace(/\D/g, "")}.json?fields=product_name,brands,nutriments,serving_quantity,serving_size`);
  if (!res.ok) return null;
  const o = await res.json();
  if (o.status !== 1) return null;
  const p = o.product, n = p.nutriments || {};
  const g = (k) => nz(n[k]);
  let kcal = g("energy-kcal_100g");
  if (!kcal && g("energy_100g")) kcal = g("energy_100g") / 4.184;
  const brand = (p.brands || "").split(",")[0].trim();
  const name = [brand, p.product_name || ""].filter(Boolean).join(" ") || `Product ${barcode}`;
  return { name, per100: { name, grams: 100, kcal, protein: g("proteins_100g"), carbs: g("carbohydrates_100g"), fat: g("fat_100g"), fiber: g("fiber_100g"), ref: "Open Food Facts" }, serving: nz(p.serving_quantity) || null };
}

// ── the page ──

let day = L.today();
let askedGoal = false;

export function render(main, { go, fresh }) {
  if (fresh) askedGoal = false;
  const page = h("div.page");
  main.append(page);
  if (day > L.today()) day = L.today();
  const title = L.prettyDate(day);
  page.append(h("div.head", h("div.grow", label("Fuel")), h("button.close", { type: "button", onclick: () => go("today") }, "Back")));
  page.append(h("div.day-nav",
    h("button", { type: "button", "aria-label": "Day before", onclick: () => { day = L.addDays(day, -1); rerender(main, go); } }, "‹"),
    h("h1.title", title),
    h("button", { type: "button", "aria-label": "Day after", disabled: day >= L.today(), style: { opacity: day >= L.today() ? 0.3 : 1 }, onclick: () => { if (day < L.today()) { day = L.addDays(day, 1); rerender(main, go); } } }, "›")));

  const meals = mealsOn(day);
  const g = goals();
  const kcal = meals.reduce((s, m) => s + m.kcal, 0);
  const left = g.kcal - kcal;
  const macro = (name, have, goal, color) => h("div.macro",
    h("div.hrow", label(name), h("span.mono", `${Math.round(have)} / ${goal} g`)), bar(have / Math.max(1, goal), color));
  page.append(card({ class: "fuel-top" },
    ring({ fraction: kcal / Math.max(1, g.kcal), big: fmtInt(Math.abs(left)), small: left >= 0 ? "kcal left" : "kcal over", color: left >= 0 ? C.RED : C.AMBER }),
    h("div.grow", macro("Protein", sum(meals, "protein"), g.protein, C.RED_TEXT), macro("Carbs", sum(meals, "carbs"), g.carbs, C.AMBER), macro("Fat", sum(meals, "fat"), g.fat, C.BLUE))));
  page.append(h("button.sub", { type: "button", style: { textAlign: "left", paddingBottom: "14px", display: "block" }, onclick: () => goalSheet(false) },
    `Goal ${fmtInt(g.kcal)} kcal · ${g.protein} g protein · ${kcal} eaten. Tap to change`));

  const camera = h("input", { type: "file", accept: "image/*", capture: "environment", hidden: true, onchange: (e) => photoChosen(e.target) });
  const gallery = h("input", { type: "file", accept: "image/*", hidden: true, onchange: (e) => photoChosen(e.target) });
  page.append(camera, gallery);
  page.append(h("div.btns", { style: { marginBottom: "6px" } }, primary("Snap", () => camera.click()), secondary("Describe", describe), secondary("Scan", scan)));
  page.append(h("div.btns", { style: { marginBottom: "14px" } }, quiet("From gallery", () => gallery.click()), quiet("Eat again", eatAgain), quiet("Quick add", quickAdd)));

  MEALS.forEach((type) => {
    const list = meals.filter((m) => m.meal === type);
    if (!list.length) return;
    page.append(h("div.hrow", { style: { marginBottom: "8px" } }, h("div.grow", label(mealName(type), { margin: 0 })), h("span.mono", { style: { color: C.FG2 } }, `${list.reduce((s, m) => s + m.kcal, 0)} kcal`)));
    list.forEach((m) => page.append(mealCard(m)));
    page.append(h("div", { style: { height: "8px" } }));
  });
  if (!meals.length) {
    page.append(card(h("div.row-text", `Nothing logged ${day === L.today() ? "yet today" : "this day"}`), sub("Snap your plate, describe it in words, or scan a barcode.")));
  }

  page.append(label("Last 7 days"));
  const weekAgo = L.addDays(L.today(), -6);
  const byDay = new Map();
  S.where("meals", (m) => m.date >= weekAgo).forEach((m) => {
    const t = byDay.get(m.date) || { kcal: 0, protein: 0 };
    t.kcal += m.kcal; t.protein += m.protein; byDay.set(m.date, t);
  });
  const days = [...byDay.values()];
  if (!days.length) page.append(card(sub("Your averages show up after a day or two of logging.")));
  else {
    const avgK = Math.round(days.reduce((s, d) => s + d.kcal, 0) / days.length);
    const avgP = Math.round(days.reduce((s, d) => s + d.protein, 0) / days.length);
    page.append(card(
      twoColumn("Average calories", `${fmtInt(avgK)} kcal`), twoColumn("Average protein", `${avgP} g`),
      twoColumn("Days within 10% of goal", `${days.filter((d) => Math.abs(d.kcal - g.kcal) <= g.kcal * 0.1).length} of ${days.length}`),
      twoColumn("Days protein hit", `${days.filter((d) => d.protein >= g.protein * 0.9).length} of ${days.length}`)));
  }
  page.append(sub("Estimates from Gemini and Open Food Facts. Check portions with Fix if something looks off.", C.FG3));
  // Asks for a goal once per visit, like the phone does when Fuel first opens.
  if (!hasProfile() && !askedGoal) { askedGoal = true; setTimeout(() => goalSheet(true), 50); }
}

function rerender(main, go) { main.replaceChildren(); render(main, { go }); }

function mealCard(m) {
  const img = h("img.thumb", { alt: "", hidden: true });
  S.getFile("meal_" + m.id).then((b) => { if (b) { img.src = URL.createObjectURL(b); img.hidden = false; } });
  return h("button.card.hrow.tap", { type: "button", style: { width: "100%", textAlign: "left", marginBottom: "8px" }, onclick: () => resultSheet(estimateOf(m), m) },
    img,
    h("div.grow", h("div.row-text", m.name), h("div.sub", `P ${Math.round(m.protein)} · C ${Math.round(m.carbs)} · F ${Math.round(m.fat)}` + (m.healthScore > 0 ? ` · ${m.healthScore}/10` : ""))),
    h("span.mono", { style: { color: C.FG, fontWeight: 700 } }, String(m.kcal)));
}

function estimateOf(m) {
  let items = [];
  try { items = JSON.parse(m.items || "[]").map(itemOf); } catch { items = []; }
  if (!items.length) items = [{ name: m.name, grams: 0, kcal: m.kcal, protein: m.protein, carbs: m.carbs, fat: m.fat, fiber: m.fiber }];
  return { name: m.name, items, healthScore: m.healthScore, note: m.note, confidence: "", source: m.source, meal: m.meal };
}

async function photoChosen(inputEl) {
  const file = inputEl.files?.[0];
  inputEl.value = "";
  if (!file) return;
  const wait = waiting("Looking at your meal…");
  try {
    const img = await G.jpegOf(file, 1024);
    const est = await fromPhoto(img);
    wait.close();
    if (!est.items.length) { toast(est.note || "No food found in that photo", { long: true }); return; }
    est.photo = img;
    resultSheet(est, null);
  } catch (e) {
    wait.close();
    toast(`Couldn't analyse it: ${e.message}`, { long: true });
  }
}

function describe() {
  prompt("What did you eat?", { placeholder: "e.g. nasi lemak with fried chicken and teh tarik", multi: true, ok: "Estimate" }, async (text) => {
    if (!text) return;
    const wait = waiting("Working out the numbers…");
    try {
      const est = await fromText(text);
      wait.close();
      if (!est.items.length) { toast("Couldn't tell what that was. Try more detail.", { long: true }); return; }
      resultSheet(est, null);
    } catch (e) { wait.close(); toast(`Couldn't estimate it: ${e.message}`, { long: true }); }
  });
}

async function scan() {
  if ("BarcodeDetector" in window && navigator.mediaDevices?.getUserMedia) {
    const code = await scanWithCamera();
    if (code === undefined) return; // closed
    if (code) { lookupAndAsk(code); return; }
  }
  prompt("Barcode", { placeholder: "Type the number under the barcode", mode: "numeric", ok: "Look up", message: "This browser can't read barcodes with the camera, so type the number instead." }, (c) => { if (c) lookupAndAsk(c); });
}

/** Camera barcode reading where the browser offers it (Chrome on Android). Resolves the code, null, or undefined if closed. */
function scanWithCamera() {
  return new Promise(async (resolve) => {
    let stream;
    try { stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: "environment" } }); } catch { resolve(null); return; }
    const video = h("video", { playsInline: true, muted: true, style: { width: "100%", borderRadius: "16px", background: "#000" } });
    video.srcObject = stream;
    await video.play().catch(() => {});
    const detector = new window.BarcodeDetector({ formats: ["ean_13", "ean_8", "upc_a", "upc_e", "code_128"] });
    let done = false;
    const finish = (v) => { if (done) return; done = true; stream.getTracks().forEach((t) => t.stop()); d.close(); resolve(v); };
    const d = dialog({ title: "Scan a barcode", content: h("div", video, sub("Hold the barcode inside the picture.")), buttons: [{ text: "Type it instead", fn: () => finish(null) }], cancel: "Close", dismissable: false });
    d.box.querySelector(".actions button:last-child").addEventListener("click", () => finish(undefined));
    const loop = async () => {
      if (done) return;
      try { const found = await detector.detect(video); if (found[0]?.rawValue) { finish(found[0].rawValue); return; } } catch { /* keep trying */ }
      setTimeout(loop, 250);
    };
    loop();
  });
}

async function lookupAndAsk(code) {
  const wait = waiting(`Looking up ${code}…`);
  let p = null;
  try { p = await lookup(code); } catch { p = null; }
  wait.close();
  if (!p) { toast("Not in Open Food Facts. Try Describe or Snap.", { long: true }); return; }
  const grams = input("Grams", plain(p.serving || 100), { type: "number", mode: "decimal" });
  dialog({
    title: p.name,
    content: h("div", sub(`Per 100 g: ${Math.round(p.per100.kcal)} kcal · P ${Math.round(p.per100.protein)} · C ${Math.round(p.per100.carbs)} · F ${Math.round(p.per100.fat)}` + (p.serving ? `\nOne serving is ${plain(p.serving)} g` : "")), h("div", { style: { height: "8px" } }), grams),
    buttons: [{ text: "Next", fn: () => {
      const g = parseFloat(grams.value.replace(",", "."));
      if (!g) return;
      resultSheet({ name: p.name, items: [{ ...scaled(p.per100, g / 100), name: p.name }], healthScore: 0, note: "", confidence: "", source: "barcode", meal: mealFor() }, null);
    } }],
  });
}

function eatAgain() {
  const byName = new Map();
  S.all("meals").sort((a, b) => a.time - b.time).forEach((m) => byName.set(m.name, m));
  const recent = [...byName.values()].sort((a, b) => b.time - a.time).slice(0, 25);
  if (!recent.length) { toast("Nothing logged yet"); return; }
  dialog({ title: "Eat again", items: recent.map((m) => [`${m.name} · ${m.kcal} kcal`, () => resultSheet({ ...estimateOf(m), meal: mealFor() }, null)]) });
}

function quickAdd() {
  const name = input("Name (optional)");
  const kcal = input("Calories", "", { type: "number", mode: "numeric" });
  const protein = input("Protein g (optional)", "", { type: "number", mode: "decimal" });
  dialog({ title: "Quick add", content: h("div", name, kcal, protein), buttons: [{ text: "Add", fn: () => {
    const k = parseInt(kcal.value, 10);
    if (!k) return;
    const p = parseFloat(protein.value.replace(",", ".")) || 0;
    const n = name.value.trim() || "Quick add";
    S.insert("meals", { date: day, time: Date.now(), meal: mealFor(), name: n, kcal: k, protein: p, carbs: 0, fat: 0, source: "manual",
      items: itemsJson([{ name: n, grams: 0, kcal: k, protein: p, carbs: 0, fat: 0, fiber: 0 }]) });
  } }] });
}

// ── the result screen: editable estimate, Fix results, Log it ──

function resultSheet(est, existing) {
  const sh = sheet(existing ? "Fuel" : "Fuel · new", est.name || "Your meal");
  const body = h("div");
  sh.page.append(body);
  let factor = 1;
  const draw = () => {
    body.replaceChildren();
    sh.setTitle(est.name || "Your meal");
    if (est.photo) body.append(h("img.photo", { src: URL.createObjectURL(est.photo.blob), alt: "" }));
    const items = est.items.map((i) => scaled(i, factor));
    const k = sum(items, "kcal");
    const tile = (l, v, color) => h("div", label(l, { marginBottom: "2px" }), h("div.num", { style: { color } }, `${Math.round(v)} g`));
    const totals = card(label("Calories", { margin: 0 }), num(fmtInt(k)), h("div.tiles", tile("Protein", sum(items, "protein"), C.RED_TEXT), tile("Carbs", sum(items, "carbs"), C.AMBER), tile("Fat", sum(items, "fat"), C.BLUE)));
    totals.querySelector(".num").style.fontSize = "34px";
    if (est.healthScore > 0 || est.note) {
      const color = est.healthScore >= 7 ? C.GREEN : est.healthScore >= 4 ? C.AMBER : C.RED_TEXT;
      totals.append(h("div.hrow", { style: { paddingTop: "12px", alignItems: "flex-start" } }, est.healthScore > 0 ? h("span.mono", { style: { color } }, `${est.healthScore}/10`) : null, h("div.grow.sub", est.note)));
    }
    if (est.confidence === "low") totals.append(sub("Low confidence: check the portions below or use Fix results.", C.AMBER));
    body.append(totals);
    body.append(label("Meal"), chips(MEALS.map((m) => chip(mealName(m), est.meal === m, () => { est.meal = m; draw(); }))));
    body.append(label("How much of it"), chips([[0.5, "½"], [0.75, "¾"], [1, "All"], [1.5, "1½"], [2, "2×"]].map(([f, t]) => chip(t, factor === f, () => { factor = f; draw(); }))));
    body.append(label("What's in it"));
    const list = card({ class: "flat" });
    items.forEach((it, i) => list.append(h("div", { role: "button", tabIndex: 0, style: { padding: "6px 0", cursor: "pointer" }, onclick: () => editItem(est.items, est.items[i], draw) },
      twoColumn(it.name, `${Math.round(it.kcal)} kcal`, { bold: true }),
      sub((it.grams > 0 ? `${plain(it.grams)} g · ` : "") + `P ${Math.round(it.protein)} · C ${Math.round(it.carbs)} · F ${Math.round(it.fat)}`),
      h("div.mono.ref", { class: it.ref ? "db" : "" }, it.ref || "estimate"))));
    if (items.some((i) => (i.ref || "").startsWith("USDA"))) list.append(h("div.sub", { style: { fontSize: "12px", padding: "6px 0 2px" } }, "Items marked USDA use USDA FoodData Central's values for their grams."));
    list.append(quiet("Add an item", () => { est.items.push({ name: "Item", grams: 0, kcal: 0, protein: 0, carbs: 0, fat: 0, fiber: 0 }); editItem(est.items, est.items[est.items.length - 1], draw); }));
    body.append(list);
    body.append(label("Fix results"));
    const fixField = input("e.g. it was 2 eggs, no rice, small plate", "", { multi: true, rows: 2 });
    body.append(fixField, accent("Fix it", async () => {
      const text = fixField.value.trim();
      if (!text) return;
      const wait = waiting("Fixing…");
      try {
        const fixed = await fix({ ...est, items: est.items.map((i) => scaled(i, factor)) }, text, est.photo || null);
        wait.close();
        if (!fixed.items.length) return;
        Object.assign(est, { name: fixed.name || est.name, items: fixed.items, healthScore: fixed.healthScore, note: fixed.note, confidence: fixed.confidence });
        factor = 1;
        draw();
      } catch (e) { wait.close(); toast(`Couldn't fix it: ${e.message}`, { long: true }); }
    }));
    body.append(h("div", { style: { height: "6px" } }));
    body.append(primary(existing ? "Save changes" : "Log it", async () => {
      const fin = est.items.map((i) => scaled(i, factor));
      const values = { meal: est.meal, name: est.name || fin[0]?.name || "Meal", kcal: Math.round(sum(fin, "kcal")), protein: sum(fin, "protein"), carbs: sum(fin, "carbs"),
        fat: sum(fin, "fat"), fiber: sum(fin, "fiber"), source: est.source, items: itemsJson(fin), healthScore: est.healthScore, note: est.note };
      if (existing) S.update("meals", existing.id, values);
      else {
        const row = S.insert("meals", { date: day, time: Date.now(), photo: "", ...values });
        if (est.photo) await S.putFile("meal_" + row.id, est.photo.blob);
      }
      sh.close();
    }));
    if (existing) body.append(quiet("Delete", () => { S.remove("meals", existing.id); S.deleteFile("meal_" + existing.id); sh.close(); }));
  };
  if (existing && !est.photo) S.getFile("meal_" + existing.id).then((b) => { if (b) { est.photo = { blob: b, data: null }; draw(); } });
  draw();
}

function editItem(items, item, done) {
  const f = (ph, v, mode = "decimal") => input(ph, v, { type: mode === "text" ? "text" : "number", mode, label: ph });
  const name = f("Name", item.name, "text");
  const grams = f("Grams", plain(item.grams));
  const kcal = f("Calories", plain(item.kcal));
  const p = f("Protein g", plain(item.protein));
  const c = f("Carbs g", plain(item.carbs));
  const fat = f("Fat g", plain(item.fat));
  const oldGrams = item.grams;
  dialog({
    title: "Edit item",
    content: h("div", name, sub("Change grams and the rest scales with it"), h("div", { style: { height: "6px" } }), grams, kcal, p, c, fat),
    buttons: [
      { text: "Remove", left: true, fn: () => { items.splice(items.indexOf(item), 1); done(); } },
      { text: "Done", fn: () => {
        const n = (e, d) => { const v = parseFloat(e.value.replace(",", ".")); return Number.isFinite(v) ? v : d; };
        const g = n(grams, item.grams);
        const k = n(kcal, item.kcal), pr = n(p, item.protein), cb = n(c, item.carbs), ft = n(fat, item.fat);
        item.name = name.value.trim() || item.name;
        const onlyGrams = g !== oldGrams && Math.abs(k - item.kcal) < 0.05 && Math.abs(pr - item.protein) < 0.05 && Math.abs(cb - item.carbs) < 0.05 && Math.abs(ft - item.fat) < 0.05;
        if (onlyGrams && oldGrams > 0) {
          const s = g / oldGrams;
          item.kcal *= s; item.protein *= s; item.carbs *= s; item.fat *= s; item.fiber *= s;
        } else {
          // Numbers typed in by hand are yours, not the database's
          const changed = Math.abs(k - item.kcal) >= 0.05 || Math.abs(pr - item.protein) >= 0.05 || Math.abs(cb - item.carbs) >= 0.05 || Math.abs(ft - item.fat) >= 0.05;
          Object.assign(item, { kcal: k, protein: pr, carbs: cb, fat: ft });
          if (changed) item.ref = "";
        }
        item.grams = g;
        done();
      } },
    ],
  });
}

// ── goal sheet ──

export function goalSheet(first) {
  let p = { ...profile() };
  if (!hasProfile()) {
    const latest = S.all("body_weights").sort((a, b) => (b.date + b.timestamp).localeCompare(a.date + a.timestamp))[0];
    if (latest) p.weight = latest.kg;
  }
  const sh = sheet("Fuel", first ? "Set your goal" : "Your goal");
  const page = sh.page;
  if (first) page.append(h("div.sub", { style: { paddingBottom: "14px" } }, "A few facts and Forge works out how much to eat. You can change the numbers after."));
  const dyn = h("div");
  page.append(dyn);
  const num = (ph, v, mode = "numeric") => input(ph, String(v), { type: "number", mode, label: ph });
  const age = num("Age", p.age), height = num("Height (cm)", p.height), weight = num("Weight (kg)", plain(p.weight), "decimal");
  const kcal = num("Calories", ""), protein = num("Protein g", ""), carbs = num("Carbs g", ""), fat = num("Fat g", "");
  const fill = () => { const g = suggest(p); kcal.value = g.kcal; protein.value = g.protein; carbs.value = g.carbs; fat.value = g.fat; };
  const drawChips = () => {
    dyn.replaceChildren(
      label("Body"), chips([chip("Male", p.male, () => { p.male = true; drawChips(); fill(); }), chip("Female", !p.male, () => { p.male = false; drawChips(); fill(); })]),
      label("Training"), chips(["Little", "1–3 days", "3–5 days", "Very active"].map((t, i) => chip(t, p.activity === i, () => { p.activity = i; drawChips(); fill(); }))),
      label("Aim"), chips([[-1, "Lose fat"], [0, "Maintain"], [1, "Build muscle"]].map(([v, t]) => chip(t, p.aim === v, () => { p.aim = v; drawChips(); fill(); }))));
  };
  drawChips();
  page.append(label("About you"), h("div.two", age, height), weight);
  [age, height, weight].forEach((e) => e.addEventListener("input", () => {
    const clamp = (v, lo, hi, d) => (Number.isFinite(v) ? Math.max(lo, Math.min(hi, v)) : d);
    p = { ...p, age: clamp(parseInt(age.value, 10), 13, 90, p.age), height: clamp(parseInt(height.value, 10), 120, 230, p.height), weight: clamp(parseFloat(weight.value), 30, 250, p.weight) };
    fill();
  }));
  page.append(label("Daily goal"), h("div.two", kcal, protein), h("div.two", carbs, fat));
  page.append(h("div.sub", { style: { paddingBottom: "14px" } }, "Protein is 1.8 g per kg for lifting, fat a quarter of calories, carbs the rest. Edit any number."));
  const existing = goals();
  if (hasProfile()) { kcal.value = existing.kcal; protein.value = existing.protein; carbs.value = existing.carbs; fat.value = existing.fat; } else fill();
  page.append(primary("Save goal", () => {
    const v = (e, lo, hi, d) => { const n = parseInt(e.value, 10); return Number.isFinite(n) ? Math.max(lo, Math.min(hi, n)) : d; };
    saveProfile(p, { kcal: v(kcal, 1000, 6000, existing.kcal), protein: v(protein, 20, 400, existing.protein), carbs: v(carbs, 0, 900, existing.carbs), fat: v(fat, 10, 300, existing.fat) });
    sh.close();
  }));
  page.append(sub("Estimates, not medical advice. Adjust after two weeks by how your weight moves.", C.FG3));
}
