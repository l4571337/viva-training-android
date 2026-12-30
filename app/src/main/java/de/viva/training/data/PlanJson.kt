package de.viva.training.data

import de.viva.training.data.dto.PlanFileDto
import de.viva.training.data.dto.ResultFileDto
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class PlanImportException(val errors: List<String>) : Exception(errors.joinToString("\n"))

object PlanJson {
    private val format = Json {
        ignoreUnknownKeys = false
        isLenient = false
        explicitNulls = true
        encodeDefaults = true
    }

    fun parse(json: String): PlanFileDto = try {
        format.decodeFromString(PlanFileDto.serializer(), json)
    } catch (error: SerializationException) {
        throw PlanImportException(
            listOf(
                "Die JSON-Datei ist ungültig oder unvollständig. Prüfe Pflichtfelder, Feldnamen und Datentypen.",
                "Technische Details: ${error.message?.lineSequence()?.firstOrNull().orEmpty()}"
            )
        )
    } catch (error: IllegalArgumentException) {
        throw PlanImportException(
            listOf("Die JSON-Datei konnte nicht gelesen werden: ${error.message.orEmpty()}")
        )
    }
}

@OptIn(ExperimentalSerializationApi::class)
object ResultJson {
    private val format = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        explicitNulls = true
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    fun encode(result: ResultFileDto): String {
        ResultValidator.validateOrThrow(result)
        return format.encodeToString(ResultFileDto.serializer(), result)
    }
}
