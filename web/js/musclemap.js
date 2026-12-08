// Forge's muscle map (scripts/musclemap.py) drawn as SVG: a body front and back where any muscle can be lit.
import { SHAPES } from "./muscle-shapes.js";

export const MAIN = "#E53935";
export const ALSO = "#8E2A26";
const COOL = "#5E2421";
const BODY = "#262626";

export const CROPS = {
  UPPER: [14, 40, 186, 246], ARMS: [14, 60, 186, 282], TRUNK: [30, 96, 170, 290], HIPS: [34, 188, 166, 346],
  THIGHS: [38, 214, 162, 350], LOWER_LEGS: [46, 300, 154, 418], NECK: [46, 0, 154, 140],
};
export function cropFor(group) {
  switch (group) {
    case "Chest": case "Shoulders": case "Biceps": case "Triceps": case "Back": case "Traps": case "Abs": return CROPS.UPPER;
    case "Forearms": return CROPS.ARMS;
    case "Lower back": return CROPS.TRUNK;
    case "Glutes": case "Hips": return CROPS.HIPS;
    case "Quads": case "Hamstrings": return CROPS.THIGHS;
    case "Calves": return CROPS.LOWER_LEGS;
    case "Neck": return CROPS.NECK;
    default: return null;
  }
}

// Shared gradients live once in the page, so every map can use them.
function ensureDefs() {
  if (document.getElementById("mm-defs")) return;
  const ns = "http://www.w3.org/2000/svg";
  const svg = document.createElementNS(ns, "svg");
  svg.id = "mm-defs";
  svg.setAttribute("width", "0"); svg.setAttribute("height", "0");
  svg.style.position = "absolute";
  svg.innerHTML = `<defs>
    <linearGradient id="mm-muscle" x1="0" y1="0" x2="0.3" y2="1"><stop offset="0" stop-color="#454545"/><stop offset="1" stop-color="#333333"/></linearGradient>
    <linearGradient id="mm-shade" x1="0" y1="0" x2="0.3" y2="1"><stop offset="0" stop-color="#fff" stop-opacity="0.14"/><stop offset="1" stop-color="#000" stop-opacity="0.18"/></linearGradient>
  </defs>`;
  document.body.prepend(svg);
}

// Rough area of each region on each side, for picking the side where lit muscles show most.
const areas = { front: {}, back: {} };
function bboxArea(d) {
  const n = d.match(/-?\d+(?:\.\d+)?/g).map(Number);
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
  for (let i = 0; i + 1 < n.length; i += 2) { x0 = Math.min(x0, n[i]); x1 = Math.max(x1, n[i]); y0 = Math.min(y0, n[i + 1]); y1 = Math.max(y1, n[i + 1]); }
  return (x1 - x0) * (y1 - y0);
}
for (const [side, src] of [["front", SHAPES.FRONT], ["back", SHAPES.BACK]]) {
  for (const [k, parts] of Object.entries(src)) areas[side][k] = parts.reduce((s, d) => s + bboxArea(d), 0);
}

function mix(a, b, t) {
  const p = (c) => [1, 3, 5].map((i) => parseInt(c.slice(i, i + 2), 16));
  const [x, y] = [p(a), p(b)];
  return "#" + x.map((v, i) => Math.round(v + (y[i] - v) * t).toString(16).padStart(2, "0")).join("");
}
export const heatColor = (t) => mix(COOL, MAIN, Math.max(0, Math.min(1, t)));
export const blend = mix;

let uid = 0;

/**
 * fills: {region: colour}. side: "front" | "back" | "both" | "auto". crop: [x0, y0, x1, y1] or null.
 * detail: fibres too (off for small thumbnails).
 */
export function muscleMap({ fills = {}, side = "both", crop = null, detail = true, label = "" } = {}) {
  ensureDefs();
  const box = crop || [0, 0, SHAPES.WIDTH, SHAPES.HEIGHT];
  const bw = box[2] - box[0], bh = box[3] - box[1];
  let sides = side === "both" ? ["front", "back"] : side === "auto" ? [prefersFront(fills) ? "front" : "back"] : [side];
  const gap = sides.length > 1 ? bw * 0.08 : 0;
  const total = bw * sides.length + gap * (sides.length - 1);
  const id = ++uid;
  let out = `<svg class="mm" viewBox="0 0 ${total} ${bh}" preserveAspectRatio="xMidYMid meet" role="img" ${label ? `aria-label="${label.replace(/"/g, "")}"` : 'aria-hidden="true"'}>`;
  sides.forEach((s, i) => {
    out += `<svg x="${i * (bw + gap)}" y="0" width="${bw}" height="${bh}" viewBox="${box[0]} ${box[1]} ${bw} ${bh}">`;
    out += figure(s === "front", fills, detail, `${id}${i}`);
    out += "</svg>";
  });
  return out + "</svg>";
}

function figure(front, fills, detail, key) {
  let g = SHAPES.BASE.map((d) => `<path d="${d}" fill="${BODY}"/>`).join("");
  if (front) g += SHAPES.FRONT_DETAILS.map((d) => `<path d="${d}" fill="#303030" stroke="#1B1B1B" stroke-width="1"/>`).join("");
  const regions = front ? SHAPES.FRONT : SHAPES.BACK;
  for (const [name, parts] of Object.entries(regions)) {
    const lit = fills[name];
    for (const d of parts) {
      g += `<path d="${d}" fill="${lit || "url(#mm-muscle)"}" stroke="#1B1B1B" stroke-width="1"/>`;
      if (lit) g += `<path d="${d}" fill="url(#mm-shade)"/>`;
    }
  }
  if (detail) {
    const fibres = front ? SHAPES.FRONT_FIBRES : SHAPES.BACK_FIBRES;
    for (const [name, lines] of Object.entries(fibres)) {
      const parts = regions[name];
      if (!parts) continue;
      const lit = fills[name];
      const cid = `mmc${key}${name}`;
      const color = lit ? mix(lit, "#ffffff", 0.45) : "#4A4A4A";
      const op = lit ? 110 / 255 : 0x73 / 255;
      g += `<clipPath id="${cid}">${parts.map((d) => `<path d="${d}"/>`).join("")}</clipPath>`;
      g += `<g clip-path="url(#${cid})" fill="none" stroke="${color}" stroke-opacity="${op.toFixed(2)}" stroke-width="0.7" stroke-linecap="round">${lines.map((d) => `<path d="${d}"/>`).join("")}</g>`;
    }
  }
  return g;
}

function prefersFront(fills) {
  const keys = Object.keys(fills);
  const a = (s) => keys.reduce((sum, k) => sum + (areas[s][k] || 0), 0);
  return a("front") >= a("back");
}

/** Main muscles red, others dark red. */
export function showFills(main, also = new Set()) {
  const f = {};
  also.forEach((r) => (f[r] = ALSO));
  main.forEach((r) => (f[r] = MAIN));
  return f;
}
export function heatFills(levels) {
  const f = {};
  Object.entries(levels).forEach(([k, t]) => { if (t > 0) f[k] = heatColor(t); });
  return f;
}
export const GROUP_REGIONS = SHAPES.GROUPS;
export const FRONT_REGIONS = Object.keys(SHAPES.FRONT);
