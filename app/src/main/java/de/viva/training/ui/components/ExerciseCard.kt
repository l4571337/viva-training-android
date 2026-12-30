package de.viva.training.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.viva.training.data.dto.Technique
import de.viva.training.data.local.ExerciseProgressEntity
import de.viva.training.data.local.PlanExerciseEntity
import de.viva.training.data.local.TrainingSetEntity

@Composable
fun ExerciseCard(
    exercise: PlanExerciseEntity,
    progress: ExerciseProgressEntity?,
    sets: List<TrainingSetEntity>,
    current: Boolean,
    currentSetIndex: Int,
    readOnly: Boolean,
    onSelectSet: (Int) -> Unit,
    onStartSet: (Int) -> Unit,
    onSetChange: (TrainingSetEntity) -> Unit,
    onSetCompletion: (Int, Boolean) -> Unit,
    onProgressChange: (ExerciseProgressEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sessionId = exercise.sessionId
    val key = "$sessionId-${exercise.exerciseIndex}"
    val initialProgress = progress ?: ExerciseProgressEntity(
        sessionId,
        exercise.exerciseIndex,
        Technique.EMPTY,
        null,
        ""
    )
    var techniqueDraft by rememberSaveable("technique-$key") {
        mutableStateOf(initialProgress.technique)
    }
    var painDraft by rememberSaveable("pain-$key") { mutableStateOf(initialProgress.painScore) }
    var noteDraft by rememberSaveable("note-$key") { mutableStateOf(initialProgress.note) }
    var noteFocused by rememberSaveable("note-focus-$key") { mutableStateOf(false) }
    var techniqueMenuOpen by rememberSaveable("menu-$key") { mutableStateOf(false) }

    LaunchedEffect(initialProgress.technique) { techniqueDraft = initialProgress.technique }
    LaunchedEffect(initialProgress.painScore) { painDraft = initialProgress.painScore }
    LaunchedEffect(initialProgress.note) {
        if (!noteFocused) noteDraft = initialProgress.note
    }

    fun persistProgress() {
        onProgressChange(
            ExerciseProgressEntity(
                sessionId = sessionId,
                exerciseIndex = exercise.exerciseIndex,
                technique = techniqueDraft,
                painScore = painDraft,
                note = noteDraft
            )
        )
    }

    val techniqueOptions = listOf(
        Technique.EMPTY to "Keine Angabe",
        Technique.CLEAN to Technique.CLEAN,
        Technique.CHECK to Technique.CHECK,
        Technique.PAIN to Technique.PAIN,
        Technique.NOT_EXECUTED to Technique.NOT_EXECUTED
    )
    val selectedTechnique = techniqueOptions.firstOrNull { it.first == techniqueDraft }?.second
        ?: "Keine Angabe"
    val border = if (current) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null

    Card(
        modifier = modifier.fillMaxWidth(),
        border = border,
        colors = CardDefaults.cardColors(
            containerColor = if (current) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Übung ${exercise.exerciseIndex + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f)
                )
                if (current) {
                    Text("Aktuelle Übung", color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(exercise.name, style = MaterialTheme.typography.headlineSmall)
            Text(exerciseTarget(exercise), style = MaterialTheme.typography.bodyLarge)
            if (!exercise.target.isNullOrBlank()) {
                Text("Ziel: ${exercise.target}", style = MaterialTheme.typography.bodyMedium)
            }
            if (!exercise.tip.isNullOrBlank()) {
                Text("Technikhinweis: ${exercise.tip}", style = MaterialTheme.typography.bodyMedium)
            }
            if (!exercise.url.isNullOrBlank()) {
                TextButton(
                    onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(exercise.url)))
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, "Es wurde kein Browser für diesen Link gefunden.", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.height(52.dp)
                ) {
                    Icon(Icons.Default.Link, contentDescription = null)
                    Text("  Anleitung öffnen")
                }
            }

            Text("Sätze", style = MaterialTheme.typography.titleMedium)
            sets.forEach { set ->
                SetEditor(
                    set = set,
                    exercise = exercise,
                    current = current && set.setIndex == currentSetIndex,
                    readOnly = readOnly,
                    onSelect = { onSelectSet(set.setIndex) },
                    onStart = { onStartSet(set.setIndex) },
                    onChange = onSetChange,
                    onCompletion = { completed -> onSetCompletion(set.setIndex, completed) }
                )
            }

            Text("Technik", style = MaterialTheme.typography.titleMedium)
            Box {
                OutlinedButton(
                    onClick = { techniqueMenuOpen = true },
                    enabled = !readOnly,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text(selectedTechnique)
                }
                DropdownMenu(
                    expanded = techniqueMenuOpen,
                    onDismissRequest = { techniqueMenuOpen = false }
                ) {
                    techniqueOptions.forEach { (value, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                techniqueDraft = value
                                techniqueMenuOpen = false
                                persistProgress()
                            }
                        )
                    }
                }
            }

            Text(
                "Schmerz von 0 bis 10${painDraft?.let { ": $it" } ?: ": keine Angabe"}",
                style = MaterialTheme.typography.titleMedium
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = painDraft == null,
                        onClick = { painDraft = null; persistProgress() },
                        enabled = !readOnly,
                        label = { Text("Keine") },
                        modifier = Modifier.defaultMinSize(minWidth = 64.dp, minHeight = 48.dp)
                    )
                }
                items(11) { value ->
                    FilterChip(
                        selected = painDraft == value,
                        onClick = { painDraft = value; persistProgress() },
                        enabled = !readOnly,
                        label = { Text(value.toString()) },
                        modifier = Modifier.defaultMinSize(minWidth = 52.dp, minHeight = 48.dp)
                    )
                }
            }

            OutlinedTextField(
                value = noteDraft,
                onValueChange = {
                    noteDraft = it
                    persistProgress()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { noteFocused = it.isFocused },
                enabled = !readOnly,
                label = { Text("Notiz zur Übung") },
                minLines = 2,
                maxLines = 4
            )
        }
    }
}
