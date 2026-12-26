// One place for every Gemini call (coach, reflection insights, food, verdict, physique), like Gemini.kt.
// By default calls go through Forge's own proxy (/api/gemini, a Netlify function that adds the key on the
// server), so no key is in this code. A key saved in Coach is used directly with Google instead.
import { prefs } from "./store.js";

const PROXY = "/api/gemini";
const MODELS = ["gemini-3.8-flash", "gemini-3.5-flash", "gemini-flash-lite-latest"];
let lastWorking = null;

export const savedKey = () => (prefs.get("gemini_key", "") || "").trim();
export const saveKey = (k) => prefs.set("gemini_key", (k || "").trim());
/** Where a request for this model goes: Google with your own key, or Forge's proxy. */
function target(model) {
  const key = savedKey();
  if (key) {
    return {
      url: `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`,
      headers: { "Content-Type": "application/json", "x-goog-api-key": key },
    };
  }
  return { url: `${PROXY}?model=${encodeURIComponent(model)}`, headers: { "Content-Type": "application/json" } };
}

export class Failure extends Error {}

// How long to wait for one model before also asking the next, and the most a request may take (ms).
// A model that stalls doesn't hold the request up: the first good answer wins.
export const CHAT = { hedge: 10_000, total: 35_000 };
export const QUICK = { hedge: 7_000, total: 25_000 };
export const PICTURE = { hedge: 12_000, total: 40_000 };

/** Chat-style call: turns are [{fromUser, text}]. */
export async function generate(system, turns, maxTokens = 2000) {
  const contents = turns.filter((t) => t.text && t.text.trim()).map((t) => ({ role: t.fromUser ? "user" : "model", parts: [{ text: t.text }] }));
  const body = {
    system_instruction: { parts: [{ text: system }] },
    contents,
    generationConfig: { temperature: 0.9, maxOutputTokens: maxTokens, topP: 0.95 },
  };
  return post(body, null, CHAT);
}

/**
 * One request with text and pictures; parts are strings or {mime, data(base64)}.
 * With fast the model thinks as little as it can, for quick lookups such as Fuel's.
 */
export async function ask(system, parts, { json = false, maxTokens = 2000, temperature = 0.4, fast = false } = {}) {
  const p = parts.map((x) => (typeof x === "string" ? { text: x } : { inline_data: { mime_type: x.mime || "image/jpeg", data: x.data } }));
  const make = (thinkLess) => ({
    system_instruction: { parts: [{ text: system }] },
    contents: [{ role: "user", parts: p }],
    generationConfig: {
      temperature, maxOutputTokens: maxTokens,
      ...(json ? { responseMimeType: "application/json" } : {}),
      ...(thinkLess ? { thinkingConfig: { thinkingLevel: "low" } } : {}),
    },
  });
  const img = parts.some((x) => typeof x !== "string");
  return post(make(fast), fast ? make(false) : null, img ? PICTURE : QUICK);
}

