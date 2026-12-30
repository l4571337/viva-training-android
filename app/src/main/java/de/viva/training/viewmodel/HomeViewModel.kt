package de.viva.training.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.viva.training.data.PlanConflictException
import de.viva.training.data.PlanConflictStamp
import de.viva.training.data.PlanImportException
import de.viva.training.data.PlanJson
import de.viva.training.data.PlanValidator
import de.viva.training.data.TrainingRepository
import de.viva.training.data.dto.PlanFileDto
import de.viva.training.data.local.PlanEntity
import de.viva.training.data.local.PlanWithExercises
import de.viva.training.data.local.TrainingSessionEntity
import de.viva.training.timer.AndroidTimerCommander
import de.viva.training.timer.TimerCommander
import de.viva.training.timer.TimerStatus
import de.viva.training.util.BerlinTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.LocalDate

data class PendingImport(val plan: PlanFileDto, val conflicts: List<PlanEntity>)

data class HomeUiState(
    val today: LocalDate,
    val plan: PlanWithExercises? = null,
    val session: TrainingSessionEntity? = null,
    val loading: Boolean = true,
    val importing: Boolean = false,
    /** Nur ViewModel-Speicher: übersteht Rotation, aber keine Binder-großen Saved-State-Daten. */
    val importDraft: String = "",
    val errors: List<String> = emptyList(),
    val pendingImport: PendingImport? = null,
    val message: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repository: TrainingRepository,
    private val timerCommander: TimerCommander,
    private val clock: Clock = Clock.system(BerlinTime.zone)
) : ViewModel() {
    private val selectedDate = MutableStateFlow(BerlinTime.today(clock))
    private val _ui = MutableStateFlow(HomeUiState(today = selectedDate.value))
    val ui: StateFlow<HomeUiState> = _ui.asStateFlow()
    private var initialRestorePending = true
    private var activeRestorePending = true

    init {
        viewModelScope.launch {
            selectedDate.flatMapLatest { date ->
                repository.observeToday(date.toString()).flatMapLatest { plan ->
                    if (plan == null) {
                        flowOf(Triple(date, null, null))
                    } else {
                        repository.observeSession(plan.plan.sessionId).map {
                            Triple(date, plan, it.session)
                        }
                    }
                }
            }.collect { (date, plan, session) ->
                if (date != selectedDate.value) return@collect
                if (plan != null && plan.plan.date != date.toString()) return@collect
                _ui.update {
                    it.copy(today = date, plan = plan, session = session, loading = false)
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
                    // Auch ein leerer erster Stand beendet eine verwaiste Benachrichtigung nach einem Neustart.
                    timerCommander.restore()
                }
            }
        }
    }

    fun refreshDate() {
        val today = BerlinTime.today(clock)
        if (selectedDate.value == today) {
            _ui.update { it.copy(today = today) }
            return
        }
        selectedDate.value = today
        // Kein alter Plan darf unter der neuen Datumsüberschrift bedienbar bleiben.
        _ui.update {
            it.copy(today = today, plan = null, session = null, loading = true)
        }
    }

    fun updateImportDraft(value: String) {
        _ui.update { it.copy(importDraft = value) }
    }

    /** Importiert einen vollständigen JSON-Text aus der Zwischenablage oder einem Textfeld. */
    fun importJson(json: String) {
        if (_ui.value.importing) return
        _ui.update { it.copy(importing = true, errors = emptyList(), message = null) }
        viewModelScope.launch {
            try {
                if (json.isBlank()) {
                    throw PlanImportException(
                        listOf("Füge zuerst den vollständigen JSON-Plan aus der Zwischenablage oder dem Textfeld ein.")
                    )
                }
                if (json.toByteArray(StandardCharsets.UTF_8).size > MAX_JSON_BYTES) {
                    throw PlanImportException(listOf("Der JSON-Text ist größer als 2 MB und wird nicht importiert."))
                }
                val plan = withContext(Dispatchers.Default) {
                    val parsed = PlanJson.parse(json)
                    val errors = PlanValidator().validate(parsed)
                    if (errors.isNotEmpty()) throw PlanImportException(errors)
                    parsed
                }
                val conflicts = repository.findImportConflicts(plan.sessionId, plan.date)
                if (conflicts.isEmpty()) {
                    completeImport(plan, replace = false)
                } else {
                    _ui.update { it.copy(pendingImport = PendingImport(plan, conflicts)) }
                }
            } catch (error: Exception) {
                showError(error)
            } finally {
                _ui.update { it.copy(importing = false) }
            }
        }
    }

    fun confirmReplace() {
        val pending = _ui.value.pendingImport ?: return
        if (_ui.value.importing) return
        val expected = pending.conflicts.map {
            PlanConflictStamp(it.sessionId, it.date, it.importedAtEpochMillis)
        }.toSet()
        // Ein späterer Fehler darf keinen destruktiven Retry desselben Dialogs anbieten.
        _ui.update {
            it.copy(importing = true, errors = emptyList(), pendingImport = null)
        }
        viewModelScope.launch {
            try {
                completeImport(pending.plan, replace = true, expectedConflicts = expected)
            } catch (error: Exception) {
                showError(error)
            } finally {
                _ui.update { it.copy(importing = false) }
            }
        }
    }

    private suspend fun completeImport(
        plan: PlanFileDto,
        replace: Boolean,
        expectedConflicts: Set<PlanConflictStamp>? = null
    ) {
        val importResult = repository.importPlan(
            plan,
            replaceConflicts = replace,
            expectedConflicts = expectedConflicts
        )
        _ui.update {
            it.copy(
                message = "Plan „${plan.title ?: plan.sessionId}“ wurde lokal gespeichert.",
                importDraft = ""
            )
        }
        // Die Transaktion liefert genau den tatsächlich gelöschten Timer, nicht eine alte Momentaufnahme.
        if (importResult.clearedTimer != null) {
            try {
                timerCommander.restore()
            } catch (_: Exception) {
                _ui.update {
                    it.copy(message = "Plan gespeichert. Der zugehörige Timer konnte nicht beendet werden; bitte öffne die Trainingansicht und prüfe ihn.")
                }
            }
        }
    }

    private fun showError(error: Exception) {
        val messages = when (error) {
            is PlanImportException -> error.errors
            is PlanConflictException -> listOf(
                "Der Plan wurde zwischenzeitlich verändert. Bitte wiederhole den Import und prüfe die Ersetzen-Warnung erneut."
            )
            else -> listOf(error.message ?: "Der Import ist fehlgeschlagen.")
        }
        _ui.update { it.copy(errors = messages) }
    }

    fun dismissErrors() = _ui.update { it.copy(errors = emptyList()) }
    fun dismissPendingImport() = _ui.update { it.copy(pendingImport = null) }
    fun dismissMessage() = _ui.update { it.copy(message = null) }

    companion object {
        private const val MAX_JSON_BYTES = 2 * 1024 * 1024

        fun factory(context: Context, repository: TrainingRepository): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return viewModelFactory {
                initializer {
                    HomeViewModel(
                        repository,
                        AndroidTimerCommander(appContext)
                    )
                }
            }
        }
    }
}
