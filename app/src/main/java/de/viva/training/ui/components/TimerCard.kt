package de.viva.training.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.viva.training.timer.TimerMode
import de.viva.training.timer.TimerStatus
import de.viva.training.viewmodel.TimerUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimerCard(
    timer: TimerUiState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onSkip: () -> Unit,
    onAddSeconds: () -> Unit,
    onTestFeedback: () -> Unit,
    headerAction: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val title = when (timer.mode) {
        TimerMode.WORK -> "Übungs-Timer"
        TimerMode.REST -> "Pausen-Timer"
        null -> "Timer"
    }
    val stateText = when (timer.status) {
        TimerStatus.RUNNING -> "läuft"
        TimerStatus.PAUSED -> "pausiert"
        TimerStatus.FINISHED -> "Zeit abgelaufen"
        TimerStatus.IDLE -> "bereit"
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                headerAction?.invoke()
            }
            Text(
                text = "${formatTimerSeconds(timer.remainingSeconds)} · $stateText",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.accessibleDescription(
                    "$title: ${timer.remainingSeconds} Sekunden verbleibend, $stateText"
                )
            )
            if (timer.status == TimerStatus.RUNNING || timer.status == TimerStatus.PAUSED) {
                val progress = if (timer.durationSeconds > 0) {
                    (1f - timer.remainingSeconds.toFloat() / timer.durationSeconds).coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                )
            }
            if (timer.status == TimerStatus.IDLE) {
                Text(
                    "Mit „Satz starten“ beginnt bei Zeitübungen automatisch der Übungstimer. " +
                        "Nach einem abgeschlossenen Satz startet die geplante Pause.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (timer.status) {
                    TimerStatus.RUNNING -> {
                        Button(onClick = onPause, modifier = Modifier.height(52.dp)) { Text("Pause") }
                        OutlinedButton(onClick = onAddSeconds, modifier = Modifier.height(52.dp)) {
                            Text("+15 Sekunden")
                        }
                        OutlinedButton(onClick = onSkip, modifier = Modifier.height(52.dp)) {
                            Text("Überspringen")
                        }
                    }
                    TimerStatus.PAUSED -> {
                        Button(onClick = onResume, modifier = Modifier.height(52.dp)) { Text("Fortsetzen") }
                        OutlinedButton(onClick = onAddSeconds, modifier = Modifier.height(52.dp)) {
                            Text("+15 Sekunden")
                        }
                        OutlinedButton(onClick = onSkip, modifier = Modifier.height(52.dp)) {
                            Text("Überspringen")
                        }
                    }
                    TimerStatus.FINISHED -> {
                        Button(onClick = onSkip, modifier = Modifier.height(52.dp)) {
                            Text("Meldung schließen")
                        }
                    }
                    TimerStatus.IDLE -> Unit
                }
            }
            TextButton(onClick = onTestFeedback, modifier = Modifier.height(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                Text("  Signal & Vibration testen")
            }
        }
    }
}
