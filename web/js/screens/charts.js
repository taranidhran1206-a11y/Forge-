// Small charts: a sparkline (Spark.kt) and a line chart you can read with a finger (ChartView).
import { h } from "../ui.js";

export function spark(values, color = "#E53935", height = 56) {
  const w = 300;
  const el = h("div", { style: { height: height + "px", marginBottom: "8px" } });
  if (values.length < 2) return el;
  const min = Math.min(...values), max = Math.max(...values);
  const span = max - min || 1;
  const pts = values.map((v, i) => [(i / (values.length - 1)) * (w - 8) + 4, height - 6 - ((v - min) / span) * (height - 12)]);
  const d = pts.map(([x, y], i) => (i ? "L" : "M") + x.toFixed(1) + " " + y.toFixed(1)).join(" ");
  const [lx, ly] = pts[pts.length - 1];
  el.innerHTML = `<svg viewBox="0 0 ${w} ${height}" preserveAspectRatio="none" style="width:100%;height:100%;overflow:visible">` +
    `<path d="${d}" fill="none" stroke="${color}" stroke-width="2.2" stroke-linejoin="round" stroke-linecap="round" vector-effect="non-scaling-stroke"/>` +
    `<circle cx="${lx}" cy="${ly}" r="3.5" fill="${color}"/></svg>`;
  return el;
}

/** points: [[time ms, value]]; format: value → text. */
export function lineChart(points, format) {
  const el = h("div.chart", { style: { position: "relative" } });
  const draw = (touched = -1) => {
    const W = el.clientWidth || 320, H = 190;
    if (points.length === 0) { el.innerHTML = `<div class="sub" style="padding-top:80px;text-align:center">No data yet</div>`; return; }
    const vals = points.map((p) => p[1]);
    let min = Math.min(...vals), max = Math.max(...vals);
    if (max === min) { max += 1; min = Math.max(0, min - 1); }
    const padL = 6, padR = 6, top = 28, bottom = H - 22;
    const x = (i) => (points.length === 1 ? W / 2 : padL + (i / (points.length - 1)) * (W - padL - padR));
    const y = (v) => bottom - ((v - min) / (max - min)) * (bottom - top);
    const d = points.map((p, i) => (i ? "L" : "M") + x(i).toFixed(1) + " " + y(p[1]).toFixed(1)).join(" ");
    const area = d + ` L${x(points.length - 1)} ${bottom} L${x(0)} ${bottom} Z`;
    const i = touched >= 0 ? touched : points.length - 1;
    const date = new Date(points[i][0]).toLocaleDateString("en-US", { month: "short", day: "numeric" });
    const text = `${format(points[i][1])}  ·  ${date}`;
    const tw = text.length * 6.6 + 16;
    const bx = Math.max(0, Math.min(W - tw, x(i) - tw / 2));
    const grid = [0, 0.5, 1].map((f) => `<line x1="0" x2="${W}" y1="${top + f * (bottom - top)}" y2="${top + f * (bottom - top)}" stroke="#1E1E1E"/>`).join("");
    el.innerHTML = `<svg width="${W}" height="${H}" viewBox="0 0 ${W} ${H}">${grid}` +
      `<path d="${area}" fill="#E5393522"/><path d="${d}" fill="none" stroke="#E53935" stroke-width="2.2" stroke-linejoin="round"/>` +
      points.map((p, k) => `<circle cx="${x(k)}" cy="${y(p[1])}" r="${k === i ? 4.5 : 2.5}" fill="${k === i ? "#FF8A80" : "#E53935"}"/>`).join("") +
      (touched >= 0 ? `<line x1="${x(i)}" x2="${x(i)}" y1="20" y2="${bottom}" stroke="#333"/>` : "") +
      `<rect x="${bx}" y="0" width="${tw}" height="20" rx="6" fill="#1E1E1E"/><text x="${bx + 8}" y="14.5" fill="#F5F5F5" font-size="11" font-family="Roboto Mono, monospace">${text}</text>` +
      `<text x="0" y="${H - 4}" fill="#555" font-size="10" font-family="Roboto, sans-serif">${new Date(points[0][0]).toLocaleDateString("en-US", { month: "short", day: "numeric" })}</text>` +
      `<text x="${W}" y="${H - 4}" fill="#555" font-size="10" text-anchor="end" font-family="Roboto, sans-serif">${new Date(points[points.length - 1][0]).toLocaleDateString("en-US", { month: "short", day: "numeric" })}</text></svg>`;
  };
  const pick = (e) => {
    const r = el.getBoundingClientRect();
    const px = (e.touches ? e.touches[0].clientX : e.clientX) - r.left;
    const i = points.length <= 1 ? 0 : Math.round(((px - 6) / (r.width - 12)) * (points.length - 1));
    draw(Math.max(0, Math.min(points.length - 1, i)));
  };
  el.addEventListener("pointermove", pick);
  el.addEventListener("pointerdown", pick);
  el.addEventListener("pointerleave", () => draw());
  requestAnimationFrame(() => draw());
  new ResizeObserver(() => draw()).observe(el);
  el.set = (p) => { points = p; draw(); };
  return el;
}
