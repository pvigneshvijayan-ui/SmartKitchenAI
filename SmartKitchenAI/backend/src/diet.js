// Hard safety net: recipes that break a diet or allergy rule are dropped,
// whatever the model claims.

const MEAT = /\b(chicken|beef|lamb|mutton|pork|bacon|ham|turkey|duck|veal|goat|sausage|salami|pepperoni|gelatin|gelatine|lard|meat|mince)\b/;
const FISH = /\b(fish|salmon|tuna|sardine|mackerel|cod|hammour|tilapia|anchovy|anchovies|shrimp|prawn|crab|lobster|squid|mussel|oyster|clam|scallop|seafood)s?\b/;
const DAIRY = /\b(milk|cheese|butter|ghee|yogurt|yoghurt|cream|paneer|labneh|whey|casein|laban)\b/;
const EGG = /\b(egg|eggs|mayonnaise)\b/;
const HONEY = /\bhoney\b/;
const GLUTEN = /\b(wheat|flour|bread|pasta|spaghetti|macaroni|noodles?|couscous|bulgur|barley|rye|semolina|pita|tortillas?|breadcrumbs?|soy sauce|freekeh|seitan)\b/;
const PLANT_DAIRY = /\b(coconut|almond|soy|oat|rice|cashew) (milk|cream|yogurt|yoghurt)\b|\b(peanut|almond|cashew|cocoa|shea) butter\b|\bbutter (beans?|lettuce)\b|\bcream of tartar\b|\bvegan (cheese|butter|yogurt|mayonnaise)\b/g;
const GF_SAFE = /\bgluten[- ]free [a-z ]+|\b(rice|chickpea|almond|corn|coconut|gram|buckwheat) (flour|noodles?|pasta|bread|tortillas?)\b/g;
const STOCK = /\b(vegetable|mushroom) (stock|broth)\b/g;

export function violates(recipe, prefs = {}) {
  const diet = new Set((prefs.diet ?? []).map((d) => d.toLowerCase()));
  const allergies = (prefs.allergies ?? []).map((a) => a.toLowerCase().trim()).filter(Boolean);
  for (const ing of recipe.ingredients ?? []) {
    const name = String(ing.name).toLowerCase().replace(STOCK, 'stock');
    const vegan = diet.has('vegan');
    if ((vegan || diet.has('vegetarian')) && (MEAT.test(name) || FISH.test(name))) return `${ing.name} is not vegetarian`;
    if (vegan) {
      const n = name.replace(PLANT_DAIRY, '');
      if (DAIRY.test(n) || EGG.test(n) || HONEY.test(n)) return `${ing.name} is not vegan`;
    }
    if (diet.has('gluten-free') && GLUTEN.test(name.replace(GF_SAFE, ''))) return `${ing.name} may contain gluten`;
    for (const a of allergies) {
      const stem = a.replace(/s$/, '');
      if (name.includes(stem)) return `${ing.name} matches allergy "${a}"`;
      if (stem === 'dairy' && DAIRY.test(name.replace(PLANT_DAIRY, ''))) return `${ing.name} is dairy`;
      if ((stem === 'shellfish' || stem === 'fish') && FISH.test(name)) return `${ing.name} matches allergy "${a}"`;
      if (stem === 'gluten' && GLUTEN.test(name.replace(GF_SAFE, ''))) return `${ing.name} may contain gluten`;
      if (stem === 'nut' && /\b(almond|cashew|walnut|pistachio|pecan|hazelnut|peanut)s?\b/.test(name)) return `${ing.name} is a nut`;
    }
  }
  return null;
}
