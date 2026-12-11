package ru.mealplan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.math.BigDecimal

enum class Preference { NONE, PREFERRED, EXCLUDED }

class PlannerViewModel : ViewModel() {
    private val api = MealApi()

    var products by mutableStateOf<List<Product>>(emptyList())
        private set
    var meals by mutableStateOf(Meal.entries.toSet())
        private set
    var portions by mutableStateOf(1)
        private set
    var stock by mutableStateOf<Map<Int, String>>(emptyMap())
        private set
    var preferences by mutableStateOf<Map<Int, Preference>>(emptyMap())
        private set
    var plan by mutableStateOf<Plan?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var lastOptions: PlanOptions? = null

    init { loadProducts() }

    fun loadProducts() = request { products = api.products() }

    fun toggleMeal(meal: Meal) {
        meals = if (meal in meals) meals - meal else meals + meal
        clearPlan()
    }

    fun changePortions(delta: Int) {
        portions = (portions + delta).coerceIn(1, 20)
        clearPlan()
    }

    fun setStock(product: Product, quantity: String) {
        stock = stock + (product.id to quantity)
        clearPlan()
    }

    fun setPreference(product: Product, preference: Preference) {
        preferences = preferences + (product.id to preference)
        clearPlan()
    }

    fun generate() = request {
        val amounts = stock.filterValues { it.isNotBlank() }.mapValues { (id, entry) ->
            val amount = entry.trim().replace(',', '.').toBigDecimalOrNull()
            if (amount == null || amount < BigDecimal.ZERO ||
                amount > BigDecimal("100000") || amount.stripTrailingZeros().scale() > 3) {
                val product = products.first { it.id == id }
                throw ApiException("Проверьте запас продукта «${product.name}».")
            }
            amount
        }
        val options = PlanOptions(
            meals, portions, amounts,
            preferences.filterValues { it == Preference.EXCLUDED }.keys,
            preferences.filterValues { it == Preference.PREFERRED }.keys
        )
        plan = api.generate(options)
        lastOptions = options
    }

    fun replace(meal: Meal, recipeId: Int) {
        val current = plan ?: return
        val options = lastOptions ?: return
        request { plan = api.replace(options, current, meal, recipeId) }
    }

    private fun clearPlan() {
        plan = null
        lastOptions = null
        error = null
    }

    private fun request(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                operation()
            } catch (error: CancellationException) {
                throw error
            } catch (error: ApiException) {
                this@PlannerViewModel.error = error.message
            } catch (exception: Exception) {
                Napier.e("Не удалось обработать ответ от ${api.serverAddress}", exception, tag = "MealPlan")
                error = "Не удалось обработать ответ сервера ${api.serverAddress}."
            } finally {
                busy = false
            }
        }
    }
}
