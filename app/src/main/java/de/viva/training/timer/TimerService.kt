package de.viva.training.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.room.withTransaction
import de.viva.training.MainActivity
import de.viva.training.R
import de.viva.training.VivaApplication
import de.viva.training.data.StalePlanException
import de.viva.training.data.dto.SessionStatus
import de.viva.training.data.local.PlanDao
import de.viva.training.data.local.SessionDao
import de.viva.training.data.local.TimerDao
import de.viva.training.data.local.TimerEntity
import de.viva.training.data.local.TimerSignalDao
import de.viva.training.data.local.TimerSignalEntity
import de.viva.training.data.local.VivaDatabase
import de.viva.training.data.local.cancelBlankForGeneration
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

class TimerService : Service() {
    private sealed interface Event {
        data class Command(val intent: Intent?, val startId: Int) : Event
        data class Tick(val generation: Long, val ownerStartId: Int) : Event
    }

    private data class Effect(val state: TimerState, val changed: Boolean = true)

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val events = Channel<Event>(Channel.UNLIMITED)
    private var tickerJob: Job? = null
    private var tickerGeneration = 0L
    private var currentState = TimerState()

    @Volatile
    private var latestStartId = 0

    private lateinit var feedback: TimerFeedback
    private lateinit var database: VivaDatabase
    private lateinit var timerDao: TimerDao
    private lateinit var planDao: PlanDao
    private lateinit var sessionDao: SessionDao
    private lateinit var signalDao: TimerSignalDao
    private lateinit var signalDelivery: TimerSignalDelivery

