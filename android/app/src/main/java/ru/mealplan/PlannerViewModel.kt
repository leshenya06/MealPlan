package ru.mealplan

import android.app.Application
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.math.BigDecimal

enum class Preference { NONE, PREFERRED, EXCLUDED }
enum class PlannerTab(val label: String) {
    BUILD("Подбор"), MENU("Меню"), SHOPPING("Покупки"), STOCK("Запасы")
}

class PlannerViewModel(application: Application) : AndroidViewModel(application) {
    private val api = MealApi()
    private val store = LocalMenuStore(application)

    private val _local = mutableStateOf(restore())
    internal val local: State<LocalMenuState> = _local

    private val _meals = mutableStateOf(Meal.entries.toSet())
    val meals: State<Set<Meal>> = _meals

    private val _portions = mutableStateOf(1)
    val portions: State<Int> = _portions

    private val _plan = mutableStateOf<Plan?>(null)
    val plan: State<Plan?> = _plan

    private val _busy = mutableStateOf(false)
    val busy: State<Boolean> = _busy

    private val _error = mutableStateOf<String?>(null)
    val error: State<String?> = _error

    private val _actionError = mutableStateOf<String?>(null)
    val actionError: State<String?> = _actionError

    private val _tab = mutableStateOf(PlannerTab.BUILD)
    val tab: State<PlannerTab> = _tab

    private val _replacement = mutableStateOf<MealItem?>(null)
    val replacement: State<MealItem?> = _replacement

    private val _confirmReplacement = mutableStateOf(false)
    val confirmReplacement: State<Boolean> = _confirmReplacement

    private val _expandedRecipes = mutableStateOf<Map<Meal, Int>>(emptyMap())
    val expandedRecipes: State<Map<Meal, Int>> = _expandedRecipes

    private val _openSavedRecipe = mutableStateOf<Meal?>(null)
    val openSavedRecipe: State<Meal?> = _openSavedRecipe

    private var lastOptions: PlanOptions? = null
    private var draftRevision = 0

    init { loadProducts() }

    fun loadProducts() = request {
        val products = api.products()
        setLocal(_local.value.copy(products = products))
    }

    fun setTab(value: PlannerTab) {
        _tab.value = value
        setActionError(null)
    }

    fun setReplacement(value: MealItem?) {
        _replacement.value = value
    }

    fun setConfirmReplacement(value: Boolean) {
        _confirmReplacement.value = value
    }

    fun setOpenSavedRecipe(value: Meal?) {
        _openSavedRecipe.value = value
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
        val state = _local.value
        setLocal(state.copy(stock = state.stock + (product.id to quantity)))
        clearPlan()
    }

    fun setPreference(product: Product, preference: Preference) {
        val state = _local.value
        setLocal(state.copy(preferences = state.preferences + (product.id to preference)))
        clearPlan()
    }

    fun confirmMenu() {
        if (_local.value.menu == null) saveMenu() else setConfirmReplacement(true)
    }

    fun saveMenu() {
        val current = _plan.value ?: return
        val saved = current.copy(meals = current.meals.map { it.copy(alternatives = emptyList()) })
        setLocal(_local.value.copy(menu = SavedMenu(saved)))
        setConfirmReplacement(false)
        setOpenSavedRecipe(null)
        clearPlan()
        setTab(PlannerTab.MENU)
    }

    fun setPurchased(purchase: Purchase, bought: Boolean) = changeInventory {
        val state = _local.value
        val menu = state.menu ?: return@changeInventory
        val planned = menu.plan.shopping.firstOrNull { it == purchase } ?: return@changeInventory
        val id = planned.product.id
        if ((id in menu.purchased) == bought) return@changeInventory
        val current = readStock(state, id)
        val quantity = if (bought) current + planned.toBuy else current - planned.toBuy
        if (quantity < BigDecimal.ZERO) {
            throw ApiException("В запасах уже меньше продукта «${planned.product.name}», чем было отмечено купленным.")
        }
        val purchased = if (bought) menu.purchased + id else menu.purchased - id
        setLocal(state.copy(stock = state.stock + (id to quantity.stockText()), menu = menu.copy(purchased = purchased)))
        clearPlan()
    }

