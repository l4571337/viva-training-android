package de.viva.training.data

import androidx.room.withTransaction
import de.viva.training.data.dto.PlanFileDto
import de.viva.training.data.dto.ResultFileDto
import de.viva.training.data.dto.SessionStatus
import de.viva.training.data.dto.Technique
import de.viva.training.data.local.ExerciseProgressEntity
import de.viva.training.data.local.PlanEntity
import de.viva.training.data.local.PlanExerciseEntity
import de.viva.training.data.local.PlanWithExercises
import de.viva.training.data.local.SessionData
import de.viva.training.data.local.TimerEntity
import de.viva.training.data.local.TrainingSessionEntity
import de.viva.training.data.local.TrainingSetEntity
import de.viva.training.data.local.VivaDatabase
import de.viva.training.util.BerlinTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class PlanConflictStamp(val sessionId: String, val date: String, val revision: Long)

data class PlanImportResult(
    val replacedSessionIds: Set<String>,
    val clearedTimer: TimerEntity?
)

/** Timeränderung, die mit einer Trainingsänderung in derselben Room-Transaktion committen wird. */
sealed interface TimerMutation {
    data object None : TimerMutation
    data class Upsert(val entity: TimerEntity) : TimerMutation
    data object ClearCurrentSession : TimerMutation
    data object ClearCurrentSessionOnChange : TimerMutation
}

class PlanConflictException(val conflicts: List<PlanEntity>) :
    Exception("Der Import würde vorhandene Pläne oder Ergebnisse ersetzen.")

class PlanConflictChangedException :
    Exception("Die vorhandenen Pläne wurden seit der Warnung verändert. Bitte importiere die Datei erneut und prüfe die neue Warnung.")

class StalePlanException :
    Exception("Der Trainingsplan wurde zwischenzeitlich ersetzt. Bitte öffne die Sitzung erneut.")

private val fileTransactionMutex = Mutex()

class TrainingRepository(private val database: VivaDatabase) {
    private val plans = database.planDao()
    private val sessions = database.sessionDao()
    private val progress = database.progressDao()
    private val sets = database.setDao()
    private val timers = database.timerDao()
    private val signals = database.timerSignalDao()

    fun observeToday(date: String): Flow<PlanWithExercises?> =
        plans.observeByDate(date).map { it?.sorted() }

    fun observePlan(sessionId: String): Flow<PlanWithExercises?> =
        plans.observeById(sessionId).map { it?.sorted() }

    suspend fun getPlan(sessionId: String): PlanWithExercises? = plans.getById(sessionId)?.sorted()

    suspend fun findImportConflicts(sessionId: String, date: String): List<PlanEntity> =
        plans.findConflicts(sessionId, date)

