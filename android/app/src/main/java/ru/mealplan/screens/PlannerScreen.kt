package ru.mealplan.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.mealplan.PlannerTab
import ru.mealplan.PlannerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlannerScreen(planner: PlannerViewModel) {
    val tab by planner.tab
    val error by planner.error
    val busy by planner.busy
    val products by planner.products
    val replacement by planner.replacement

    Scaffold { insets ->
        Column(Modifier.padding(insets).imePadding()) {
            Text("План питания", Modifier.padding(start = 20.dp, top = 14.dp, bottom = 10.dp),
                style = MaterialTheme.typography.headlineMedium)
            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                Tab(tab == PlannerTab.MENU, onClick = { planner.setTab(PlannerTab.MENU) }, text = { Text("Меню") })
                Tab(tab == PlannerTab.STOCK, onClick = { planner.setTab(PlannerTab.STOCK) }, text = { Text("Запасы") })
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let {
                Text(it, Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.error)
            }

            val modifier = Modifier.weight(1f)
            if (products.isEmpty()) {
                if (!busy) {
                    Column(modifier.padding(20.dp)) {
                        Text("Каталог продуктов недоступен.")
                        OutlinedButton(onClick = planner::loadProducts) { Text("Загрузить снова") }
                    }
                }
            } else if (tab == PlannerTab.MENU) {
                MenuScreen(planner, modifier)
            } else {
                StockScreen(planner, modifier)
            }
        }
    }

    replacement?.let { item ->
        AlertDialog(
            onDismissRequest = { planner.setReplacement(null) },
            title = { Text("Заменить блюдо") },
            text = {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(item.alternatives, key = { it.id }) { recipe ->
                        TextButton(onClick = { planner.replace(item.meal, recipe.id) }) { Text(recipe.name) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { planner.setReplacement(null) }) { Text("Отмена") }
            }
        )
    }
}
