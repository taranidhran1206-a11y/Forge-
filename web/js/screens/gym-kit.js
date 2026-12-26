// Shared pieces for the gym screens (GymKit.kt): thumbnails, set badges, set type and RPE pickers,
// the plate calculator and the note editor.
import * as S from "../store.js";
import * as D from "../gym-data.js";
import { muscleMap, showFills, cropFor, CROPS } from "../musclemap.js";
import { h, sub, chip, chips, input, dialog, prompt } from "../ui.js";

/** A small picture of an exercise: its 3D still, else its start photo, else its muscles. */
export function thumb(ex, size = 44) {
  const [main, also] = D.regions(ex, ex?.group || "");
  const el = h("div.ethumb", { style: { width: size + "px", height: size + "px" }, html: muscleMap({ fills: showFills(main, also), side: "auto", crop: cropFor(ex?.group || "") || CROPS.UPPER, detail: false }) });
  const in3d = ex && D.find3d(ex.name);
  const src = in3d ? D.still3d(in3d.id) : ex?.imageId ? D.photoUrl(ex.imageId, 0) : "";
  if (src) {
    // Hidden by opacity, not display: a lazy image that isn't laid out never loads
    const img = h("img", { alt: "", loading: "lazy", decoding: "async", src, style: { opacity: "0", ...(in3d ? { background: "#1E1E1E" } : {}) } });
    img.onload = () => (img.style.opacity = "1");
    el.append(img);
  }
  return el;
}

export function badge(text, color, size = 34) {
  const rgb = [1, 3, 5].map((i) => parseInt(color.slice(i, i + 2), 16)).join(",");
  return h("span.set-badge", { style: { color, background: `rgba(${rgb},0.14)`, width: size + "px", height: Math.min(size, 34) + "px" } }, text);
}

export function pickType(current, onPick) {
  const d = dialog({
    title: "Set type",
    content: h("div", D.SET_TYPES.map((t) => h("button.hrow", {
      type: "button", style: { width: "100%", textAlign: "left", padding: "10px 0" },
      onclick: () => { d.close(); onPick(t.key); },
    }, badge(t.key === "normal" ? "1" : t.short, t.color), h("div.grow", h("div.body", { style: { fontWeight: 700 } }, t.label + (t.key === current ? "  ·  now" : "")), sub(t.about))))),
  });
}

const RPE = [[10, "Nothing left"], [9.5, "Maybe one more"], [9, "One more rep left"], [8.5, "One or two more"], [8, "Two more left"], [7.5, "Two or three more"], [7, "Three more left"], [6, "Four or more left"]];
export function pickRpe(current, onPick) {
  dialog({
    title: "How hard was it? (RPE)",
    items: [...RPE.map(([v, about]) => [`${D.plain(v)}   ·   ${about}${v === current ? "  ✓" : ""}`, () => onPick(v)]), ["Clear", () => onPick(0)]],
  });
}

const PLATES = [25, 20, 15, 10, 5, 2.5, 1.25];
const PLATE_COLOURS = { 25: "#E53935", 20: "#1E88E5", 15: "#FDD835", 10: "#43A047", 5: "#E0E0E0", 2.5: "#B71C1C", 1.25: "#9E9E9E" };
export function platesFor(target, bar) {
  let left = (target - bar) / 2;
  const out = [];
  if (left <= 0) return [[], bar];
  for (const p of PLATES) while (left >= p - 1e-6) { out.push(p); left -= p; }
  return [out, bar + out.reduce((a, b) => a + b, 0) * 2];
}
function plateSvg(plates) {
  const H = 92, mid = H / 2;
  let x = 32;
  let s = `<svg class="plates" viewBox="0 0 320 ${H}" preserveAspectRatio="xMinYMid meet"><rect x="0" y="${mid - 3}" width="320" height="6" fill="#9E9E9E"/><rect x="22" y="${mid - 9}" width="8" height="18" fill="#9E9E9E"/>`;
  plates.forEach((p) => {
    const ph = H * (0.42 + 0.58 * Math.min(1, p / 25));
    const w = p >= 10 ? 16 : 11;
    s += `<rect x="${x}" y="${mid - ph / 2}" width="${w}" height="${ph}" rx="3" fill="${PLATE_COLOURS[p]}"/>`;
    s += `<text x="${x + w / 2}" y="${mid}" transform="rotate(-90 ${x + w / 2} ${mid})" text-anchor="middle" dominant-baseline="central" font-size="10" font-weight="700" font-family="Roboto Mono, monospace" fill="${p === 5 || p === 15 ? "#000" : "#fff"}">${D.plain(p)}</text>`;
    x += w + 2;
  });
  return s + "</svg>";
}

/** What to load on the bar for a weight. onUse puts the loadable weight back in the set. */
export function plateCalculator(startKg, onUse = null) {
  let bar = S.prefs.get("gym_bar_kg", 20);
  const field = input("Weight on the bar (kg)", startKg > 0 ? D.plain(startKg) : "", { type: "number", mode: "decimal" });
  const bars = h("div");
  const pic = h("div");
  const perSide = h("div.body", { style: { fontWeight: 700, paddingTop: "8px" } });
  const note = sub("");
  let loaded = 0;
  const update = () => {
    const target = parseFloat(field.value.replace(",", ".")) || 0;
    const [plates, total] = platesFor(target, bar);
    loaded = total;
    pic.innerHTML = plateSvg(plates);
    perSide.textContent = plates.length ? "Each side: " + plates.map(D.plain).join(" + ") : "Just the bar";
    note.textContent = target <= 0 ? "Type the weight you want." : target < bar ? `That's lighter than the ${D.kg(bar)} bar.`
      : Math.abs(total - target) > 0.01 ? `Closest you can load is ${D.kg(total)}.` : `Loads ${D.kg(total)} with a ${D.kg(bar)} bar.`;
  };
  const drawBars = () => bars.replaceChildren(chips([20, 15, 10, 7, 0].map((b) => chip(b === 0 ? "No bar" : D.kg(b), Math.abs(b - bar) < 0.01, () => { bar = b; S.prefs.set("gym_bar_kg", b); drawBars(); update(); }))));
  drawBars();
  update();
  field.addEventListener("input", update);
  dialog({
    title: "Plate calculator",
    content: h("div", field, sub("Bar"), h("div", { style: { height: "6px" } }), bars, pic, perSide, note),
    buttons: onUse ? [{ text: "Use this weight", fn: () => { if (loaded > 0) onUse(loaded); } }] : [],
    cancel: "Close",
  });
}

export function editNote(title, current, hint, onSave) {
  prompt(title, { value: current, placeholder: hint, multi: true }, onSave);
}

