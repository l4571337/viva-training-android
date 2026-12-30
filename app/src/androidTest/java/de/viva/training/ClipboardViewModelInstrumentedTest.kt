package de.viva.training

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.viva.training.data.PlanConflictStamp
import de.viva.training.data.PlanJson
import de.viva.training.data.TrainingRepository
import de.viva.training.data.dto.PlanFileDto
import de.viva.training.data.dto.SessionStatus
import de.viva.training.data.local.VivaDatabase
import de.viva.training.timer.TimerCommander
import de.viva.training.timer.TimerIdentity
import de.viva.training.timer.TimerMode
import de.viva.training.util.ClipboardWriter
import de.viva.training.viewmodel.ExportViewModel
import de.viva.training.viewmodel.HomeViewModel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class ClipboardViewModelInstrumentedTest {
    @Test
    fun textImportOhneDateiValidiertUndSpeichert() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, VivaDatabase::class.java).build()
        val repository = TrainingRepository(database)
        val viewModel = HomeViewModel(repository, NoOpCommander())
        try {
            val json = asset(context)
            val plan = PlanJson.parse(json)
            val nearLimitDraft = "x".repeat(1_500_000)
            viewModel.updateImportDraft(nearLimitDraft)
            assertEquals(nearLimitDraft, viewModel.ui.value.importDraft)

            viewModel.importJson(json)
            waitUntil {
                repository.getPlan(plan.sessionId) != null || viewModel.ui.value.errors.isNotEmpty()
            }
            assertTrue(viewModel.ui.value.errors.isEmpty(), viewModel.ui.value.errors.joinToString())
            assertNotNull(repository.getPlan(plan.sessionId))
            assertEquals("", viewModel.ui.value.importDraft)
            val revision = repository.getPlan(plan.sessionId)!!.plan.importedAtEpochMillis

            viewModel.importJson("{ defektes JSON")
            waitUntil { viewModel.ui.value.errors.isNotEmpty() }
            assertEquals(revision, repository.getPlan(plan.sessionId)!!.plan.importedAtEpochMillis)
        } finally {
            viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
            database.close()
        }
        Unit
    }

    @Test
    fun exportTextWirdVorDemKopierenErneutGeprueft() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, VivaDatabase::class.java).build()
        val repository = TrainingRepository(database)
        val plan = finalizedPlan("clipboard-export")
        repository.importFinalized(plan)
        val viewModel = ExportViewModel(plan.sessionId, repository)
        try {
            waitUntil { viewModel.ui.value.json != null || viewModel.ui.value.error != null }
            assertNull(viewModel.ui.value.error)
            val displayed = viewModel.ui.value.json!!
            val copied = AtomicReference<String?>()
            viewModel.copyToClipboard(
                ClipboardWriter { text, label ->
                    copied.set(text)
                    assertEquals("viva-result-${plan.date}.json", label)
                    true
                }
            )
            waitUntil { viewModel.ui.value.message != null || viewModel.ui.value.error != null }
            assertNull(viewModel.ui.value.error)
            assertEquals(displayed, copied.get())
            assertTrue(viewModel.ui.value.message.orEmpty().contains("überprüft"))
        } finally {
            viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
            database.close()
        }
        Unit
    }

    @Test
    fun clipboardSchreibfehlerWirdNichtAlsErfolgGemeldet() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, VivaDatabase::class.java).build()
        val repository = TrainingRepository(database)
        val plan = finalizedPlan("clipboard-write-error")
        repository.importFinalized(plan)
        val viewModel = ExportViewModel(plan.sessionId, repository)
        try {
            waitUntil { viewModel.ui.value.json != null || viewModel.ui.value.error != null }
            assertNull(viewModel.ui.value.error)
            viewModel.copyToClipboard(ClipboardWriter { _, _ -> false })
            waitUntil { viewModel.ui.value.error != null }
            assertNull(viewModel.ui.value.message)
            assertTrue(viewModel.ui.value.error.orEmpty().contains("Vordergrund"))
            assertFalse(viewModel.ui.value.saving)
        } finally {
            viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
            database.close()
        }
        Unit
    }

    @Test
    fun reimportKannNichtZwischenPruefungUndClipboardSchreiben() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, VivaDatabase::class.java).build()
        val repository = TrainingRepository(database)
        val plan = finalizedPlan("clipboard-atomic")
        repository.importFinalized(plan)
        val viewModel = ExportViewModel(plan.sessionId, repository)
        val reimportStarted = CountDownLatch(1)
        val reimportFinished = CountDownLatch(1)
        val blockedDuringWrite = AtomicBoolean(false)
        val reimportError = AtomicReference<Throwable?>()
        val copied = AtomicReference<String?>()
        try {
            waitUntil { viewModel.ui.value.json != null || viewModel.ui.value.error != null }
            assertNull(viewModel.ui.value.error)
            val displayed = viewModel.ui.value.json!!
            val stored = repository.getPlan(plan.sessionId)!!.plan
            val expected = setOf(
                PlanConflictStamp(stored.sessionId, stored.date, stored.importedAtEpochMillis)
            )
            viewModel.copyToClipboard(
                ClipboardWriter { text, _ ->
                    check(Looper.myLooper() == Looper.getMainLooper()) {
                        "Clipboard-Write muss auf dem Main-Thread laufen"
                    }
                    val thread = Thread {
                        reimportStarted.countDown()
                        try {
                            runBlocking {
                                repository.importPlan(
                                    plan.copy(title = "Erst nach dem Kopieren ersetzt"),
                                    replaceConflicts = true,
                                    expectedConflicts = expected
                                )
                            }
                        } catch (error: Throwable) {
                            reimportError.set(error)
                        } finally {
                            reimportFinished.countDown()
                        }
                    }
                    thread.start()
                    check(reimportStarted.await(5, TimeUnit.SECONDS))
                    blockedDuringWrite.set(!reimportFinished.await(400, TimeUnit.MILLISECONDS))
                    copied.set(text)
                    true
                }
            )
            waitUntil { viewModel.ui.value.message != null || viewModel.ui.value.error != null }
            assertNull(viewModel.ui.value.error)
            assertTrue(blockedDuringWrite.get(), "Der Reimport durfte den Mutex nicht vor dem Schreiben erhalten")
            assertEquals(displayed, copied.get())
            assertTrue(reimportFinished.await(5, TimeUnit.SECONDS), "Der Reimport wurde nicht fortgesetzt")
            assertNull(reimportError.get())
            assertEquals("Erst nach dem Kopieren ersetzt", repository.getPlan(plan.sessionId)?.plan?.title)
        } finally {
            viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
            database.close()
        }
        Unit
    }

    private suspend fun TrainingRepository.importFinalized(plan: PlanFileDto) {
        importPlan(plan)
        startSession(plan.sessionId, startedAt = "2026-01-12T17:30:00+01:00")
        finishSession(
            plan.sessionId,
            SessionStatus.COMPLETED,
            6,
            "Clipboard-Test",
            endedAt = "2026-01-12T18:00:00+01:00"
        )
    }

    private fun finalizedPlan(sessionId: String): PlanFileDto =
        PlanJson.parse(asset(ApplicationProvider.getApplicationContext())).copy(sessionId = sessionId)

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

private class NoOpCommander : TimerCommander {
    override fun start(
        sessionId: String,
        planRevision: Long,
        timerId: String,
        mode: TimerMode,
        durationSeconds: Int,
        expectedIdentity: TimerIdentity?
    ) = Unit

    override fun pause(identity: TimerIdentity) = Unit
    override fun resume(identity: TimerIdentity) = Unit
    override fun skip(identity: TimerIdentity) = Unit
    override fun addSeconds(identity: TimerIdentity, seconds: Int) = Unit
    override fun restore() = Unit
    override fun testFeedback() = Unit
}
