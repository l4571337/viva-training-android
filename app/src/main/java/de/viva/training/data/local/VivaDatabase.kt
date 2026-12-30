package de.viva.training.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        PlanEntity::class,
        PlanExerciseEntity::class,
        TrainingSessionEntity::class,
        ExerciseProgressEntity::class,
        TrainingSetEntity::class,
        TimerEntity::class,
        TimerSignalEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class VivaDatabase : RoomDatabase() {
    abstract fun planDao(): PlanDao
    abstract fun sessionDao(): SessionDao
    abstract fun progressDao(): ProgressDao
    abstract fun setDao(): SetDao
    abstract fun timerDao(): TimerDao
    abstract fun timerSignalDao(): TimerSignalDao
}
