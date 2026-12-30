package de.viva.training.data

import de.viva.training.data.dto.PlanExerciseDto
import de.viva.training.data.dto.PlanFileDto
import de.viva.training.data.dto.VivaSchema
import de.viva.training.util.BerlinTime
import java.net.URI

class PlanValidator {
    fun validate(plan: PlanFileDto, existingSessionIds: Set<String> = emptySet()): List<String> {
        val errors = mutableListOf<String>()

        if (plan.schema != VivaSchema.PLAN) {
            errors += "Schemas werden nicht unterstützt: Erwartet „${VivaSchema.PLAN}“, gefunden „${plan.schema}“."
        }
        if (plan.sessionId.isBlank()) {
            errors += "sessionId fehlt oder ist leer."
        } else if (plan.sessionId in existingSessionIds) {
            errors += "sessionId „${plan.sessionId}“ ist bereits vorhanden und muss eindeutig sein."
        }
        try {
            BerlinTime.parseDate(plan.date)
        } catch (_: Exception) {
            errors += "date ist ungültig. Erwartet wird ein reales Datum im Format JJJJ-MM-TT."
        }
        if (plan.programWeek != null && plan.programWeek <= 0) {
            errors += "programWeek muss positiv oder null sein."
        }

        plan.exercises.forEachIndexed { position, exercise ->
            validateExercise(exercise, position, errors)
        }
        return errors
    }

    private fun validateExercise(exercise: PlanExerciseDto, position: Int, errors: MutableList<String>) {
        val label = "Übung ${position + 1}"
        if (exercise.exerciseIndex != position) {
            errors += "$label: exerciseIndex muss eindeutig, aufsteigend und lückenlos ab 0 sein; erwartet wurde $position, gefunden ${exercise.exerciseIndex}."
        }
        if (exercise.name.isBlank()) {
            errors += "$label: name fehlt oder ist leer."
        }
        if (exercise.sets <= 0) {
            errors += "$label: sets muss eine positive Ganzzahl sein."
        }
        if (exercise.plannedWeightKg != null &&
            (!exercise.plannedWeightKg.isFinite() || exercise.plannedWeightKg < 0.0)
        ) {
            errors += "$label: plannedWeightKg muss eine endliche, nichtnegative Zahl oder null sein."
        }
        if (exercise.restSeconds != null && exercise.restSeconds <= 0) {
            errors += "$label: restSeconds muss positiv oder null sein."
        }

        if (exercise.workSeconds == null) {
            if (exercise.repsMin == null || exercise.repsMax == null) {
                errors += "$label: Bei einer Wiederholungsübung sind repsMin und repsMax erforderlich, workSeconds muss null sein."
            } else {
                if (exercise.repsMin <= 0 || exercise.repsMax <= 0) {
                    errors += "$label: repsMin und repsMax müssen positive Ganzzahlen sein."
                }
                if (exercise.repsMin > exercise.repsMax) {
                    errors += "$label: repsMin darf nicht größer als repsMax sein."
                }
            }
        } else {
            if (exercise.workSeconds <= 0) {
                errors += "$label: workSeconds muss bei einer Zeitübung positiv sein."
            }
            if (exercise.repsMin != null || exercise.repsMax != null) {
                errors += "$label: Bei einer Zeitübung müssen repsMin und repsMax null sein."
            }
        }

        if (!exercise.url.isNullOrBlank() && !isWebUrl(exercise.url)) {
            errors += "$label: url muss eine gültige http- oder https-Adresse oder leer sein."
        }
    }

    private fun isWebUrl(value: String): Boolean = try {
        val uri = URI(value)
        (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()
    } catch (_: Exception) {
        false
    }
}
