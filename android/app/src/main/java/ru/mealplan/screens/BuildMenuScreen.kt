package ru.mealplan.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ru.mealplan.Meal
import ru.mealplan.MealItem
import ru.mealplan.PlannerViewModel
import ru.mealplan.Product
import java.math.BigDecimal

@Composable
internal fun BuildMenuScreen(planner: PlannerViewModel, modifier: Modifier = Modifier) {
    val plan by planner.plan
    val local by planner.local
    val favorites by planner.favorites
    val busy by planner.busy
    val expandedRecipes by planner.expandedRecipes

    if (local.products.isEmpty()) {
        Column(modifier.padding(20.dp)) {
            if (!busy) {
                Text("Каталог продуктов недоступен.")
                OutlinedButton(onClick = planner::loadProducts) { Text("Загрузить снова") }
            }
        }
        return
    }

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { OptionsCard(planner) }
        plan?.let { current ->
            item { Text("Меню на день", style = MaterialTheme.typography.titleLarge) }
            items(current.meals, key = { it.meal.name }) { item ->
                MealCard(
                    item = item,
                    portions = current.portions,
                    products = local.products,
                    expanded = expandedRecipes[item.meal] == item.recipe.id,
                    onExpansionChange = { planner.setRecipeExpanded(item.meal, item.recipe.id, it) },
                    enabled = !busy,
                    onReplace = { planner.setReplacement(item) },
                    isFavorite = item.recipe.id in favorites,
                    onFavorite = { planner.toggleFavorite(item.recipe.id) }
                )
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Купить к этому меню", style = MaterialTheme.typography.titleLarge)
                    if (current.shopping.isEmpty()) Text("Все продукты уже есть.")
                    current.shopping.forEach { purchase ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(purchase.product.name, Modifier.weight(1f).padding(end = 8.dp))
                            Text("${purchase.toBuy.display()} ${purchase.product.unit}")
                        }
                    }
                    Button(onClick = planner::confirmMenu, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Подтвердить меню")
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionsCard(planner: PlannerViewModel) {
    val meals by planner.meals
    val busy by planner.busy
    val portions by planner.portions

    OutlinedCard(Modifier.fillMaxWidth(), colors = menuCardColors()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Приёмы пищи", style = MaterialTheme.typography.titleMedium)
            Column {
                Meal.entries.forEach { meal ->
                    val checked = meal in meals
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                            value = checked,
                            enabled = !busy,
                            role = Role.Checkbox,
                            onValueChange = { selected ->
                                planner.setMeals(if (selected) meals + meal else meals - meal)
                            }
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null, enabled = !busy)
                        Text(meal.label)
                    }
                }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Порций", Modifier.weight(1f))
                OutlinedButton(onClick = { planner.setPortions(portions - 1) },
                    enabled = !busy && portions > 1) { Text("−") }
                Text(portions.toString())
                OutlinedButton(onClick = { planner.setPortions(portions + 1) },
                    enabled = !busy && portions < 20) { Text("+") }
            }
            Button(onClick = planner::generate, enabled = !busy && meals.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()) { Text("Составить меню") }
        }
    }
}

@Composable
internal fun MealCard(item: MealItem, portions: Int, products: List<Product>, expanded: Boolean,
                     onExpansionChange: (Boolean) -> Unit, enabled: Boolean, onReplace: () -> Unit = {},
                     isFavorite: Boolean = false, onFavorite: (() -> Unit)? = null, footer: @Composable () -> Unit = {}) {
    Card(Modifier.fillMaxWidth(), colors = menuCardColors()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.meal.label, color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
            Text(item.recipe.name, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onExpansionChange(!expanded) }) {
                    Text(if (expanded) "Свернуть" else "Рецепт")
                }
                if (item.alternatives.isNotEmpty()) {
                    TextButton(onClick = onReplace, enabled = enabled) { Text("Заменить") }
                }
            }
            if (expanded) {
                item.recipe.ingredients.forEach { ingredient ->
                    products.firstOrNull { it.id == ingredient.productId }?.let { product ->
                        Text("${product.name} — ${(ingredient.amount * portions.toBigDecimal()).display()} ${product.unit}")
                    }
                }
                Text(item.recipe.instructions)
                if (onFavorite != null) {
                    TextButton(onClick = onFavorite, enabled = enabled) {
                        Text(if (isFavorite) "Убрать из избранного" else "В избранное")
                    }
                }
            }
            footer()
        }
    }
}

@Composable
internal fun menuCardColors() = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)

internal fun BigDecimal.display(): String = stripTrailingZeros().toPlainString().replace('.', ',')
