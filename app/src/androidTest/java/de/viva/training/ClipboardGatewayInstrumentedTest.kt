package de.viva.training

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.viva.training.util.AndroidClipboardGateway
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class ClipboardGatewayInstrumentedTest {
    @Test
    fun clipboardRoundtripErhältUtf8JsonUndNurLiteraltext() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent)
        try {
            instrumentation.runOnMainSync {
                val manager = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val previous = manager.primaryClip
                val gateway = AndroidClipboardGateway(activity)
                val json = "{\"schema\":\"viva-training-plan@1\",\"text\":\"Grüße\"}"
                try {
                    assertTrue(gateway.writeText(json, "viva-test-plan"))
                    assertEquals("viva-test-plan", manager.primaryClip?.description?.label?.toString())
                    assertEquals(json, manager.primaryClip?.getItemAt(0)?.text?.toString())
                    assertEquals(json, gateway.readText())

                    manager.setPrimaryClip(
                        ClipData.newUri(
                            activity.contentResolver,
                            "URI nicht auflösen",
                            Uri.parse("content://does.not.exist/viva-clip")
                        )
                    )
                    assertNull(gateway.readText())

                    manager.setPrimaryClip(
                        ClipData.newIntent("Intent nicht auflösen", Intent(Intent.ACTION_VIEW))
                    )
                    assertNull(gateway.readText())
                } finally {
                    if (previous == null) {
                        manager.setPrimaryClip(ClipData.newPlainText("", ""))
                    } else {
                        manager.setPrimaryClip(previous)
                    }
                }
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test
    fun schreibenOhneResumedFokusWirdAbgelehnt() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.onActivity { activity ->
                val gateway = AndroidClipboardGateway(activity)
                assertFalse(gateway.writeText("darf nicht kopiert werden", "viva-test"))
            }
        } finally {
            scenario.close()
        }
    }
}
