package ru.mealplan

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.math.BigDecimal

enum class Preference { NONE, PREFERRED, EXCLUDED }
enum class PlannerTab { MENU, STOCK }

class PlannerViewModel : ViewModel() {
    private val api = MealApi()

    private val _products = mutableStateOf<List<Product>>(emptyList())
    val products: State<List<Product>> = _products

    private val _meals = mutableStateOf(Meal.entries.toSet())
    val meals: State<Set<Meal>> = _meals

    private val _portions = mutableStateOf(1)
    val portions: State<Int> = _portions

    private val _stock = mutableStateOf<Map<Int, String>>(emptyMap())
    val stock: State<Map<Int, String>> = _stock

    private val _preferences = mutableStateOf<Map<Int, Preference>>(emptyMap())
    val preferences: State<Map<Int, Preference>> = _preferences

    private val _plan = mutableStateOf<Plan?>(null)
    val plan: State<Plan?> = _plan

    private val _busy = mutableStateOf(false)
    val busy: State<Boolean> = _busy

    private val _error = mutableStateOf<String?>(null)
    val error: State<String?> = _error

    private val _tab = mutableStateOf(PlannerTab.MENU)
    val tab: State<PlannerTab> = _tab

    private val _replacement = mutableStateOf<MealItem?>(null)
    val replacement: State<MealItem?> = _replacement

    private val _expandedRecipes = mutableStateOf<Map<Meal, Int>>(emptyMap())
    val expandedRecipes: State<Map<Meal, Int>> = _expandedRecipes

    private var lastOptions: PlanOptions? = null

    init { loadProducts() }

    fun loadProducts() = request { setProducts(api.products()) }

    fun setTab(value: PlannerTab) {
        _tab.value = value
    }

    fun setReplacement(value: MealItem?) {
        _replacement.value = value
    }

    fun setRecipeExpanded(meal: Meal, recipeId: Int, expanded: Boolean) {
        val recipes = _expandedRecipes.value
        setExpandedRecipes(if (expanded) recipes + (meal to recipeId) else recipes - meal)
    }

    fun setMeals(value: Set<Meal>) {
        if (_meals.value == value) return
        _meals.value = value
        clearPlan()
    }

    fun setPortions(value: Int) {
        val portions = value.coerceIn(1, 20)
        if (_portions.value == portions) return
        _portions.value = portions
        clearPlan()
    }

    fun setStock(product: Product, quantity: String) {
        _stock.value = _stock.value + (product.id to quantity)
        clearPlan()
    }

    fun setPreference(product: Product, preference: Preference) {
        _preferences.value = _preferences.value + (product.id to preference)
        clearPlan()
    }

    private fun setProducts(value: List<Product>) {
        _products.value = value
    }

    private fun setPlan(value: Plan?) {
        _plan.value = value
    }

    private fun setBusy(value: Boolean) {
        _busy.value = value
    }

    private fun setError(value: String?) {
        _error.value = value
    }

    private fun setExpandedRecipes(value: Map<Meal, Int>) {
        _expandedRecipes.value = value
    }

    fun generate() = request {
        val amounts = _stock.value.filterValues { it.isNotBlank() }.mapValues { (id, entry) ->
            val amount = entry.trim().replace(',', '.').toBigDecimalOrNull()
            if (amount == null || amount < BigDecimal.ZERO ||
                amount > BigDecimal("100000") || amount.stripTrailingZeros().scale() > 3) {
                val product = _products.value.first { it.id == id }
                throw ApiException("Проверьте запас продукта «${product.name}».")
            }
            amount
        }
        val options = PlanOptions(
            _meals.value, _portions.value, amounts,
            _preferences.value.filterValues { it == Preference.EXCLUDED }.keys,
            _preferences.value.filterValues { it == Preference.PREFERRED }.keys
        )
        setPlan(api.generate(options))
        lastOptions = options
    }

    fun replace(meal: Meal, recipeId: Int) {
        val current = _plan.value ?: return
        val options = lastOptions ?: return
        setReplacement(null)
        request { setPlan(api.replace(options, current, meal, recipeId)) }
    }

    private fun clearPlan() {
        setPlan(null)
        setError(null)
        setReplacement(null)
        setExpandedRecipes(emptyMap())
        lastOptions = null
    }

    private fun request(operation: suspend () -> Unit) {
        if (_busy.value) return
        setBusy(true)
        setError(null)
        viewModelScope.launch {
            try {
                operation()
            } catch (error: CancellationException) {
                throw error
            } catch (error: ApiException) {
                setError(error.message)
            } catch (exception: Exception) {
                Napier.e("Не удалось обработать ответ от ${api.serverAddress}", exception, tag = "MealPlan")
                setError("Не удалось обработать ответ сервера ${api.serverAddress}.")
            } finally {
                setBusy(false)
            }
        }
    }
}
