package com.smartkitchen.ai.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

object Matching {
    private val noise = setOf("fresh", "frozen", "raw", "chopped", "sliced", "diced", "minced", "large", "small", "medium", "boneless", "skinless", "ripe",
        "breast", "thigh", "fillet", "clove", "leaf", "leave", "whole", "dried", "ground")
    /** Words that turn an ingredient into a different food ("coconut milk" is not "milk"). */
    private val changes = setOf("coconut", "almond", "soy", "oat", "peanut", "sweet", "bell", "spring", "cashew")

    private fun singular(w: String) = when {
        w.endsWith("oes") -> w.dropLast(2)
        w.endsWith("ies") -> w.dropLast(3) + "y"
        w.endsWith("s") && !w.endsWith("ss") && w.length > 3 && w != "hummus" -> w.dropLast(1)
        else -> w
    }

    private fun tokens(name: String): List<String> {
        val all = name.lowercase().substringBefore('(').substringBefore(',').split(Regex("[^a-z']+"))
            .filter { it.isNotBlank() }.map { singular(it) }
        return all.filter { it !in noise }.ifEmpty { all }
    }

    fun key(name: String) = tokens(name).joinToString(" ")

    fun same(a: String, b: String): Boolean {
        val x = tokens(a)
        val y = tokens(b)
        if (x.isEmpty() || y.isEmpty()) return key(a) == key(b) && a.trim().equals(b.trim(), true)
        if (x.last() != y.last()) return false
        val (short, long) = if (x.size <= y.size) x.toSet() to y.toSet() else y.toSet() to x.toSet()
        return long.containsAll(short) && (long - short).none { it in changes }
    }
}

object Units {
    fun toGrams(quantity: Double, unit: String, name: String): Double = quantity * when (unit.lowercase()) {
        "g" -> 1.0
        "kg" -> 1000.0
        "ml" -> 1.0
        "l" -> 1000.0
        "cup" -> 240.0
        "tbsp" -> 15.0
        "tsp" -> 5.0
        else -> IngredientDb.find(name)?.pieceGrams ?: 100.0
    }

    fun format(q: Double): String = if (q % 1.0 == 0.0) q.toLong().toString() else "%.1f".format(java.util.Locale.US, q)
}

data class Availability(val available: List<RecipeIngredient>, val missing: List<RecipeIngredient>) {
    val onlyMine get() = missing.isEmpty()
}

object Kitchen {
    fun daysLeft(item: Ingredient, today: LocalDate): Long? =
        item.expiry.takeIf { it.isNotBlank() }?.let { runCatching { ChronoUnit.DAYS.between(today, LocalDate.parse(it)) }.getOrNull() }

    fun usable(items: List<Ingredient>, today: LocalDate) = items.filter { (daysLeft(it, today) ?: 0) >= 0 }

    /** Splits a recipe into what the kitchen covers and what still has to be bought. */
    fun availability(recipe: Recipe, inventory: List<Ingredient>, today: LocalDate): Availability {
        val stock = usable(inventory, today)
        val available = mutableListOf<RecipeIngredient>()
        val missing = mutableListOf<RecipeIngredient>()
        for (need in recipe.ingredients) {
            if (Matching.key(need.name) in setOf("water", "ice", "hot water", "cold water", "warm water")) {
                available += need
                continue
            }
            val owned = stock.filter { Matching.same(it.name, need.name) }
            val have = owned.sumOf { Units.toGrams(it.quantity, it.unit, it.name) }
            val wanted = if (need.grams > 0) need.grams else Units.toGrams(need.quantity, need.unit, need.name)
            when {
                // A quantity of zero means "I have it, amount unknown".
                owned.any { it.quantity <= 0 } || (owned.isNotEmpty() && have >= wanted * 0.9) -> available += need
                need.optional -> Unit
                owned.isEmpty() -> missing += need
                else -> {
                    val short = 1 - have / wanted
                    missing += need.copy(quantity = Math.round(need.quantity * short * 10) / 10.0, grams = wanted * short)
                }
            }
        }
        return Availability(available, missing)
    }

    /** Adds only what is missing, merging with unpurchased entries without double counting. */
    fun addToShopping(list: List<ShoppingItem>, missing: List<RecipeIngredient>, newId: () -> String): List<ShoppingItem> {
        val out = list.toMutableList()
        for (m in missing) {
            val i = out.indexOfFirst { !it.purchased && Matching.same(it.name, m.name) }
            if (i < 0) {
                out += ShoppingItem(newId(), m.name, m.quantity, m.unit, m.category)
            } else {
                val old = out[i]
                if (old.unit == m.unit) out[i] = old.copy(quantity = maxOf(old.quantity, m.quantity))
            }
        }
        return out
    }
}

