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

    suspend fun generate(options: PlanOptions, token: String): Plan =
        parsePlan(JSONObject(request("/api/plan", options.json(), bearer = token)))

    suspend fun replace(options: PlanOptions, plan: Plan, meal: Meal, recipeId: Int, token: String): Plan {
        val selections = plan.meals.map { item ->
            JSONObject().put("meal", item.meal.apiName).put("recipeId", item.recipe.id)
        }
        val payload = JSONObject()
            .put("options", options.json())
            .put("selections", JSONArray(selections))
            .put("meal", meal.apiName)
            .put("recipeId", recipeId)
        return parsePlan(JSONObject(request("/api/plan/replace", payload, bearer = token)))
    }

    suspend fun register(login: String, name: String, password: String) {
        request("/api/accounts/register", credentials(login, password).put("displayName", name))
    }

    internal suspend fun login(login: String, password: String): AccountSession =
        parseSession(JSONObject(request("/api/accounts/login", credentials(login, password))))

    internal suspend fun refresh(token: String): AccountSession =
        parseSession(JSONObject(request("/api/accounts/refresh", JSONObject().put("refreshToken", token))))

    internal suspend fun update(token: String, login: String, name: String, password: String, newPassword: String?): AccountProfile {
        val body = JSONObject().put("login", login).put("displayName", name).put("currentPassword", password)
        if (newPassword != null) body.put("newPassword", newPassword)
        return parseProfile(JSONObject(request("/api/accounts/me", body, "PUT", token)))
    }

    suspend fun logout(token: String) {
        request("/api/accounts/logout", method = "POST", bearer = token)
    }

    suspend fun deleteAccount(token: String, password: String) {
        request("/api/accounts/me", JSONObject().put("password", password), "DELETE", token)
    }

    internal suspend fun sendCooked(token: String, event: CookedEvent) {
        request("/api/meals/cooked", JSONObject().put("eventId", event.eventId)
            .put("recipeId", event.recipeId).put("cookedAtMillis", event.cookedAtMillis), bearer = token)
    }

    suspend fun favoriteIds(token: String): Set<Int> {
        val favorites = JSONArray(request("/api/meals/favorites", bearer = token))
        return List(favorites.length()) { favorites.getInt(it) }.toSet()
    }

    suspend fun setFavorite(token: String, recipeId: Int, favorite: Boolean) {
        request("/api/meals/favorites/$recipeId", method = if (favorite) "PUT" else "DELETE", bearer = token)
    }

    private fun credentials(login: String, password: String) = JSONObject().put("login", login).put("password", password)

    private suspend fun request(
        path: String, payload: JSONObject? = null, method: String = if (payload == null) "GET" else "POST",
        bearer: String? = null
    ): String =
        withContext(Dispatchers.IO) {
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
                if (bearer != null) connection.setRequestProperty("Authorization", "Bearer $bearer")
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
                    val problem = error?.let { runCatching { JSONObject(it) }.getOrNull() }
                    val title = problem?.optString("title")?.takeIf { it.isNotBlank() }
                    val challenge = connection.getHeaderField("WWW-Authenticate")
                    val sessionExpired = bearer != null && status == 401 &&
                        (challenge?.startsWith("Bearer", ignoreCase = true) == true || title == SESSION_EXPIRED)
                    throw ApiException(
                        if (sessionExpired) SESSION_EXPIRED else title ?: "Сервер вернул ошибку ($status).",
                        status, sessionExpired, problem?.optString("type")
                    )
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

    private companion object {
        const val LOG_TAG = "MealPlan.Api"
        const val SESSION_EXPIRED = "Сеанс завершён. Войдите снова."
    }
}

internal fun parsePlan(data: JSONObject): Plan {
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

internal fun parseProduct(data: JSONObject): Product =
    Product(data.getInt("id"), data.getString("name"), data.getString("unit"))

private fun parseRecipe(data: JSONObject): Recipe = Recipe(
    data.getInt("id"),
    data.getString("name"),
    data.getString("instructions"),
    data.getJSONArray("ingredients").objects {
        Ingredient(it.getInt("productId"), it.getString("amount").toBigDecimal())
    }
)

internal fun <T> JSONArray.objects(read: (JSONObject) -> T): List<T> =
    List(length()) { read(getJSONObject(it)) }


class ApiException(
    message: String,
    val status: Int? = null,
    internal val sessionExpired: Boolean = false,
    internal val problemType: String? = null
) : IOException(message)

private fun defaultApiUrl(): String = BuildConfig.API_URL.ifBlank {
    val host = if (Build.HARDWARE in setOf("ranchu", "goldfish")) "10.0.2.2" else "127.0.0.1"
    "http://$host:5270"
}
