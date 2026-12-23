package com.smartkitchen.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LogicTest {
    private val today = LocalDate.parse("2026-12-23")

    @Test fun matchingIgnoresFormButNotDifferentFoods() {
        assertTrue(Matching.same("Tomatoes", "tomato"))
        assertTrue(Matching.same("Chicken breast", "Chicken"))
        assertTrue(Matching.same("Basmati rice", "Rice"))
        assertTrue(Matching.same("garlic cloves", "Garlic"))
        assertTrue(Matching.same("Cloves", "clove"))
        assertFalse(Matching.same("Rice vinegar", "Rice"))
        assertFalse(Matching.same("Coconut milk", "Milk"))
        assertFalse(Matching.same("Sweet potato", "Potato"))
        assertFalse(Matching.same("Tomato paste", "Tomato"))
    }

    @Test fun availabilityReportsOnlyTheShortfallAndIgnoresExpired() {
        val recipe = Recipe(
            title = "t",
            ingredients = listOf(
                RecipeIngredient("Chicken", 300.0, "g", 300.0),
                RecipeIngredient("Onion", 1.0, "piece", 110.0),
                RecipeIngredient("Milk", 100.0, "ml", 100.0),
                RecipeIngredient("Water", 1.0, "cup", 240.0),
            ),
        )
        val stock = listOf(
            Ingredient("1", "Chicken", quantity = 200.0, unit = "g"),
            Ingredient("2", "Onion", quantity = 1.0),
            Ingredient("3", "Milk", quantity = 1.0, unit = "l", expiry = "2026-12-01"),
        )
        val a = Kitchen.availability(recipe, stock, today)
        assertEquals(listOf("Onion", "Water"), a.available.map { it.name })
        assertEquals(listOf("Chicken", "Milk"), a.missing.map { it.name })
        assertEquals(100.0, a.missing[0].quantity, 0.1)
    }

    @Test fun shoppingListDoesNotDuplicate() {
        var n = 0
        val missing = listOf(RecipeIngredient("Lemon", 1.0, "piece"))
        val once = Kitchen.addToShopping(emptyList(), missing) { "${n++}" }
        val twice = Kitchen.addToShopping(once, missing) { "${n++}" }
        assertEquals(1, twice.size)
        assertEquals(1.0, twice[0].quantity, 0.0)
    }

    @Test fun parsesTypedAndSpokenText() {
        val p = QuickParse.parse("2 tomatoes, one onion and 200g chicken, rice, half a kg of potatoes")
        assertEquals(listOf("Tomato", "Onion", "Chicken", "Rice", "Potato"), p.map { it.name })
        assertEquals(listOf(2.0, 1.0, 200.0, 0.0, 0.5), p.map { it.quantity })
        assertEquals(listOf("piece", "piece", "g", "g", "kg"), p.map { it.unit })
    }

    @Test fun suitabilityNeedsEnoughData() {
        val low = Nutrition(perServing = Nutrients(calories = 300.0), coverage = 0.4)
        assertTrue(Health.suitability(low).single().contains("could not be matched"))
    }
}
