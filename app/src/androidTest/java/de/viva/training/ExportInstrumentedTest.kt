package de.viva.training

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.viva.training.data.PlanConflictStamp
import de.viva.training.data.PlanJson
import de.viva.training.data.ResultJson
import de.viva.training.data.TrainingRepository
import de.viva.training.data.dto.ExerciseStatus
import de.viva.training.data.dto.ResultFileDto
import de.viva.training.data.dto.SessionStatus
import de.viva.training.data.dto.Technique
import de.viva.training.data.file.ResultFileWriter
import de.viva.training.data.local.ExerciseProgressEntity
import de.viva.training.data.local.TrainingSetEntity
import de.viva.training.data.local.VivaDatabase
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class ExportInstrumentedTest {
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
    fun exportSchreibtExaktesSchemaAlsUtf8Datei() = runBlocking {
        val plan = PlanJson.parse(asset("viva-plan-2026-01-12.json"))
        repository.importPlan(plan)
        repository.startSession(plan.sessionId, startedAt = "2026-01-12T17:30:00+01:00")
        repository.updateSet(
            TrainingSetEntity(plan.sessionId, 0, 0, true, 40.0, 8, 999, 2)
        )
        repository.updateSet(
            TrainingSetEntity(plan.sessionId, 1, 0, true, null, 99, 45, null)
        )
        repository.setSetCompletion(plan.sessionId, 0, 0, true)
        repository.setSetCompletion(plan.sessionId, 1, 0, true)
        repository.updateProgress(
            ExerciseProgressEntity(plan.sessionId, 0, Technique.CLEAN, 0, "Kontrolliert")
        )
        repository.finishSession(
            sessionId = plan.sessionId,
            status = SessionStatus.COMPLETED,
            rpe = 7,
            note = "Instrumentierter Export",
            endedAt = "2026-01-12T18:05:30+01:00"
        )

        val result = repository.buildResult(plan.sessionId)
        assertEquals(plan.sessionId, result.sessionId)
        assertEquals(plan.date, result.date)
        assertEquals(plan.location, result.location)
        assertEquals(plan.unit, result.unit)
        assertEquals(plan.programWeek, result.programWeek)
        assertEquals(2130, result.durationSeconds)
        assertEquals(plan.exercises.size, result.exercises.size)
        assertEquals(ExerciseStatus.PARTIAL, result.exercises[0].status)
        assertEquals(ExerciseStatus.NOT_EXECUTED, result.exercises[2].status)
        assertNull(result.exercises[0].sets[0].workSeconds)
        assertNull(result.exercises[1].sets[0].reps)
        assertEquals(45, result.exercises[1].sets[0].workSeconds)
        assertTrue(result.exercises[2].sets.all { !it.completed })

        val json = ResultJson.encode(result)
        val target = File(context.cacheDir, "viva-result-2026-01-12.json")
        target.delete()
        val name = ResultFileWriter(context.contentResolver).write(Uri.fromFile(target), json)
        assertEquals(target.name, name)
        val decoded = Json.decodeFromString(ResultFileDto.serializer(), target.readText(Charsets.UTF_8))
        assertEquals(result, decoded)
        assertTrue(target.delete())
    }

    @Test
    fun trainingstartUebernimmtWiederholungsuntergrenzeAlsEditierbarenStandard() = runBlocking {
        val parsed = PlanJson.parse(asset("viva-plan-2026-01-12.json"))
        val plan = parsed.copy(
            exercises = parsed.exercises.map {
                if (it.exerciseIndex == 2) it.copy(repsMin = 6) else it
            }
        )
        repository.importPlan(plan)
        repository.startSession(plan.sessionId, startedAt = "2026-01-12T17:30:00+01:00")

        val initialSets = repository.getSessionData(plan.sessionId).sets
        val repetitionSets = initialSets.filter { set ->
            plan.exercises.first { it.exerciseIndex == set.exerciseIndex }.workSeconds == null
        }
        val timeSets = initialSets.filter { set ->
            plan.exercises.first { it.exerciseIndex == set.exerciseIndex }.workSeconds != null
        }
        assertEquals(6, repetitionSets.size)
        assertEquals(listOf(8, 8, 8, 6, 6, 6), repetitionSets.map { it.reps })
        assertEquals(4, timeSets.size)
        assertTrue(timeSets.all { it.reps == null && it.workSeconds == null })

        repository.updateSet(repetitionSets.first().copy(reps = 11))
        repository.finishSession(
            sessionId = plan.sessionId,
            status = SessionStatus.COMPLETED,
            rpe = null,
            note = "Standardwerte",
            endedAt = "2026-01-12T18:05:30+01:00"
        )

        val result = repository.buildResult(plan.sessionId)
        assertEquals(11, result.exercises[0].sets[0].reps)
        assertEquals(8, result.exercises[0].sets[1].reps)
        assertEquals(6, result.exercises[2].sets[0].reps)
        assertNull(result.exercises[1].sets[0].reps)
        assertNull(result.exercises[1].sets[0].workSeconds)
    }

    @Test
    fun ausgefalleneSitzungOhneStartExportiertAllePlanuebungen() = runBlocking {
        val plan = PlanJson.parse(asset("viva-plan-2026-01-12.json"))
        repository.importPlan(plan)
        repository.finishSession(plan.sessionId, SessionStatus.FAILED, null, "Heute nicht möglich")

        val result = repository.buildResult(plan.sessionId)
        assertEquals(SessionStatus.FAILED, result.status)
        assertNull(result.startedAt)
        assertNull(result.endedAt)
        assertNull(result.durationSeconds)
        assertEquals(plan.exercises.size, result.exercises.size)
        result.exercises.forEachIndexed { index, exercise ->
            assertEquals(plan.exercises[index].sets, exercise.sets.size)
            assertEquals(ExerciseStatus.NOT_EXECUTED, exercise.status)
        }
    }

    @Test
    fun veraltetesExportJsonWirdNachReimportNichtGeschrieben() = runBlocking {
        val plan = PlanJson.parse(asset("viva-plan-2026-01-12.json"))
        repository.importPlan(plan)
        repository.finishSession(plan.sessionId, SessionStatus.FAILED, null, "Altstand")
        val staleJson = ResultJson.encode(repository.buildResult(plan.sessionId))
        val warned = repository.findImportConflicts(plan.sessionId, plan.date).map {
            PlanConflictStamp(it.sessionId, it.date, it.importedAtEpochMillis)
        }.toSet()
        repository.importPlan(plan, replaceConflicts = true, expectedConflicts = warned)
        var written = false

        assertFailsWith<IllegalStateException> {
            repository.writeResultIfCurrent(plan.sessionId, staleJson) {
                written = true
                "dürfte nicht geschrieben werden"
            }
        }
        assertFalse(written)
    }

    @Test
    fun vorhandeneFileWirdNurNachErfolgreichemTempSchreibenErsetzt() = runBlocking {
        val target = File(context.cacheDir, "viva-atomic-${System.nanoTime()}.json")
        target.writeText("alter Inhalt", Charsets.UTF_8)
        try {
            val name = ResultFileWriter(context.contentResolver).write(
                Uri.fromFile(target),
                "\"neuer Inhalt\""
            )
            assertEquals(target.name, name)
            assertEquals("\"neuer Inhalt\"", target.readText(Charsets.UTF_8))
        } finally {
            target.delete()
        }
        Unit
    }

    @Test
    fun schreibfehlerLässtVorhandeneFileUnveraendert() = runBlocking {
        val directory = File(context.cacheDir, "viva-readonly-${System.nanoTime()}")
        assertTrue(directory.mkdirs())
        val target = File(directory, "result.json")
        target.writeText("alter Inhalt", Charsets.UTF_8)
        assertTrue(directory.setReadOnly())
        try {
            assertFailsWith<IllegalStateException> {
                ResultFileWriter(context.contentResolver).write(Uri.fromFile(target), "neuer Inhalt")
            }
            assertEquals("alter Inhalt", target.readText(Charsets.UTF_8))
        } finally {
            directory.setWritable(true)
            target.delete()
            directory.delete()
        }
        Unit
    }

    @Test
    fun neuerLeererContentUriWirdBeschrieben() = runBlocking {
        val target = File(context.cacheDir, "viva-content-new-${System.nanoTime()}.json")
        assertTrue(target.createNewFile())
        val gateway = FakeExportTarget(target)
        val uri = Uri.parse("content://$CONTENT_AUTHORITY/result.json")
        try {
            val name = ResultFileWriter(gateway).write(uri, "\"content neu\"")
            assertEquals(target.name, name)
            assertEquals("\"content neu\"", target.readText(Charsets.UTF_8))
        } finally {
            target.delete()
        }
        Unit
    }

    @Test
    fun nichtLeererContentUriWirdNichtUeberschrieben() = runBlocking {
        val target = File(context.cacheDir, "viva-content-old-${System.nanoTime()}.json")
        target.writeText("alter Content", Charsets.UTF_8)
        val gateway = FakeExportTarget(target)
        val uri = Uri.parse("content://$CONTENT_AUTHORITY/result.json")
        try {
            assertFailsWith<IllegalStateException> {
                ResultFileWriter(gateway).write(uri, "neuer Content")
            }
            assertEquals("alter Content", target.readText(Charsets.UTF_8))
            assertEquals(0, gateway.writeCount)
        } finally {
            target.delete()
        }
        Unit
    }

    @Test
    fun unleserlicherContentUriWirdNichtUeberschrieben() = runBlocking {
        val target = File(context.cacheDir, "viva-content-unreadable-${System.nanoTime()}.json")
        target.writeText("alter Content", Charsets.UTF_8)
        val gateway = FakeExportTarget(target).apply {
            failReads = true
        }
        val uri = Uri.parse("content://$CONTENT_AUTHORITY/result.json")
        try {
            assertFailsWith<IllegalStateException> {
                ResultFileWriter(gateway).write(uri, "neuer Content")
            }
            assertEquals("alter Content", target.readText(Charsets.UTF_8))
            assertEquals(0, gateway.writeCount)
        } finally {
            target.delete()
        }
        Unit
    }

    @Test
    fun schreibfehlerBeiContentUriWirdVerstaendlichGemeldet() = runBlocking {
        val target = File(context.cacheDir, "viva-content-write-error-${System.nanoTime()}.json")
        assertTrue(target.createNewFile())
        val gateway = FakeExportTarget(target).apply { failWrites = true }
        val uri = Uri.parse("content://$CONTENT_AUTHORITY/result.json")
        try {
            val error = assertFailsWith<IllegalStateException> {
                ResultFileWriter(gateway).write(uri, "neuer Content")
            }
            assertTrue(error.message.orEmpty().contains("neuen Dateinamen"))
            assertEquals(1, gateway.writeCount)
        } finally {
            target.delete()
        }
        Unit
    }

    @Test
    fun contentAenderungVorDemSchreibenWirdNichtUeberschrieben() = runBlocking {
        val target = File(context.cacheDir, "viva-content-race-${System.nanoTime()}.json")
        assertTrue(target.createNewFile())
        val gateway = FakeExportTarget(target).apply {
            beforeWrite = { target.writeText("fremder Inhalt", Charsets.UTF_8) }
        }
        val uri = Uri.parse("content://$CONTENT_AUTHORITY/result.json")
        try {
            assertFailsWith<IllegalStateException> {
                ResultFileWriter(gateway).write(uri, "neuer Content")
            }
            assertEquals("fremder Inhalt", target.readText(Charsets.UTF_8))
            assertEquals(0, gateway.writeCount)
        } finally {
            target.delete()
        }
        Unit
    }

    @Test
    fun nichtVerifizierbareContentZieleWerdenAbgelehnt() = runBlocking {
        val target = File(context.cacheDir, "viva-content-unknown-${System.nanoTime()}.json")
        target.writeText("alter Content", Charsets.UTF_8)
        val uri = Uri.parse("content://$CONTENT_AUTHORITY/result.json")
        try {
            val noMetadata = FakeExportTarget(target).apply { metadataAvailable = false }
            assertFailsWith<IllegalStateException> {
                ResultFileWriter(noMetadata).write(uri, "neuer Content")
            }
            val nullInput = FakeExportTarget(target).apply { nullInput = true }
            assertFailsWith<IllegalStateException> {
                ResultFileWriter(nullInput).write(uri, "neuer Content")
            }
            assertEquals("alter Content", target.readText(Charsets.UTF_8))
            assertEquals(0, noMetadata.writeCount)
            assertEquals(0, nullInput.writeCount)
        } finally {
            target.delete()
        }
        Unit
    }

    private fun asset(name: String): String =
        context.assets.open("fixtures/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }

    private companion object {
        const val CONTENT_AUTHORITY = "test.export"
    }
}
