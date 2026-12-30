package de.viva.training.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Hält den Bildschirm nur während des Resumed-Zustands wach.
 * Beim Pausieren, Verlassen der Composition oder Deaktivieren wird das Flag sofort entfernt.
 */
@Composable
fun KeepScreenOn(enabled: Boolean) {
    val activity = LocalContext.current.findActivity()
    val lifecycleOwner = LocalLifecycleOwner.current
    LifecycleResumeEffect(enabled, activity, lifecycleOwner) {
        activity?.setKeepScreenOn(enabled)
        onPauseOrDispose {
            activity?.setKeepScreenOn(false)
        }
    }
}

private fun Activity.setKeepScreenOn(enabled: Boolean) {
    if (enabled) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
