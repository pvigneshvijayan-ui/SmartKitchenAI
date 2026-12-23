// Nutrition is computed from ingredient grams and USDA FoodData Central values.
// The language model never supplies nutrient numbers.

export const NUTRIENTS = {
  calories: [1008, 2048, 2047], // kcal (Foundation foods often only carry Atwater values)
  proteinG: [1003],
  carbsG: [1005, 1050],
  fatG: [1004, 1085],
  saturatedFatG: [1258],
  fibreG: [1079, 2033],
  sugarG: [2000, 1063],
  sodiumMg: [1093],
  cholesterolMg: [1253],
};

const STOP = new Set(['and', 'or', 'the', 'of', 'with', 'fresh', 'a']);
const words = (s) =>
  String(s).toLowerCase().split(/[^a-z]+/).filter((w) => w && !STOP.has(w)).map((w) => w.replace(/(es|s)$/, ''));

export function scoreFood(query, description) {
  const q = words(query);
  const d = words(description);
  if (!q.length || !d.length) return 0;
  const hit = q.filter((w) => d.includes(w)).length;
  if (!d.slice(0, 3).some((w) => q.includes(w))) return 0; // head of the USDA name must agree
  let score = hit / q.length - d.length * 0.01;
  if (q[0] === d[0]) score += 0.2;
  // Penalise processed forms that the query did not ask for.
  for (const bad of ['dried', 'fried', 'canned', 'breaded', 'powder', 'babyfood', 'juice', 'cooked', 'pickled', 'sweetened']) {
    const b = words(bad)[0];
    if (d.includes(b) && !q.includes(b)) score -= 0.25;
  }
  if (d.includes('raw') && !q.includes('cooked')) score += 0.05;
  return score;
}

export function per100g(food) {
  const byId = new Map((food.foodNutrients ?? []).map((n) => [n.nutrientId ?? n.nutrient?.id, n.value ?? n.amount]));
  const out = {};
  for (const [key, ids] of Object.entries(NUTRIENTS)) {
    const id = ids.find((i) => typeof byId.get(i) === 'number');
    out[key] = id === undefined ? null : byId.get(id);
  }
  return out;
}

export function createUsda({ fetch, apiKey }) {
  const cache = new Map();
  return async function lookup(query) {
    const key = query.trim().toLowerCase();
    if (/^(water|ice|ice water)$/.test(key)) {
      return { fdcId: 0, description: 'Water', values: Object.fromEntries(Object.keys(NUTRIENTS).map((k) => [k, 0])) };
    }
    if (cache.has(key)) return cache.get(key);
    const res = await fetch(`https://api.nal.usda.gov/fdc/v1/foods/search?api_key=${encodeURIComponent(apiKey)}`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ query, dataType: ['Foundation', 'SR Legacy'], pageSize: 15 }),
      signal: AbortSignal.timeout(15000),
    });
    if (!res.ok) throw new Error(`USDA ${res.status}`);
    const { foods = [] } = await res.json();
    const best = foods
      .map((f) => ({ f, s: scoreFood(query, f.description), v: per100g(f) }))
      .filter((c) => c.s >= 0.45 && c.v.calories !== null)
      .sort((a, b) => b.s - a.s)[0];
    const hit = best ? { fdcId: best.f.fdcId, description: best.f.description, values: best.v } : null;
    if (cache.size > 5000) cache.clear();
    cache.set(key, hit);
    return hit;
  };
}

const round = (n) => Math.round(n * 10) / 10;

export async function calculateNutrition(ingredients, servings, lookup) {
  const total = Object.fromEntries(Object.keys(NUTRIENTS).map((k) => [k, 0]));
  const seen = Object.fromEntries(Object.keys(NUTRIENTS).map((k) => [k, 0]));
  const matched = [];
  const unmatched = [];
  let grams = 0;
  let matchedGrams = 0;
  const used = ingredients.filter((i) => !i.optional);
  const foods = await Promise.all(used.map((i) => lookup(i.usdaQuery || i.name).catch(() => null)));
  used.forEach((ing, idx) => {
    const g = Number(ing.grams) > 0 ? Number(ing.grams) : 0;
    grams += g;
    const food = foods[idx];
    if (!food || !g) {
      unmatched.push(ing.name);
      return;
    }
    matchedGrams += g;
    matched.push({ ingredient: ing.name, food: food.description, fdcId: food.fdcId, grams: g });
    for (const k of Object.keys(NUTRIENTS)) {
      if (food.values[k] !== null) {
        total[k] += (food.values[k] * g) / 100;
        seen[k] += 1;
      }
    }
  });
  const incomplete = Object.keys(NUTRIENTS).filter((k) => seen[k] < matched.length);
  const n = Math.max(1, servings || 1);
  const pack = (div) =>
    Object.fromEntries(Object.keys(NUTRIENTS).map((k) => [k, matched.length && seen[k] ? round(total[k] / div) : null]));
  return {
    total: pack(1),
    perServing: pack(n),
    matched,
    unmatched,
    incomplete,
    coverage: grams ? round(matchedGrams / grams) : 0,
    estimate: true,
    source: 'USDA FoodData Central',
  };
}