    fun setCooked(item: MealItem) = changeInventory {
        val state = _local.value
        val menu = state.menu ?: return@changeInventory
        if (item !in menu.plan.meals || item.meal in menu.cooked) return@changeInventory
        val quantities = item.recipe.ingredients.groupBy { it.productId }.mapValues { (_, entries) ->
            entries.fold(BigDecimal.ZERO) { sum, entry -> sum + entry.amount } * menu.plan.portions.toBigDecimal()
        }
        val stock = quantities.mapValues { (id, needed) ->
            val remaining = readStock(state, id) - needed
            if (remaining < BigDecimal.ZERO) {
                val product = state.products.firstOrNull { it.id == id }?.name ?: "№ $id"
                throw ApiException("Для этого блюда не хватает продукта «$product». Проверьте покупки или запасы.")
            }
            remaining.stockText()
        }
        setLocal(state.copy(stock = state.stock + stock, menu = menu.copy(cooked = menu.cooked + item.meal)))
        clearPlan()
    }

    fun generate() = request {
        val state = _local.value
        val amounts = state.products.associate { it.id to readStock(state, it.id) }
            .filterValues { it > BigDecimal.ZERO }
        val options = PlanOptions(
            _meals.value, _portions.value, amounts,
            state.preferences.filterValues { it == Preference.EXCLUDED }.keys,
            state.preferences.filterValues { it == Preference.PREFERRED }.keys
        )
        val revision = draftRevision
        val result = api.generate(options)
        if (revision == draftRevision) {
            setPlan(result)
            lastOptions = options
        }
    }

    fun replace(meal: Meal, recipeId: Int) {
        val current = _plan.value ?: return
        val options = lastOptions ?: return
        setReplacement(null)
        request {
            val revision = draftRevision
            val result = api.replace(options, current, meal, recipeId)
            if (revision == draftRevision) setPlan(result)
        }
    }

    private fun readStock(state: LocalMenuState, id: Int): BigDecimal {
        val entry = state.stock[id].orEmpty().trim()
        if (entry.isEmpty()) return BigDecimal.ZERO
        val amount = entry.replace(',', '.').toBigDecimalOrNull()
        if (amount == null || amount < BigDecimal.ZERO ||
            amount > BigDecimal("1000000000000000000") || amount.stripTrailingZeros().scale() > 3) {
            val product = state.products.firstOrNull { it.id == id }?.name ?: "№ $id"
            throw ApiException("Проверьте запас продукта «$product».")
        }
        return amount
    }

    private fun restore(): LocalMenuState = try {
        store.load()
    } catch (error: Exception) {
        Napier.e("Не удалось прочитать локальное меню", error, tag = "MealPlan")
        LocalMenuState()
    }

    private fun setLocal(value: LocalMenuState) {
        store.save(value)
        _local.value = value
    }

    private fun setPlan(value: Plan?) { _plan.value = value }

    private fun setBusy(value: Boolean) { _busy.value = value }

    private fun setError(value: String?) { _error.value = value }

    private fun setActionError(value: String?) { _actionError.value = value }

    private fun setExpandedRecipes(value: Map<Meal, Int>) { _expandedRecipes.value = value }

    private fun clearPlan() {
        draftRevision++
        setPlan(null)
        setError(null)
        setReplacement(null)
        setExpandedRecipes(emptyMap())
        lastOptions = null
    }

    private fun changeInventory(operation: () -> Unit) {
        setActionError(null)
        try {
            operation()
        } catch (error: ApiException) {
            setActionError(error.message)
        }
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

private fun BigDecimal.stockText(): String = stripTrailingZeros().toPlainString().replace('.', ',')
