package de.viva.training.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.viva.training.data.dto.SessionStatus
import de.viva.training.ui.components.GermanErrorDialog
import de.viva.training.util.AndroidClipboardGateway
import de.viva.training.util.BerlinTime
import de.viva.training.viewmodel.HomeViewModel
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenTraining: (String) -> Unit,
    onOpenExport: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.ui.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val clipboard = remember { AndroidClipboardGateway(context) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }
    var clipboardError by rememberSaveable { mutableStateOf<String?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshDate() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            viewModel.refreshDate()
        }
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }

    fun openImport() {
        clipboardError = null
        viewModel.dismissErrors()
        viewModel.dismissMessage()
        showImportDialog = true
    }

    fun readClipboard(): String? {
        return try {
            val text = clipboard.readText()
            if (text.isNullOrBlank()) {
                clipboardError = "Die Zwischenablage enthält keinen Text. Kopiere zuerst den vollständigen JSON-Plan."
                null
            } else {
                clipboardError = null
                viewModel.updateImportDraft(text)
                text
            }
        } catch (_: Exception) {
            clipboardError = "Die Zwischenablage konnte nicht gelesen werden. Bitte füge den JSON-Text manuell ein."
            null
        }
    }

    fun importClipboard() {
        val text = readClipboard() ?: return
        showImportDialog = false
        viewModel.importJson(text)
    }

    fun importManualText() {
        if (state.importDraft.isBlank()) {
            clipboardError = "Füge zuerst den vollständigen JSON-Plan in das Textfeld ein."
            return
        }
        showImportDialog = false
        viewModel.importJson(state.importDraft)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("VIVA Training") },
                actions = {
                    IconButton(
                        onClick = ::openImport,
                        enabled = !state.importing
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "Trainingsplan als JSON-Text importieren")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (state.loading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (state.importing) {
                        item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Heutiges Training", style = MaterialTheme.typography.labelLarge)
                            Text(
                                BerlinTime.formatGerman(state.today),
                                style = MaterialTheme.typography.headlineMedium
                            )
                            Text("Zeitzone: Europe/Berlin", style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    val plan = state.plan
                    if (plan == null) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Text(
                                        "Heute kein Training geplant",
                                        style = MaterialTheme.typography.headlineSmall
                                    )
                                    Text(
                                        "Kopiere den JSON-Plan vom Skill „viva-training“ und füge ihn über die Zwischenablage oder als Text ein. " +
                                            "Es werden ausschließlich Sitzungen mit dem heutigen Datum angezeigt.",
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Button(onClick = ::openImport, modifier = Modifier.height(56.dp)) {
                                        Text("Trainingsplan als Text importieren")
                                    }
                                }
                            }
                        }
                    } else {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Text(
                                        plan.plan.title ?: "Training",
                                        style = MaterialTheme.typography.headlineSmall
                                    )
                                    val details = listOfNotNull(
                                        plan.plan.location?.takeIf { it.isNotBlank() },
                                        plan.plan.unit?.takeIf { it.isNotBlank() },
                                        plan.plan.programWeek?.let { "Programmwoche $it" }
                                    )
                                    if (details.isNotEmpty()) {
                                        Text(details.joinToString(" · "), style = MaterialTheme.typography.bodyLarge)
                                    }
                                    Text(
                                        "${plan.exercises.size} Übungen · sessionId: ${plan.plan.sessionId}",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (!plan.plan.note.isNullOrBlank()) {
                                        Text(plan.plan.note, style = MaterialTheme.typography.bodyLarge)
                                    }
                                    val session = state.session
                                    Text(
                                        when (session?.status) {
                                            null, SessionStatus.NOT_STARTED -> "Status: Noch nicht gestartet"
                                            SessionStatus.IN_PROGRESS -> "Status: Training läuft oder ist unterbrochen"
                                            SessionStatus.COMPLETED -> "Status: Abgeschlossen"
                                            SessionStatus.FAILED -> "Status: Ausgefallen"
                                            else -> "Status: ${session.status}"
                                        },
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    if (session?.startedAt != null) {
                                        Text("Gestartet: ${session.startedAt}", style = MaterialTheme.typography.bodyMedium)
                                    }

                                    if (SessionStatus.isFinal(session?.status)) {
                                        Button(
                                            onClick = { onOpenExport(plan.plan.sessionId) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(56.dp)
                                        ) {
                                            Text("Zusammenfassung & Export")
                                        }
                                        OutlinedButton(
                                            onClick = { onOpenTraining(plan.plan.sessionId) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(52.dp)
                                        ) {
                                            Text("Trainingsdetails ansehen")
                                        }
                                    } else {
                                        Button(
                                            onClick = { onOpenTraining(plan.plan.sessionId) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(56.dp)
                                        ) {
                                            Text(
                                                if (session?.status == SessionStatus.IN_PROGRESS) {
                                                    "Training fortsetzen"
                                                } else {
                                                    "Training öffnen"
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            OutlinedButton(
                                onClick = ::openImport,
                                enabled = !state.importing,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                            ) {
                                Text("Anderen oder aktualisierten Plan als Text importieren")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!state.importing) showImportDialog = false
            },
            title = { Text("JSON-Plan importieren") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Kopiere den vollständigen Plan aus „viva-training“. Du kannst ihn direkt aus der Zwischenablage importieren oder hier als Text einfügen.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = state.importDraft,
                        onValueChange = {
                            viewModel.updateImportDraft(it)
                            clipboardError = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp),
                        label = { Text("JSON-Text") },
                        placeholder = { Text("JSON hier einfügen …") },
                        minLines = 8,
                        maxLines = 12,
                        enabled = !state.importing
                    )
                    clipboardError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                    Button(
                        onClick = ::importClipboard,
                        enabled = !state.importing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Text("Aus Zwischenablage importieren")
                    }
                    if (state.importing) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = ::importManualText,
                    enabled = !state.importing,
                    modifier = Modifier.height(52.dp)
                ) {
                    Text("Text importieren")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showImportDialog = false },
                    enabled = !state.importing,
                    modifier = Modifier.height(52.dp)
                ) {
                    Text("Abbrechen")
                }
            }
        )
    }

    GermanErrorDialog(
        title = "Plan nicht importiert",
        errors = state.errors,
        onDismiss = viewModel::dismissErrors
    )

    state.pendingImport?.let { pending ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPendingImport,
            title = { Text("Vorhandenen Plan ersetzen?") },
            text = {
                Text(
                    "Der Import betrifft bereits gespeicherte Daten:\n\n" +
                        pending.conflicts.joinToString("\n") {
                            "• ${it.title ?: it.sessionId} (${it.date}, sessionId: ${it.sessionId})"
                        } +
                        "\n\nAlle zugehörigen lokalen Sitzungen, Satzeingaben und Ergebnisse werden " +
                        "unwiderruflich gelöscht. Der neue Plan wird nur bei ausdrücklicher Bestätigung ersetzt."
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmReplace, enabled = !state.importing) {
                    Text("Endgültig ersetzen")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissPendingImport) { Text("Abbrechen") }
            }
        )
    }
}
