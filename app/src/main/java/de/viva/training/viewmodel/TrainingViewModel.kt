package de.viva.training.viewmodel

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.viva.training.data.TimerMutation
import de.viva.training.data.TrainingRepository
import de.viva.training.data.dto.SessionStatus
import de.viva.training.data.local.ExerciseProgressEntity
import de.viva.training.data.local.PlanWithExercises
import de.viva.training.data.local.SessionData
import de.viva.training.data.local.TrainingSetEntity
import de.viva.training.timer.AndroidTimerCommander
import de.viva.training.timer.TimerCommander
import de.viva.training.timer.TimerEntityMapper
import de.viva.training.timer.TimerIdentity
import de.viva.training.timer.TimerMode
import de.viva.training.timer.TimerState
import de.viva.training.timer.TimerStatus
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TimerUiState(
    val sessionId: String? = null,
    val planRevision: Long = 0L,
    val timerId: String = "",
    val mode: TimerMode? = null,
    val status: TimerStatus = TimerStatus.IDLE,
    val durationSeconds: Int = 0,
    val remainingSeconds: Int = 0
)

data class TrainingUiState(
    val loading: Boolean = true,
    val plan: PlanWithExercises? = null,
    val data: SessionData = SessionData(null, emptyList(), emptyList()),
    val timer: TimerUiState = TimerUiState(),
    val error: String? = null,
    val message: String? = null
) {
    val isFinal: Boolean get() = SessionStatus.isFinal(data.session?.status)
}

