package de.viva.training

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.viva.training.data.PlanConflictStamp
import de.viva.training.data.PlanJson
import de.viva.training.data.TrainingRepository
import de.viva.training.data.local.TimerSignalEntity
import de.viva.training.data.local.VivaDatabase
import de.viva.training.timer.TimerEntityMapper
import de.viva.training.timer.TimerIdentity
import de.viva.training.timer.TimerMode
import de.viva.training.timer.TimerSignalDelivery
import de.viva.training.timer.TimerSignalEmitter
import de.viva.training.timer.TimerState
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class TimerSignalDeliveryInstrumentedTest {
    @Test
    fun outboxUeberstehtTimerErsetzungUndWirdNurEinmalBestätigt() = runBlocking {
        withDatabase { database, repository ->
            val sessionId = "signal-replacement"
            repository.importPlan(plan(sessionId, "2099-05-01"), importedAtEpochMillis = 100L)
            val revision = repository.getPlan(sessionId)!!.plan.importedAtEpochMillis
            val identity = TimerIdentity(sessionId, revision, "timer-a")
            val emitter = RecordingEmitter()
            val delivery = TimerSignalDelivery(database, emitter)
            database.withTransaction { delivery.ensureSignalOutbox(identity, 1_000L) }

            val replacement = TimerState().start(
                sessionId,
                TimerMode.WORK,
                60,
                1_000L,
                1_000L,
                planRevision = revision,
                timerId = "timer-b"
            )
            database.timerDao().upsert(TimerEntityMapper.toEntity(replacement, 1_000L, 1_000L, bootId = "test"))

            delivery.deliverPendingSignals()
            assertEquals(1, emitter.count)
            assertTrue(database.timerSignalDao().get("timer-a")!!.delivered)
            delivery.deliverPendingSignals()
            assertEquals(1, emitter.count)
        }
        Unit
    }

    @Test
    fun reimportStorniertVeraltetenSignalauftragOhneAusgabe() = runBlocking {
        withDatabase { database, repository ->
            val sessionId = "signal-reimport"
            val plan = plan(sessionId, "2099-05-02")
            repository.importPlan(plan, importedAtEpochMillis = 100L)
            val revision = repository.getPlan(sessionId)!!.plan.importedAtEpochMillis
            val identity = TimerIdentity(sessionId, revision, "timer-old")
            val emitter = RecordingEmitter()
            val delivery = TimerSignalDelivery(database, emitter)
            database.withTransaction { delivery.ensureSignalOutbox(identity, 1_000L) }
            val warned = repository.findImportConflicts(sessionId, plan.date).map {
                PlanConflictStamp(it.sessionId, it.date, it.importedAtEpochMillis)
            }.toSet()

            repository.importPlan(
                plan,
                replaceConflicts = true,
                importedAtEpochMillis = 200L,
                expectedConflicts = warned
            )
            delivery.deliverPendingSignals()

            assertEquals(0, emitter.count)
            assertTrue(database.timerSignalDao().get("timer-old")!!.cancelled)
        }
        Unit
    }

    @Test
    fun veralteterAuftragStorniertNichtDieNeuePlangeneration() = runBlocking {
        withDatabase { database, repository ->
            val sessionId = "signal-generations"
            val plan = plan(sessionId, "2099-05-04")
            repository.importPlan(plan, importedAtEpochMillis = 100L)
            val warned = repository.findImportConflicts(sessionId, plan.date).map {
                PlanConflictStamp(it.sessionId, it.date, it.importedAtEpochMillis)
            }.toSet()
            repository.importPlan(
                plan,
                replaceConflicts = true,
                importedAtEpochMillis = 200L,
                expectedConflicts = warned
            )
            val emitter = RecordingEmitter()
            val delivery = TimerSignalDelivery(database, emitter)
            val old = TimerIdentity(sessionId, 100L, "timer-old-generation")
            val new = TimerIdentity(sessionId, 200L, "timer-new-generation")
            database.withTransaction {
                // Alte Zeile bewusst nach dem Reimport erneut einfügen: So wird der
                // Revisionsabbruch mit gleichzeitig pendendem neuem Auftrag geprüft.
                delivery.ensureSignalOutbox(old, 1_000L)
                delivery.ensureSignalOutbox(new, 2_000L)
            }

            delivery.deliverPendingSignals()

            assertEquals(1, emitter.count)
            assertTrue(database.timerSignalDao().get(old.timerId)!!.cancelled)
            assertTrue(database.timerSignalDao().get(new.timerId)!!.delivered)
        }
        Unit
    }

    @Test
    fun blankSignalIdsWerdenVorJederAusgabeStorniert() = runBlocking {
        withDatabase { database, repository ->
            val sessionId = "signal-blank-ids"
            repository.importPlan(plan(sessionId, "2099-05-05"), importedAtEpochMillis = 100L)
            val revision = repository.getPlan(sessionId)!!.plan.importedAtEpochMillis
            val emitter = RecordingEmitter()
            val delivery = TimerSignalDelivery(database, emitter)
            val blankIds = listOf("", " ", "\t")
            blankIds.forEachIndexed { index, timerId ->
                database.timerSignalDao().upsert(
                    TimerSignalEntity(
                        timerId = timerId,
                        sessionId = sessionId,
                        planRevision = revision,
                        createdAtEpochMillis = 1_000L + index
                    )
                )
            }

            delivery.deliverPendingSignals()

            assertEquals(0, emitter.count)
            blankIds.forEach { timerId ->
                assertTrue(database.timerSignalDao().get(timerId)!!.cancelled)
            }
        }
        Unit
    }

    @Test
    fun fehlerVorBestaetigungBleibtPendingUndWirdVonNeuerInstanzNachgeholt() = runBlocking {
        withDatabase { database, repository ->
            val sessionId = "signal-restart"
            repository.importPlan(plan(sessionId, "2099-05-03"), importedAtEpochMillis = 100L)
            val revision = repository.getPlan(sessionId)!!.plan.importedAtEpochMillis
            val identity = TimerIdentity(sessionId, revision, "timer-restart")
            val failingEmitter = RecordingEmitter().apply { failure = IOException("Simulierter Abbruch") }
            val firstDelivery = TimerSignalDelivery(database, failingEmitter)
            database.withTransaction { firstDelivery.ensureSignalOutbox(identity, 1_000L) }

            assertFailsWith<IOException> { firstDelivery.deliverPendingSignals() }
            val pending = database.timerSignalDao().get("timer-restart")!!
            assertFalse(pending.delivered)
            assertFalse(pending.cancelled)

            val secondEmitter = RecordingEmitter()
            val secondDelivery = TimerSignalDelivery(database, secondEmitter)
            secondDelivery.deliverPendingSignals()
            assertEquals(1, secondEmitter.count)
            assertTrue(database.timerSignalDao().get("timer-restart")!!.delivered)
        }
        Unit
    }

    private suspend fun withDatabase(
        block: suspend (VivaDatabase, TrainingRepository) -> Unit
    ) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, VivaDatabase::class.java).build()
        try {
            block(database, TrainingRepository(database))
        } finally {
            database.close()
        }
    }

    private fun plan(sessionId: String, date: String) =
        PlanJson.parse(
            ApplicationProvider.getApplicationContext<Context>()
                .assets.open("fixtures/viva-plan-2026-01-12.json").bufferedReader().use { it.readText() }
        ).copy(sessionId = sessionId, date = date)
}

private class RecordingEmitter : TimerSignalEmitter {
    var count: Int = 0
    var failure: Exception? = null

    override fun signal() {
        count += 1
        failure?.let { throw it }
    }
}
