package ru.mealplan.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
    val local by planner.local
    val actionError by planner.actionError
    val confirmReplacement by planner.confirmReplacement
    val replacement by planner.replacement

    Scaffold { insets ->
        Column(Modifier.padding(insets).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 10.dp)) {
                Text("План питания", Modifier.weight(1f).padding(top = 5.dp),
                    style = MaterialTheme.typography.headlineMedium)
                TextButton(onClick = { planner.setAccountOpen(true) }, enabled = !busy) { Text("Аккаунт") }
            }
            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                PlannerTab.entries.forEach { destination ->
                    Tab(
                        selected = tab == destination,
                        onClick = { planner.setTab(destination) },
                        text = { Text(destination.label, maxLines = 1) }
                    )
                }
            }
            if (busy && tab == PlannerTab.BUILD) LinearProgressIndicator(Modifier.fillMaxWidth())
            val visibleError = when (tab) {
                PlannerTab.BUILD -> error
                PlannerTab.STOCK -> error.takeIf { local.products.isEmpty() }
                else -> actionError ?: error
            }
            visibleError?.let {
                Text(it, Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.error)
            }

            val modifier = Modifier.weight(1f)
            when (tab) {
                PlannerTab.BUILD -> BuildMenuScreen(planner, modifier)
                PlannerTab.MENU -> MenuScreen(planner, modifier)
                PlannerTab.SHOPPING -> ShoppingScreen(planner, modifier)
                PlannerTab.STOCK -> StockScreen(planner, modifier)
            }
        }
    }

    if (confirmReplacement) {
        AlertDialog(
            onDismissRequest = { planner.setConfirmReplacement(false) },
            title = { Text("Заменить сохранённое меню?") },
            text = { Text("Подтвердить новый план на день? Текущие запасы сохранятся.") },
            confirmButton = {
                TextButton(onClick = planner::saveMenu) { Text("Заменить меню") }
            },
            dismissButton = {
                TextButton(onClick = { planner.setConfirmReplacement(false) }) { Text("Отмена") }
            }
        )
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
