package ru.mealplan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import java.math.BigDecimal

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val planner = ViewModelProvider(this)[PlannerViewModel::class.java]
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xFF2C6148),
                primaryContainer = Color(0xFFD8EEDC),
                onPrimaryContainer = Color(0xFF143D29),
                background = Color(0xFFFAF8F1),
                surface = Color(0xFFFAF8F1),
                surfaceVariant = Color(0xFFEDEEE3)
            )) { PlannerScreen(planner) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlannerScreen(planner: PlannerViewModel) {
    var tab by rememberSaveable { mutableStateOf(0) }
    var replacement by remember { mutableStateOf<MealItem?>(null) }

    Scaffold { insets ->
        Column(Modifier.padding(insets).imePadding()) {
            Text("План питания", Modifier.padding(start = 20.dp, top = 14.dp, bottom = 10.dp),
                style = MaterialTheme.typography.headlineMedium)
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Меню") })
                Tab(tab == 1, onClick = { tab = 1 }, text = { Text("Запасы") })
            }
            if (planner.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            planner.error?.let {
                Text(it, Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.error)
            }

            val plan = planner.plan
            LazyColumn(
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (planner.products.isEmpty()) {
                    if (!planner.busy) item {
                        Text("Каталог продуктов недоступен.")
                        OutlinedButton(onClick = planner::loadProducts) { Text("Загрузить снова") }
                    }
                } else if (tab == 1) {
                    items(planner.products, key = { it.id }) { product ->
                        StockCard(product, planner)
                    }
                } else {
                    item { OptionsCard(planner) }
                    if (plan != null) {
                        item { Text("Меню на день", style = MaterialTheme.typography.titleLarge) }
                        items(plan.meals, key = { it.meal.name }) { item ->
                            MealCard(item, plan.portions, planner.products, !planner.busy) {
                                replacement = item
                            }
                        }
                        item { ShoppingCard(plan.shopping) }
                    }
                }
            }
        }
    }

    replacement?.let { item ->
        AlertDialog(
            onDismissRequest = { replacement = null },
            title = { Text("Заменить блюдо") },
            text = {
                LazyColumn {
                    items(item.alternatives, key = { it.id }) { recipe ->
                        TextButton(onClick = {
                            planner.replace(item.meal, recipe.id)
                            replacement = null
                        }) { Text(recipe.name) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { replacement = null }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun OptionsCard(planner: PlannerViewModel) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Приёмы пищи", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Meal.entries.forEach { meal ->
                    FilterChip(
                        selected = meal in planner.meals,
                        onClick = { planner.toggleMeal(meal) },
                        label = { Text(meal.label) },
                        enabled = !planner.busy
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Порций", Modifier.weight(1f))
                OutlinedButton(onClick = { planner.changePortions(-1) },
                    enabled = !planner.busy && planner.portions > 1) { Text("−") }
                Text(planner.portions.toString())
                OutlinedButton(onClick = { planner.changePortions(1) },
                    enabled = !planner.busy && planner.portions < 20) { Text("+") }
            }
            Button(onClick = planner::generate, enabled = !planner.busy && planner.meals.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()) { Text("Составить меню") }
        }
    }
}

@Composable
private fun StockCard(product: Product, planner: PlannerViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(product.name, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = planner.stock[product.id].orEmpty(),
                onValueChange = { planner.setStock(product, it) },
                label = { Text("В запасе, ${product.unit}") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                enabled = !planner.busy,
                modifier = Modifier.fillMaxWidth()
            )
            val choice = planner.preferences[product.id] ?: Preference.NONE
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(choice == Preference.PREFERRED, onClick = {
                    planner.setPreference(product,
                        if (choice == Preference.PREFERRED) Preference.NONE else Preference.PREFERRED)
                }, label = { Text("Любимый") }, enabled = !planner.busy)
                FilterChip(choice == Preference.EXCLUDED, onClick = {
                    planner.setPreference(product,
                        if (choice == Preference.EXCLUDED) Preference.NONE else Preference.EXCLUDED)
                }, label = { Text("Исключить") }, enabled = !planner.busy)
            }
        }
    }
}

@Composable
private fun MealCard(item: MealItem, portions: Int, products: List<Product>, enabled: Boolean,
                     onReplace: () -> Unit) {
    var showRecipe by remember(item.recipe.id) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.meal.label, color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge)
            Text(item.recipe.name, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { showRecipe = !showRecipe }) {
                    Text(if (showRecipe) "Свернуть" else "Рецепт")
                }
                if (item.alternatives.isNotEmpty()) {
                    TextButton(onClick = onReplace, enabled = enabled) { Text("Заменить") }
                }
            }
            if (showRecipe) {
                item.recipe.ingredients.forEach { ingredient ->
                    products.firstOrNull { it.id == ingredient.productId }?.let { product ->
                        Text("${product.name} — ${(ingredient.amount * portions.toBigDecimal()).display()} ${product.unit}")
                    }
                }
                Text(item.recipe.instructions)
            }
        }
    }
}

@Composable
private fun ShoppingCard(shopping: List<Purchase>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Список покупок", style = MaterialTheme.typography.titleLarge)
        if (shopping.isEmpty()) Text("Все продукты уже есть.")
        shopping.forEach { purchase ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(purchase.product.name, Modifier.weight(1f).padding(end = 8.dp))
                Text("${purchase.toBuy.display()} ${purchase.product.unit}")
            }
            HorizontalDivider()
        }
    }
}

private fun BigDecimal.display(): String = stripTrailingZeros().toPlainString().replace('.', ',')
