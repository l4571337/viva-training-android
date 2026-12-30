package de.viva.training.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.viva.training.data.ResultJson
import de.viva.training.data.TrainingRepository
import de.viva.training.data.dto.ResultFileDto
import de.viva.training.util.ClipboardWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ExportUiState(
    val loading: Boolean = true,
    val saving: Boolean = false,
    val result: ResultFileDto? = null,
    val json: String? = null,
    val error: String? = null,
    val message: String? = null
) {
    val fileName: String get() = result?.let { "viva-result-${it.date}.json" } ?: "viva-result.json"
}

class ExportViewModel(
    private val sessionId: String,
    private val repository: TrainingRepository
) : ViewModel() {
    private val _ui = MutableStateFlow(ExportUiState())
    val ui: StateFlow<ExportUiState> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                val result = repository.buildResult(sessionId)
                val json = withContext(Dispatchers.Default) { ResultJson.encode(result) }
                _ui.update { it.copy(loading = false, result = result, json = json) }
            } catch (error: Exception) {
                _ui.update {
                    it.copy(loading = false, error = error.message ?: "Das Ergebnis konnte nicht erstellt werden.")
                }
            }
        }
    }

    /**
     * Validierung und tatsächliches Clipboard-Schreiben laufen in derselben Repository-Kritischen-Sektion.
     * viewModelScope startet auf Main; der synchrone Writer wird daher vor dem Loslassen des Mutex auf Main aufgerufen.
     */
    fun copyToClipboard(writer: ClipboardWriter) {
        val expected = _ui.value.json
        if (expected == null) {
            _ui.update { it.copy(error = "Es ist kein Ergebnis zum Kopieren vorhanden.") }
            return
        }
        if (_ui.value.saving) return
        val fileName = _ui.value.fileName
        _ui.update { it.copy(saving = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                repository.writeResultIfCurrent(sessionId, expected) { currentJson ->
                    if (!writer.writeText(currentJson, fileName)) {
                        throw IllegalStateException(
                            "Die Zwischenablage konnte nicht beschrieben werden. " +
                                "Bringe VIVA Training in den Vordergrund und versuche es erneut."
                        )
                    }
                    currentJson
                }
                _ui.update {
                    it.copy(
                        message = "JSON „$fileName“ wurde in die Zwischenablage kopiert und überprüft. " +
                            "Füge den Text manuell im Chat mit „viva-training“ ein; " +
                            "es fand keine automatische Synchronisation statt."
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _ui.update {
                    it.copy(
                        error = error.message
                            ?: "Das JSON konnte nicht in die Zwischenablage kopiert werden."
                    )
                }
            } finally {
                _ui.update { it.copy(saving = false) }
            }
        }
    }

    fun dismissError() = _ui.update { it.copy(error = null) }
    fun dismissMessage() = _ui.update { it.copy(message = null) }

    companion object {
        fun factory(
            repository: TrainingRepository,
            sessionId: String
        ): ViewModelProvider.Factory {
            return viewModelFactory {
                initializer {
                    ExportViewModel(sessionId, repository)
                }
            }
        }
    }
}
