package de.viva.training.data.file

import android.content.ContentResolver
import android.net.Uri
import de.viva.training.data.PlanImportException
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

class PlanFileReader(private val contentResolver: ContentResolver) {
    fun read(uri: Uri): String {
        val bytes = try {
            contentResolver.openInputStream(uri)?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > MAX_FILE_BYTES) {
                        throw PlanImportException(listOf("Die Datei ist größer als 2 MB und wird nicht importiert."))
                    }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: throw PlanImportException(listOf("Die ausgewählte Datei konnte nicht geöffnet werden."))
        } catch (error: PlanImportException) {
            throw error
        } catch (error: Exception) {
            throw PlanImportException(listOf("Die ausgewählte Datei konnte nicht gelesen werden: ${error.message.orEmpty()}"))
        }

        return try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            throw PlanImportException(listOf("Die Datei ist nicht gültiges UTF-8 und wird nicht importiert."))
        }
    }

    private companion object {
        const val MAX_FILE_BYTES = 2 * 1024 * 1024
    }
}
