package de.viva.training

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.viva.training.data.PlanJson
import de.viva.training.data.TrainingRepository
import de.viva.training.data.dto.SessionStatus
import de.viva.training.data.local.VivaDatabase
import de.viva.training.timer.TimerCommander
import de.viva.training.timer.TimerEntityMapper
import de.viva.training.timer.TimerIdentity
import de.viva.training.timer.TimerMode
import de.viva.training.timer.TimerState
import de.viva.training.viewmodel.TrainingViewModel
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class TrainingViewModelInstrumentedTest {
    @Test
    fun neuerTimerIdentityWirdFuerSofortigePauseBereitsBeimKlickVerwendet() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, VivaDatabase::class.java).build()
        val repository = TrainingRepository(database)
        val commander = RecordingCommander()
        val plan = PlanJson.parse(asset(context)).copy(sessionId = "fifo-session", date = "2099-03-01")
        repository.importPlan(plan, importedAtEpochMillis = 100L)
        repository.startSession(plan.sessionId)
        val revision = repository.getPlan(plan.sessionId)!!.plan.importedAtEpochMillis
        val now = SystemClock.elapsedRealtime()
        val old = TimerState().start(
            plan.sessionId,
            TimerMode.WORK,
            60,
            now,
            System.currentTimeMillis(),
            planRevision = revision,
            timerId = "old-timer-id"
        )
        database.timerDao().upsert(TimerEntityMapper.toEntity(old, now, System.currentTimeMillis()))
        val viewModel = TrainingViewModel(plan.sessionId, repository, commander)
        try {
            waitUntil { viewModel.ui.value.plan != null && viewModel.ui.value.data.session != null }
            waitUntil { viewModel.ui.value.timer.timerId == "old-timer-id" }

            viewModel.startSet(1, 0) // Zeitübung: ersetzt den alten Timer durch eine neue Identität.
            viewModel.pauseTimer()
            waitUntil { commander.pauses.isNotEmpty() }

            val stored = repository.getTimer()
            val pauseIdentity = commander.pauses.last()
            assertEquals(plan.sessionId, pauseIdentity.sessionId)
            assertEquals(revision, pauseIdentity.planRevision)
            assertEquals(stored?.timerId, pauseIdentity.timerId)
            assertNotEquals("old-timer-id", pauseIdentity.timerId)
        } finally {
            viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
            database.close()
        }
        Unit
    }

    @Test
    fun queuedStartUndSofortigesFinishHinterlassenKeinenTimer() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, VivaDatabase::class.java).build()
        val repository = TrainingRepository(database)
        val commander = RecordingCommander()
        val plan = PlanJson.parse(asset(context)).copy(sessionId = "finish-race", date = "2099-03-02")
        repository.importPlan(plan, importedAtEpochMillis = 100L)
        repository.startSession(plan.sessionId)
        val viewModel = TrainingViewModel(plan.sessionId, repository, commander)
        try {
            waitUntil { viewModel.ui.value.plan != null && viewModel.ui.value.data.session != null }
            viewModel.startSet(1, 0) // Zeitübung: erzeugt automatisch einen WORK-Timer.
            viewModel.finishSession(SessionStatus.COMPLETED, null, "Race-Test")

            waitUntil {
                repository.getSessionData(plan.sessionId).session?.status == SessionStatus.COMPLETED &&
                    repository.getTimer() == null
            }
            assertEquals(SessionStatus.COMPLETED, repository.getSessionData(plan.sessionId).session?.status)
            assertNull(repository.getTimer())
            assertTrue(commander.restores.get() >= 2)
        } finally {
            viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
            database.close()
        }
        Unit
    }

    private fun asset(context: Context): String =
        context.assets.open("fixtures/viva-plan-2026-01-12.json").bufferedReader().use { it.readText() }

    private suspend fun waitUntil(timeoutMillis: Long = 5_000L, condition: suspend () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        while (!condition()) {
            if (SystemClock.elapsedRealtime() >= deadline) {
                throw AssertionError("Bedingung wurde nicht innerhalb von $timeoutMillis ms erfüllt")
            }
            delay(50L)
        }
    }
}

private class RecordingCommander : TimerCommander {
    val pauses = CopyOnWriteArrayList<TimerIdentity>()
    val restores = AtomicInteger()

    override fun start(
        sessionId: String,
        planRevision: Long,
        timerId: String,
        mode: TimerMode,
        durationSeconds: Int,
        expectedIdentity: TimerIdentity?
    ) = Unit

    override fun pause(identity: TimerIdentity) {
        pauses.add(identity)
    }

    override fun resume(identity: TimerIdentity) = Unit
    override fun skip(identity: TimerIdentity) = Unit
    override fun addSeconds(identity: TimerIdentity, seconds: Int) = Unit
    override fun restore() {
        restores.incrementAndGet()
    }

    override fun testFeedback() = Unit
}
