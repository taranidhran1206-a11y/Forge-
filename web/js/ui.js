// Building blocks for Forge screens, the web twin of Kit.kt.
import { ICONS } from "./icons.js";

export const C = {
  FG: "#F5F5F5", FG2: "#9E9E9E", FG3: "#555555", SOFT: "#C4C4C4", RED: "#E53935", RED_TEXT: "#FF8A80",
  GREEN: "#00E676", AMBER: "#FFB300", BLUE: "#64B5F6", TRACK: "#1E1E1E", CARD: "#111111",
};

/** h("div.card.next", {onclick}, child, "text", [more children]) */
export function h(spec, attrs, ...kids) {
  if (attrs == null || typeof attrs !== "object" || attrs instanceof Node || Array.isArray(attrs)) {
    if (attrs != null) kids.unshift(attrs);
    attrs = {};
  }
  const [tag, ...classes] = spec.split(".");
  const el = document.createElement(tag || "div");
  if (classes.length) el.className = classes.join(" ");
  for (const [k, v] of Object.entries(attrs)) {
    if (v == null || v === false) continue;
    if (k.startsWith("on")) el.addEventListener(k.slice(2), v);
    else if (k === "style" && typeof v === "object") {
      for (const [p, x] of Object.entries(v)) {
        if (p.startsWith("--")) el.style.setProperty(p, x); else el.style[p] = x;
      }
    }
    else if (k === "class") el.className += (el.className ? " " : "") + v;
    else if (k === "html") el.innerHTML = v;
    else if (k in el && k !== "list" && k !== "type") { try { el[k] = v; } catch { el.setAttribute(k, v); } }
    else el.setAttribute(k, v === true ? "" : v);
  }
  add(el, kids);
  return el;
}

function add(el, kids) {
  for (const k of kids) {
    if (k == null || k === false) continue;
    if (Array.isArray(k)) add(el, k);
    else el.append(k instanceof Node ? k : document.createTextNode(String(k)));
  }
}

export function icon(name, cls = "") {
  const span = document.createElement("span");
  span.innerHTML = ICONS[name] || "";
  const svg = span.firstChild;
  if (svg && cls) svg.setAttribute("class", cls);
  return svg || span;
}

export const label = (t, style) => h("div.label", { style }, t);
export const title = (t) => h("h1.title", t);
export const sub = (t, color) => h("div.sub", { style: color ? { color } : null }, t);
export const body = (t, color) => h("div.body", { style: color ? { color } : null }, t);
export const row = (t, color) => h("div.row-text", { style: color ? { color } : null }, t);
export const mono = (t, color) => h("span.mono", { style: color ? { color } : null }, t);
export const num = (t, color) => h("div.num", { style: color ? { color } : null }, t);

export function card(...kids) { return h("div.card", ...kids); }

export function linkCard(lbl, line, onClick) {
  const text = h("div.row-text", line);
  const el = h("button.card.link-card", { onclick: onClick, type: "button" },
    h("div.grow", label(lbl), text), icon("chevron", "chev"));
  el.line = text;
  return el;
}

export const primary = (t, onClick, extra = {}) => h("button.btn.primary", { type: "button", onclick: onClick, ...extra }, t);
export const secondary = (t, onClick, extra = {}) => h("button.btn.secondary", { type: "button", onclick: onClick, ...extra }, t);
export const accent = (t, onClick, extra = {}) => h("button.btn.accent", { type: "button", onclick: onClick, ...extra }, t);
export const quiet = (t, onClick, extra = {}) => h("button.btn.quiet", { type: "button", onclick: onClick, ...extra }, t);

export function chip(t, on, onClick) {
  return h("button.chip", { type: "button", class: on ? "on" : "", "aria-pressed": on ? "true" : "false", onclick: onClick }, t);
}
export function chips(list, wrap = false) { return h("div.chips", { class: wrap ? "wrap" : "" }, list); }

export function input(placeholder, value = "", opts = {}) {
  const el = opts.multi
    ? h("textarea.input", { placeholder, rows: opts.rows || 3 })
    : h("input.input", { placeholder, type: opts.type || "text", inputMode: opts.mode || null, step: opts.step || null, autocomplete: "off" });
  el.value = value ?? "";
  if (opts.label) el.setAttribute("aria-label", opts.label);
  return el;
}

export function twoColumn(left, right, { bold = false, rightColor = null, onClick = null } = {}) {
  return h("div.twocol", { class: onClick ? "tap" : "", onclick: onClick, role: onClick ? "button" : null, tabIndex: onClick ? 0 : null },
    h("div.l", { class: bold ? "b" : "" }, left),
    h("span.r", { style: rightColor ? { color: rightColor } : null }, right));
}

export function bar(fraction, color = C.GREEN, height = 6) {
  const f = Math.max(0, Math.min(1, fraction || 0));
  return h("div.bar", { style: { height: height + "px" } },
    h("i", { style: { width: (f > 0 ? Math.max(f * 100, 2) : 0) + "%", background: color } }));
}

export const dot = (color, size = 8) => h("span.dot", { style: { background: color, width: size + "px", height: size + "px" } });

export function stat(value, lbl, color) {
  const n = num(value, color);
  return h("div", n, label(lbl));
}
export function statsCard(...pairs) {
  return h("div.card.stats", pairs.map(([v, l, c]) => stat(v, l, c)));
}

export function sectionHead(lbl, action, onAction) {
  return h("div.section-head", label(lbl), action ? h("button", { type: "button", onclick: onAction }, action) : null);
}

export function tabs(labels, selected, onSelect) {
  return h("div.tabs", { role: "tablist" }, labels.map((t, i) =>
    h("button", { type: "button", role: "tab", "aria-selected": i === selected ? "true" : "false", onclick: () => i !== selected && onSelect(i) }, h("span", t))));
}

