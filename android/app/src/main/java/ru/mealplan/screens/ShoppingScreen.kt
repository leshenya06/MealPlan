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
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ru.mealplan.PlannerViewModel

@Composable
internal fun ShoppingScreen(planner: PlannerViewModel, modifier: Modifier = Modifier) {
    val local by planner.local
    val menu = local.menu

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Text("Список покупок", style = MaterialTheme.typography.titleLarge) }
        when {
            menu == null -> item { Text("Список появится после подтверждения меню.") }
            menu.plan.shopping.isEmpty() -> item { Text("Для этого меню всё есть в запасах.") }
            else -> {
                item { Text("При отметке количество добавится в запасы.") }
                items(menu.plan.shopping, key = { it.product.id }) { purchase ->
                    val checked = purchase.product.id in menu.purchased
                    Card(Modifier.fillMaxWidth(), colors = menuCardColors()) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 60.dp).toggleable(
                                value = checked,
                                role = Role.Checkbox,
                                onValueChange = { planner.setPurchased(purchase, it) }
                            ).padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Checkbox(checked, onCheckedChange = null)
                            Text(purchase.product.name, Modifier.weight(1f))
                            Text("${purchase.toBuy.display()} ${purchase.product.unit}")
                        }
                    }
                }
            }
        }
    }
}
