package de.viva.training

import android.content.Context
import android.os.SystemClock
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.viva.training.data.PlanJson
import de.viva.training.data.TrainingRepository
import de.viva.training.data.dto.Technique
import de.viva.training.data.local.ExerciseProgressEntity
import de.viva.training.data.local.TrainingSetEntity
import de.viva.training.data.local.VIVA_MIGRATION_1_2
import de.viva.training.data.local.VIVA_MIGRATION_2_3
import de.viva.training.data.local.VIVA_MIGRATION_3_4
import de.viva.training.data.local.VIVA_MIGRATION_4_5
import de.viva.training.data.local.VivaDatabase
import de.viva.training.timer.TimerEntityMapper
import de.viva.training.timer.TimerMode
import de.viva.training.timer.TimerState
import de.viva.training.timer.TimerStatus
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals

@RunWith(AndroidJUnit4::class)
class RestartInstrumentedTest {
    @Test
    fun roomUndTimerUeberstehenDatenbankNeustart() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "viva-restart-test.db"
        context.deleteDatabase(databaseName)
        var database: VivaDatabase? = null

        fun openDatabase(): VivaDatabase = Room.databaseBuilder(context, VivaDatabase::class.java, databaseName)
            .addMigrations(VIVA_MIGRATION_1_2, VIVA_MIGRATION_2_3, VIVA_MIGRATION_3_4, VIVA_MIGRATION_4_5)
            .build()

        try {
            val firstDatabase = openDatabase()
            database = firstDatabase
            val repository = TrainingRepository(firstDatabase)
            val plan = PlanJson.parse(
                context.assets.open("fixtures/viva-plan-2026-01-12.json")
                    .bufferedReader().use { it.readText() }
            )
            repository.importPlan(plan)
            val revision = repository.getPlan(plan.sessionId)!!.plan.importedAtEpochMillis
            repository.startSession(plan.sessionId, startedAt = "2026-01-12T17:30:00+01:00")
            repository.updateSet(
                TrainingSetEntity(plan.sessionId, 0, 0, null, 42.5, 9, null, 1)
            )
            repository.updateProgress(
                ExerciseProgressEntity(plan.sessionId, 0, Technique.CHECK, 3, "Nach Neustart")
            )

            val nowElapsed = SystemClock.elapsedRealtime()
            val nowWall = System.currentTimeMillis()
            val timer = TimerState().start(
                plan.sessionId,
                TimerMode.WORK,
                90,
                nowElapsed,
                nowWall,
                planRevision = revision,
                timerId = "restart-timer"
            )
            firstDatabase.timerDao().upsert(TimerEntityMapper.toEntity(timer, nowElapsed, nowWall))
            val expectedEnd = timer.endElapsedRealtime
            firstDatabase.close()
            database = null

            val secondDatabase = openDatabase()
            database = secondDatabase
            val restoredRepository = TrainingRepository(secondDatabase)
            val restored = restoredRepository.getSessionData(plan.sessionId)
            assertEquals("2026-01-12T17:30:00+01:00", restored.session?.startedAt)
            assertEquals(revision, restored.session?.planRevision)
            assertEquals(42.5, restored.sets.first().weightKg)
            assertEquals(9, restored.sets.first().reps)
            assertEquals(3, restored.progress.first().painScore)
            assertEquals("Nach Neustart", restored.progress.first().note)

            val restoredTimer = TimerEntityMapper.restoreTransition(
                restoredRepository.getTimer(),
                nowElapsed + 5_000L,
                nowWall + 5_000L
            ).state
            assertEquals(TimerStatus.RUNNING, restoredTimer.status)
            assertEquals(85, restoredTimer.remainingSeconds)
            assertEquals(expectedEnd, restoredTimer.endElapsedRealtime)
            assertEquals(revision, restoredTimer.planRevision)
            assertEquals("restart-timer", restoredTimer.timerId)
        } finally {
            database?.close()
            context.deleteDatabase(databaseName)
        }
    }
}
