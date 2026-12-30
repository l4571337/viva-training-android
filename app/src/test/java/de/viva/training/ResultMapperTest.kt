package de.viva.training

import de.viva.training.data.ResultJson
import de.viva.training.data.ResultMapper
import de.viva.training.data.StalePlanException
import de.viva.training.data.dto.ExerciseStatus
import de.viva.training.data.dto.SessionStatus
import de.viva.training.data.dto.Technique
import de.viva.training.data.local.ExerciseProgressEntity
import de.viva.training.data.local.PlanWithExercises
import de.viva.training.data.local.SessionData
import de.viva.training.data.local.TrainingSessionEntity
import de.viva.training.data.local.TrainingSetEntity
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResultMapperTest {
    @Test
    fun `Ergebnis uebernimmt Planwerte und enthaelt auch uebersprungene Uebungen`() {
        val plan = validPlanDto().toTestPlan()
        val data = SessionData(
            session = session(plan, SessionStatus.COMPLETED).copy(rpe = 8, note = "Sitzungsnotiz"),
            progress = listOf(
                ExerciseProgressEntity(plan.plan.sessionId, 0, Technique.CLEAN, 1, "Gut"),
                ExerciseProgressEntity(plan.plan.sessionId, 1, Technique.NOT_EXECUTED, null, "Übersprungen")
            ),
            sets = listOf(
                TrainingSetEntity(plan.plan.sessionId, 0, 0, true, 20.0, 8, 999, 2),
                TrainingSetEntity(plan.plan.sessionId, 0, 1, null, null, null, null, null),
                TrainingSetEntity(plan.plan.sessionId, 1, 0, false, null, 99, 30, null),
                TrainingSetEntity(plan.plan.sessionId, 1, 1, null, null, null, null, null)
            )
        )

        val result = ResultMapper.map(plan, data)
        assertEquals("viva-training-result@1", result.schema)
        assertEquals(plan.plan.sessionId, result.sessionId)
        assertEquals(plan.plan.date, result.date)
        assertEquals(plan.plan.location, result.location)
        assertEquals(plan.plan.unit, result.unit)
        assertEquals(plan.plan.programWeek, result.programWeek)
        assertEquals(2, result.exercises.size)

        val repetitions = result.exercises[0]
        assertEquals(plan.exercises[0].name, repetitions.name)
        assertEquals(plan.exercises[0].target, repetitions.target)
        assertEquals(ExerciseStatus.PARTIAL, repetitions.status)
        assertEquals(2, repetitions.sets.size)
        assertNull(repetitions.sets[0].workSeconds)
        assertEquals(8, repetitions.sets[0].reps)
        assertFalse(repetitions.sets[1].completed)

        val timeExercise = result.exercises[1]
        assertEquals(ExerciseStatus.NOT_EXECUTED, timeExercise.status)
        assertNull(timeExercise.sets[0].reps)
        assertEquals(30, timeExercise.sets[0].workSeconds)
        assertFalse(timeExercise.sets[1].completed)

        val json = ResultJson.encode(result)
        assertTrue(json.contains("\"workSeconds\": null"))
        assertTrue(json.contains("\"reps\": null"))
    }

    @Test
    fun `alle abgeschlossenen Saetze ergeben Uebungsstatus Abgeschlossen`() {
        val plan = validPlanDto().toTestPlan()
        val progress = plan.exercises.map {
            ExerciseProgressEntity(plan.plan.sessionId, it.exerciseIndex, Technique.EMPTY, null, "")
        }
        val sets = plan.exercises.flatMap { exercise ->
            (0 until exercise.sets).map { index ->
                TrainingSetEntity(
                    plan.plan.sessionId,
                    exercise.exerciseIndex,
                    index,
                    exercise.exerciseIndex == 0,
                    null,
                    if (exercise.workSeconds == null) 6 else null,
                    if (exercise.workSeconds != null) 30 else null,
                    null
                )
            }
        }
        val result = ResultMapper.map(
            plan,
            SessionData(session(plan, SessionStatus.COMPLETED), progress, sets)
        )
        assertEquals(ExerciseStatus.COMPLETED, result.exercises[0].status)
        assertEquals(ExerciseStatus.NOT_EXECUTED, result.exercises[1].status)
    }

    @Test
    fun `fehlende lokale Satzdaten verhindern den Export`() {
        val plan = validPlanDto().toTestPlan()
        val error = assertFailsWith<IllegalArgumentException> {
            ResultMapper.map(
                plan,
                SessionData(session(plan, SessionStatus.COMPLETED), emptyList(), emptyList())
            )
        }
        assertTrue(error.message.orEmpty().contains("fehlen"))
    }

    @Test
    fun `veraltete Planrevision verhindert gemischte Exporte`() {
        val plan = validPlanDto().toTestPlan()
        val stale = session(plan, SessionStatus.COMPLETED).copy(
            planRevision = plan.plan.importedAtEpochMillis + 1L
        )
        assertFailsWith<StalePlanException> {
            ResultMapper.map(plan, SessionData(stale, emptyList(), emptyList()))
        }
    }

    @Test
    fun `noch laufende Sitzung kann nicht exportiert werden`() {
        val plan = validPlanDto().toTestPlan()
        assertFailsWith<IllegalArgumentException> {
            ResultMapper.map(
                plan,
                SessionData(session(plan, SessionStatus.IN_PROGRESS), emptyList(), emptyList())
            )
        }
    }

    private fun session(plan: PlanWithExercises, status: String): TrainingSessionEntity {
        val completed = status == SessionStatus.COMPLETED
        return TrainingSessionEntity(
            sessionId = plan.plan.sessionId,
            status = status,
            startedAt = if (completed) "2026-01-12T17:30:00+01:00" else null,
            endedAt = if (completed) "2026-01-12T17:40:00+01:00" else null,
            durationSeconds = if (completed) 600 else null,
            rpe = null,
            note = "",
            currentExerciseIndex = 0,
            currentSetIndex = 0,
            updatedAtEpochMillis = 1L,
            planRevision = plan.plan.importedAtEpochMillis
        )
    }
}
