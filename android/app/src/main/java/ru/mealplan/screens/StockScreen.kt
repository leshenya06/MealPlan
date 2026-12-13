package ru.mealplan.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.mealplan.PlannerViewModel
import ru.mealplan.Preference
import ru.mealplan.Product
import ru.mealplan.visibleStockProducts

@Composable
internal fun StockScreen(planner: PlannerViewModel, modifier: Modifier = Modifier) {
    val local by planner.local
    val busy by planner.busy
    var query by rememberSaveable { mutableStateOf("") }
    var editingProduct by remember { mutableStateOf<Int?>(null) }
    var stockAtEditStart by remember { mutableStateOf<Map<Int, String>?>(null) }

    if (local.products.isEmpty()) {
        Column(modifier.padding(20.dp)) {
            if (!busy) {
                Text("Каталог продуктов недоступен.")
                OutlinedButton(onClick = planner::loadProducts) { Text("Загрузить снова") }
            }
        }
        return
    }

    val sortStock = stockAtEditStart ?: local.stock
    val products = remember(local.products, sortStock, query) {
        visibleStockProducts(local.products, sortStock, query)
    }
    Column(modifier) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Поиск по названию") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)
        )
        if (products.isEmpty()) {
            Text("Продукты не найдены.", Modifier.padding(20.dp))
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(products, key = { it.id }) { product ->
                StockCard(
                    product = product,
                    amount = local.stock[product.id].orEmpty(),
                    choice = local.preferences[product.id] ?: Preference.NONE,
                    enabled = !busy,
                    onAmountChange = { planner.setStock(product, it) },
                    onPreferenceChange = { planner.setPreference(product, it) },
                    onAmountFocus = { focused ->
                        if (focused && editingProduct != product.id) {
                            editingProduct = product.id
                            stockAtEditStart = local.stock
                        } else if (!focused && editingProduct == product.id) {
                            editingProduct = null
                            stockAtEditStart = null
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun StockCard(product: Product, amount: String, choice: Preference, enabled: Boolean,
                      onAmountChange: (String) -> Unit, onPreferenceChange: (Preference) -> Unit,
                      onAmountFocus: (Boolean) -> Unit) {
    val focusManager = LocalFocusManager.current
    Card(Modifier.fillMaxWidth(), colors = menuCardColors()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(product.name, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = amount,
                onValueChange = onAmountChange,
                label = { Text("В запасе, ${product.unit}") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().onFocusChanged { onAmountFocus(it.isFocused) }
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(choice == Preference.PREFERRED, onClick = {
                    onPreferenceChange(if (choice == Preference.PREFERRED) Preference.NONE else Preference.PREFERRED)
                }, label = { Text("Любимый") }, enabled = enabled)
                FilterChip(choice == Preference.EXCLUDED, onClick = {
                    onPreferenceChange(if (choice == Preference.EXCLUDED) Preference.NONE else Preference.EXCLUDED)
                }, label = { Text("Исключить") }, enabled = enabled)
            }
        }
    }
}
