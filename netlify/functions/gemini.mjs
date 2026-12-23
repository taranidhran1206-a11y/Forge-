// Forge's Gemini proxy. The website and the phone app send their Gemini requests here, and this
// function adds the key on the server. The key lives only in the host's environment variables
// (GEMINI_API_KEY on Vercel, or Netlify), never in the repo, the website or the APK, so nobody can copy it.
// On Vercel, api/gemini.mjs serves this same handler.
//
// POST /api/gemini?model=<model>   body: a Gemini generateContent request
// The answer is Gemini's own answer, status code included, so the apps handle it as before.

const MODELS = new Set(["gemini-3.8-flash", "gemini-3.5-flash", "gemini-flash-lite-latest"]);
const MAX_BODY = 4_400_000; // a few photos for Fuel or Physique; Vercel takes request bodies up to 4.5 MB

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type",
};

function fail(status, message) {
  return new Response(JSON.stringify({ error: { code: status, message } }), {
    status,
    headers: { "Content-Type": "application/json", ...CORS },
  });
}

export default async (req) => {
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
  if (req.method !== "POST") return fail(405, "use POST");

  const key = (process.env.GEMINI_API_KEY || "").trim();
  if (!key) return fail(503, "Forge's Gemini key isn't set on the server yet (GEMINI_API_KEY)");

  const model = new URL(req.url).searchParams.get("model") || "";
  if (!MODELS.has(model)) return fail(400, "unknown model");

  const body = await req.text();
  if (body.length > MAX_BODY) return fail(413, "request too large");
  try {
    const parsed = JSON.parse(body);
    if (!Array.isArray(parsed.contents)) return fail(400, "not a Gemini request");
  } catch {
    return fail(400, "not a Gemini request");
  }

  const res = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-goog-api-key": key },
    body,
  });
  return new Response(await res.text(), {
    status: res.status,
    headers: { "Content-Type": "application/json", ...CORS },
  });
};

export const config = { path: "/api/gemini" };
