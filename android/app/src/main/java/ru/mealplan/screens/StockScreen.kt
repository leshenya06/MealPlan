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
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.mealplan.PlannerViewModel
import ru.mealplan.Preference
import ru.mealplan.Product

@Composable
internal fun StockScreen(planner: PlannerViewModel, modifier: Modifier = Modifier) {
    val products by planner.products
    val stock by planner.stock
    val preferences by planner.preferences
    val busy by planner.busy

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(products, key = { it.id }) { product ->
            StockCard(
                product = product,
                amount = stock[product.id].orEmpty(),
                choice = preferences[product.id] ?: Preference.NONE,
                enabled = !busy,
                onAmountChange = { planner.setStock(product, it) },
                onPreferenceChange = { planner.setPreference(product, it) }
            )
        }
    }
}

@Composable
private fun StockCard(product: Product, amount: String, choice: Preference, enabled: Boolean,
                      onAmountChange: (String) -> Unit, onPreferenceChange: (Preference) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(product.name, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = amount,
                onValueChange = onAmountChange,
                label = { Text("В запасе, ${product.unit}") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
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