/** The first JSON object or array in a reply, even inside ``` fences. */
export function jsonOf(reply) {
  let t = reply.trim().replace(/^```json/, "").replace(/^```/, "").replace(/```$/, "").trim();
  const start = t.search(/[{[]/);
  const end = Math.max(t.lastIndexOf("}"), t.lastIndexOf("]"));
  return start >= 0 && end > start ? t.slice(start, end + 1) : t;
}

async function post(body, plain, budget) {
  const order = [...(lastWorking ? [lastWorking] : []), ...MODELS.filter((m) => m !== lastWorking)];
  const win = await race(order, budget, (model, signal) => attempt(model, body, plain, signal));
  lastWorking = win.model;
  return win.text;
}

/**
 * Asks the models in order. While one hasn't answered after budget.hedge, the next is asked too; the first
 * answer wins and the rest are aborted. ask(model, signal) resolves to {ok, text} | {miss} | {stop}.
 * Exported for the tests.
 */
export function race(order, budget, ask) {
  return new Promise((resolve, reject) => {
    const ctrls = [];
    const misses = [];
    let next = 0, running = 0, done = false, hedgeTimer = null;
    const finish = (fn, v) => {
      if (done) return;
      done = true;
      clearTimeout(hedgeTimer); clearTimeout(deadline);
      ctrls.forEach((c) => c.abort());
      fn(v);
    };
    const deadline = setTimeout(() => finish(reject, new Failure(misses[0] || `${order[0]} timed out`)), budget.total);
    const armHedge = () => {
      clearTimeout(hedgeTimer);
      if (next < order.length) hedgeTimer = setTimeout(() => { start(); }, budget.hedge);
    };
    const start = () => {
      if (done || next >= order.length) return false;
      const model = order[next++];
      const ctrl = new AbortController();
      ctrls.push(ctrl);
      running++;
      Promise.resolve()
        .then(() => ask(model, ctrl.signal))
        .catch(() => ({ miss: "no connection" }))
        .then((r) => {
          running--;
          if (done) return;
          if (r.ok) return finish(resolve, { model, text: r.text });
          if (r.stop) return finish(reject, new Failure(r.stop));
          misses.push(`${model} ${r.miss}`);
          if (running === 0 && !start()) finish(reject, new Failure(misses[0]));
        });
      armHedge();
      return true;
    };
    start();
  });
}

async function attempt(model, body, plain, signal) {
  const first = await call(model, body, signal);
  // A model that doesn't take thinkingConfig says so with a 400: ask it again without
  if (plain && first.stop && /thinking/i.test(first.stop)) return call(model, plain, signal);
  return first;
}

async function call(model, body, signal) {
  try {
    const { url, headers } = target(model);
    const res = await fetch(url, { method: "POST", headers, body: JSON.stringify(body), signal });
    return judge(res.status, await res.text());
  } catch (e) {
    return { miss: e.name === "AbortError" ? "timed out" : "no connection" };
  }
}

/** Sorts a reply into an answer, a reason to try another model, or a reason to stop. Exported for the tests. */
export function judge(status, text) {
  if (status >= 200 && status < 300) {
    const { reply, finish } = parse(text);
    if (finish === "MAX_TOKENS") return { miss: "the reply was cut off" };
    return reply ? { ok: true, text: reply } : { miss: "the model returned an empty reply" };
  }
  let msg = "";
  try { msg = JSON.parse(text).error.message || ""; } catch { /* not JSON */ }
  const e = `error ${status}` + (msg ? ": " + msg.slice(0, 140) : "");
  // A bad key or a blocked request fails the same way on every model; busy or missing models don't
  return [400, 401, 403].includes(status) ? { stop: e } : { miss: e };
}

function parse(json) {
  try {
    const c = JSON.parse(json).candidates?.[0] || {};
    const parts = c.content?.parts || [];
    return { reply: parts.filter((p) => !p.thought).map((p) => p.text || "").join("").trim(), finish: c.finishReason || "" };
  } catch { return { reply: "", finish: "" }; }
}

/** Shrinks a picture to a JPEG (base64, no prefix) for Gemini. */
export async function jpegOf(blob, max = 1024) {
  const bmp = await createImageBitmap(blob);
  const s = Math.min(1, max / Math.max(bmp.width, bmp.height));
  const c = document.createElement("canvas");
  c.width = Math.round(bmp.width * s); c.height = Math.round(bmp.height * s);
  c.getContext("2d").drawImage(bmp, 0, 0, c.width, c.height);
  const out = await new Promise((r) => c.toBlob(r, "image/jpeg", 0.85));
  const buf = new Uint8Array(await out.arrayBuffer());
  let bin = "";
  for (let i = 0; i < buf.length; i += 0x8000) bin += String.fromCharCode.apply(null, buf.subarray(i, i + 0x8000));
  return { blob: out, data: btoa(bin), mime: "image/jpeg" };
}
