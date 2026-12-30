package de.viva.training.timer

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

interface TimerCommander {
    fun start(
        sessionId: String,
        planRevision: Long,
        timerId: String,
        mode: TimerMode,
        durationSeconds: Int,
        expectedIdentity: TimerIdentity? = null
    )
    fun pause(identity: TimerIdentity)
    fun resume(identity: TimerIdentity)
    fun skip(identity: TimerIdentity)
    fun addSeconds(identity: TimerIdentity, seconds: Int)
    fun restore()
    fun testFeedback()
}

class AndroidTimerCommander(context: Context) : TimerCommander {
    private val appContext = context.applicationContext
    private val feedback = TimerFeedback(appContext)

    override fun start(
        sessionId: String,
        planRevision: Long,
        timerId: String,
        mode: TimerMode,
        durationSeconds: Int,
        expectedIdentity: TimerIdentity?
    ) {
        send(TimerService.ACTION_START) {
            putExtra(TimerService.EXTRA_SESSION_ID, sessionId)
            putExtra(TimerService.EXTRA_PLAN_REVISION, planRevision)
            putExtra(TimerService.EXTRA_TIMER_ID, timerId)
            putExtra(TimerService.EXTRA_MODE, mode.name)
            putExtra(TimerService.EXTRA_DURATION_SECONDS, durationSeconds)
            if (expectedIdentity != null) {
                putExtra(TimerService.EXTRA_EXPECTED_SESSION_ID, expectedIdentity.sessionId)
                putExtra(TimerService.EXTRA_EXPECTED_PLAN_REVISION, expectedIdentity.planRevision)
                putExtra(TimerService.EXTRA_EXPECTED_TIMER_ID, expectedIdentity.timerId)
            }
        }
    }

    override fun pause(identity: TimerIdentity) = send(TimerService.ACTION_PAUSE) {
        putIdentity(identity)
    }

    override fun resume(identity: TimerIdentity) = send(TimerService.ACTION_RESUME) {
        putIdentity(identity)
    }

    override fun skip(identity: TimerIdentity) = send(TimerService.ACTION_SKIP) {
        putIdentity(identity)
    }

    override fun addSeconds(identity: TimerIdentity, seconds: Int) =
        send(TimerService.ACTION_ADD_SECONDS) {
            putIdentity(identity)
            putExtra(TimerService.EXTRA_SECONDS, seconds)
        }

    override fun restore() = send(TimerService.ACTION_RESTORE)
    override fun testFeedback() = feedback.signal()

    private fun Intent.putIdentity(identity: TimerIdentity) {
        putExtra(TimerService.EXTRA_SESSION_ID, identity.sessionId)
        putExtra(TimerService.EXTRA_PLAN_REVISION, identity.planRevision)
        putExtra(TimerService.EXTRA_TIMER_ID, identity.timerId)
    }

    private fun send(action: String, extras: Intent.() -> Unit = {}) {
        val intent = Intent(appContext, TimerService::class.java)
            .setAction(action)
            .apply(extras)
        ContextCompat.startForegroundService(appContext, intent)
    }
}
