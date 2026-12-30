package de.viva.training.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import de.viva.training.data.ResultJson
import de.viva.training.data.TrainingRepository
import de.viva.training.data.dto.ResultFileDto
import de.viva.training.data.file.ResultFileWriter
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
    private val repository: TrainingRepository,
    private val fileWriter: ResultFileWriter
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

    fun writeTo(uri: Uri) {
        val json = _ui.value.json ?: return
        if (_ui.value.saving) return
        _ui.update { it.copy(saving = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val name = withContext(Dispatchers.IO) {
                    repository.writeResultIfCurrent(sessionId, json) { currentJson ->
                        fileWriter.write(uri, currentJson)
                    }
                }
                _ui.update {
                    it.copy(
                        saving = false,
                        message = "Datei „$name“ wurde gespeichert. Es fand keine automatische Synchronisation statt."
                    )
                }
            } catch (error: Exception) {
                _ui.update {
                    it.copy(saving = false, error = error.message ?: "Die Datei konnte nicht gespeichert werden.")
                }
            }
        }
    }

    fun dismissError() = _ui.update { it.copy(error = null) }
    fun dismissMessage() = _ui.update { it.copy(message = null) }

    companion object {
        fun factory(
            context: Context,
            repository: TrainingRepository,
            sessionId: String
        ): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return viewModelFactory {
                initializer {
                    ExportViewModel(sessionId, repository, ResultFileWriter(appContext.contentResolver))
                }
            }
        }
    }
}
