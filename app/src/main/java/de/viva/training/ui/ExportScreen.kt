package de.viva.training.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.viva.training.data.dto.ResultSetDto
import de.viva.training.ui.components.GermanErrorDialog
import de.viva.training.ui.components.formatDuration
import de.viva.training.ui.components.formatKg
import de.viva.training.viewmodel.ExportViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(
    viewModel: ExportViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.ui.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.writeTo(uri)
    }
    val result = state.result

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Ergebnis exportieren") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück zum Training")
                    }
                }
            )
        },
        bottomBar = {
            if (result != null && state.json != null) {
                BottomAppBar {
                    Button(
                        onClick = { createDocument.launch(state.fileName) },
                        enabled = !state.saving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                            .height(56.dp)
                    ) {
                        Text(if (state.saving) "Wird gespeichert …" else "JSON-Datei speichern …")
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        if (state.loading) {
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }
        } else if (result == null) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp)) {
                Text(
                    state.error ?: "Es ist kein abschließbares Ergebnis vorhanden.",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Text(
                        "Zusammenfassung vor dem Export",
                        style = MaterialTheme.typography.headlineMedium
                    )
                }
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Status: ${result.status}", style = MaterialTheme.typography.titleLarge)
                            Text("Datum: ${result.date}")
                            Text("sessionId: ${result.sessionId}")
                            Text("Ort: ${result.location ?: "—"}")
                            Text("Einheit: ${result.unit ?: "—"}")
                            Text("Programmwoche: ${result.programWeek ?: "—"}")
                            Text("Start: ${result.startedAt ?: "—"}")
                            Text("Ende: ${result.endedAt ?: "—"}")
                            Text("Dauer: ${formatDuration(result.durationSeconds)}")
                            Text("RPE: ${result.rpe ?: "keine Angabe"}")
                            Text("Sitzungsnotiz: ${result.note?.ifBlank { "—" } ?: "—"}")
                            Text("Dateiname: ${state.fileName}", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                items(result.exercises, key = { it.exerciseIndex }) { exercise ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Übung ${exercise.exerciseIndex + 1}: ${exercise.name}",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text("Status: ${exercise.status}")
                            if (!exercise.target.isNullOrBlank()) Text("Ziel: ${exercise.target}")
                            Text("Technik: ${exercise.technique.ifBlank { "keine Angabe" }}")
                            Text("Schmerz: ${exercise.painScore ?: "keine Angabe"}")
                            Text("Notiz: ${exercise.note?.ifBlank { "—" } ?: "—"}")
                            exercise.sets.forEach { set ->
                                Text(setSummary(set), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Die JSON-Datei wird nur an dem von dir gewählten Ort gespeichert. " +
                                "Lade sie anschließend manuell im Chat mit „viva-training“ hoch. " +
                                "Es gibt keine automatische Synchronisation und keine Cloud-Anbindung.",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            }
        }
    }

    GermanErrorDialog(
        title = "Export nicht möglich",
        errors = listOfNotNull(state.error),
        onDismiss = viewModel::dismissError
    )
}

private fun setSummary(set: ResultSetDto): String {
    val values = listOfNotNull(
        set.weightKg?.let { "${formatKg(it)} kg" },
        set.reps?.let { "$it Wiederholungen" },
        set.workSeconds?.let { "$it Sekunden" },
        set.rir?.let { "RIR $it" }
    )
    return "Satz ${set.setIndex + 1}: ${if (set.completed) "abgeschlossen" else "nicht ausgeführt"}" +
        if (values.isEmpty()) "" else " · ${values.joinToString(" · ")}"
}
