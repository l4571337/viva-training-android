package de.viva.training.data.file

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Eine Content-Zieloperation muss Leerprüfung und Schreiben als eine gesperrte Operation ausführen.
 * Implementierungen, die das nicht garantieren können, müssen fehlschlagen statt zu truncaten.
 */
interface ResultFileTarget {
    fun writeContentIfEmpty(uri: Uri, bytes: ByteArray)
    fun displayName(uri: Uri): String
}

private class NonEmptyTargetException : Exception()

private class AndroidResultFileTarget(
    private val contentResolver: ContentResolver
) : ResultFileTarget {
    override fun writeContentIfEmpty(uri: Uri, bytes: ByteArray) {
        try {
            val cursor = contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            ) ?: throw IOException("Der Dateiprovider liefert keine Zielinformationen.")
            val rowExists = cursor.use { it.moveToFirst() }
            if (!rowExists) throw IOException("Der Dateiprovider meldet kein Ziel.")

            // "rw" trunciert nicht beim Öffnen. Ein Lock verhindert kooperative Schreibzugriffe
            // zwischen der Leerprüfung und dem Commit; nicht unterstützte Provider schlagen fehl.
            val descriptor = contentResolver.openAssetFileDescriptor(uri, "rw")
                ?: throw IOException("Der Dateiprovider öffnet das Ziel nicht lesbar/schreibbar.")
            descriptor.use { asset ->
                if (asset.startOffset != 0L) throw IOException("Das Ziel hat einen nicht unterstützten Offset.")
                val output = FileOutputStream(asset.parcelFileDescriptor.fileDescriptor)
                try {
                    val channel = output.channel
                    val lock = channel.tryLock()
                        ?: throw IOException("Das Ziel ist derzeit gesperrt.")
                    try {
                        if (channel.size() != 0L) throw NonEmptyTargetException()
                        channel.position(0L)
                        val buffer = ByteBuffer.wrap(bytes)
                        while (buffer.hasRemaining()) channel.write(buffer)
                        channel.force(true)
                        channel.truncate(bytes.size.toLong())
                        channel.force(true)
                        // Nach dem Schreiben muss die Größe exakt der neuen Nutzlast entsprechen.
                        // Eine Abweichung wird als fehlerhafter Provider-/Schreibzugriff behandelt.
                        if (channel.size() != bytes.size.toLong()) {
                            throw IOException("Die Zieldatei wurde während des Schreibens verändert.")
                        }
                    } finally {
                        lock.release()
                    }
                } finally {
                    output.close()
                }
            }
        } catch (error: NonEmptyTargetException) {
            throw IllegalStateException(
                "Die Zieldatei enthält bereits Daten. Bitte wähle in CreateDocument einen neuen Dateinamen, " +
                    "damit kein vorhandenes Ergebnis überschrieben wird.",
                error
            )
        } catch (error: IllegalStateException) {
            throw error
        } catch (error: Exception) {
            throw IllegalStateException(
                "Das Exportziel unterstützt keine sichere gesperrte Leerprüfung. " +
                    "Bitte wähle einen neuen Dateinamen oder ein anderes Ziel; vorhandene Daten wurden nicht absichtlich überschrieben.",
                error
            )
        }
    }

    override fun displayName(uri: Uri): String = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            } else {
                null
            }
        } ?: uri.lastPathSegment ?: "Ergebnisdatei"
    } catch (_: Exception) {
        uri.lastPathSegment ?: "Ergebnisdatei"
    }
}

/** Schreibt neue Ergebnisse, ohne eine vorhandene Datei bei einem Fehler zu zerstören. */
class ResultFileWriter(private val target: ResultFileTarget) {
    constructor(contentResolver: ContentResolver) : this(AndroidResultFileTarget(contentResolver))

    fun write(uri: Uri, json: String): String {
        val bytes = json.toByteArray(StandardCharsets.UTF_8)
        when (uri.scheme) {
            "file" -> writeFileAtomically(uri, bytes)
            "content" -> writeContent(uri, bytes)
            else -> throw IllegalStateException(
                "Das Exportziel wird nicht unterstützt. Bitte wähle eine Datei über CreateDocument."
            )
        }
        return if (uri.scheme == "content") target.displayName(uri) else uri.lastPathSegment ?: "Ergebnisdatei"
    }

    private fun writeContent(uri: Uri, bytes: ByteArray) {
        try {
            target.writeContentIfEmpty(uri, bytes)
        } catch (error: IllegalStateException) {
            throw error
        } catch (error: Exception) {
            throw IllegalStateException(
                "Die neue Ergebnisdatei konnte nicht vollständig geschrieben werden. " +
                    "Bitte wähle einen neuen Dateinamen und versuche es erneut.",
                error
            )
        }
    }

    private fun writeFileAtomically(uri: Uri, bytes: ByteArray) {
        val fileTarget = File(uri.path ?: throw IllegalStateException("Der Dateipfad fehlt."))
        val parent = fileTarget.absoluteFile.parentFile
            ?: throw IllegalStateException("Das Exportverzeichnis fehlt.")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("Das Exportverzeichnis konnte nicht erstellt werden.")
        }
        val temporary = try {
            Files.createTempFile(parent.toPath(), ".viva-result-", ".tmp")
        } catch (error: Exception) {
            throw IllegalStateException("Die temporäre Exportdatei konnte nicht erstellt werden.", error)
        }
        try {
            FileOutputStream(temporary.toFile()).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            val options = if (Files.exists(fileTarget.toPath())) {
                arrayOf(StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } else {
                arrayOf(StandardCopyOption.ATOMIC_MOVE)
            }
            Files.move(temporary, fileTarget.toPath(), *options)
        } catch (error: Exception) {
            throw IllegalStateException(
                "Die Ergebnisdatei konnte nicht sicher gespeichert werden. " +
                    "Eine vorhandene Datei wurde nicht ersetzt; bitte versuche es mit einem neuen Dateinamen.",
                error
            )
        } finally {
            try {
                Files.deleteIfExists(temporary)
            } catch (_: Exception) {
                // Die Zieldatei ist bereits sicher; ein temporärer Rest wird nicht als Ergebnis ausgegeben.
            }
        }
    }
}
