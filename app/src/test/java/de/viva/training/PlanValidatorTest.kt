package de.viva.training

import de.viva.training.data.PlanImportException
import de.viva.training.data.PlanJson
import de.viva.training.data.PlanValidator
import de.viva.training.data.dto.PlanFileDto
import de.viva.training.data.dto.ResultFileDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PlanValidatorTest {
    private val validator = PlanValidator()

    @Test
    fun `realistische Fixtures sind gueltig`() {
        val plan = PlanJson.parse(fixtureFile("viva-plan-2026-01-12.json").readText())
        assertTrue(validator.validate(plan).isEmpty())
        assertEquals(4, plan.exercises.size)

        val result = Json.decodeFromString(
            ResultFileDto.serializer(),
            fixtureFile("viva-result-2026-01-12.json").readText()
        )
        assertEquals("viva-training-result@1", result.schema)
        assertEquals(plan.sessionId, result.sessionId)
        assertEquals(plan.exercises.size, result.exercises.size)
    }

    @Test
    fun `Schema und eindeutige sessionId werden geprueft`() {
        val plan = validPlanDto().copy(schema = "viva-training-plan@2")
        val errors = validator.validate(plan, existingSessionIds = setOf(plan.sessionId))
        assertTrue(errors.any { it.contains("Schemas") })
        assertTrue(errors.any { it.contains("eindeutig") })
    }

    @Test
    fun `unmoegliches und falsch formatiertes Datum wird abgelehnt`() {
        val impossible = validator.validate(validPlanDto().copy(date = "2026-02-30"))
        val wrongFormat = validator.validate(validPlanDto().copy(date = "12.01.2026"))
        assertTrue(impossible.any { it.contains("date") })
        assertTrue(wrongFormat.any { it.contains("JJJJ-MM-TT") })
    }

    @Test
    fun `Indizes muessen aufsteigend und lueckenlos sein`() {
        val plan = validPlanDto()
        val broken = plan.copy(
            exercises = plan.exercises.mapIndexed { index, exercise ->
                exercise.copy(exerciseIndex = index + 1)
            }
        )
        val errors = validator.validate(broken)
        assertEquals(2, errors.count { it.contains("exerciseIndex") })
    }

    @Test
    fun `Satz Timer und Wiederholungswerte werden geprueft`() {
        val plan = validPlanDto()
        val broken = plan.copy(
            exercises = listOf(
                plan.exercises[0].copy(sets = 0, restSeconds = 0, repsMin = 10, repsMax = 8),
                plan.exercises[1].copy(workSeconds = 0, repsMin = 5)
            )
        )
        val errors = validator.validate(broken)
        assertTrue(errors.any { it.contains("sets") })
        assertTrue(errors.any { it.contains("restSeconds") })
        assertTrue(errors.any { it.contains("repsMin") })
        assertTrue(errors.any { it.contains("workSeconds") })
    }

    @Test
    fun `Wiederholungsuebung ohne Wiederholungsziel ist ungueltig`() {
        val plan = validPlanDto()
        val broken = plan.copy(
            exercises = listOf(plan.exercises[0].copy(repsMin = null, repsMax = null))
        )
        assertTrue(validator.validate(broken).any { it.contains("Wiederholungsübung") })
    }

    @Test
    fun `fehlende Pflichtfelder und unbekannte Felder werden verstaendlich gemeldet`() {
        val json = Json.encodeToString(PlanFileDto.serializer(), validPlanDto())
        val fields = Json.parseToJsonElement(json).jsonObject.toMutableMap()
        fields.remove("sessionId")
        fields["unerwartet"] = kotlinx.serialization.json.JsonPrimitive(true)
        val error = assertFailsWith<PlanImportException> {
            PlanJson.parse(kotlinx.serialization.json.JsonObject(fields).toString())
        }
        assertTrue(error.errors.any { it.contains("ungültig oder unvollständig") })
    }
}
