package de.viva.training.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PlanDao {
    @Transaction
    @Query("SELECT * FROM plans WHERE date = :date LIMIT 1")
    fun observeByDate(date: String): Flow<PlanWithExercises?>

    @Transaction
    @Query("SELECT * FROM plans WHERE sessionId = :sessionId LIMIT 1")
    fun observeById(sessionId: String): Flow<PlanWithExercises?>

    @Transaction
    @Query("SELECT * FROM plans WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getById(sessionId: String): PlanWithExercises?

    @Query("SELECT importedAtEpochMillis FROM plans WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getRevision(sessionId: String): Long?

    @Query("SELECT * FROM plans WHERE sessionId = :sessionId OR date = :date")
    suspend fun findConflicts(sessionId: String, date: String): List<PlanEntity>

    @Insert
    suspend fun insertPlan(plan: PlanEntity)

    @Insert
    suspend fun insertExercises(exercises: List<PlanExerciseEntity>)

    @Query("DELETE FROM plans WHERE sessionId = :sessionId")
    suspend fun deleteById(sessionId: String)
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions WHERE sessionId = :sessionId LIMIT 1")
    fun observe(sessionId: String): Flow<TrainingSessionEntity?>

    @Query("SELECT * FROM sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun get(sessionId: String): TrainingSessionEntity?

    @Upsert
    suspend fun upsert(session: TrainingSessionEntity)
}

@Dao
interface ProgressDao {
    @Query("SELECT * FROM exercise_progress WHERE sessionId = :sessionId ORDER BY exerciseIndex")
    fun observe(sessionId: String): Flow<List<ExerciseProgressEntity>>

    @Query("SELECT * FROM exercise_progress WHERE sessionId = :sessionId ORDER BY exerciseIndex")
    suspend fun get(sessionId: String): List<ExerciseProgressEntity>

    @Query("SELECT * FROM exercise_progress WHERE sessionId = :sessionId AND exerciseIndex = :exerciseIndex LIMIT 1")
    suspend fun get(sessionId: String, exerciseIndex: Int): ExerciseProgressEntity?

    @Upsert
    suspend fun upsert(progress: ExerciseProgressEntity)

    @Upsert
    suspend fun upsertAll(progress: List<ExerciseProgressEntity>)
}

@Dao
interface SetDao {
    @Query("SELECT * FROM training_sets WHERE sessionId = :sessionId ORDER BY exerciseIndex, setIndex")
    fun observe(sessionId: String): Flow<List<TrainingSetEntity>>

    @Query("SELECT * FROM training_sets WHERE sessionId = :sessionId ORDER BY exerciseIndex, setIndex")
    suspend fun get(sessionId: String): List<TrainingSetEntity>

    @Query("SELECT * FROM training_sets WHERE sessionId = :sessionId AND exerciseIndex = :exerciseIndex AND setIndex = :setIndex LIMIT 1")
    suspend fun get(sessionId: String, exerciseIndex: Int, setIndex: Int): TrainingSetEntity?

    @Upsert
    suspend fun upsert(set: TrainingSetEntity)

    @Upsert
    suspend fun upsertAll(sets: List<TrainingSetEntity>)
}

@Dao
interface TimerDao {
    @Query("SELECT * FROM timer_state WHERE id = 1 LIMIT 1")
    fun observe(): Flow<TimerEntity?>

    @Query("SELECT * FROM timer_state WHERE id = 1 LIMIT 1")
    suspend fun get(): TimerEntity?

    @Upsert
    suspend fun upsert(timer: TimerEntity)

    @Query("DELETE FROM timer_state WHERE id = 1")
    suspend fun clear()
}

@Dao
interface TimerSignalDao {
    @Query(
        "SELECT * FROM timer_signal_outbox " +
            "WHERE delivered = 0 AND cancelled = 0 ORDER BY createdAtEpochMillis, timerId LIMIT 1"
    )
    suspend fun nextPending(): TimerSignalEntity?

    @Query("SELECT * FROM timer_signal_outbox WHERE timerId = :timerId LIMIT 1")
    suspend fun get(timerId: String): TimerSignalEntity?

    @Upsert
    suspend fun upsert(signal: TimerSignalEntity)

    @Query(
        "UPDATE timer_signal_outbox SET delivered = 1 " +
            "WHERE timerId = :timerId AND delivered = 0 AND cancelled = 0"
    )
    suspend fun markDelivered(timerId: String): Int

    @Query(
        "UPDATE timer_signal_outbox SET cancelled = 1 " +
            "WHERE sessionId = :sessionId AND delivered = 0 AND cancelled = 0"
    )
    suspend fun cancelForSession(sessionId: String): Int

    @Query(
        "UPDATE timer_signal_outbox SET cancelled = 1 " +
            "WHERE sessionId = :sessionId AND planRevision = :planRevision " +
            "AND delivered = 0 AND cancelled = 0"
    )
    suspend fun cancelForGeneration(sessionId: String, planRevision: Long): Int

    @Query(
        "SELECT * FROM timer_signal_outbox " +
            "WHERE sessionId = :sessionId AND planRevision = :planRevision"
    )
    suspend fun getForGeneration(sessionId: String, planRevision: Long): List<TimerSignalEntity>

    @Query("UPDATE timer_signal_outbox SET cancelled = 1 WHERE timerId = :timerId")
    suspend fun cancel(timerId: String): Int
}

/** Storniert alle syntaktisch ungültigen Legacy-IDs, einschließlich Whitespace. */
suspend fun TimerSignalDao.cancelBlankForGeneration(sessionId: String, planRevision: Long): Int {
    var cancelled = 0
    getForGeneration(sessionId, planRevision).forEach { signal ->
        if (signal.timerId.isBlank()) cancelled += cancel(signal.timerId)
    }
    return cancelled
}
