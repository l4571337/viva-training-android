package de.viva.training.data.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PlanFileDto(
    val schema: String,
    val sessionId: String,
    val date: String,
    val location: String?,
    val unit: String?,
    val programWeek: Int?,
    val title: String?,
    val note: String?,
    val exercises: List<PlanExerciseDto>
)

@Serializable
data class PlanExerciseDto(
    val exerciseIndex: Int,
    val name: String,
    val target: String?,
    val sets: Int,
    val repsMin: Int?,
    val repsMax: Int?,
    val workSeconds: Int?,
    val restSeconds: Int?,
    val plannedWeightKg: Double?,
    val tip: String?,
    val url: String?
)

object VivaSchema {
    const val PLAN = "viva-training-plan@1"
    const val RESULT = "viva-training-result@1"
}

object ExerciseStatus {
    const val COMPLETED = "Abgeschlossen"
    const val PARTIAL = "Teilweise"
    const val NOT_EXECUTED = "Nicht ausgeführt"
}

object SessionStatus {
    const val NOT_STARTED = "NOT_STARTED"
    const val IN_PROGRESS = "IN_PROGRESS"
    const val COMPLETED = "Abgeschlossen"
    const val FAILED = "Ausgefallen"

    fun isFinal(value: String?): Boolean = value == COMPLETED || value == FAILED
}

object Technique {
    const val CLEAN = "Sauber"
    const val CHECK = "Bitte prüfen"
    const val PAIN = "Schmerzen"
    const val NOT_EXECUTED = "Nicht ausgeführt"
    const val EMPTY = ""

    val allowed = setOf(CLEAN, CHECK, PAIN, NOT_EXECUTED, EMPTY)
}