    suspend fun importPlan(
        plan: PlanFileDto,
        replaceConflicts: Boolean = false,
        importedAtEpochMillis: Long = System.currentTimeMillis(),
        expectedConflicts: Set<PlanConflictStamp>? = null
    ): PlanImportResult = fileTransactionMutex.withLock {
        val validationErrors = PlanValidator().validate(plan)
        if (validationErrors.isNotEmpty()) throw PlanImportException(validationErrors)

        database.withTransaction {
            val conflicts = plans.findConflicts(plan.sessionId, plan.date)
            val actualStamps = conflicts.map { it.conflictStamp() }.toSet()
            if (expectedConflicts != null && actualStamps != expectedConflicts) {
                throw PlanConflictChangedException()
            }
            if (conflicts.isNotEmpty()) {
                if (!replaceConflicts) throw PlanConflictException(conflicts)
                // Auch direkte Repository-Aufrufer dürfen nicht ohne die vorherige Warnung löschen.
                if (expectedConflicts == null) throw PlanConflictChangedException()
                conflicts.forEach { plans.deleteById(it.sessionId) }
            }
            if (plans.findConflicts(plan.sessionId, plan.date).isNotEmpty()) {
                throw PlanConflictException(plans.findConflicts(plan.sessionId, plan.date))
            }

            val previousRevision = conflicts.maxOfOrNull { it.importedAtEpochMillis } ?: 0L
            if (previousRevision == Long.MAX_VALUE) throw IllegalStateException("Planrevision ist erschöpft.")
            val revision = maxOf(importedAtEpochMillis, previousRevision + 1L)
            plans.insertPlan(
                PlanEntity(
                    sessionId = plan.sessionId,
                    date = plan.date,
                    location = plan.location,
                    unit = plan.unit,
                    programWeek = plan.programWeek,
                    title = plan.title,
                    note = plan.note,
                    importedAtEpochMillis = revision
                )
            )
            plans.insertExercises(plan.exercises.map { it.toEntity(plan.sessionId) })

            val replacedSessionIds = conflicts.map { it.sessionId }.toSet()
            conflicts.forEach { conflict ->
                signals.cancelForGeneration(conflict.sessionId, conflict.importedAtEpochMillis)
            }
            val clearedTimer = timers.get()?.takeIf { timer ->
                timer.sessionId?.let(replacedSessionIds::contains) == true
            }
            if (clearedTimer != null) timers.clear()
            PlanImportResult(replacedSessionIds, clearedTimer)
        }
    }

    fun observeSession(sessionId: String): Flow<SessionData> = combine(
        sessions.observe(sessionId),
        progress.observe(sessionId),
        sets.observe(sessionId)
    ) { session, exerciseProgress, trainingSets ->
        SessionData(session, exerciseProgress, trainingSets)
    }

    suspend fun getSessionData(sessionId: String): SessionData = database.withTransaction {
        SessionData(sessions.get(sessionId), progress.get(sessionId), sets.get(sessionId))
    }

    suspend fun startSession(
        sessionId: String,
        startedAt: String = BerlinTime.nowIso(),
        updatedAtEpochMillis: Long = System.currentTimeMillis(),
        expectedRevision: Long? = null
    ) = database.withTransaction {
        val plan = currentPlan(sessionId, expectedRevision)
        BerlinTime.parseTimestamp(startedAt)
        val existing = sessions.get(sessionId)
        if (existing != null && existing.planRevision != plan.revision()) {
            throw StalePlanException()
        }
        if (existing != null && SessionStatus.isFinal(existing.status)) {
            throw IllegalStateException("Diese Sitzung ist bereits abgeschlossen.")
        }

        val session = if (existing == null) {
            TrainingSessionEntity(
                sessionId = sessionId,
                status = SessionStatus.IN_PROGRESS,
                startedAt = startedAt,
                endedAt = null,
                durationSeconds = null,
                rpe = null,
                note = "",
                currentExerciseIndex = plan.exercises.firstOrNull()?.exerciseIndex ?: 0,
                currentSetIndex = 0,
                updatedAtEpochMillis = updatedAtEpochMillis,
                planRevision = plan.revision()
            )
        } else {
            existing.copy(
                status = SessionStatus.IN_PROGRESS,
                startedAt = existing.startedAt ?: startedAt,
                endedAt = null,
                durationSeconds = null,
                updatedAtEpochMillis = updatedAtEpochMillis
            )
        }
        sessions.upsert(session)
        val storedProgress = progress.get(sessionId)
        if (storedProgress.isEmpty()) {
            if (existing?.startedAt != null) {
                throw IllegalStateException("Übungsdaten fehlen. Bitte öffne die Sitzung erneut.")
            }
            initializeProgress(plan, sessionId)
        } else if (storedProgress.size != plan.exercises.size) {
            throw IllegalStateException("Übungsdaten sind unvollständig. Bitte öffne die Sitzung erneut.")
        }
    }

