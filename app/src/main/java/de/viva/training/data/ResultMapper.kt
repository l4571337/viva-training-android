package de.viva.training.data

import de.viva.training.data.dto.ExerciseStatus
import de.viva.training.data.dto.ResultExerciseDto
import de.viva.training.data.dto.ResultFileDto
import de.viva.training.data.dto.ResultSetDto
import de.viva.training.data.dto.SessionStatus
import de.viva.training.data.dto.Technique
import de.viva.training.data.dto.VivaSchema
import de.viva.training.data.local.PlanExerciseEntity
import de.viva.training.data.local.PlanWithExercises
import de.viva.training.data.local.SessionData
import de.viva.training.data.local.TrainingSetEntity

object ResultMapper {
    fun map(plan: PlanWithExercises, data: SessionData): ResultFileDto {
        val session = data.session ?: throw IllegalStateException("Es gibt noch keine lokale Trainingssitzung.")
        require(SessionStatus.isFinal(session.status)) {
            "Die Sitzung muss zuerst als „Abgeschlossen“ oder „Ausgefallen“ markiert werden."
        }
        if (session.planRevision != plan.plan.importedAtEpochMillis) throw StalePlanException()
        require(session.rpe == null || session.rpe in 0..10) { "RPE ist ungültig." }

        val sortedExercises = plan.exercises.sortedBy { it.exerciseIndex }
        validateLocalRows(plan, data, sortedExercises)
        val result = ResultFileDto(
            schema = VivaSchema.RESULT,
            sessionId = plan.plan.sessionId,
            date = plan.plan.date,
            location = plan.plan.location,
            unit = plan.plan.unit,
            programWeek = plan.plan.programWeek,
            status = session.status,
            startedAt = session.startedAt,
            endedAt = session.endedAt,
            durationSeconds = session.durationSeconds,
            rpe = session.rpe,
            note = session.note,
            exercises = sortedExercises.map { exercise ->
                mapExercise(plan.plan.sessionId, exercise, data)
            }
        )
        ResultValidator.validateOrThrow(result)
        return result
    }

    private fun validateLocalRows(
        plan: PlanWithExercises,
        data: SessionData,
        exercises: List<PlanExerciseEntity>
    ) {
        val sessionId = plan.plan.sessionId
        require(data.progress.all { it.sessionId == sessionId } && data.sets.all { it.sessionId == sessionId }) {
            "Trainingsdaten gehören zu einer anderen Sitzung."
        }
        require(data.progress.map { it.exerciseIndex }.toSet().size == data.progress.size) {
            "Übungsdaten sind doppelt vorhanden."
        }
        require(data.sets.map { Triple(it.exerciseIndex, it.setIndex, it.sessionId) }.toSet().size == data.sets.size) {
            "Satzdaten sind doppelt vorhanden."
        }
        require(data.progress.all { progress -> exercises.any { it.exerciseIndex == progress.exerciseIndex } }) {
            "Übungsdaten verweisen auf eine unbekannte Planübung."
        }
        require(data.sets.all { set ->
            exercises.any { it.exerciseIndex == set.exerciseIndex && set.setIndex in 0 until it.sets }
        }) {
            "Satzdaten verweisen auf einen unbekannten Plansatz."
        }

        val hasAnyRows = data.progress.isNotEmpty() || data.sets.isNotEmpty()
        val started = data.session?.startedAt != null
        if (started || hasAnyRows) {
            val expectedSets = exercises.sumOf { it.sets }
            require(data.progress.size == exercises.size) {
                "Es fehlen lokale Übungsdaten; der Export wurde verhindert."
            }
            require(data.sets.size == expectedSets) {
                "Es fehlen lokale Satzdaten; der Export wurde verhindert."
            }
        }
    }

    private fun mapExercise(sessionId: String, exercise: PlanExerciseEntity, data: SessionData): ResultExerciseDto {
        val progress = data.progress.firstOrNull {
            it.sessionId == sessionId && it.exerciseIndex == exercise.exerciseIndex
        }
        require(progress == null || progress.painScore == null || progress.painScore in 0..10) {
            "Der Schmerzwert bei ${exercise.name} ist ungültig."
        }
        require(progress == null || progress.technique in Technique.allowed) {
            "Der Technikwert bei ${exercise.name} ist ungültig."
        }

        val resultSets = (0 until exercise.sets).map { setIndex ->
            val stored = data.sets.firstOrNull {
                it.sessionId == sessionId &&
                    it.exerciseIndex == exercise.exerciseIndex &&
                    it.setIndex == setIndex
            }
            mapSet(exercise, setIndex, stored)
        }
        val completedSets = resultSets.count { it.completed }
        val status = when {
            completedSets == exercise.sets -> ExerciseStatus.COMPLETED
            completedSets > 0 -> ExerciseStatus.PARTIAL
            else -> ExerciseStatus.NOT_EXECUTED
        }
        return ResultExerciseDto(
            exerciseIndex = exercise.exerciseIndex,
            name = exercise.name,
            target = exercise.target,
            status = status,
            sets = resultSets,
            technique = progress?.technique ?: Technique.EMPTY,
            painScore = progress?.painScore,
            note = progress?.note ?: ""
        )
    }

    private fun mapSet(exercise: PlanExerciseEntity, setIndex: Int, stored: TrainingSetEntity?): ResultSetDto {
        val isTimeExercise = exercise.workSeconds != null
        return ResultSetDto(
            setIndex = setIndex,
            completed = stored?.completed == true,
            weightKg = stored?.weightKg,
            reps = if (isTimeExercise) null else stored?.reps,
            workSeconds = if (isTimeExercise) stored?.workSeconds else null,
            rir = stored?.rir
        )
    }
}
