package de.viva.training

import android.net.Uri
import de.viva.training.data.file.ResultFileTarget
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** Deterministische atomare Content-Zieloperation inklusive Race- und Fehler-Hooks. */
internal class FakeExportTarget(private val file: File) : ResultFileTarget {
    var openCount: Int = 0
        private set
    var writeCount: Int = 0
        private set
    var failReads: Boolean = false
    var failWrites: Boolean = false
    var metadataAvailable: Boolean = true
    var nullInput: Boolean = false
    var beforeWrite: (() -> Unit)? = null

    @Synchronized
    override fun writeContentIfEmpty(uri: Uri, bytes: ByteArray) {
        openCount += 1
        if (!metadataAvailable || nullInput || failReads) {
            throw IOException("Simulierter nicht verifizierbarer Zielzustand")
        }
        if (!file.exists()) throw FileNotFoundException(file.path)
        if (file.length() > 0L) {
            throw IllegalStateException("Die Zieldatei enthält bereits Daten; bitte einen neuen Dateinamen wählen.")
        }

        // Simulierter kooperativer Schreiber zwischen erster Prüfung und Schreibzugriff.
        beforeWrite?.invoke()
        if (file.length() > 0L) {
            throw IllegalStateException("Die Zieldatei wurde verändert; bitte einen neuen Dateinamen wählen.")
        }
        writeCount += 1
        if (failWrites) throw IOException("Simulierter Schreibfehler")
        file.writeBytes(bytes)
    }

    override fun displayName(uri: Uri): String = file.name
}
