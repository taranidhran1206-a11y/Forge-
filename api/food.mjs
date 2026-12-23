// Vercel: /api/food runs Forge's USDA FoodData Central lookup (the same code as netlify/functions/food.mjs).
// The key is USDA_API_KEY in the Vercel project's environment variables; without it, USDA's demo key is used.
import handler from "../netlify/functions/food.mjs";

export default { fetch: handler };
