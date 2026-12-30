package de.viva.training.data.dto

import kotlinx.serialization.Serializable

@Serializable
data class ResultFileDto(
    val schema: String,
    val sessionId: String,
    val date: String,
    val location: String?,
    val unit: String?,
    val programWeek: Int?,
    val status: String,
    val startedAt: String?,
    val endedAt: String?,
    val durationSeconds: Int?,
    val rpe: Int?,
    val note: String?,
    val exercises: List<ResultExerciseDto>
)

@Serializable
data class ResultExerciseDto(
    val exerciseIndex: Int,
    val name: String,
    val target: String?,
    val status: String,
    val sets: List<ResultSetDto>,
    val technique: String,
    val painScore: Int?,
    val note: String?
)

@Serializable
data class ResultSetDto(
    val setIndex: Int,
    val completed: Boolean,
    val weightKg: Double?,
    val reps: Int?,
    val workSeconds: Int?,
    val rir: Int?
)
