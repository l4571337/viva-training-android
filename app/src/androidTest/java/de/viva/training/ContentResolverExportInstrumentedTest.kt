package de.viva.training

import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.viva.training.data.file.ResultFileWriter
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class ContentResolverExportInstrumentedTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        // TargetContext ist wichtig: Der Provider liegt im Debug-App-APK, nicht im Test-APK.
        context = InstrumentationRegistry.getInstrumentation().targetContext
    }

    @After
    fun tearDown() {
        TestExportProvider.file(context, "unused").parentFile?.deleteRecursively()
    }

    @Test
    fun contentResolverSchreibtLeereDateiUndGibtLockFrei() {
        val file = newFile("success")
        val json = "{\"text\":\"Grüße\",\"value\":1}"
        val name = ResultFileWriter(context.contentResolver).write(uri(file), json)

        assertEquals(file.name, name)
        assertEquals(json, file.readText(Charsets.UTF_8))
        FileOutputStream(file, true).use { output ->
            val lock = assertNotNull(output.channel.tryLock())
            lock.release()
        }
    }

    @Test
    fun contentResolverLehntNichtLeereDateiAb() {
        val file = newFile("nonempty", "alter Inhalt")
        val error = assertFailsWith<IllegalStateException> {
            ResultFileWriter(context.contentResolver).write(uri(file), "neuer Inhalt")
        }
        assertTrue(error.message.orEmpty().contains("bereits Daten"))
        assertEquals("alter Inhalt", file.readText(Charsets.UTF_8))
    }

    @Test
    fun contentResolverPrueftMetadatenUndDescriptor() {
        val cases = listOf(
            "metadata" to "null",
            "metadata" to "empty",
            "metadata" to "throw",
            "open" to "null",
            "rejectRw" to "true",
            "offset" to "1"
        )
        cases.forEachIndexed { index, parameter ->
            val file = newFile("invalid-$index")
            val target = uri(file, parameter)
            assertFailsWith<IllegalStateException> {
                ResultFileWriter(context.contentResolver).write(target, "darf nicht geschrieben werden")
            }
            assertEquals(0L, file.length(), "Fehlerfall $parameter darf nicht schreiben")
        }
    }

    @Test
    fun contentResolverLehntGesperrteDateiAbUndGibtLockFrei() {
        val file = newFile("locked")
        RandomAccessFile(file, "rw").use { random ->
            val held = assertNotNull(random.channel.tryLock())
            try {
                assertFailsWith<IllegalStateException> {
                    ResultFileWriter(context.contentResolver).write(uri(file), "neuer Inhalt")
                }
                assertEquals(0L, file.length())
            } finally {
                held.release()
            }
        }

        // Derselbe Zielpfad muss nach dem Fehler und dem Release wieder beschreibbar sein.
        ResultFileWriter(context.contentResolver).write(uri(file), "nach Release")
        assertEquals("nach Release", file.readText(Charsets.UTF_8))
    }

    @Test
    fun contentResolverMeldetDeviceSchreibfehler() {
        val target = TestExportProvider.uri(context, "full").buildUpon()
            .appendQueryParameter("device", "full")
            .build()
        assertFailsWith<IllegalStateException> {
            ResultFileWriter(context.contentResolver).write(target, "Schreibfehler")
        }
    }

    @Test
    fun contentResolverLehntNichtLockbaresDeviceAb() {
        val target = TestExportProvider.uri(context, "null").buildUpon()
            .appendQueryParameter("device", "null")
            .build()
        assertFailsWith<IllegalStateException> {
            ResultFileWriter(context.contentResolver).write(target, "Nicht lockbar")
        }
    }

    private fun newFile(label: String, content: String? = null): File {
        val file = TestExportProvider.file(context, "$label-${System.nanoTime()}.json")
        assertTrue(file.parentFile?.exists() == true || file.parentFile?.mkdirs() == true)
        if (content == null) assertTrue(file.createNewFile()) else file.writeText(content, Charsets.UTF_8)
        return file
    }

    private fun uri(file: File, parameter: Pair<String, String>? = null): Uri {
        val builder = TestExportProvider.uri(context, file.name).buildUpon()
        if (parameter != null) builder.appendQueryParameter(parameter.first, parameter.second)
        return builder.build()
    }
}
