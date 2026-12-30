package de.viva.training.data

import de.viva.training.data.dto.ExerciseStatus
import de.viva.training.data.dto.ResultFileDto
import de.viva.training.data.dto.SessionStatus
import de.viva.training.data.dto.Technique
import de.viva.training.data.dto.VivaSchema
import de.viva.training.util.BerlinTime

object ResultValidator {
    fun validateOrThrow(result: ResultFileDto) {
        val errors = mutableListOf<String>()
        if (result.schema != VivaSchema.RESULT) errors += "Ungültiges Ergebnis-Schema."
        if (result.sessionId.isBlank()) errors += "sessionId fehlt im Ergebnis."
        try {
            BerlinTime.parseDate(result.date)
        } catch (_: Exception) {
            errors += "Das Ergebnisdatum ist ungültig."
        }
        if (result.status != SessionStatus.COMPLETED && result.status != SessionStatus.FAILED) {
            errors += "Der Sitzungsstatus ist unzulässig."
        }
        if (result.rpe != null && result.rpe !in 0..10) errors += "RPE liegt außerhalb 0–10."
        validateTimes(result, errors)

        result.exercises.forEachIndexed { exercisePosition, exercise ->
            val label = "Übung ${exercisePosition + 1}"
            if (exercise.exerciseIndex != exercisePosition) {
                errors += "$label: exerciseIndex ist nicht lückenlos und aufsteigend."
            }
            if (exercise.status !in setOf(
                    ExerciseStatus.COMPLETED,
                    ExerciseStatus.PARTIAL,
                    ExerciseStatus.NOT_EXECUTED
                )
            ) {
                errors += "$label: Ungültiger Übungsstatus."
            }
            if (exercise.technique !in Technique.allowed) errors += "$label: Ungültiger Technikwert."
            if (exercise.painScore != null && exercise.painScore !in 0..10) {
                errors += "$label: painScore liegt außerhalb 0–10."
            }
            if (exercise.sets.isEmpty()) errors += "$label: Es fehlen geplante Sätze."
            exercise.sets.forEachIndexed { setPosition, set ->
                if (set.setIndex != setPosition) errors += "$label: Satzindizes sind nicht lückenlos."
                if (set.weightKg != null && (!set.weightKg.isFinite() || set.weightKg < 0.0)) {
                    errors += "$label, Satz ${setPosition + 1}: Ungültiges Gewicht."
                }
                if (set.reps != null && set.reps < 0) errors += "$label: Negative Wiederholungen."
                if (set.workSeconds != null && set.workSeconds < 0) {
                    errors += "$label: Negative Sekunden."
                }
                if (set.reps != null && set.workSeconds != null) {
                    errors += "$label: Wiederholungen und Sekunden sind nicht gleichzeitig erlaubt."
                }
                if (set.rir != null && set.rir !in 0..10) errors += "$label: RIR liegt außerhalb 0–10."
            }
            val completed = exercise.sets.count { it.completed }
            val expectedStatus = when {
                completed == exercise.sets.size && exercise.sets.isNotEmpty() -> ExerciseStatus.COMPLETED
                completed > 0 -> ExerciseStatus.PARTIAL
                else -> ExerciseStatus.NOT_EXECUTED
            }
            if (exercise.status != expectedStatus) errors += "$label: Status passt nicht zu den Sätzen."
        }
        if (errors.isNotEmpty()) throw IllegalArgumentException(errors.joinToString("\n"))
    }

    private fun validateTimes(result: ResultFileDto, errors: MutableList<String>) {
        val started = result.startedAt
        val ended = result.endedAt
        val duration = result.durationSeconds
        val allPresent = started != null && ended != null && duration != null
        val allAbsent = started == null && ended == null && duration == null
        if (result.status == SessionStatus.COMPLETED && !allPresent) {
            errors += "Abgeschlossene Sitzungen benötigen Start, Ende und Dauer."
        }
        if (result.status == SessionStatus.FAILED && !allPresent && !allAbsent) {
            errors += "Ausgefallene Sitzungen benötigen entweder alle Zeitfelder oder keine."
        }
        if (!allPresent) return
        try {
            val start = BerlinTime.parseTimestamp(started!!)
            val end = BerlinTime.parseTimestamp(ended!!)
            val expected = BerlinTime.durationSeconds(started, ended)
            if (end < start) errors += "Das Sitzungsende liegt vor dem Start."
            if (duration != expected) errors += "durationSeconds passt nicht zu Start und Ende."
        } catch (_: Exception) {
            errors += "startedAt/endedAt müssen ISO-8601-Zeitpunkte mit Zeitzonenoffset sein."
        }
    }
}
