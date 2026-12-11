package ru.mealplan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import ru.mealplan.screens.PlannerScreen

class MainActivity : ComponentActivity() {
    private val planner: PlannerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xFF365164),
                primaryContainer = Color(0xFFE0EAF0),
                onPrimaryContainer = Color(0xFF213A4B),
                background = Color(0xFFF9FAFB),
                surface = Color(0xFFF9FAFB),
                surfaceVariant = Color(0xFFE9EDF0)
            )) { PlannerScreen(planner) }
        }
    }
}
