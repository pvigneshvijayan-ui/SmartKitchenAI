package com.smartkitchen.ai.core

import kotlinx.serialization.Serializable

val CATEGORIES = listOf(
    "Vegetables", "Fruits", "Meat and Chicken", "Fish and Seafood", "Eggs and Dairy",
    "Rice and Grains", "Pulses and Legumes", "Spices and Seasonings", "Nuts and Seeds", "Oils and Other",
)
val UNITS = listOf("piece", "g", "kg", "ml", "l", "cup", "tbsp", "tsp")
val STATES = listOf("Fresh", "Frozen", "Packaged")
val SLOTS = listOf("Breakfast", "Lunch", "Evening snack", "Dinner")
val GOALS = listOf("Weight loss", "Muscle building", "High protein", "Low calorie", "Balanced diet", "Low carbohydrate", "Non-vegetarian")
val DIETS = listOf("Vegetarian", "Vegan", "Gluten-free")

@Serializable
data class Ingredient(
    val id: String,
    val name: String,
    val category: String = "Oils and Other",
    val quantity: Double = 1.0,
    val unit: String = "piece",
    val state: String = "Fresh",
    /** ISO date (yyyy-MM-dd) or empty. */
    val expiry: String = "",
    val photoPath: String = "",
)

@Serializable
data class RecipeIngredient(
    val name: String,
    val quantity: Double = 0.0,
    val unit: String = "",
    val grams: Double = 0.0,
    val usdaQuery: String = "",
    val optional: Boolean = false,
    val substitute: String = "",
    val category: String = "Oils and Other",
)

@Serializable
data class Step(
    val text: String,
    val temperatureC: Int = 0,
    val minutes: Int = 0,
    val timerSeconds: Int = 0,
    val illustrate: Boolean = false,
)

@Serializable
data class Nutrients(
    val calories: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val fatG: Double? = null,
    val saturatedFatG: Double? = null,
    val fibreG: Double? = null,
    val sugarG: Double? = null,
    val sodiumMg: Double? = null,
    val cholesterolMg: Double? = null,
)

@Serializable
data class Nutrition(
    val total: Nutrients = Nutrients(),
    val perServing: Nutrients = Nutrients(),
    val unmatched: List<String> = emptyList(),
    val incomplete: List<String> = emptyList(),
    val coverage: Double = 0.0,
    val source: String = "USDA FoodData Central",
)

@Serializable
data class Recipe(
    val id: String = "",
    val title: String,
    val description: String = "",
    val mealSlot: String = "",
    val isHealthyAlternative: Boolean = false,
    val prepMinutes: Int = 0,
    val cookMinutes: Int = 0,
    val difficulty: String = "Easy",
    val servings: Int = 2,
    val appearance: String = "",
    val ingredients: List<RecipeIngredient> = emptyList(),
    val steps: List<Step> = emptyList(),
    val healthTips: List<String> = emptyList(),
    val healthBenefits: List<String> = emptyList(),
    val highProteinSwap: String = "",
    val lowCalorieSwap: String = "",
    val heartTips: List<String> = emptyList(),
    val nutrition: Nutrition? = null,
    val createdAt: Long = 0,
    val favorite: Boolean = false,
    val personal: Boolean = false,
    val rating: Int = 0,
    val notes: String = "",
)

@Serializable
data class ShoppingItem(
    val id: String,
    val name: String,
    val quantity: Double = 0.0,
    val unit: String = "",
    val category: String = "Oils and Other",
    val purchased: Boolean = false,
)

@Serializable
data class Preferences(
    val goals: List<String> = listOf("Balanced diet"),
    val diet: List<String> = emptyList(),
    val allergies: List<String> = emptyList(),
    val servings: Int = 2,
    val calorieTarget: Int = 2000,
    val proteinTarget: Int = 75,
    val carbTarget: Int = 250,
    val fatTarget: Int = 70,
)

@Serializable
data class Eaten(val date: String, val recipeId: String, val title: String, val nutrients: Nutrients)

@Serializable
data class AppData(
    val name: String = "",
    val inventory: List<Ingredient> = emptyList(),
    val recipes: List<Recipe> = emptyList(),
    val shopping: List<ShoppingItem> = emptyList(),
    /** date -> slot -> recipe id */
    val plan: Map<String, Map<String, String>> = emptyMap(),
    val eaten: List<Eaten> = emptyList(),
    val preferences: Preferences = Preferences(),
    val updatedAt: Long = 0,
)