    suspend fun updateSet(set: TrainingSetEntity, expectedRevision: Long? = null) =
        database.withTransaction {
            val plan = currentPlan(set.sessionId, expectedRevision)
            val session = activeSession(set.sessionId, plan.revision())
            val exercise = plan.planExercise(set.exerciseIndex)
            requiredProgress(set.sessionId, set.exerciseIndex)
            val existing = sets.get(set.sessionId, set.exerciseIndex, set.setIndex)
                ?: throw IllegalStateException("Satzdaten fehlen. Bitte öffne die Sitzung erneut.")
            val validated = validateSet(exercise, set)
            // Detailänderungen dürfen einen inzwischen gespeicherten Abschlussstatus nicht überschreiben.
            sets.upsert(
                existing.copy(
                    weightKg = validated.weightKg,
                    reps = validated.reps,
                    workSeconds = validated.workSeconds,
                    rir = validated.rir
                )
            )
            sessions.upsert(session.copy(updatedAtEpochMillis = System.currentTimeMillis()))
        }

    suspend fun setSetCompletion(
        sessionId: String,
        exerciseIndex: Int,
        setIndex: Int,
        completed: Boolean,
        expectedRevision: Long? = null,
        timerMutation: TimerMutation = TimerMutation.None
    ) = database.withTransaction {
        val plan = currentPlan(sessionId, expectedRevision)
        val session = activeSession(sessionId, plan.revision())
        val exercise = plan.planExercise(exerciseIndex)
        requiredProgress(sessionId, exerciseIndex)
        val existing = sets.get(sessionId, exerciseIndex, setIndex)
            ?: throw IllegalStateException("Satzdaten fehlen. Bitte öffne die Sitzung erneut.")
        sets.upsert(validateSet(exercise, existing.copy(completed = completed)))

        val position = plan.exercises.indexOfFirst { it.exerciseIndex == exerciseIndex }
        val lastSet = setIndex + 1 >= exercise.sets
        val hasNextExercise = lastSet && position + 1 < plan.exercises.size
        val nextExerciseIndex = if (hasNextExercise) {
            plan.exercises[position + 1].exerciseIndex
        } else {
            exerciseIndex
        }
        val nextSetIndex = when {
            !lastSet -> setIndex + 1
            hasNextExercise -> 0
            else -> setIndex
        }
        sessions.upsert(
            session.copy(
                currentExerciseIndex = nextExerciseIndex,
                currentSetIndex = nextSetIndex,
                updatedAtEpochMillis = System.currentTimeMillis()
            )
        )
        applyTimerMutation(timerMutation, sessionId, plan.revision())
    }

    suspend fun selectSet(
        sessionId: String,
        exerciseIndex: Int,
        setIndex: Int,
        expectedRevision: Long? = null,
        timerMutation: TimerMutation = TimerMutation.None
    ) = database.withTransaction {
        val plan = currentPlan(sessionId, expectedRevision)
        val session = activeSession(sessionId, plan.revision())
        val exercise = plan.planExercise(exerciseIndex)
        require(setIndex in 0 until exercise.sets) { "Der Satzindex ist ungültig." }
        val changed = session.currentExerciseIndex != exerciseIndex || session.currentSetIndex != setIndex
        sessions.upsert(
            session.copy(
                currentExerciseIndex = exerciseIndex,
                currentSetIndex = setIndex,
                updatedAtEpochMillis = System.currentTimeMillis()
            )
        )
        applyTimerMutation(timerMutation, sessionId, plan.revision(), selectionChanged = changed)
        changed
    }

    suspend fun updateProgress(value: ExerciseProgressEntity, expectedRevision: Long? = null) =
        database.withTransaction {
            val plan = currentPlan(value.sessionId, expectedRevision)
            val session = activeSession(value.sessionId, plan.revision())
            plan.planExercise(value.exerciseIndex)
            requiredProgress(value.sessionId, value.exerciseIndex)
            require(value.technique in Technique.allowed) { "Der Technikwert ist ungültig." }
            require(value.painScore == null || value.painScore in 0..10) {
                "Der Schmerzwert muss zwischen 0 und 10 liegen oder null sein."
            }
            progress.upsert(value)
            sessions.upsert(session.copy(updatedAtEpochMillis = System.currentTimeMillis()))
        }