object Health {
    fun sum(items: List<Nutrients>): Nutrients {
        fun add(f: (Nutrients) -> Double?) = items.mapNotNull(f).takeIf { it.isNotEmpty() }?.sum()
        return Nutrients(add { it.calories }, add { it.proteinG }, add { it.carbsG }, add { it.fatG }, add { it.saturatedFatG },
            add { it.fibreG }, add { it.sugarG }, add { it.sodiumMg }, add { it.cholesterolMg })
    }

    /** Plain threshold checks on per-serving values. General guidance, not medical advice. */
    fun suitability(n: Nutrition?): List<String> {
        val p = n?.perServing ?: return listOf("Nutrition not available yet.")
        if (n.coverage < 0.8) return listOf("Too many ingredients could not be matched to judge suitability.")
        val out = mutableListOf<String>()
        p.calories?.let { out += if (it <= 500) "Weight management: moderate energy (${it.toInt()} kcal per serving)." else "Weight management: energy dense (${it.toInt()} kcal). Consider a smaller portion." }
        p.proteinG?.let { if (it >= 20) out += "Good protein source (${it.toInt()} g per serving)." }
        p.fibreG?.let { if (it >= 6) out += "High in fibre (${it.toInt()} g per serving)." }
        p.saturatedFatG?.let { out += if (it <= 5) "Heart health: saturated fat is modest." else "Heart health: saturated fat is high. Use less butter, ghee or fatty meat." }
        p.sodiumMg?.let { out += if (it <= 600) "Sodium is moderate (${it.toInt()} mg)." else "Sodium is high (${it.toInt()} mg). Reduce salt and salty sauces." }
        return out
    }

    /** Higher is a better fit: kitchen coverage first, then the chosen goals. */
    fun score(recipe: Recipe, availability: Availability, prefs: Preferences): Double {
        var s = availability.available.size.toDouble() / maxOf(1, recipe.ingredients.size) * 10 - availability.missing.size
        val n = recipe.nutrition?.perServing ?: return s
        val protein = n.proteinG ?: 0.0
        val kcal = n.calories ?: 0.0
        if ("High protein" in prefs.goals || "Muscle building" in prefs.goals) s += protein / 10
        if ("Low calorie" in prefs.goals || "Weight loss" in prefs.goals) s -= kcal / 200
        if ("Low carbohydrate" in prefs.goals) s -= (n.carbsG ?: 0.0) / 20
        return s
    }
}

data class Parsed(val name: String, val quantity: Double, val unit: String)

/** Parses typed or spoken text such as "2 tomatoes, one onion and 200 g chicken". */
object QuickParse {
    private val numbers = mapOf("a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0,
        "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0, "twelve" to 12.0, "dozen" to 12.0, "half" to 0.5)
    private val units = mapOf("g" to "g", "gram" to "g", "grams" to "g", "kg" to "kg", "kilo" to "kg", "kilos" to "kg", "kilogram" to "kg", "kilograms" to "kg",
        "ml" to "ml", "l" to "l", "liter" to "l", "liters" to "l", "litre" to "l", "litres" to "l", "cup" to "cup", "cups" to "cup",
        "tbsp" to "tbsp", "tablespoon" to "tbsp", "tablespoons" to "tbsp", "tsp" to "tsp", "teaspoon" to "tsp", "teaspoons" to "tsp",
        "piece" to "piece", "pieces" to "piece", "pcs" to "piece")

    fun parse(text: String): List<Parsed> = text.split(Regex("\\n|;|,|\\band\\b", RegexOption.IGNORE_CASE)).mapNotNull { one(it) }

    fun one(raw: String): Parsed? {
        val words = raw.trim().trimEnd('.').replace(Regex("(\\d)([a-zA-Z])"), "$1 $2").split(Regex("\\s+")).filter { it.isNotBlank() }.toMutableList()
        if (words.isEmpty()) return null
        var quantity: Double? = words[0].toDoubleOrNull() ?: numbers[words[0].lowercase()]
        if (quantity != null) words.removeAt(0)
        if (words.firstOrNull()?.lowercase() in setOf("a", "an", "dozen") && quantity != null) {
            if (words[0].lowercase() == "dozen") quantity *= 12
            words.removeAt(0)
        }
        val unit = words.firstOrNull()?.lowercase()?.let { units[it] }
        if (unit != null) words.removeAt(0)
        if (words.firstOrNull()?.lowercase() == "of") words.removeAt(0)
        val name = words.joinToString(" ").trim()
        if (name.isEmpty()) return null
        val known = IngredientDb.find(name)
        // Without a number we know the item is there but not how much.
        return Parsed(known?.name ?: name.replaceFirstChar { it.uppercase() }, quantity ?: 0.0, unit ?: known?.unit ?: "piece")
    }
}
