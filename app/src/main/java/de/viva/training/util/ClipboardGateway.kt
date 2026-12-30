package de.viva.training.util

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import java.lang.ref.WeakReference

/** Schreiben mit Rückmeldung, damit die UI keinen unbestätigten Kopiervorgang meldet. */
fun interface ClipboardWriter {
    fun writeText(text: String, label: String): Boolean
}

/** Plattformunabhängige Schnittstelle für den JSON-Texttransfer über die Zwischenablage. */
interface ClipboardGateway : ClipboardWriter {
    fun readText(): String?
}

/**
 * Liest ausschließlich literal Text und schreibt nach Fokusprüfung mit Readback.
 * URI-/Intent-Clips werden nicht über ContentResolver geöffnet.
 */
class AndroidClipboardGateway(context: Context) : ClipboardGateway {
    private val appContext = context.applicationContext
    private val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val activityReference = WeakReference<Activity?>(context.findActivity())

    override fun readText(): String? {
        if (!clipboard.hasPrimaryClip()) return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        // Bewusst nicht coerceToText: Das könnte URI-backed Clips per Provider-I/O auflösen.
        return clip.getItemAt(0).text?.toString()
    }

    override fun writeText(text: String, label: String): Boolean {
        if (!canWriteNow()) return false
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        val written = clipboard.primaryClip ?: return false
        if (written.itemCount == 0) return false
        // Kein Provider-Zugriff und kein Erfolg ohne bestätigten literal Text.
        return written.getItemAt(0).text?.toString() == text
    }

    private fun canWriteNow(): Boolean {
        val activity = activityReference.get() ?: return false
        val resumed = (activity as? LifecycleOwner)
            ?.lifecycle
            ?.currentState
            ?.isAtLeast(Lifecycle.State.RESUMED) != false
        return resumed && activity.window.decorView.hasWindowFocus()
    }
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