    override fun onCreate() {
        super.onCreate()
        feedback = TimerFeedback(this)
        database = (application as VivaApplication).database
        timerDao = database.timerDao()
        planDao = database.planDao()
        sessionDao = database.sessionDao()
        signalDao = database.timerSignalDao()
        signalDelivery = TimerSignalDelivery(database, feedback)
        createNotificationChannel()
        serviceScope.launch {
            for (event in events) processEvent(event)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        // Muss vor dem ersten suspendierenden Datenbankzugriff erfolgen.
        ensureForeground()
        events.trySend(Event.Command(intent, startId))
        return START_STICKY
    }

    private suspend fun processEvent(event: Event) {
        when (event) {
            is Event.Command -> processCommand(event)
            is Event.Tick -> {
                if (event.generation == tickerGeneration) processTick(event.ownerStartId)
            }
        }
    }

    private suspend fun processCommand(command: Event.Command) {
        val startId = command.startId
        try {
            val effect = database.withTransaction {
                val nowElapsed = SystemClock.elapsedRealtime()
                val nowWall = System.currentTimeMillis()
                val stored = readValidTimer()
                val restored = TimerEntityMapper.restoreTransition(stored, nowElapsed, nowWall)
                val action = command.intent?.action?.substringBefore('#') ?: ACTION_RESTORE
                var state = restored.state
                val finishedIdentities = mutableSetOf<TimerIdentity>()
                finishedIdentity(state)?.let(finishedIdentities::add)

                if (restored.finished) {
                    timerDao.upsert(TimerEntityMapper.toEntity(state, nowElapsed, nowWall))
                }

                if (requiresIdentity(action) && !matchesIdentity(command.intent, stored)) {
                    finishedIdentities.forEach { signalDelivery.ensureSignalOutbox(it, nowWall) }
                    return@withTransaction Effect(state)
                }

                val beforeAction = state
                state = when {
                    restored.finished && action != ACTION_START && action != ACTION_SKIP -> state
                    action == ACTION_START -> startFromIntent(
                        command.intent,
                        state,
                        stored,
                        nowElapsed,
                        nowWall
                    )
                    action == ACTION_PAUSE -> state.pause(nowElapsed)
                    action == ACTION_RESUME -> state.resume(nowElapsed, nowWall)
                    action == ACTION_SKIP -> state.skip()
                    action == ACTION_ADD_SECONDS -> state.addSeconds(
                        command.intent?.getIntExtra(EXTRA_SECONDS, 0) ?: 0,
                        nowElapsed
                    )
                    else -> state
                }
                finishedIdentity(beforeAction)?.let(finishedIdentities::add)
                finishedIdentity(state)?.let(finishedIdentities::add)

                // Timerzustand und unabhängiger Signalauftrag committen gemeinsam.
                if (stored != null || state != TimerState()) {
                    timerDao.upsert(TimerEntityMapper.toEntity(state, nowElapsed, nowWall))
                }
                finishedIdentities.forEach { signalDelivery.ensureSignalOutbox(it, nowWall) }
                Effect(state)
            }
            currentState = effect.state
            signalDelivery.deliverPendingSignals()
            presentCommandState(effect.state, startId)
        } catch (_: StalePlanException) {
            Log.i(TAG, "Veraltetes Timer-Kommando verworfen")
            discardInvalidTimer()
            if (timerDao.get() == null) stopTimerForeground(startId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Timer-Kommando konnte nicht verarbeitet werden", error)
            stopTimerForeground(startId)
        }
    }

    /** Muss innerhalb einer Database-Transaktion aufgerufen werden. */
    private suspend fun readValidTimer(): TimerEntity? {
        val stored = timerDao.get() ?: return null
        val sessionId = stored.sessionId ?: return stored
        // Blank-IDs sind keine gültige Timer-Identität, auch nicht bei nichtleerem Timerstand.
        signalDao.cancelBlankForGeneration(sessionId, stored.planRevision)
        val currentRevision = planDao.getRevision(sessionId)
        val finalSession = sessionDao.get(sessionId)?.let { SessionStatus.isFinal(it.status) } == true
        if (currentRevision == null || currentRevision != stored.planRevision || finalSession) {
            timerDao.clear()
            if (currentRevision == null || currentRevision != stored.planRevision) {
                signalDao.cancelForGeneration(sessionId, stored.planRevision)
            }
            return null
        }
        val identified = if (stored.status != TimerStatus.IDLE.name && stored.timerId.isBlank()) {
            stored.copy(timerId = UUID.randomUUID().toString())
        } else {
            stored
        }
        if (identified != stored) timerDao.upsert(identified)
        if (identified.status == TimerStatus.FINISHED.name && signalDao.get(identified.timerId) == null) {
            // Ein restaurierter Altstand ohne Outbox ist kein neuer Pending-Auftrag.
            // Ein vorhandener pending Eintrag bleibt dagegen für die echte Auslieferung erhalten.
            signalDao.upsert(
                TimerSignalEntity(
                    timerId = identified.timerId,
                    sessionId = sessionId,
                    planRevision = identified.planRevision,
                    delivered = true,
                    createdAtEpochMillis = identified.updatedAtEpochMillis
                )
            )
        }
        return identified
    }

    private suspend fun discardInvalidTimer() {
        database.withTransaction {
            val current = timerDao.get() ?: return@withTransaction
            val sessionId = current.sessionId ?: return@withTransaction
            val revision = planDao.getRevision(sessionId)
            val finalSession = sessionDao.get(sessionId)?.let { SessionStatus.isFinal(it.status) } == true
            if (revision == null || revision != current.planRevision || finalSession) {
                timerDao.clear()
                if (revision == null || revision != current.planRevision) {
                    signalDao.cancelForGeneration(sessionId, current.planRevision)
                }
            }
        }
    }

    private fun requiresIdentity(action: String): Boolean =
        action == ACTION_PAUSE || action == ACTION_RESUME ||
            action == ACTION_SKIP || action == ACTION_ADD_SECONDS

    private fun matchesIdentity(intent: Intent?, stored: TimerEntity?): Boolean {
        if (intent == null || stored == null) return false
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID)
        val timerId = intent.getStringExtra(EXTRA_TIMER_ID)
        val planRevision = intent.getLongExtra(EXTRA_PLAN_REVISION, Long.MIN_VALUE)
        return !sessionId.isNullOrBlank() && !timerId.isNullOrBlank() &&
            stored.sessionId == sessionId && stored.timerId == timerId &&
            stored.planRevision == planRevision
    }

    private suspend fun startFromIntent(
        intent: Intent?,
        previous: TimerState,
        stored: TimerEntity?,
        nowElapsed: Long,
        nowWall: Long
    ): TimerState {
        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID).orEmpty()
        val planRevision = intent?.getLongExtra(EXTRA_PLAN_REVISION, 0L) ?: 0L
        val timerId = intent?.getStringExtra(EXTRA_TIMER_ID).orEmpty()
        if (timerId.isBlank() || planDao.getRevision(sessionId) != planRevision) {
            throw StalePlanException()
        }
        if (sessionDao.get(sessionId)?.let { SessionStatus.isFinal(it.status) } == true) {
            throw StalePlanException()
        }
        val replacesActive = stored?.status == TimerStatus.RUNNING.name ||
            stored?.status == TimerStatus.PAUSED.name
        if (replacesActive) {
            val expectedSession = intent?.getStringExtra(EXTRA_EXPECTED_SESSION_ID)
            val expectedRevision = intent?.getLongExtra(EXTRA_EXPECTED_PLAN_REVISION, Long.MIN_VALUE)
            val expectedTimer = intent?.getStringExtra(EXTRA_EXPECTED_TIMER_ID)
            if (expectedSession != stored?.sessionId ||
                expectedRevision != stored?.planRevision ||
                expectedTimer.isNullOrBlank() || expectedTimer != stored?.timerId
            ) {
                // Ein alter START darf einen inzwischen gestarteten neueren Timer nicht ersetzen.
                throw StalePlanException()
            }
        }
        val mode = intent?.getStringExtra(EXTRA_MODE)?.let { value ->
            TimerMode.entries.firstOrNull { it.name == value }
        } ?: TimerMode.WORK
        val seconds = intent?.getIntExtra(EXTRA_DURATION_SECONDS, 0) ?: 0
        return previous.start(sessionId, mode, seconds, nowElapsed, nowWall, planRevision, timerId)
    }

