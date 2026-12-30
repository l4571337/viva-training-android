package de.viva.training

import de.viva.training.data.dto.PlanExerciseDto
import de.viva.training.data.dto.PlanFileDto
import de.viva.training.data.local.PlanEntity
import de.viva.training.data.local.PlanExerciseEntity
import de.viva.training.data.local.PlanWithExercises
import java.io.File

fun validPlanDto(): PlanFileDto = PlanFileDto(
    schema = "viva-training-plan@1",
    sessionId = "session-test-2026-01-12",
    date = "2026-01-12",
    location = "Studio",
    unit = "Kraft A",
    programWeek = 2,
    title = "Testtraining",
    note = "Notiz",
    exercises = listOf(
        PlanExerciseDto(
            exerciseIndex = 0,
            name = "Kniebeuge",
            target = "Beine",
            sets = 2,
            repsMin = 6,
            repsMax = 8,
            workSeconds = null,
            restSeconds = 60,
            plannedWeightKg = 20.0,
            tip = "Rumpf spannen",
            url = "https://example.com/kniebeuge"
        ),
        PlanExerciseDto(
            exerciseIndex = 1,
            name = "Unterarmstütz",
            target = "Rumpf",
            sets = 2,
            repsMin = null,
            repsMax = null,
            workSeconds = 30,
            restSeconds = null,
            plannedWeightKg = null,
            tip = "Line halten",
            url = null
        )
    )
)

fun PlanFileDto.toTestPlan(): PlanWithExercises = PlanWithExercises(
    plan = PlanEntity(
        sessionId = sessionId,
        date = date,
        location = location,
        unit = unit,
        programWeek = programWeek,
        title = title,
        note = note,
        importedAtEpochMillis = 1L
    ),
    exercises = exercises.map {
        PlanExerciseEntity(
            sessionId = sessionId,
            exerciseIndex = it.exerciseIndex,
            name = it.name,
            target = it.target,
            sets = it.sets,
            repsMin = it.repsMin,
            repsMax = it.repsMax,
            workSeconds = it.workSeconds,
            restSeconds = it.restSeconds,
            plannedWeightKg = it.plannedWeightKg,
            tip = it.tip,
            url = it.url
        )
    }
)

fun fixtureFile(name: String): File {
    val moduleRelative = File("src/main/assets/fixtures/$name")
    if (moduleRelative.exists()) return moduleRelative
    return File("app/src/main/assets/fixtures/$name")
}
