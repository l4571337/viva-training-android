package de.viva.training

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.viva.training.data.PlanJson
import de.viva.training.util.BerlinTime
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UiSmokeInstrumentedTest {
    private val screenshotRunId = System.nanoTime().toString()

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun uiAblaufUndScreenshotsAufPixel7() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as VivaApplication
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS
            )
            composeRule.activityRule.scenario.recreate()
        }
        val sessionId = "ui-test-${System.nanoTime()}"
        val today = BerlinTime.today().toString()
        val conflicts = runBlocking { app.repository.findImportConflicts(sessionId, today) }
        Assume.assumeTrue("Für den UI-Test darf heute kein fremder Plan vorhanden sein", conflicts.isEmpty())
        var imported = false

        try {
            waitForText("Heute kein Training geplant")
            capture(context, "empty")
            val plan = PlanJson.parse(
                app.assets.open("fixtures/viva-plan-2026-01-12.json").bufferedReader().use { it.readText() }
            ).copy(sessionId = sessionId, date = today)
            runBlocking { app.repository.importPlan(plan, importedAtEpochMillis = 1000L) }
            imported = true

            waitForText("Training öffnen")
            capture(context, "home")
            composeRule.onNodeWithText("Training öffnen").performClick()
            waitForText("Training starten")
            composeRule.onNodeWithText("Training starten").performClick()
            waitForText("Kniebeuge mit Langhantel")
            composeRule.waitUntil(10_000L) {
                composeRule.onAllNodesWithText("Training gestartet.", useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .isEmpty()
            }
            capture(context, "training")

            composeRule.activityRule.scenario.recreate()
            waitForText("Kniebeuge mit Langhantel")
            composeRule.onAllNodesWithText("Satz 1")[0].performScrollTo()
            capture(context, "sets")
            composeRule.onNodeWithText("Training abschließen").performClick()
            waitForText("Verbindlich speichern")
            composeRule.onNodeWithText("Verbindlich speichern").performClick()
            waitForText("Zusammenfassung & Export")
            composeRule.onNodeWithText("Zusammenfassung & Export").performClick()
            waitForText("Zusammenfassung vor dem Export")
            capture(context, "export")
        } finally {
            runBlocking {
                val timer = app.database.timerDao().get()
                if (timer?.sessionId == sessionId) app.database.timerDao().clear()
                if (imported) app.database.planDao().deleteById(sessionId)
            }
        }
        Unit
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(10_000L) {
            composeRule.onAllNodesWithText(text, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
    }

    private fun capture(context: Context, name: String) {
        composeRule.waitForIdle()
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val fileName = "viva-ui-$name.png"
        File(context.cacheDir, fileName).outputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/VivaTraining/$screenshotRunId")
            }
            val uri = checkNotNull(resolver.insert(collection, values))
            resolver.openOutputStream(uri)?.use { output ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            }
        }
    }
}
