package de.viva.training

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import de.viva.training.ui.VivaApp
import de.viva.training.ui.theme.VivaTrainingTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VivaTrainingTheme {
                VivaApp(repository = (application as VivaApplication).repository)
            }
        }
    }
}