    suspend fun finishSession(
        sessionId: String,
        status: String,
        rpe: Int?,
        note: String,
        endedAt: String = BerlinTime.nowIso(),
        updatedAtEpochMillis: Long = System.currentTimeMillis(),
        expectedRevision: Long? = null,
        timerMutation: TimerMutation = TimerMutation.None
    ) = database.withTransaction {
        require(status == SessionStatus.COMPLETED || status == SessionStatus.FAILED) {
            "Der Sitzungsstatus ist ungültig."
        }
        require(rpe == null || rpe in 0..10) { "RPE muss zwischen 0 und 10 liegen oder null sein." }
        val plan = currentPlan(sessionId, expectedRevision)
        val existing = sessions.get(sessionId)
        if (existing != null && existing.planRevision != plan.revision()) throw StalePlanException()
        if (existing != null && SessionStatus.isFinal(existing.status)) {
            throw IllegalStateException("Diese Sitzung ist bereits abgeschlossen.")
        }
        if (status == SessionStatus.COMPLETED && existing?.startedAt == null) {
            throw IllegalStateException("Bitte starte das Training, bevor du es als abgeschlossen markierst.")
        }

        val startedAt = existing?.startedAt
        val finalEnd = if (startedAt == null) null else {
            BerlinTime.parseTimestamp(endedAt)
            endedAt
        }
        val duration = if (startedAt != null && finalEnd != null) {
            BerlinTime.durationSeconds(startedAt, finalEnd)
        } else {
            null
        }
        sessions.upsert(
            TrainingSessionEntity(
                sessionId = sessionId,
                status = status,
                startedAt = startedAt,
                endedAt = finalEnd,
                durationSeconds = duration,
                rpe = rpe,
                note = note,
                currentExerciseIndex = existing?.currentExerciseIndex ?: 0,
                currentSetIndex = existing?.currentSetIndex ?: 0,
                updatedAtEpochMillis = updatedAtEpochMillis,
                planRevision = plan.revision()
            )
        )
        applyTimerMutation(timerMutation, sessionId, plan.revision())
    }

    suspend fun buildResult(sessionId: String): ResultFileDto = database.withTransaction {
        val plan = plans.getById(sessionId)?.sorted()
            ?: throw IllegalArgumentException("Der Trainingsplan wurde nicht gefunden.")
        val data = SessionData(sessions.get(sessionId), progress.get(sessionId), sets.get(sessionId))
        ResultMapper.map(plan, data)
    }

    suspend fun writeResultIfCurrent(
        sessionId: String,
        expectedJson: String,
        writer: (String) -> String
    ): String = fileTransactionMutex.withLock {
        val currentJson = ResultJson.encode(buildResult(sessionId))
        if (currentJson != expectedJson) {
            throw IllegalStateException("Der Trainingsstand wurde geändert. Bitte öffne die Exportzusammenfassung erneut.")
        }
        writer(currentJson)
    }

    fun observeTimer(): Flow<TimerEntity?> = timers.observe()

    suspend fun getTimer(): TimerEntity? = timers.get()

    private suspend fun applyTimerMutation(
        mutation: TimerMutation,
        sessionId: String,
        planRevision: Long,
        selectionChanged: Boolean = true
    ) {
        when (mutation) {
            TimerMutation.None -> Unit
            is TimerMutation.Upsert -> {
                val entity = mutation.entity
                require(
                    entity.sessionId == sessionId &&
                        entity.planRevision == planRevision &&
                        entity.timerId.isNotBlank()
                ) { "Die Timer-Identität passt nicht zum aktuellen Trainingsplan." }
                timers.upsert(entity)
            }
            TimerMutation.ClearCurrentSession -> clearTimerForSession(sessionId)
            TimerMutation.ClearCurrentSessionOnChange -> {
                if (selectionChanged) clearTimerForSession(sessionId)
            }
        }
    }

