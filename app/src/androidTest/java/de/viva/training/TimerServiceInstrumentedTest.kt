package de.viva.training

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.viva.training.data.PlanJson
import de.viva.training.data.local.TimerEntity
import de.viva.training.timer.TimerEntityMapper
import de.viva.training.timer.TimerMode
import de.viva.training.timer.TimerState
import de.viva.training.timer.TimerService
import de.viva.training.timer.TimerStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class TimerServiceInstrumentedTest {
    @Test
    fun servicePersistiertFinishNachEchterAblaufzeit() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as VivaApplication
        assumeNoActiveForeignTimer(app)

        val sessionId = "service-test-${System.nanoTime()}"
        val timerId = "service-timer-${System.nanoTime()}"
        val plan = PlanJson.parse(
            app.assets.open("fixtures/viva-plan-2026-01-12.json").bufferedReader().use { it.readText() }
        ).copy(sessionId = sessionId, date = "2099-01-01")
        var imported = false
        var startSent = false
        var revision: Long? = null
        var scenario: ActivityScenario<MainActivity>? = null

        fun send(action: String, revision: Long? = null) {
            val intent = Intent(context, TimerService::class.java).setAction(action)
                .putExtra(TimerService.EXTRA_SESSION_ID, sessionId)
                .putExtra(TimerService.EXTRA_TIMER_ID, timerId)
                .putExtra(TimerService.EXTRA_MODE, TimerMode.WORK.name)
                .putExtra(TimerService.EXTRA_DURATION_SECONDS, 1)
            if (revision != null) intent.putExtra(TimerService.EXTRA_PLAN_REVISION, revision)
            ContextCompat.startForegroundService(context, intent)
        }

        try {
            runBlocking { app.repository.importPlan(plan, importedAtEpochMillis = 1000L) }
            imported = true
            revision = runBlocking {
                app.repository.getPlan(sessionId)!!.plan.importedAtEpochMillis
            }
            scenario = ActivityScenario.launch(MainActivity::class.java)
            send(TimerService.ACTION_START, revision)
            startSent = true

            val finished = waitForStatus(app, TimerStatus.FINISHED.name, 8_000L)
            assertEquals(TimerStatus.FINISHED.name, finished)
            val stored = runBlocking { app.database.timerDao().get() }
            assertEquals(revision, stored?.planRevision)
            assertEquals(sessionId, stored?.sessionId)
            assertEquals(timerId, stored?.timerId)

            send(TimerService.ACTION_SKIP, revision)
            assertEquals(TimerStatus.IDLE.name, waitForStatus(app, TimerStatus.IDLE.name, 4_000L))
        } finally {
            val current = runBlocking { app.database.timerDao().get() }
            if (startSent && current?.sessionId == sessionId) {
                try {
                    val intent = Intent(context, TimerService::class.java)
                        .setAction(TimerService.ACTION_SKIP)
                        .putExtra(TimerService.EXTRA_SESSION_ID, current.sessionId)
                        .putExtra(TimerService.EXTRA_PLAN_REVISION, current.planRevision)
                        .putExtra(TimerService.EXTRA_TIMER_ID, current.timerId)
                    ContextCompat.startForegroundService(context, intent)
                } catch (_: Exception) {
                    // Der anschließende Cleanup löscht ausschließlich die eigene Testzeile.
                }
            }
            runBlocking {
                val timer = app.database.timerDao().get()
                if (timer?.sessionId == sessionId) app.database.timerDao().clear()
                if (imported) app.database.planDao().deleteById(sessionId)
            }
            scenario?.close()
        }
        Unit
    }

    @Test
    fun serviceIgnoriertFremdeUndVeralteteTimerIdentitaeten() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as VivaApplication
        assumeNoActiveForeignTimer(app)

        val runId = System.nanoTime()
        val sessionA = "identity-a-$runId"
        val sessionB = "identity-b-$runId"
        val timerB = "identity-timer-b-$runId"
        val wrongTimer = "identity-timer-wrong-$runId"
        val revision = 7_000L
        val fixture = app.assets.open("fixtures/viva-plan-2026-01-12.json")
            .bufferedReader().use { it.readText() }
        val planA = PlanJson.parse(fixture).copy(sessionId = sessionA, date = "2099-02-01")
        val planB = PlanJson.parse(fixture).copy(sessionId = sessionB, date = "2099-02-02")
        var startSent = false
        var scenario: ActivityScenario<MainActivity>? = null

        fun send(
            action: String,
            sessionId: String,
            timerId: String,
            planRevision: Long = revision,
            extraSeconds: Int = 0
        ) {
            val intent = Intent(context, TimerService::class.java).setAction(action)
                .putExtra(TimerService.EXTRA_SESSION_ID, sessionId)
                .putExtra(TimerService.EXTRA_PLAN_REVISION, planRevision)
                .putExtra(TimerService.EXTRA_TIMER_ID, timerId)
                .putExtra(TimerService.EXTRA_MODE, TimerMode.WORK.name)
                .putExtra(TimerService.EXTRA_DURATION_SECONDS, 60)
                .putExtra(TimerService.EXTRA_SECONDS, extraSeconds)
            ContextCompat.startForegroundService(context, intent)
        }

        try {
            runBlocking {
                app.repository.importPlan(planA, importedAtEpochMillis = revision)
                app.repository.importPlan(planB, importedAtEpochMillis = revision)
            }
            scenario = ActivityScenario.launch(MainActivity::class.java)
            send(TimerService.ACTION_START, sessionB, timerB)
            startSent = true
            val running = waitForTimer(app, 4_000L) {
                it?.status == TimerStatus.RUNNING.name && it.sessionId == sessionB && it.timerId == timerB
            }
            assertEquals(TimerStatus.RUNNING.name, running?.status)

            // Nur die anschließende korrekte Zeitkorrektur darf ausgeführt werden.
            send(TimerService.ACTION_PAUSE, sessionA, timerB)
            send(TimerService.ACTION_PAUSE, sessionB, wrongTimer)
            send(TimerService.ACTION_PAUSE, sessionB, timerB, planRevision = revision + 1L)
            send(TimerService.ACTION_ADD_SECONDS, sessionB, timerB, extraSeconds = 15)
            val extended = waitForTimer(app, 4_000L) {
                it?.sessionId == sessionB && it.durationSeconds == 75
            }
            assertEquals(75, extended?.durationSeconds)
            assertEquals(TimerStatus.RUNNING.name, extended?.status)
            assertEquals(timerB, extended?.timerId)

            // Ein fälschlich akzeptierter SKIP würde auch das korrekte PAUSE vereiteln.
            send(TimerService.ACTION_SKIP, sessionA, timerB)
            send(TimerService.ACTION_SKIP, sessionB, wrongTimer)
            send(TimerService.ACTION_SKIP, sessionB, timerB, planRevision = revision + 1L)
            send(TimerService.ACTION_PAUSE, sessionB, timerB)
            assertEquals(TimerStatus.PAUSED.name, waitForStatus(app, TimerStatus.PAUSED.name, 4_000L))
            val paused = runBlocking { app.database.timerDao().get() }
            assertEquals(sessionB, paused?.sessionId)
            assertEquals(revision, paused?.planRevision)
            assertEquals(timerB, paused?.timerId)

            send(TimerService.ACTION_SKIP, sessionB, timerB)
            assertEquals(TimerStatus.IDLE.name, waitForStatus(app, TimerStatus.IDLE.name, 4_000L))
        } finally {
            val current = runBlocking { app.database.timerDao().get() }
            if (startSent && current?.sessionId == sessionB) {
                try {
                    send(
                        TimerService.ACTION_SKIP,
                        sessionId = current.sessionId!!,
                        timerId = current.timerId,
                        planRevision = current.planRevision
                    )
                } catch (_: Exception) {
                    // Nur die eindeutige Test-Session wird anschließend entfernt.
                }
            }
            runBlocking {
                val timer = app.database.timerDao().get()
                if (timer?.sessionId == sessionA || timer?.sessionId == sessionB) {
                    app.database.timerDao().clear()
                }
                app.database.planDao().deleteById(sessionA)
                app.database.planDao().deleteById(sessionB)
            }
            scenario?.close()
        }
        Unit
    }

    @Test
    fun legacyTimerIdWirdBeimErstenRestorePersistentUndStabilVergeben() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as VivaApplication
        val existing = runBlocking { app.database.timerDao().get() }
        Assume.assumeTrue(
            "Der Legacy-Test benötigt keine fremde Timerzeile",
            existing == null || existing.status == TimerStatus.IDLE.name
        )
        val sessionId = "legacy-timer-${System.nanoTime()}"
        val plan = PlanJson.parse(
            app.assets.open("fixtures/viva-plan-2026-01-12.json").bufferedReader().use { it.readText() }
        ).copy(sessionId = sessionId, date = "2099-04-01")
        var scenario: ActivityScenario<MainActivity>? = null
        var imported = false

        fun send(action: String, timerId: String? = null, revision: Long? = null, seconds: Int = 0) {
            val intent = Intent(context, TimerService::class.java).setAction(action)
                .putExtra(TimerService.EXTRA_SESSION_ID, sessionId)
                .putExtra(TimerService.EXTRA_MODE, TimerMode.WORK.name)
                .putExtra(TimerService.EXTRA_DURATION_SECONDS, 60)
                .putExtra(TimerService.EXTRA_SECONDS, seconds)
            if (timerId != null) intent.putExtra(TimerService.EXTRA_TIMER_ID, timerId)
            if (revision != null) intent.putExtra(TimerService.EXTRA_PLAN_REVISION, revision)
            ContextCompat.startForegroundService(context, intent)
        }

        try {
            runBlocking {
                app.repository.importPlan(plan, importedAtEpochMillis = 1000L)
                app.repository.startSession(sessionId)
            }
            imported = true
            val revision = runBlocking { app.repository.getPlan(sessionId)!!.plan.importedAtEpochMillis }
            val now = SystemClock.elapsedRealtime()
            val legacy = TimerState().start(
                sessionId,
                TimerMode.WORK,
                60,
                now,
                System.currentTimeMillis(),
                planRevision = revision,
                timerId = ""
            )
            runBlocking {
                app.database.timerDao().upsert(TimerEntityMapper.toEntity(legacy, now, System.currentTimeMillis()))
            }
            scenario = ActivityScenario.launch(MainActivity::class.java)
            send(TimerService.ACTION_RESTORE)
            val identified = waitForTimer(app, 4_000L) {
                it?.sessionId == sessionId && !it.timerId.isNullOrBlank()
            }
            val assignedId = identified?.timerId
            assertTrue(!assignedId.isNullOrBlank())

            // Ein Befehl mit der alten leeren ID darf nicht pausieren; die korrekte Korrektur schon.
            send(TimerService.ACTION_PAUSE, timerId = "", revision = revision)
            send(TimerService.ACTION_ADD_SECONDS, timerId = assignedId, revision = revision, seconds = 15)
            val extended = waitForTimer(app, 4_000L) {
                it?.sessionId == sessionId && it.durationSeconds == 75
            }
            assertEquals(TimerStatus.RUNNING.name, extended?.status)
            assertEquals(assignedId, extended?.timerId)

            send(TimerService.ACTION_PAUSE, timerId = assignedId, revision = revision)
            assertEquals(TimerStatus.PAUSED.name, waitForStatus(app, TimerStatus.PAUSED.name, 4_000L))
            val paused = runBlocking { app.database.timerDao().get() }
            assertEquals(assignedId, paused?.timerId)
            send(TimerService.ACTION_SKIP, timerId = assignedId, revision = revision)
            assertEquals(TimerStatus.IDLE.name, waitForStatus(app, TimerStatus.IDLE.name, 4_000L))
        } finally {
            val current = runBlocking { app.database.timerDao().get() }
            if (current?.sessionId == sessionId && current.timerId.isNotBlank()) {
                try {
                    send(
                        TimerService.ACTION_SKIP,
                        timerId = current.timerId,
                        revision = current.planRevision
                    )
                } catch (_: Exception) {
                    // Nur die eigene Legacy-Testzeile wird anschließend entfernt.
                }
            }
            runBlocking {
                val timer = app.database.timerDao().get()
                if (timer?.sessionId == sessionId) app.database.timerDao().clear()
                if (imported) app.database.planDao().deleteById(sessionId)
            }
            scenario?.close()
        }
        Unit
    }

    private fun assumeNoActiveForeignTimer(app: VivaApplication) {
        val existing = runBlocking { app.database.timerDao().get() }
        Assume.assumeTrue(
            "Der Test benötigt keinen fremden aktiven Timer",
            existing?.status != TimerStatus.RUNNING.name && existing?.status != TimerStatus.PAUSED.name
        )
    }

    private fun waitForStatus(app: VivaApplication, expected: String, timeoutMillis: Long): String? =
        waitForTimer(app, timeoutMillis) { it?.status == expected }?.status

    private fun waitForTimer(
        app: VivaApplication,
        timeoutMillis: Long,
        predicate: (TimerEntity?) -> Boolean
    ): TimerEntity? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMillis
        var stored: TimerEntity? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            stored = runBlocking { app.database.timerDao().get() }
            if (predicate(stored)) return stored
            Thread.sleep(100L)
        }
        return stored
    }
}
