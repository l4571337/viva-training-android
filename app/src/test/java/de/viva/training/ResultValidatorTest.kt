package de.viva.training

import de.viva.training.data.ResultJson
import de.viva.training.data.dto.ResultFileDto
import kotlinx.serialization.json.Json
import org.junit.Test
import kotlin.test.assertFailsWith

class ResultValidatorTest {
    @Test
    fun `Null und Grenzwerte zero bis zehn sind erlaubt`() {
        val result = validResult()
        ResultJson.encode(result.copy(rpe = null))
        ResultJson.encode(result.copy(rpe = 0))
        ResultJson.encode(result.copy(rpe = 10))
        ResultJson.encode(
            result.copy(
                exercises = result.exercises.mapIndexed { index, exercise ->
                    if (index == 0) exercise.copy(painScore = 10) else exercise
                }
            )
        )
    }

    @Test
    fun `RPE und Schmerz außerhalb des Bereichs werden abgelehnt`() {
        val result = validResult()
        assertFailsWith<IllegalArgumentException> { ResultJson.encode(result.copy(rpe = 11)) }
        assertFailsWith<IllegalArgumentException> { ResultJson.encode(result.copy(rpe = -1)) }
        assertFailsWith<IllegalArgumentException> {
            ResultJson.encode(
                result.copy(
                    exercises = result.exercises.mapIndexed { index, exercise ->
                        if (index == 0) exercise.copy(painScore = 11) else exercise
                    }
                )
            )
        }
    }

    @Test
    fun `Zeitstempel und Dauer muessen konsistent sein`() {
        val result = validResult()
        assertFailsWith<IllegalArgumentException> {
            ResultJson.encode(result.copy(durationSeconds = result.durationSeconds?.plus(1)))
        }
        assertFailsWith<IllegalArgumentException> {
            ResultJson.encode(result.copy(startedAt = "2026-01-12 17:30:00"))
        }
        assertFailsWith<IllegalArgumentException> {
            ResultJson.encode(result.copy(startedAt = null, endedAt = null, durationSeconds = null))
        }
    }

    private fun validResult(): ResultFileDto = Json.decodeFromString(
        ResultFileDto.serializer(),
        fixtureFile("viva-result-2026-01-12.json").readText()
    )
}
