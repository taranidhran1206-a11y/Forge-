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

/** Chat-style call: turns are [{fromUser, text}]. */
export async function generate(system, turns, maxTokens = 2000) {
  const contents = turns.filter((t) => t.text && t.text.trim()).map((t) => ({ role: t.fromUser ? "user" : "model", parts: [{ text: t.text }] }));
  const body = {
    system_instruction: { parts: [{ text: system }] },
    contents,
    generationConfig: { temperature: 0.9, maxOutputTokens: maxTokens, topP: 0.95 },
  };
  return post(body, 12, 25);
}

/** One request with text and pictures; parts are strings or {mime, data(base64)}. */
export async function ask(system, parts, { json = false, maxTokens = 2000, temperature = 0.4 } = {}) {
  const p = parts.map((x) => (typeof x === "string" ? { text: x } : { inline_data: { mime_type: x.mime || "image/jpeg", data: x.data } }));
  const body = {
    system_instruction: { parts: [{ text: system }] },
    contents: [{ role: "user", parts: p }],
    generationConfig: { temperature, maxOutputTokens: maxTokens, ...(json ? { responseMimeType: "application/json" } : {}) },
  };
  const img = parts.some((x) => typeof x !== "string");
  return post(body, img ? 30 : 12, img ? 45 : 25);
}

/** The first JSON object or array in a reply, even inside ``` fences. */
export function jsonOf(reply) {
  let t = reply.trim().replace(/^```json/, "").replace(/^```/, "").replace(/```$/, "").trim();
  const start = t.search(/[{[]/);
  const end = Math.max(t.lastIndexOf("}"), t.lastIndexOf("]"));
  return start >= 0 && end > start ? t.slice(start, end + 1) : t;
}

async function post(body, firstTry, laterTry) {
  const order = [...(lastWorking ? [lastWorking] : []), ...MODELS.filter((m) => m !== lastWorking)];
  const errors = [];
  for (let i = 0; i < order.length; i++) {
    const model = order[i];
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), (i === 0 ? firstTry : laterTry) * 1000);
    try {
      const { url, headers } = target(model);
      const res = await fetch(url, {
        method: "POST",
        headers,
        body: JSON.stringify(body),
        signal: ctrl.signal,
      });
      const text = await res.text();
      if (res.ok) {
        const reply = parse(text);
        if (reply) { lastWorking = model; return reply; }
        errors.push("the model returned an empty reply");
      } else {
        let msg = "";
        try { msg = JSON.parse(text).error.message || ""; } catch { /* not JSON */ }
        const e = `error ${res.status}` + (msg ? ": " + msg.slice(0, 140) : "");
        if ([400, 401, 403, 503].includes(res.status)) throw new Failure(e);
        errors.push(`${model} ${e}`);
      }
    } catch (e) {
      if (e instanceof Failure) throw e;
      errors.push(e.name === "AbortError" ? `${model} timed out` : "no connection");
    } finally {
      clearTimeout(timer);
    }
  }
  throw new Failure(errors[0] || "no response");
}

function parse(json) {
  try {
    const parts = JSON.parse(json).candidates?.[0]?.content?.parts || [];
    return parts.map((p) => p.text || "").join("").trim();
  } catch { return ""; }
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