/** A progress ring with a number in the middle (Ring.kt). */
export function ring({ fraction = 0, big = "", small = "", color = C.RED, stroke = 10, size = 140 }) {
  const r = (size - stroke) / 2;
  const len = 2 * Math.PI * r;
  const f = Math.max(0, Math.min(1, fraction));
  const svg = `<svg viewBox="0 0 ${size} ${size}"><circle cx="${size / 2}" cy="${size / 2}" r="${r}" fill="none" stroke="${C.TRACK}" stroke-width="${stroke}"/>` +
    (f > 0 ? `<circle cx="${size / 2}" cy="${size / 2}" r="${r}" fill="none" stroke="${color}" stroke-width="${stroke}" stroke-linecap="round" stroke-dasharray="${len * f} ${len}" transform="rotate(-90 ${size / 2} ${size / 2})"/>` : "") + "</svg>";
  return h("div.ringbox", { html: svg }, h("div.mid", h("div.big", big), small ? h("div.small", small) : null));
}

// ── sheets: full-screen pages over the app (Kit.sheet + showFull) ──

let zTop = 100;
/** Screens wait for sheets and lists to close before redrawing; this tells them. */
export const layerClosed = () => setTimeout(() => document.dispatchEvent(new Event("forge:layer-closed")), 0);
/** Each sheet, list or dialog opens above whatever is open already. */
export const nextZ = () => ++zTop;

const openSheets = [];

export function sheet(labelText, titleText, { onClose } = {}) {
  const content = h("div.page");
  const close = () => {
    el.remove();
    const i = openSheets.indexOf(api);
    if (i >= 0) openSheets.splice(i, 1);
    onClose && onClose();
    layerClosed();
  };
  const titleEl = h("h1.title", titleText);
  const labelEl = label(labelText);
  content.append(h("div.head", h("div.grow", labelEl, titleEl), h("button.close", { type: "button", onclick: close }, "Close")));
  const el = h("div.sheet", { role: "dialog", "aria-modal": "true", "aria-label": titleText, style: { zIndex: nextZ() } }, content);
  document.body.append(el);
  el._close = close;
  const api = { el, page: content, close, setTitle: (t) => (titleEl.textContent = t), setLabel: (t) => (labelEl.textContent = t) };
  openSheets.push(api);
  el.tabIndex = -1;
  setTimeout(() => el.focus({ preventScroll: true }), 30);
  return api;
}

/** Escape closes whatever is on top: a dialog, a sheet or a list. */
document.addEventListener("keydown", (e) => {
  if (e.key !== "Escape") return;
  const open = [...document.querySelectorAll(".scrim, .sheet, .pick")].filter((x) => x._close);
  if (!open.length) return;
  open.sort((a, b) => (+a.style.zIndex || 0) - (+b.style.zIndex || 0));
  open[open.length - 1]._close();
});

// ── dialogs (AlertDialog) ──

/** dialog({title, message, content, items:[[label, fn]], buttons:[{text, fn, left, keep}], cancel}) */
export function dialog({ title: t, message, content, items, buttons = [], cancel = "Cancel", dismissable = true }) {
  const box = h("div.dialog", { role: "dialog", "aria-modal": "true", "aria-label": t || "Dialog" });
  const scrim = h("div.scrim", { style: { zIndex: nextZ() } }, box);
  const close = () => scrim.remove();
  if (t) box.append(h("h2", t));
  if (message) box.append(h("div.msg", message));
  if (content) box.append(h("div.content", content));
  if (items) box.append(h("div.items", items.map(([text, fn]) => h("button", { type: "button", onclick: () => { close(); fn(); } }, text))));
  const acts = [...buttons];
  if (cancel) acts.push({ text: cancel, fn: () => {} });
  if (acts.length) {
    box.append(h("div.actions", acts.map((b) => h("button", {
      type: "button", class: b.left ? "left" : "",
      onclick: () => { if (b.keep) { b.fn(close); return; } close(); b.fn(); },
    }, b.text))));
  }
  if (dismissable) {
    scrim.addEventListener("click", (e) => { if (e.target === scrim) close(); });
    scrim._close = close;
  }
  document.body.append(scrim);
  box.tabIndex = -1;
  setTimeout(() => (box.querySelector("input,textarea") || box).focus({ preventScroll: true }), 30);
  return { close, box };
}

export function confirm(t, message, yes, onYes, no = "Cancel") {
  return dialog({ title: t, message, buttons: [{ text: yes, fn: onYes }], cancel: no });
}

/** A one-field dialog. onSave gets the trimmed text. */
export function prompt(t, { value = "", placeholder = "", multi = false, ok = "Save", type, mode, message } = {}, onSave) {
  const field = input(placeholder, value, { multi, type, mode });
  const content = h("div", message ? sub(message) : null, field);
  const d = dialog({ title: t, content, buttons: [{ text: ok, fn: () => onSave(field.value.trim()) }] });
  field.addEventListener("keydown", (e) => {
    if (e.key === "Enter" && !multi) { e.preventDefault(); d.close(); onSave(field.value.trim()); }
  });
  return d;
}

export function waiting(text) {
  return dialog({ content: h("div.wait", h("div.spinner"), body(text)), cancel: null, dismissable: false });
}

let toastTimer = 0;
export function toast(text, { xp = false, long = false } = {}) {
  document.querySelectorAll(".toast").forEach((t) => t.remove());
  const el = h("div.toast", { class: xp ? "xp" : "", role: "status" }, text);
  document.body.append(el);
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.remove(), long ? 3500 : 2000);
}

export function clear(el) { while (el.firstChild) el.firstChild.remove(); return el; }

/** "1,234" */
export const fmtInt = (n) => Math.round(n).toLocaleString("en-US");