    private fun finishedIdentity(state: TimerState): TimerIdentity? {
        if (state.status != TimerStatus.FINISHED) return null
        val sessionId = state.sessionId ?: return null
        if (state.timerId.isBlank()) return null
        return TimerIdentity(sessionId, state.planRevision, state.timerId)
    }

    /** Muss in derselben Transaktion wie der Finish-Zustand aufgerufen werden. */
    private fun presentCommandState(state: TimerState, startId: Int) {
        when (state.status) {
            TimerStatus.RUNNING -> {
                updateNotification(state)
                startTicker(startId)
            }
            TimerStatus.PAUSED -> {
                cancelTicker()
                updateNotification(state)
            }
            TimerStatus.FINISHED -> {
                cancelTicker()
                updateNotification(state)
            }
            TimerStatus.IDLE -> stopTimerForeground(startId)
        }
    }

    private suspend fun processTick(ownerStartId: Int) {
        try {
            val effect = database.withTransaction {
                val nowElapsed = SystemClock.elapsedRealtime()
                val nowWall = System.currentTimeMillis()
                val stored = readValidTimer()
                val transition = TimerEntityMapper.restoreTransition(stored, nowElapsed, nowWall)
                val state = transition.state
                val changed = stored == null ||
                    state.status.name != stored.status ||
                    state.remainingSeconds != stored.remainingSeconds ||
                    state.endElapsedRealtime != stored.endElapsedRealtime
                if (stored != null && changed) {
                    timerDao.upsert(TimerEntityMapper.toEntity(state, nowElapsed, nowWall))
                }
                finishedIdentity(state)?.let { signalDelivery.ensureSignalOutbox(it, nowWall) }
                Effect(state, changed)
            }
            currentState = effect.state
            signalDelivery.deliverPendingSignals()
            when (effect.state.status) {
                TimerStatus.RUNNING -> {
                    if (effect.changed) updateNotification(effect.state)
                }
                TimerStatus.PAUSED, TimerStatus.FINISHED -> {
                    cancelTicker()
                    updateNotification(effect.state)
                }
                TimerStatus.IDLE -> stopTimerForeground(ownerStartId)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Timer-Tick konnte nicht verarbeitet werden", error)
            stopTimerForeground(ownerStartId)
        }
    }

    private fun startTicker(ownerStartId: Int) {
        tickerJob?.cancel()
        tickerGeneration += 1L
        val generation = tickerGeneration
        tickerJob = serviceScope.launch {
            while (coroutineContext.isActive) {
                delay(200L)
                events.trySend(Event.Tick(generation, ownerStartId))
            }
        }
    }

    private fun cancelTicker() {
        tickerGeneration += 1L
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun ensureForeground() {
        val notification = buildNotification(currentState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(state: TimerState) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: TimerState): Notification {
        val modeText = when (state.mode) {
            TimerMode.WORK -> "Übungs-Timer"
            TimerMode.REST -> "Pausen-Timer"
            null -> getString(R.string.timer_notification_title)
        }
        val statusText = when (state.status) {
            TimerStatus.RUNNING -> "${formatSeconds(state.remainingSeconds)} verbleibend"
            TimerStatus.PAUSED -> "Pausiert · ${formatSeconds(state.remainingSeconds)} verbleibend"
            TimerStatus.FINISHED -> "Zeit abgelaufen"
            TimerStatus.IDLE -> getString(R.string.timer_notification_text)
        }
        val openApp = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle(modeText)
            .setContentText(statusText)
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setOngoing(state.status == TimerStatus.RUNNING || state.status == TimerStatus.PAUSED)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFAULT)

        if (state.sessionId != null && state.timerId.isNotBlank()) {
            when (state.status) {
                TimerStatus.RUNNING -> {
                    builder.addAction(serviceAction(1, "Pause", ACTION_PAUSE, state = state))
                    builder.addAction(serviceAction(2, "+15 s", ACTION_ADD_SECONDS, 15, state))
                    builder.addAction(serviceAction(3, "Überspringen", ACTION_SKIP, state = state))
                }
                TimerStatus.PAUSED -> {
                    builder.addAction(serviceAction(4, "Fortsetzen", ACTION_RESUME, state = state))
                    builder.addAction(serviceAction(5, "+15 s", ACTION_ADD_SECONDS, 15, state))
                    builder.addAction(serviceAction(6, "Überspringen", ACTION_SKIP, state = state))
                }
                TimerStatus.FINISHED -> builder.addAction(
                    serviceAction(7, "Schließen", ACTION_SKIP, state = state)
                )
                TimerStatus.IDLE -> Unit
            }
        }
        return builder.build()
    }

    private fun serviceAction(
        requestCode: Int,
        title: String,
        action: String,
        seconds: Int = 0,
        state: TimerState
    ): NotificationCompat.Action {
        val intent = Intent(this, TimerService::class.java)
            .setAction("$action#${state.timerId}")
            .putExtra(EXTRA_SESSION_ID, state.sessionId)
            .putExtra(EXTRA_PLAN_REVISION, state.planRevision)
            .putExtra(EXTRA_TIMER_ID, state.timerId)
            .putExtra(EXTRA_SECONDS, seconds)
        val pendingIntent = PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Action.Builder(0, title, pendingIntent).build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.timer_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.timer_channel_description)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun stopTimerForeground(ownerStartId: Int) {
        cancelTicker()
        currentState = TimerState()
        if (ownerStartId == latestStartId) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        // Ein älterer Stop darf einen inzwischen eingegangenen neueren Start nicht beenden.
        stopSelfResult(ownerStartId)
    }

    private fun formatSeconds(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        return "%02d:%02d".format(safe / 60, safe % 60)
    }

    override fun onDestroy() {
        cancelTicker()
        events.close()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "de.viva.training.timer.START"
        const val ACTION_PAUSE = "de.viva.training.timer.PAUSE"
        const val ACTION_RESUME = "de.viva.training.timer.RESUME"
        const val ACTION_SKIP = "de.viva.training.timer.SKIP"
        const val ACTION_ADD_SECONDS = "de.viva.training.timer.ADD_SECONDS"
        const val ACTION_RESTORE = "de.viva.training.timer.RESTORE"
        const val EXTRA_SESSION_ID = "sessionId"
        const val EXTRA_PLAN_REVISION = "planRevision"
        const val EXTRA_TIMER_ID = "timerId"
        const val EXTRA_EXPECTED_SESSION_ID = "expectedSessionId"
        const val EXTRA_EXPECTED_PLAN_REVISION = "expectedPlanRevision"
        const val EXTRA_EXPECTED_TIMER_ID = "expectedTimerId"
        const val EXTRA_MODE = "mode"
        const val EXTRA_DURATION_SECONDS = "durationSeconds"
        const val EXTRA_SECONDS = "seconds"
        private const val CHANNEL_ID = "viva_training_timer"
        private const val NOTIFICATION_ID = 4201
        private const val TAG = "VivaTimerService"
    }
}
