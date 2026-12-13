package ru.mealplan

import android.content.Context
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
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

internal data class CookedEvent(val eventId: String, val recipeId: Int, val cookedAtMillis: Long)

internal class LocalMenuStore(context: Context, accountId: String?) {
    private val fileName = accountId?.let { "meal_plan_$it" } ?: "meal_plan"
    private val legacy = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
    private val database = object : SQLiteOpenHelper(context, "$fileName.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE state (id INTEGER PRIMARY KEY, body TEXT NOT NULL)")
            db.execSQL("CREATE TABLE cooked_queue (id TEXT PRIMARY KEY, recipe_id INTEGER NOT NULL, cooked_at INTEGER NOT NULL)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    fun clear() {
        val db = database.writableDatabase
        legacy.edit().clear().commit()
        db.beginTransaction()
        try {
            db.delete("state", null, null)
            db.delete("cooked_queue", null, null)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun close() = database.close()

    fun pendingCooked(): List<CookedEvent> = database.readableDatabase
        .query("cooked_queue", arrayOf("id", "recipe_id", "cooked_at"), null, null, null, null, "cooked_at").use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(CookedEvent(cursor.getString(0), cursor.getInt(1), cursor.getLong(2)))
            }
        }

    fun acknowledgeCooked(id: String) {
        database.writableDatabase.delete("cooked_queue", "id = ?", arrayOf(id))
    }

    fun load(): LocalMenuState {
        val stored = database.readableDatabase.query("state", arrayOf("body"), "id = 1", null, null, null, null)
            .use { if (it.moveToFirst()) it.getString(0) else null }
        val data = (stored ?: legacy.getString("state", null))?.let(::JSONObject) ?: return LocalMenuState()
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

    fun save(state: LocalMenuState, cooked: CookedEvent? = null) {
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

        val db = database.writableDatabase
        db.beginTransaction()
        try {
            db.replaceOrThrow("state", null, ContentValues().apply {
                put("id", 1)
                put("body", data.toString())
            })
            if (cooked != null)
                db.insertOrThrow("cooked_queue", null, ContentValues().apply {
                    put("id", cooked.eventId)
                    put("recipe_id", cooked.recipeId)
                    put("cooked_at", cooked.cookedAtMillis)
                })
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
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