    private suspend fun clearTimerForSession(sessionId: String) {
        if (timers.get()?.sessionId == sessionId) timers.clear()
    }

    private suspend fun currentPlan(sessionId: String, expectedRevision: Long?): PlanWithExercises {
        val plan = plans.getById(sessionId)?.sorted()
            ?: throw IllegalArgumentException("Der Trainingsplan wurde nicht gefunden.")
        if (expectedRevision != null && plan.revision() != expectedRevision) throw StalePlanException()
        return plan
    }

    private suspend fun activeSession(sessionId: String, planRevision: Long): TrainingSessionEntity {
        val session = sessions.get(sessionId)
            ?: throw IllegalStateException("Bitte starte das Training zuerst.")
        if (session.planRevision != planRevision) throw StalePlanException()
        if (SessionStatus.isFinal(session.status)) {
            throw IllegalStateException("Diese Sitzung ist bereits abgeschlossen und nicht mehr bearbeitbar.")
        }
        return session
    }

    private suspend fun requiredProgress(sessionId: String, exerciseIndex: Int) {
        if (progress.get(sessionId, exerciseIndex) == null) {
            throw IllegalStateException("Übungsdaten fehlen. Bitte öffne die Sitzung erneut.")
        }
    }

    private suspend fun initializeProgress(plan: PlanWithExercises, sessionId: String) {
        progress.upsertAll(plan.exercises.map {
            ExerciseProgressEntity(sessionId, it.exerciseIndex, Technique.EMPTY, null, "")
        })
        sets.upsertAll(plan.exercises.flatMap { exercise ->
            (0 until exercise.sets).map { setIndex ->
                TrainingSetEntity(
                    sessionId = sessionId,
                    exerciseIndex = exercise.exerciseIndex,
                    setIndex = setIndex,
                    completed = null,
                    weightKg = null,
                    reps = if (exercise.workSeconds == null) exercise.repsMin else null,
                    workSeconds = null,
                    rir = null
                )
            }
        })
    }

    private fun validateSet(exercise: PlanExerciseEntity, set: TrainingSetEntity): TrainingSetEntity {
        require(set.setIndex in 0 until exercise.sets) { "Der Satzindex ist ungültig." }
        require(set.weightKg == null || (set.weightKg.isFinite() && set.weightKg >= 0.0)) {
            "Das Gewicht muss eine endliche, nichtnegative Zahl oder leer sein."
        }
        require(set.rir == null || set.rir in 0..10) { "RIR muss zwischen 0 und 10 liegen oder leer sein." }
        return if (exercise.workSeconds == null) {
            require(set.reps == null || set.reps >= 0) { "Wiederholungen müssen null oder nichtnegativ sein." }
            set.copy(workSeconds = null)
        } else {
            require(set.workSeconds == null || set.workSeconds >= 0) {
                "Sekunden müssen null oder nichtnegativ sein."
            }
            set.copy(reps = null)
        }
    }
}

private fun PlanEntity.conflictStamp() = PlanConflictStamp(sessionId, date, importedAtEpochMillis)
private fun PlanWithExercises.revision(): Long = plan.importedAtEpochMillis
private fun PlanWithExercises.planExercise(exerciseIndex: Int): PlanExerciseEntity =
    exercises.firstOrNull { it.exerciseIndex == exerciseIndex }
        ?: throw IllegalArgumentException("Die Übung wurde nicht gefunden.")

private fun de.viva.training.data.dto.PlanExerciseDto.toEntity(sessionId: String) = PlanExerciseEntity(
    sessionId = sessionId,
    exerciseIndex = exerciseIndex,
    name = name,
    target = target,
    sets = sets,
    repsMin = repsMin,
    repsMax = repsMax,
    workSeconds = workSeconds,
    restSeconds = restSeconds,
    plannedWeightKg = plannedWeightKg,
    tip = tip,
    url = url
)
