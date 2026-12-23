package com.smartkitchen.ai.core

data class Known(val name: String, val category: String, val unit: String, val pieceGrams: Double = 100.0)

/** Built-in searchable ingredient list. Format per entry: name[:piece weight in grams]. */
object IngredientDb {
    private fun group(category: Int, unit: String, items: String) = items.split(",").map {
        val parts = it.trim().split(":")
        val grams = parts.getOrNull(1)?.toDouble()
        Known(parts[0], CATEGORIES[category], if (grams != null) "piece" else unit, grams ?: 100.0)
    }

    val all: List<Known> =
        group(0, "g", "Tomato:120,Onion:110,Potato:170,Sweet potato:130,Carrot:60,Cucumber:200,Bell pepper:120,Eggplant:450,Zucchini:200,Garlic:4,Green chili:5,Spinach,Lettuce,Cabbage,Cauliflower,Broccoli,Mushroom,Okra,Green beans,Pumpkin,Beetroot:80,Celery,Spring onion:15,Sweet corn,Molokhia,Kale") +
        group(0, "g", "Ginger,Coriander leaves,Parsley,Mint,Radish") +
        group(1, "g", "Apple:180,Banana:120,Orange:130,Lemon:60,Lime:45,Mango:300,Dates:8,Avocado:150,Grapes,Strawberry,Pomegranate:250,Pineapple,Watermelon,Kiwi:70,Pear:170,Blueberries,Papaya,Peach:150") +
        group(2, "g", "Chicken,Chicken breast,Chicken thigh,Minced beef,Beef,Lamb,Mutton,Turkey,Minced chicken,Beef sausage") +
        group(3, "g", "Fish,Salmon,Tuna,Hammour,Shrimp,Sardines,Mackerel,Tilapia,Cod,Squid,Crab") +
        group(4, "g", "Egg:50,Milk,Yogurt,Greek yogurt,Cheese,Cheddar cheese,Feta cheese,Mozzarella,Paneer,Butter,Ghee,Cream,Labneh") +
        group(5, "g", "Rice,Basmati rice,Brown rice,Oats,Wheat flour,Pasta,Noodles,Bread,Pita bread:60,Quinoa,Bulgur,Couscous,Freekeh,Semolina,Tortilla:50") +
        group(6, "g", "Lentils,Red lentils,Chickpeas,Kidney beans,Black beans,Fava beans,White beans,Green peas,Mung beans,Tofu") +
        group(7, "g", "Salt,Black pepper,Cumin,Coriander powder,Turmeric,Chili powder,Paprika,Cinnamon,Cardamom,Cloves,Garam masala,Curry powder,Oregano,Thyme,Za'atar,Sumac,Bay leaf,Seven spices,Saffron") +
        group(8, "g", "Almonds,Cashews,Walnuts,Peanuts,Pistachios,Sesame seeds,Chia seeds,Flax seeds,Pumpkin seeds,Sunflower seeds") +
        group(9, "ml", "Olive oil,Sunflower oil,Coconut oil,Vinegar,Soy sauce,Coconut milk,Vegetable stock,Honey,Tahini,Tomato paste,Canned tomatoes,Sugar,Peanut butter")

    // First entry wins, so "chicken" resolves to Chicken rather than Minced chicken.
    private val byKey = all.asReversed().associateBy { Matching.key(it.name) }
    private val byName = all.associateBy { it.name.lowercase() }

    fun find(name: String): Known? {
        val n = name.trim().lowercase()
        return byName[n] ?: byName[n.removeSuffix("es")] ?: byName[n.removeSuffix("s")] ?: byKey[Matching.key(name)]
    }

    fun search(query: String, category: String? = null): List<Known> {
        val q = query.trim().lowercase()
        return all.filter { (category == null || it.category == category) && it.name.lowercase().contains(q) }
            .sortedBy { !it.name.lowercase().startsWith(q) }
    }
}
