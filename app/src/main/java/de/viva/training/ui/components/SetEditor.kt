package de.viva.training.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.viva.training.data.local.PlanExerciseEntity
import de.viva.training.data.local.TrainingSetEntity

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetEditor(
    set: TrainingSetEntity,
    exercise: PlanExerciseEntity,
    current: Boolean,
    readOnly: Boolean,
    onSelect: () -> Unit,
    onStart: () -> Unit,
    onChange: (TrainingSetEntity) -> Unit,
    onCompletion: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val key = "${set.sessionId}-${exercise.exerciseIndex}-${set.setIndex}"
    var weightDraft by rememberSaveable("weight-$key") {
        mutableStateOf(set.weightKg?.let(::formatKg).orEmpty())
    }
    var repsDraft by rememberSaveable("reps-$key") { mutableStateOf(set.reps?.toString().orEmpty()) }
    var secondsDraft by rememberSaveable("seconds-$key") {
        mutableStateOf(set.workSeconds?.toString().orEmpty())
    }
    var rirDraft by rememberSaveable("rir-$key") { mutableStateOf(set.rir?.toString().orEmpty()) }

    fun intValue(text: String): Int? = text.toIntOrNull()
    fun doubleValue(text: String): Double? = text.replace(',', '.').toDoubleOrNull()
    fun persistDrafts() {
        val isTimeExercise = exercise.workSeconds != null
        onChange(
            set.copy(
                weightKg = doubleValue(weightDraft),
                reps = if (isTimeExercise) null else intValue(repsDraft),
                workSeconds = if (isTimeExercise) intValue(secondsDraft) else null,
                rir = intValue(rirDraft)
            )
        )
    }

    val border = if (current) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = !readOnly, role = Role.Button, onClick = onSelect),
        border = border,
        colors = CardDefaults.cardColors(
            containerColor = if (current) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Satz ${set.setIndex + 1}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    when (set.completed) {
                        true -> "Abgeschlossen"
                        false -> "Nicht ausgeführt"
                        null -> if (current) "Aktueller Satz" else "Offen"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            NumericTextField(
                value = if (exercise.workSeconds == null) repsDraft else secondsDraft,
                storedText = if (exercise.workSeconds == null) {
                    set.reps?.toString().orEmpty()
                } else {
                    set.workSeconds?.toString().orEmpty()
                },
                label = if (exercise.workSeconds == null) "Wiederholungen" else "Gearbeitete Sekunden",
                placeholder = if (exercise.workSeconds == null) {
                    "${exercise.repsMin}–${exercise.repsMax}"
                } else {
                    exercise.workSeconds.toString()
                },
                onDraftChange = {
                    if (exercise.workSeconds == null) repsDraft = it else secondsDraft = it
                },
                onValidChange = ::persistDrafts,
                enabled = !readOnly,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NumericTextField(
                    value = weightDraft,
                    storedText = set.weightKg?.let(::formatKg).orEmpty(),
                    label = "Gewicht (kg)",
                    placeholder = exercise.plannedWeightKg?.let(::formatKg),
                    onDraftChange = { weightDraft = it },
                    onValidChange = ::persistDrafts,
                    enabled = !readOnly,
                    decimal = true,
                    modifier = Modifier.weight(1f)
                )
                NumericTextField(
                    value = rirDraft,
                    storedText = set.rir?.toString().orEmpty(),
                    label = "RIR (0–10)",
                    onDraftChange = { rirDraft = it },
                    onValidChange = ::persistDrafts,
                    enabled = !readOnly,
                    modifier = Modifier.weight(1f)
                )
            }

            if (!readOnly) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onStart,
                        modifier = Modifier.height(52.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Text(if (exercise.workSeconds == null) "  Satz starten" else "  Satz & Timer starten")
                    }
                    Button(
                        onClick = { onCompletion(true) },
                        enabled = set.completed != true,
                        modifier = Modifier.height(52.dp)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null)
                        Text("  Abgeschlossen")
                    }
                    OutlinedButton(
                        onClick = { onCompletion(false) },
                        enabled = set.completed != false,
                        modifier = Modifier.height(52.dp)
                    ) {
                        Text("Nicht ausgeführt")
                    }
                }
            }
        }
    }
}
