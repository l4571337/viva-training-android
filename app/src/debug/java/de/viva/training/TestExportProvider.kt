package de.viva.training

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Debug-only Dateiprovider für Tests des echten [android.content.ContentResolver]-Pfads.
 * Er ist nicht exported und wird ausschliesslich im Debug-Manifest registriert.
 */
class TestExportProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        when (uri.getQueryParameter("metadata")) {
            "null" -> return null
            "throw" -> throw IllegalStateException("Simulierter Metadatenfehler")
        }
        val cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
        if (uri.getQueryParameter("metadata") == "empty") return cursor
        val file = resolveFile(uri)
        cursor.addRow(arrayOf(file.name, if (uri.device() == "full") 0L else file.length()))
        return cursor
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        if (uri.getQueryParameter("open") == "null") return null
        if (uri.getQueryParameter("rejectRw") == "true" && mode.contains('w')) {
            throw FileNotFoundException("rw wird absichtlich nicht unterstützt")
        }
        val file = resolveFile(uri)
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
        val offset = uri.getQueryParameter("offset")?.toLongOrNull() ?: 0L
        return AssetFileDescriptor(descriptor, offset, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun getType(uri: Uri): String = "application/json"

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("Nur Export-Testzugriff")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Nur Export-Testzugriff")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = throw UnsupportedOperationException("Nur Export-Testzugriff")

    private fun resolveFile(uri: Uri): File {
        when (uri.device()) {
            "full" -> return File("/dev/full")
            "null" -> return File("/dev/null")
        }
        val appContext = this.context ?: throw FileNotFoundException("Provider-Kontext fehlt")
        val name = uri.lastPathSegment ?: throw FileNotFoundException("Dateiname fehlt")
        val root = File(appContext.cacheDir, "test-export-provider").canonicalFile
        val file = File(root, name).canonicalFile
        if (file.parentFile != root) throw FileNotFoundException("Ungültiger Dateiname")
        if (!root.exists() && !root.mkdirs()) throw FileNotFoundException("Testverzeichnis fehlt")
        return file
    }

    private fun Uri.device(): String? = getQueryParameter("device")

    companion object {
        fun file(context: Context, name: String): File =
            File(File(context.cacheDir, "test-export-provider"), name)

        fun uri(context: Context, name: String): Uri =
            Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.testfileprovider")
                .appendPath(name)
                .build()
    }
}
