package de.viva.training.data.local

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "plans",
    indices = [Index(value = ["date"], unique = true)]
)
data class PlanEntity(
    @PrimaryKey val sessionId: String,
    val date: String,
    val location: String?,
    val unit: String?,
    val programWeek: Int?,
    val title: String?,
    val note: String?,
    val importedAtEpochMillis: Long
)

@Entity(
    tableName = "plan_exercises",
    primaryKeys = ["sessionId", "exerciseIndex"],
    foreignKeys = [
        ForeignKey(
            entity = PlanEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class PlanExerciseEntity(
    val sessionId: String,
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

data class PlanWithExercises(
    @Embedded val plan: PlanEntity,
    @Relation(parentColumn = "sessionId", entityColumn = "sessionId")
    val exercises: List<PlanExerciseEntity>
) {
    fun sorted(): PlanWithExercises = copy(exercises = exercises.sortedBy { it.exerciseIndex })
}

@Entity(
    tableName = "sessions",
    foreignKeys = [
        ForeignKey(
            entity = PlanEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class TrainingSessionEntity(
    @PrimaryKey val sessionId: String,
    val status: String,
    val startedAt: String?,
    val endedAt: String?,
    val durationSeconds: Int?,
    val rpe: Int?,
    val note: String,
    val currentExerciseIndex: Int,
    val currentSetIndex: Int,
    val updatedAtEpochMillis: Long,
    @ColumnInfo(defaultValue = "0") val planRevision: Long
)

@Entity(
    tableName = "exercise_progress",
    primaryKeys = ["sessionId", "exerciseIndex"],
    foreignKeys = [
        ForeignKey(
            entity = TrainingSessionEntity::class,
            parentColumns = ["sessionId"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ExerciseProgressEntity(
    val sessionId: String,
    val exerciseIndex: Int,
    val technique: String,
    val painScore: Int?,
    val note: String
)

@Entity(
    tableName = "training_sets",
    primaryKeys = ["sessionId", "exerciseIndex", "setIndex"],
    foreignKeys = [
        ForeignKey(
            entity = ExerciseProgressEntity::class,
            parentColumns = ["sessionId", "exerciseIndex"],
            childColumns = ["sessionId", "exerciseIndex"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class TrainingSetEntity(
    val sessionId: String,
    val exerciseIndex: Int,
    val setIndex: Int,
    val completed: Boolean?,
    val weightKg: Double?,
    val reps: Int?,
    val workSeconds: Int?,
    val rir: Int?
)

@Entity(tableName = "timer_state")
data class TimerEntity(
    @PrimaryKey val id: Int = 1,
    val sessionId: String?,
    val mode: String?,
    val status: String,
    val durationSeconds: Int,
    val remainingSeconds: Int,
    val endElapsedRealtime: Long?,
    val endWallClockMillis: Long?,
    val updatedElapsedRealtime: Long,
    val updatedAtEpochMillis: Long,
    @ColumnInfo(defaultValue = "''") val bootId: String = "",
    @ColumnInfo(defaultValue = "0") val planRevision: Long = 0L,
    @ColumnInfo(defaultValue = "''") val timerId: String = ""
)

@Entity(tableName = "timer_signal_outbox")
data class TimerSignalEntity(
    @PrimaryKey val timerId: String,
    val sessionId: String,
    val planRevision: Long,
    @ColumnInfo(defaultValue = "0") val delivered: Boolean = false,
    @ColumnInfo(defaultValue = "0") val cancelled: Boolean = false,
    val createdAtEpochMillis: Long
)

data class SessionData(
    val session: TrainingSessionEntity?,
    val progress: List<ExerciseProgressEntity>,
    val sets: List<TrainingSetEntity>
)
