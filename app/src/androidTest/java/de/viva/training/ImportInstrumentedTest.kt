package de.viva.training

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.viva.training.data.PlanConflictChangedException
import de.viva.training.data.PlanConflictException
import de.viva.training.data.PlanConflictStamp
import de.viva.training.data.PlanImportException
import de.viva.training.data.PlanJson
import de.viva.training.data.TrainingRepository
import de.viva.training.data.dto.PlanFileDto
import de.viva.training.data.file.PlanFileReader
import de.viva.training.data.local.VivaDatabase
import de.viva.training.timer.TimerEntityMapper
import de.viva.training.timer.TimerMode
import de.viva.training.timer.TimerState
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class ImportInstrumentedTest {
    private lateinit var context: Context
    private lateinit var database: VivaDatabase
    private lateinit var repository: TrainingRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, VivaDatabase::class.java).build()
        repository = TrainingRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun importLiestUtf8UeberContentResolverUndValidiertVorRoom() = runBlocking {
        val source = File(context.cacheDir, "viva-plan-import.json")
        context.assets.open("fixtures/viva-plan-2026-01-12.json").use { input ->
            source.outputStream().use { output -> input.copyTo(output) }
        }
        val json = PlanFileReader(context.contentResolver).read(Uri.fromFile(source))
        val plan = PlanJson.parse(json)
        repository.importPlan(plan)

        val stored = repository.getPlan(plan.sessionId)
        assertNotNull(stored)
        assertEquals(plan.sessionId, stored.plan.sessionId)
        assertEquals(plan.date, stored.plan.date)
        assertEquals(plan.exercises.map { it.exerciseIndex }, stored.exercises.map { it.exerciseIndex })
        assertEquals(plan.exercises.map { it.name }, stored.exercises.map { it.name })

        val defective = plan.copy(sessionId = "defekt", date = "2026-02-30")
        assertFailsWith<PlanImportException> { repository.importPlan(defective) }
        assertNull(repository.getPlan("defekt"))
        assertTrue(source.delete())
    }

    @Test
    fun erneuterImportErsetztErgebnisseNurMitExpressFlagUndKaskade() = runBlocking {
        val plan = assetPlan()
        repository.importPlan(plan, importedAtEpochMillis = 100L)
        val oldRevision = repository.getPlan(plan.sessionId)!!.plan.importedAtEpochMillis
        repository.startSession(plan.sessionId, startedAt = "2026-01-12T17:30:00+01:00")
        assertNotNull(repository.getSessionData(plan.sessionId).session)
        assertEquals(10, repository.getSessionData(plan.sessionId).sets.size)

        assertFailsWith<PlanConflictException> { repository.importPlan(plan) }
        assertNotNull(repository.getSessionData(plan.sessionId).session)

        val warned = repository.findImportConflicts(plan.sessionId, plan.date).map {
            PlanConflictStamp(it.sessionId, it.date, it.importedAtEpochMillis)
        }.toSet()
        repository.importPlan(
            plan,
            replaceConflicts = true,
            importedAtEpochMillis = 200L,
            expectedConflicts = warned
        )
        assertNull(repository.getSessionData(plan.sessionId).session)
        assertTrue(repository.getSessionData(plan.sessionId).sets.isEmpty())
        assertTrue(repository.getSessionData(plan.sessionId).progress.isEmpty())
        assertEquals(4, repository.getPlan(plan.sessionId)?.exercises?.size)
        assertTrue(repository.getPlan(plan.sessionId)!!.plan.importedAtEpochMillis > oldRevision)
    }

    @Test
    fun ersetzenOhneVorherigenKonfliktstempelWirdAbgelehnt() = runBlocking {
        val plan = assetPlan()
        repository.importPlan(plan, importedAtEpochMillis = 100L)

        assertFailsWith<PlanConflictChangedException> {
            repository.importPlan(plan, replaceConflicts = true, importedAtEpochMillis = 200L)
        }
        assertEquals(100L, repository.getPlan(plan.sessionId)!!.plan.importedAtEpochMillis)
        assertNotNull(repository.getPlan(plan.sessionId))
        Unit
    }

    @Test
    fun veralteteErsetzenBestaetigungLoeschtNichts() = runBlocking {
        val plan = assetPlan()
        repository.importPlan(plan, importedAtEpochMillis = 100L)
        val warned = repository.findImportConflicts(plan.sessionId, plan.date).map {
            PlanConflictStamp(it.sessionId, it.date, it.importedAtEpochMillis)
        }.toSet()
        repository.importPlan(
            plan,
            replaceConflicts = true,
            importedAtEpochMillis = 200L,
            expectedConflicts = warned
        )
        repository.startSession(plan.sessionId, startedAt = "2026-01-12T17:30:00+01:00")

        assertFailsWith<PlanConflictChangedException> {
            repository.importPlan(
                plan,
                replaceConflicts = true,
                importedAtEpochMillis = 300L,
                expectedConflicts = warned
            )
        }
        assertEquals(200L, repository.getPlan(plan.sessionId)!!.plan.importedAtEpochMillis)
        assertNotNull(repository.getSessionData(plan.sessionId).session)
        Unit
    }

    @Test
    fun konfliktfreierImportLaesstUnabhaengigenTimerUnveraendert() = runBlocking {
        val first = assetPlan().copy(sessionId = "timer-a", date = "2026-01-12")
        val second = assetPlan().copy(sessionId = "timer-b", date = "2026-01-13")
        repository.importPlan(first, importedAtEpochMillis = 100L)
        val revision = repository.getPlan(first.sessionId)!!.plan.importedAtEpochMillis
        val timer = TimerState().start(
            first.sessionId,
            TimerMode.WORK,
            60,
            1_000L,
            1_000L,
            planRevision = revision,
            timerId = "timer-a-id"
        )
        database.timerDao().upsert(TimerEntityMapper.toEntity(timer, 1_000L, 1_000L, bootId = "test"))

        repository.importPlan(second, importedAtEpochMillis = 100L)
        assertEquals(first.sessionId, repository.getTimer()?.sessionId)
        assertEquals(revision, repository.getTimer()?.planRevision)
        assertEquals("timer-a-id", repository.getTimer()?.timerId)
    }

    private fun assetPlan(): PlanFileDto = PlanJson.parse(
        context.assets.open("fixtures/viva-plan-2026-01-12.json").bufferedReader().use { it.readText() }
    )
}
