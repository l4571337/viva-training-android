package de.viva.training.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import de.viva.training.data.local.PlanExerciseEntity
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

@Composable
fun GermanErrorDialog(title: String, errors: List<String>, onDismiss: () -> Unit) {
    if (errors.isEmpty()) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(errors.joinToString("\n\n")) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Verstanden") } }
    )
}

fun formatTimerSeconds(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    val secs = safe % 60
    return if (hours > 0) {
        "%02d:%02d:%02d".format(hours, minutes, secs)
    } else {
        "%02d:%02d".format(minutes, secs)
    }
}

fun formatKg(value: Double): String = DecimalFormat(
    "0.##",
    DecimalFormatSymbols(Locale.GERMAN)
).format(value)

fun formatDuration(seconds: Int?): String {
    if (seconds == null) return "—"
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val rest = seconds % 60
    return buildString {
        if (hours > 0) append("$hours h ")
        if (hours > 0 || minutes > 0) append("$minutes min ")
        append("$rest s")
    }
}

fun exerciseTarget(exercise: PlanExerciseEntity): String {
    val mode = if (exercise.workSeconds == null) {
        "${exercise.repsMin}–${exercise.repsMax} Wiederholungen"
    } else {
        "${exercise.workSeconds} Sekunden"
    }
    val weight = exercise.plannedWeightKg?.let { " · ${formatKg(it)} kg geplant" }.orEmpty()
    val rest = exercise.restSeconds?.let { " · Pause ${it} s" }.orEmpty()
    return "${exercise.sets} Sätze × $mode$weight$rest"
}

fun Modifier.accessibleDescription(description: String): Modifier = semantics {
    contentDescription = description
}
