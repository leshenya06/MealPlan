package ru.mealplan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class SavedMenu(
    val plan: Plan,
    val purchased: Set<Int> = emptySet(),
    val cooked: Set<Meal> = emptySet()
)

internal data class LocalMenuState(
    val products: List<Product> = emptyList(),
    val stock: Map<Int, String> = emptyMap(),
    val preferences: Map<Int, Preference> = emptyMap(),
    val menu: SavedMenu? = null
)

internal class LocalMenuStore(context: Context) {
    private val storage = context.getSharedPreferences("meal_plan", Context.MODE_PRIVATE)

    fun load(): LocalMenuState {
        val data = storage.getString("state", null)?.let(::JSONObject) ?: return LocalMenuState()
        val stock = data.getJSONObject("stock")
        val preferences = data.getJSONObject("preferences")
        return LocalMenuState(
            products = data.getJSONArray("products").objects(::parseProduct),
            stock = stock.keys().asSequence().associate { it.toInt() to stock.getString(it) },
            preferences = preferences.keys().asSequence()
                .associate { it.toInt() to Preference.valueOf(preferences.getString(it)) },
            menu = data.optJSONObject("menu")?.let { menu ->
                val purchased = menu.getJSONArray("purchased")
                val cooked = menu.getJSONArray("cooked")
                SavedMenu(
                    plan = parsePlan(menu.getJSONObject("plan")),
                    purchased = (0 until purchased.length()).map(purchased::getInt).toSet(),
                    cooked = (0 until cooked.length()).map { Meal.fromApi(cooked.getString(it)) }.toSet()
                )
            }
        )
    }

    fun save(state: LocalMenuState) {
        val data = JSONObject()
            .put("products", JSONArray(state.products.map { it.json() }))
            .put("stock", JSONObject(state.stock.mapKeys { it.key.toString() }))
            .put("preferences", JSONObject(state.preferences.mapKeys { it.key.toString() }.mapValues { it.value.name }))
            .put("menu", state.menu?.let { menu ->
                JSONObject()
                    .put("plan", menu.plan.json())
                    .put("purchased", JSONArray(menu.purchased.toList()))
                    .put("cooked", JSONArray(menu.cooked.map { it.apiName }))
            })

        // One snapshot keeps the check marks and the corresponding stock changes together.
        storage.edit().putString("state", data.toString()).apply()
    }
}

private fun Product.json() = JSONObject().put("id", id).put("name", name).put("unit", unit)

private fun Recipe.json() = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("instructions", instructions)
    .put("ingredients", JSONArray(ingredients.map { ingredient ->
        JSONObject().put("productId", ingredient.productId).put("amount", ingredient.amount.toPlainString())
    }))

private fun Plan.json() = JSONObject()
    .put("portions", portions)
    .put("meals", JSONArray(meals.map { item ->
        JSONObject().put("meal", item.meal.apiName).put("recipe", item.recipe.json()).put("alternatives", JSONArray())
    }))
    .put("shopping", JSONArray(shopping.map { purchase ->
        JSONObject().put("product", purchase.product.json()).put("toBuy", purchase.toBuy.toPlainString())
    }))
