package ru.mealplan

import android.os.Build
import android.os.SystemClock
import io.github.aakira.napier.Napier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

enum class Meal(val apiName: String, val label: String) {
    BREAKFAST("breakfast", "Завтрак"),
    LUNCH("lunch", "Обед"),
    SNACK("snack", "Полдник"),
    DINNER("dinner", "Ужин");

    companion object {
        fun fromApi(name: String): Meal = entries.first { it.apiName == name }
    }
}

data class Product(val id: Int, val name: String, val unit: String)
data class Ingredient(val productId: Int, val amount: BigDecimal)
data class Recipe(val id: Int, val name: String, val instructions: String, val ingredients: List<Ingredient>)
data class MealItem(val meal: Meal, val recipe: Recipe, val alternatives: List<Recipe>)
data class Purchase(val product: Product, val toBuy: BigDecimal)
data class Plan(val portions: Int, val meals: List<MealItem>, val shopping: List<Purchase>)

data class PlanOptions(
    val meals: Set<Meal>,
    val portions: Int,
    val stock: Map<Int, BigDecimal>,
    val excluded: Set<Int>,
    val preferred: Set<Int>
) {
    fun json() = JSONObject()
        .put("meals", JSONArray(meals.map { it.apiName }))
        .put("portions", portions)
        .put("stock", JSONArray(stock.map { (id, amount) ->
            JSONObject().put("productId", id).put("amount", amount)
        }))
        .put("excludedProductIds", JSONArray(excluded.toList()))
        .put("preferredProductIds", JSONArray(preferred.toList()))
}

class MealApi(baseUrl: String = defaultApiUrl()) {
    private val endpoint = URL(baseUrl)
    val serverAddress: String = "${endpoint.protocol}://${endpoint.host}" +
        if (endpoint.port != -1) ":${endpoint.port}" else ""

    suspend fun products(): List<Product> =
        JSONArray(request("/api/products")).objects(::parseProduct)

    suspend fun generate(options: PlanOptions): Plan =
        parsePlan(request("/api/plan", options.json()))

    suspend fun replace(options: PlanOptions, plan: Plan, meal: Meal, recipeId: Int): Plan {
        val selections = plan.meals.map { item ->
            JSONObject().put("meal", item.meal.apiName).put("recipeId", item.recipe.id)
        }
        val payload = JSONObject()
            .put("options", options.json())
            .put("selections", JSONArray(selections))
            .put("meal", meal.apiName)
            .put("recipeId", recipeId)
        return parsePlan(request("/api/plan/replace", payload))
    }

    private suspend fun request(path: String, payload: JSONObject? = null): String =
        withContext(Dispatchers.IO) {
            val method = if (payload == null) "GET" else "POST"
            val startedAt = SystemClock.elapsedRealtime()
            val target = "$method $serverAddress$path"
            Napier.d("→ $target", tag = LOG_TAG)
            val connection = URL(endpoint.toExternalForm().trimEnd('/') + path)
                .openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = 5_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Accept", "application/json")
                if (payload != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.outputStream.bufferedWriter(Charsets.UTF_8).use {
                        it.write(payload.toString())
                    }
                }
                val status = connection.responseCode
                val summary = "← $target — HTTP $status (${SystemClock.elapsedRealtime() - startedAt} мс)"
                if (status !in 200..299) {
                    Napier.w(summary, tag = LOG_TAG)
                    val error = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    }
                    val title = error?.let { runCatching { JSONObject(it).getString("title") }.getOrNull() }
                    throw ApiException(title ?: "Сервер вернул ошибку ($status).")
                }
                Napier.i(summary, tag = LOG_TAG)
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (error: SocketTimeoutException) {
                Napier.e("Истекло время ожидания: $target", error, tag = LOG_TAG)
                throw ApiException("Сервер $serverAddress не ответил вовремя.")
            } catch (error: IOException) {
                if (error is ApiException) throw error
                Napier.e("Ошибка подключения: $target", error, tag = LOG_TAG)
                throw ApiException("Не удалось подключиться к серверу $serverAddress.")
            } finally {
                connection.disconnect()
            }
        }

    private fun parsePlan(body: String): Plan {
        val data = JSONObject(body)
        val meals = data.getJSONArray("meals").objects {
            MealItem(
                Meal.fromApi(it.getString("meal")),
                parseRecipe(it.getJSONObject("recipe")),
                it.getJSONArray("alternatives").objects(::parseRecipe)
            )
        }
        val shopping = data.getJSONArray("shopping").objects {
            Purchase(parseProduct(it.getJSONObject("product")), it.getString("toBuy").toBigDecimal())
        }
        return Plan(data.getInt("portions"), meals, shopping)
    }

    private fun parseProduct(data: JSONObject): Product =
        Product(data.getInt("id"), data.getString("name"), data.getString("unit"))

    private fun parseRecipe(data: JSONObject): Recipe = Recipe(
        data.getInt("id"),
        data.getString("name"),
        data.getString("instructions"),
        data.getJSONArray("ingredients").objects {
            Ingredient(it.getInt("productId"), it.getString("amount").toBigDecimal())
        }
    )

    private fun <T> JSONArray.objects(read: (JSONObject) -> T): List<T> =
        List(length()) { read(getJSONObject(it)) }

    private companion object {
        const val LOG_TAG = "MealPlan.Api"
    }
}

class ApiException(message: String) : IOException(message)

private fun defaultApiUrl(): String = BuildConfig.API_URL.ifBlank {
    val host = if (Build.HARDWARE in setOf("ranchu", "goldfish")) "10.0.2.2" else "127.0.0.1"
    "http://$host:5270"
}
