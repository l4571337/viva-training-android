package de.viva.training.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import de.viva.training.viewmodel.TimerUiState

@Composable
fun TimerPopup(
    timer: TimerUiState,
    onDismiss: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onSkip: () -> Unit,
    onAddSeconds: () -> Unit,
    onTestFeedback: () -> Unit,
    modifier: Modifier = Modifier
) {
    Dialog(onDismissRequest = onDismiss) {
        TimerCard(
            timer = timer,
            onPause = onPause,
            onResume = onResume,
            onSkip = onSkip,
            onAddSeconds = onAddSeconds,
            onTestFeedback = onTestFeedback,
            headerAction = {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Timer-Pop-up schließen")
                }
            },
            modifier = modifier
        )
    }
}