class TrainingViewModel(
    private val sessionId: String,
    private val repository: TrainingRepository,
    private val timerCommander: TimerCommander
) : ViewModel() {
    private data class QueuedAction(val successMessage: String?, val block: suspend () -> Unit)

    private data class PreparedTimerMutation(
        val mutation: TimerMutation,
        val identity: TimerIdentity?,
        val previousIdentity: TimerIdentity?,
        val generation: Long
    )

    private val _ui = MutableStateFlow(TrainingUiState())
    val ui: StateFlow<TrainingUiState> = _ui.asStateFlow()
    private val actionQueue = Channel<QueuedAction>(Channel.UNLIMITED)
    private var pendingTimerIdentity: TimerIdentity? = null
    private var timerActionGeneration = 0L
    private var initialRestorePending = true
    private var activeRestorePending = true

    init {
        viewModelScope.launch {
            for (queued in actionQueue) {
                try {
                    queued.block()
                    if (queued.successMessage != null) {
                        _ui.update { it.copy(message = queued.successMessage) }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    _ui.update {
                        it.copy(error = error.message ?: "Die Aktion konnte nicht vollständig ausgeführt werden.")
                    }
                }
            }
        }
        val ticks = flow {
            while (true) {
                emit(SystemClock.elapsedRealtime())
                delay(200L)
            }
        }
        viewModelScope.launch {
            combine(
                repository.observePlan(sessionId),
                repository.observeSession(sessionId),
                repository.observeTimer(),
                ticks
            ) { plan, data, timerEntity, nowElapsed ->
                val restored = TimerEntityMapper.restore(
                    timerEntity,
                    nowElapsed,
                    System.currentTimeMillis()
                )
                val currentRevision = plan?.plan?.importedAtEpochMillis
                val visible = if (restored.sessionId == sessionId &&
                    restored.planRevision == currentRevision
                ) {
                    restored.tick(nowElapsed).state
                } else {
                    TimerState()
                }
                TrainingUiState(
                    loading = false,
                    plan = plan,
                    data = data,
                    timer = TimerUiState(
                        sessionId = visible.sessionId,
                        planRevision = visible.planRevision,
                        timerId = visible.timerId,
                        mode = visible.mode,
                        status = visible.status,
                        durationSeconds = visible.durationSeconds,
                        remainingSeconds = visible.remainingSeconds
                    )
                )
            }.collect { latest ->
                _ui.update { current ->
                    latest.copy(error = current.error, message = current.message)
                }
            }
        }
        viewModelScope.launch {
            repository.observeTimer().collect { timer ->
                val active = timer?.status == TimerStatus.RUNNING.name ||
                    timer?.status == TimerStatus.PAUSED.name
                if (initialRestorePending || (active && activeRestorePending)) {
                    initialRestorePending = false
                    if (active) activeRestorePending = false
                    timerCommander.restore()
                }
            }
        }
    }

    fun startSession() {
        val revision = revisionSnapshot() ?: return
        runAction("Training gestartet.") {
            repository.startSession(sessionId, expectedRevision = revision)
        }
    }

    fun selectSet(exerciseIndex: Int, setIndex: Int) {
        val revision = revisionSnapshot() ?: return
        runAction {
            val changed = repository.selectSet(
                sessionId,
                exerciseIndex,
                setIndex,
                expectedRevision = revision,
                timerMutation = TimerMutation.ClearCurrentSessionOnChange
            )
            if (changed) timerCommander.restore()
        }
    }

    fun startSet(exerciseIndex: Int, setIndex: Int) {
        val plan = _ui.value.plan
        val exercise = plan?.exercises?.firstOrNull { it.exerciseIndex == exerciseIndex }
        if (plan == null || exercise == null) {
            showMissingPlan()
            return
        }
        val revision = plan.plan.importedAtEpochMillis
        val prepared = if (exercise.workSeconds != null && exercise.workSeconds > 0) {
            prepareStart(TimerMode.WORK, exercise.workSeconds, revision)
        } else {
            prepareClear()
        }
        runAction {
            commitPrepared(prepared) { mutation ->
                repository.selectSet(
                    sessionId,
                    exerciseIndex,
                    setIndex,
                    expectedRevision = revision,
                    timerMutation = mutation
                )
            }
        }
    }

    fun updateSet(set: TrainingSetEntity) {
        val revision = revisionSnapshot() ?: return
        runAction { repository.updateSet(set, revision) }
    }

    fun setSetCompletion(exerciseIndex: Int, setIndex: Int, completed: Boolean) {
        val plan = _ui.value.plan
        val exercise = plan?.exercises?.firstOrNull { it.exerciseIndex == exerciseIndex }
        if (plan == null || exercise == null) {
            showMissingPlan()
            return
        }
        val revision = plan.plan.importedAtEpochMillis
        val prepared = if (completed && exercise.restSeconds != null && exercise.restSeconds > 0) {
            prepareStart(TimerMode.REST, exercise.restSeconds, revision)
        } else {
            prepareClear()
        }
        runAction {
            commitPrepared(prepared) { mutation ->
                repository.setSetCompletion(
                    sessionId,
                    exerciseIndex,
                    setIndex,
                    completed,
                    expectedRevision = revision,
                    timerMutation = mutation
                )
            }
        }
    }

    fun updateProgress(progress: ExerciseProgressEntity) {
        val revision = revisionSnapshot() ?: return
        runAction { repository.updateProgress(progress, revision) }
    }

    fun finishSession(status: String, rpe: Int?, note: String) {
        val revision = revisionSnapshot() ?: return
        val prepared = prepareClear()
        val success = if (status == SessionStatus.COMPLETED) {
            "Training abgeschlossen."
        } else {
            "Sitzung als ausgefallen gespeichert."
        }
        runAction {
            try {
                repository.finishSession(
                    sessionId,
                    status,
                    rpe,
                    note,
                    expectedRevision = revision,
                    timerMutation = prepared.mutation
                )
            } catch (error: Exception) {
                restorePendingAfterFailure(prepared)
                throw error
            }
            val warning = restoreTimerAfterCommit()
            _ui.update { it.copy(message = warning ?: success) }
        }
    }

    fun pauseTimer() {
        val identity = identitySnapshot() ?: return
        runAction { timerCommander.pause(identity) }
    }

    fun resumeTimer() {
        val identity = identitySnapshot() ?: return
        runAction { timerCommander.resume(identity) }
    }

    fun skipTimer() {
        val identity = identitySnapshot() ?: return
        runAction { timerCommander.skip(identity) }
    }

    fun addTimerSeconds() {
        val identity = identitySnapshot() ?: return
        runAction { timerCommander.addSeconds(identity, 15) }
    }

    fun testFeedback() = timerCommander.testFeedback()

    fun dismissError() = _ui.update { it.copy(error = null) }
    fun dismissMessage() = _ui.update { it.copy(message = null) }

    private fun revisionSnapshot(): Long? {
        val revision = _ui.value.plan?.plan?.importedAtEpochMillis
        if (revision == null) showMissingPlan()
        return revision
    }

    private fun identitySnapshot(): TimerIdentity? {
        val currentRevision = _ui.value.plan?.plan?.importedAtEpochMillis
        pendingTimerIdentity?.takeIf {
            it.sessionId == sessionId && it.planRevision == currentRevision
        }?.let { return it }
        val timer = _ui.value.timer
        val timerSessionId = timer.sessionId ?: return null
        if (timer.timerId.isBlank()) return null
        return TimerIdentity(timerSessionId, timer.planRevision, timer.timerId)
    }

    private fun prepareStart(mode: TimerMode, seconds: Int, revision: Long): PreparedTimerMutation {
        val previousIdentity = pendingTimerIdentity
        val generation = ++timerActionGeneration
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val identity = TimerIdentity(sessionId, revision, UUID.randomUUID().toString())
        val state = TimerState().start(
            sessionId,
            mode,
            seconds,
            nowElapsed,
            nowWall,
            planRevision = revision,
            timerId = identity.timerId
        )
        pendingTimerIdentity = identity
        return PreparedTimerMutation(
            mutation = TimerMutation.Upsert(TimerEntityMapper.toEntity(state, nowElapsed, nowWall)),
            identity = identity,
            previousIdentity = previousIdentity,
            generation = generation
        )
    }

    private fun prepareClear(): PreparedTimerMutation {
        val previousIdentity = pendingTimerIdentity
        val generation = ++timerActionGeneration
        pendingTimerIdentity = null
        return PreparedTimerMutation(
            mutation = TimerMutation.ClearCurrentSession,
            identity = null,
            previousIdentity = previousIdentity,
            generation = generation
        )
    }

    private suspend fun commitPrepared(
        prepared: PreparedTimerMutation,
        action: suspend (TimerMutation) -> Unit
    ) {
        try {
            action(prepared.mutation)
        } catch (error: Exception) {
            restorePendingAfterFailure(prepared)
            throw error
        }
        // Der Timerzustand ist bereits atomar gespeichert; der Dienst muss ihn nur noch darstellen.
        timerCommander.restore()
    }

    private fun restorePendingAfterFailure(prepared: PreparedTimerMutation) {
        if (prepared.generation == timerActionGeneration) {
            pendingTimerIdentity = prepared.previousIdentity
        }
    }

    private fun restoreTimerAfterCommit(): String? {
        return try {
            timerCommander.restore()
            null
        } catch (_: Exception) {
            "Sitzung gespeichert. Der Timer konnte nicht beendet werden; bitte prüfe die Benachrichtigung."
        }
    }

    private fun showMissingPlan() {
        _ui.update { it.copy(error = "Der Trainingsplan wurde ersetzt oder nicht gefunden.") }
    }

    private fun runAction(successMessage: String? = null, action: suspend () -> Unit) {
        _ui.update { it.copy(error = null) }
        val result = actionQueue.trySend(QueuedAction(successMessage, action))
        if (result.isFailure) {
            _ui.update { it.copy(error = "Die Aktion konnte nicht mehr eingeordnet werden.") }
        }
    }

    override fun onCleared() {
        actionQueue.close()
        super.onCleared()
    }

    companion object {
        fun factory(
            context: Context,
            repository: TrainingRepository,
            sessionId: String
        ): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return viewModelFactory {
                initializer {
                    TrainingViewModel(sessionId, repository, AndroidTimerCommander(appContext))
                }
            }
        }
    }
}
