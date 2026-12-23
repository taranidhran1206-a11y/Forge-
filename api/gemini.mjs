// Vercel: /api/gemini runs Forge's Gemini proxy (the same code as netlify/functions/gemini.mjs).
// The key is GEMINI_API_KEY in the Vercel project's environment variables, never in the repo or the apps.
import handler from "../netlify/functions/gemini.mjs";

export default { fetch: handler };
