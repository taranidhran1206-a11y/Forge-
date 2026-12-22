// Fuel's nutrition lookup. Gemini names each food and its grams; this finds the food in USDA FoodData
// Central (Foundation, SR Legacy and the survey foods, FNDDS) and returns its real values per 100 g,
// so the calories and macros come from a nutrition database instead of a guess.
//
// GET /api/food?q=<words>   →   { query, match: { description, fdcId, dataType, kcal, protein, carbs, fat, fiber } | null }
//
// The key lives in the host's environment variables (USDA_API_KEY on Vercel or Netlify, free from
// api.data.gov). Without one it falls back to DEMO_KEY, which USDA limits to 30 lookups an hour.
// On Vercel, api/food.mjs serves this same handler.

const DATA_TYPES = ["Survey (FNDDS)", "SR Legacy", "Foundation"];

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type",
};

function reply(status, body, cache = false) {
  const headers = { "Content-Type": "application/json", ...CORS };
  // A food's values don't change: let the CDN keep answers for a month and browsers for a day
  if (cache) Object.assign(headers, { "Cache-Control": "public, max-age=86400", "Netlify-CDN-Cache-Control": "public, durable, max-age=2592000" });
  return new Response(JSON.stringify(body), { status, headers });
}

/** Per 100 g values from a search hit's foodNutrients, or null when it has no energy or protein. */
function per100(food) {
  const list = Array.isArray(food.foodNutrients) ? food.foodNutrients : [];
  const find = (ids, numbers) => {
    for (const n of list) {
      if (ids.includes(n.nutrientId) || numbers.includes(String(n.nutrientNumber))) {
        const v = Number(n.value);
        if (Number.isFinite(v)) return { v, unit: String(n.unitName || "").toUpperCase() };
      }
    }
    return null;
  };
  let energy = find([1008], ["208"]);
  if (energy && energy.unit === "KJ") energy = { v: energy.v / 4.184, unit: "KCAL" };
  if (!energy) energy = find([2047, 2048], ["957", "958"]);
  if (!energy) {
    const kj = find([1062], ["268"]);
    if (kj) energy = { v: kj.v / 4.184, unit: "KCAL" };
  }
  const protein = find([1003], ["203"]);
  if (!energy || !protein) return null;
  const g = (x) => (x ? Math.max(0, Math.round(x.v * 10) / 10) : 0);
  return {
    kcal: Math.max(0, Math.round(energy.v)),
    protein: g(protein),
    carbs: g(find([1005], ["205"])),
    fat: g(find([1004], ["204"])),
    fiber: g(find([1079], ["291"])),
  };
}

export default async (req) => {
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
  if (req.method !== "GET") return reply(405, { error: "use GET" });

  const q = (new URL(req.url).searchParams.get("q") || "").replace(/\s+/g, " ").trim().slice(0, 80);
  if (q.length < 2) return reply(400, { error: "say what to look up" });

  const key = (process.env.USDA_API_KEY || "").trim() || "DEMO_KEY";
  let res;
  try {
    res = await fetch(`https://api.nal.usda.gov/fdc/v1/foods/search?api_key=${encodeURIComponent(key)}`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ query: q, dataType: DATA_TYPES, pageSize: 8 }),
    });
  } catch (e) {
    return reply(502, { error: "couldn't reach USDA" });
  }
  if (res.status === 429) return reply(429, { error: "USDA lookups are used up for now" });
  if (!res.ok) return reply(502, { error: `USDA answered ${res.status}` });

  let data;
  try { data = await res.json(); } catch { return reply(502, { error: "USDA sent something unreadable" }); }
  for (const food of data.foods || []) {
    const values = per100(food);
    if (!values) continue;
    return reply(200, {
      query: q,
      match: { description: String(food.description || ""), fdcId: food.fdcId, dataType: String(food.dataType || ""), ...values },
    }, true);
  }
  return reply(200, { query: q, match: null }, true);
};

export const config = { path: "/api/food" };
