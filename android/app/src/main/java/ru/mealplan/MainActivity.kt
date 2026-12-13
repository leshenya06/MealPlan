package ru.mealplan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import ru.mealplan.screens.PlannerScreen
import ru.mealplan.screens.AccountScreen

class MainActivity : ComponentActivity() {
    private val planner: PlannerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xFF205D82),
                primaryContainer = Color(0xFFE3F2FC),
                onPrimaryContainer = Color(0xFF163A53),
                secondary = Color(0xFF466075),
                secondaryContainer = Color(0xFFDCEEF9),
                onSecondaryContainer = Color(0xFF193C52),
                background = Color(0xFFF9FAFB),
                surface = Color(0xFFF9FAFB),
                surfaceVariant = Color(0xFFE4EFF6),
                surfaceContainer = Color(0xFFF0F7FC),
                surfaceContainerHigh = Color(0xFFEAF4FB),
                surfaceContainerHighest = Color(0xFFE3F2FC)
            )) {
                val account by planner.account
                val accountOpen by planner.accountOpen
                if (account == null || accountOpen) AccountScreen(planner) else PlannerScreen(planner)
            }
        }
    }
}
