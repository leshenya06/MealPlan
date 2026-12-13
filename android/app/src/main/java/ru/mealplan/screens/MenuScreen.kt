package ru.mealplan.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.mealplan.PlannerTab
import ru.mealplan.PlannerViewModel

@Composable
internal fun MenuScreen(planner: PlannerViewModel, modifier: Modifier = Modifier) {
    val local by planner.local
    val favorites by planner.favorites
    val busy by planner.busy
    val openRecipe by planner.openSavedRecipe
    val menu = local.menu

    if (menu == null) {
        Column(modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Меню ещё не подтверждено.")
            OutlinedButton(onClick = { planner.setTab(PlannerTab.BUILD) }) { Text("Подобрать меню") }
        }
        return
    }

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Меню на день", style = MaterialTheme.typography.titleLarge)
            Text("Порций на блюдо: ${menu.plan.portions}", style = MaterialTheme.typography.bodyMedium)
        }
        items(menu.plan.meals, key = { it.meal.name }) { item ->
            MealCard(
                item = item,
                portions = menu.plan.portions,
                products = local.products,
                expanded = openRecipe == item.meal,
                onExpansionChange = { planner.setOpenSavedRecipe(if (it) item.meal else null) },
                enabled = !busy,
                isFavorite = item.recipe.id in favorites,
                onFavorite = { planner.toggleFavorite(item.recipe.id) }
            ) {
                if (item.meal in menu.cooked) {
                    Text("Приготовлено", color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge)
                } else {
                    OutlinedButton(onClick = { planner.setCooked(item) }) { Text("Отметить приготовленным") }
                }
            }
        }
    }
}
