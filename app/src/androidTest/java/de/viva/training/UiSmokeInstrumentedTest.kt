package de.viva.training

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.viva.training.data.PlanJson
import de.viva.training.data.dto.PlanFileDto
import de.viva.training.timer.TimerStatus
import de.viva.training.util.AndroidClipboardGateway
import de.viva.training.util.BerlinTime
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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
            assertKeepScreenOn(false)
            capture(context, "empty")
            val fixture = PlanJson.parse(
                app.assets.open("fixtures/viva-plan-2026-01-12.json").bufferedReader().use { it.readText() }
            )
            val plan = fixture.copy(
                sessionId = sessionId,
                date = today,
                exercises = fixture.exercises.map {
                    if (it.exerciseIndex == 1) it.copy(workSeconds = 300) else it
                }
            )
            val planJson = Json.encodeToString(PlanFileDto.serializer(), plan)
            composeRule.activityRule.scenario.onActivity { activity ->
                AndroidClipboardGateway(activity).writeText(planJson, "viva-ui-plan")
            }
            composeRule.onNodeWithText("Trainingsplan als Text importieren").performClick()
            waitForText("JSON-Plan importieren")
            capture(context, "import")
            composeRule.onNodeWithText("Aus Zwischenablage importieren").performClick()
            waitForText("Training öffnen")
            imported = true

            capture(context, "home")
            composeRule.onNodeWithText("Training öffnen").performClick()
            waitForText("Training starten")
            assertKeepScreenOn(false)
            composeRule.onNodeWithText("Training starten").performClick()
            waitForText("Kniebeuge mit Langhantel")
            composeRule.waitForIdle()
            assertKeepScreenOn(true)
            composeRule.waitUntil(10_000L) {
                composeRule.onAllNodesWithText("Training gestartet.", useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .isEmpty()
            }
            capture(context, "training")

            composeRule.onNodeWithText("Unterarmstütz").performScrollTo()
            composeRule.onAllNodesWithText("Satz & Timer starten")[0].performScrollTo().performClick()
            waitForContentDescription("Timer-Pop-up schließen")
            capture(context, "timer-popup")
            composeRule.onNodeWithContentDescription("Timer-Pop-up schließen").performClick()
            composeRule.onNodeWithContentDescription("Timer-Pop-up schließen").assertDoesNotExist()
            assertEquals(TimerStatus.RUNNING.name, runBlocking { app.repository.getTimer()?.status })
            composeRule.onNodeWithContentDescription("Timer-Pop-up öffnen").performClick()
            waitForContentDescription("Timer-Pop-up schließen")
            composeRule.onNodeWithContentDescription("Timer-Pop-up schließen").performClick()
            composeRule.onNodeWithContentDescription("Timer-Pop-up schließen").assertDoesNotExist()
            composeRule.onNodeWithText("Kniebeuge mit Langhantel").performScrollTo()

            composeRule.activityRule.scenario.recreate()
            waitForText("Kniebeuge mit Langhantel")
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Timer-Pop-up schließen").assertDoesNotExist()
            assertKeepScreenOn(true)
            composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            assertKeepScreenOn(false)
            composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            composeRule.waitForIdle()
            assertKeepScreenOn(true)

            // Auch das Verlassen bei weiter aktivem Training muss das Flag sofort entfernen.
            composeRule.onNodeWithContentDescription("Zurück zur Tagesansicht").performClick()
            waitForText("Training fortsetzen")
            composeRule.waitForIdle()
            assertKeepScreenOn(false)
            composeRule.onNodeWithText("Training fortsetzen").performClick()
            waitForText("Kniebeuge mit Langhantel")
            composeRule.waitForIdle()
            assertKeepScreenOn(true)

            composeRule.onAllNodesWithText("Satz 1")[0].performScrollTo()
            capture(context, "sets")
            composeRule.onNodeWithText("Training abschließen").performClick()
            waitForText("Verbindlich speichern")
            composeRule.onNodeWithText("Verbindlich speichern").performClick()
            waitForText("Zusammenfassung & Export")
            composeRule.waitForIdle()
            assertKeepScreenOn(false)
            composeRule.onNodeWithText("Zusammenfassung & Export").performClick()
            waitForText("Zusammenfassung vor dem Export")
            assertKeepScreenOn(false)
            capture(context, "export")
            composeRule.onNodeWithText("JSON in Zwischenablage kopieren").performClick()
            waitForText("wurde in die Zwischenablage kopiert", substring = true)
            composeRule.activityRule.scenario.onActivity { activity ->
                val copied = AndroidClipboardGateway(activity).readText()
                assertTrue(copied?.contains("viva-training-result@1") == true)
                assertTrue(copied?.contains(sessionId) == true)
            }
        } finally {
            runBlocking {
                val timer = app.database.timerDao().get()
                if (timer?.sessionId == sessionId) app.database.timerDao().clear()
                if (imported) app.database.planDao().deleteById(sessionId)
            }
        }
        Unit
    }

    private fun assertKeepScreenOn(expected: Boolean) {
        composeRule.activityRule.scenario.onActivity { activity ->
            val actual = activity.window.attributes.flags and
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
            if (expected) {
                assertTrue(actual, "FLAG_KEEP_SCREEN_ON sollte gesetzt sein")
            } else {
                assertFalse(actual, "FLAG_KEEP_SCREEN_ON sollte entfernt sein")
            }
        }
    }

    private fun waitForContentDescription(description: String) {
        composeRule.waitUntil(10_000L) {
            composeRule.onAllNodesWithContentDescription(description)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithContentDescription(description).assertIsDisplayed()
    }

    private fun waitForText(text: String, substring: Boolean = false) {
        composeRule.waitUntil(10_000L) {
            composeRule.onAllNodesWithText(text, substring = substring, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithText(text, substring = substring, useUnmergedTree = true).assertIsDisplayed()
    }

    private fun capture(context: Context, name: String) {
        composeRule.waitForIdle()
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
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
