package de.viva.training.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.viva.training.data.dto.SessionStatus
import kotlin.math.roundToInt

@Composable
fun FinishSessionDialog(
    currentNote: String,
    completedSets: Int,
    totalSets: Int,
    onDismiss: () -> Unit,
    onFinish: (String, Int?, String) -> Unit
) {
    var status by rememberSaveable { mutableStateOf(SessionStatus.COMPLETED) }
    var rpeEnabled by rememberSaveable { mutableStateOf(false) }
    var rpe by rememberSaveable { mutableFloatStateOf(5f) }
    var note by rememberSaveable { mutableStateOf(currentNote) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Training abschließen") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    "Erfasste abgeschlossene Sätze: $completedSets von $totalSets",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    "Sitzungsstatus",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
                )
                listOf(SessionStatus.COMPLETED, SessionStatus.FAILED).forEach { value ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .selectable(
                                selected = status == value,
                                onClick = { status = value },
                                role = Role.RadioButton
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = status == value, onClick = { status = value })
                        Text(value)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = rpeEnabled, onCheckedChange = { rpeEnabled = it })
                    Text("RPE angeben (0–10)")
                }
                if (rpeEnabled) {
                    Text("RPE: ${rpe.roundToInt()}")
                    Slider(
                        value = rpe,
                        onValueChange = { rpe = it },
                        valueRange = 0f..10f,
                        steps = 9,
                        modifier = Modifier.semantics {
                            contentDescription = "RPE ${rpe.roundToInt()} von 10"
                        }
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    label = { Text("Sitzungsnotiz") },
                    minLines = 2,
                    maxLines = 4
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onFinish(status, if (rpeEnabled) rpe.roundToInt() else null, note)
                }
            ) {
                Text("Verbindlich speichern")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Abbrechen") }
        }
    )
}
