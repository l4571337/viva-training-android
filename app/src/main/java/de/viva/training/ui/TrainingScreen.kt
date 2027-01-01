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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.viva.training.data.dto.SessionStatus
import de.viva.training.data.local.TrainingSetEntity
import de.viva.training.timer.TimerStatus
import de.viva.training.ui.components.ExerciseCard
import de.viva.training.ui.components.FinishSessionDialog
import de.viva.training.ui.components.GermanErrorDialog
import de.viva.training.ui.components.KeepScreenOn
import de.viva.training.ui.components.TimerCard
import de.viva.training.ui.components.TimerPopup
import de.viva.training.ui.components.exerciseTarget
import de.viva.training.ui.components.formatDuration
import de.viva.training.viewmodel.TrainingViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainingScreen(
    viewModel: TrainingViewModel,
    onBack: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.ui.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showFinishDialog by rememberSaveable { mutableStateOf(false) }
    var showFailedDialog by rememberSaveable { mutableStateOf(false) }
    var timerPopupOpen by rememberSaveable { mutableStateOf(false) }
    var automaticTimerKey by rememberSaveable { mutableStateOf<String?>(null) }
    val plan = state.plan
    val session = state.data.session
    val timerKey = "${state.timer.sessionId}:${state.timer.planRevision}:${state.timer.timerId}"

    // Nur eine gestartete, noch nicht abgeschlossene Einheit und nur im Vordergrund wach halten.
    KeepScreenOn(enabled = session?.status == SessionStatus.IN_PROGRESS && !state.isFinal)

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }
    LaunchedEffect(timerKey, state.timer.status) {
        if ((state.timer.status == TimerStatus.RUNNING || state.timer.status == TimerStatus.PAUSED) &&
            automaticTimerKey != timerKey
        ) {
            automaticTimerKey = timerKey
            timerPopupOpen = true
        }
    }
    LaunchedEffect(state.isFinal) {
        if (state.isFinal) {
            showFinishDialog = false
            showFailedDialog = false
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(plan?.plan?.title ?: "Training") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück zur Tagesansicht")
                    }
                },
                actions = {
                    if (state.timer.status != TimerStatus.IDLE && !state.isFinal) {
                        IconButton(onClick = { timerPopupOpen = true }) {
                            Icon(Icons.Default.Timer, contentDescription = "Timer-Pop-up öffnen")
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (plan != null && session != null) {
                BottomAppBar {
                    Button(
                        onClick = { if (state.isFinal) onExport() else showFinishDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                            .height(56.dp)
                    ) {
                        Text(if (state.isFinal) "Zusammenfassung & Export" else "Training abschließen")
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (state.loading) {
                item {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }
                }
            } else if (plan == null) {
                item {
                    Text(
                        "Der Trainingsplan wurde nicht gefunden. Gehe zurück und importiere ihn erneut.",
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(plan.plan.date, style = MaterialTheme.typography.titleLarge)
                            Text(
                                listOfNotNull(
                                    plan.plan.location?.takeIf { it.isNotBlank() },
                                    plan.plan.unit?.takeIf { it.isNotBlank() },
                                    plan.plan.programWeek?.let { "Woche $it" }
                                ).joinToString(" · ").ifBlank { "Keine weiteren Sitzungsdetails" },
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (!plan.plan.note.isNullOrBlank()) Text(plan.plan.note)
                            if (session != null) {
                                Text("Status: ${displayStatus(session.status)}")
                                Text("Start: ${session.startedAt ?: "—"}")
                                if (state.isFinal) {
                                    Text("Ende: ${session.endedAt ?: "—"}")
                                    Text("Dauer: ${formatDuration(session.durationSeconds)}")
                                    Text("RPE: ${session.rpe ?: "keine Angabe"}")
                                }
                            }
                        }
                    }
                }

                if (session == null) {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Text("Training noch nicht gestartet", style = MaterialTheme.typography.headlineSmall)
                                Text(
                                    "Beim Start werden Startzeitpunkt, alle Übungen und alle geplanten Sätze lokal gespeichert.",
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Button(
                                    onClick = viewModel::startSession,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                ) {
                                    Text("Training starten")
                                }
                                OutlinedButton(
                                    onClick = { showFailedDialog = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                ) {
                                    Text("Als ausgefallen markieren")
                                }
                            }
                        }
                    }
                } else {
                    if (!state.isFinal) {
                        item {
                            TimerCard(
                                timer = state.timer,
                                onPause = viewModel::pauseTimer,
                                onResume = viewModel::resumeTimer,
                                onSkip = viewModel::skipTimer,
                                onAddSeconds = viewModel::addTimerSeconds,
                                onTestFeedback = viewModel::testFeedback
                            )
                        }
                    }
                    items(plan.exercises.sortedBy { it.exerciseIndex }, key = { it.exerciseIndex }) { exercise ->
                        val progress = state.data.progress.firstOrNull {
                            it.exerciseIndex == exercise.exerciseIndex
                        }
                        val exerciseSets = (0 until exercise.sets).map { setIndex ->
                            state.data.sets.firstOrNull {
                                it.exerciseIndex == exercise.exerciseIndex && it.setIndex == setIndex
                            } ?: TrainingSetEntity(
                                sessionId = plan.plan.sessionId,
                                exerciseIndex = exercise.exerciseIndex,
                                setIndex = setIndex,
                                completed = null,
                                weightKg = null,
                                reps = null,
                                workSeconds = null,
                                rir = null
                            )
                        }
                        ExerciseCard(
                            exercise = exercise,
                            progress = progress,
                            sets = exerciseSets,
                            current = !state.isFinal && session.currentExerciseIndex == exercise.exerciseIndex,
                            currentSetIndex = session.currentSetIndex,
                            readOnly = state.isFinal,
                            onSelectSet = { setIndex ->
                                viewModel.selectSet(exercise.exerciseIndex, setIndex)
                            },
                            onStartSet = { setIndex ->
                                viewModel.startSet(exercise.exerciseIndex, setIndex)
                            },
                            onSetChange = viewModel::updateSet,
                            onSetCompletion = { setIndex, completed ->
                                viewModel.setSetCompletion(exercise.exerciseIndex, setIndex, completed)
                            },
                            onProgressChange = viewModel::updateProgress
                        )
                    }
                }
            }
        }
    }

    if (timerPopupOpen && state.timer.status != TimerStatus.IDLE && !state.isFinal) {
        TimerPopup(
            timer = state.timer,
            onDismiss = { timerPopupOpen = false },
            onPause = viewModel::pauseTimer,
            onResume = viewModel::resumeTimer,
            onSkip = viewModel::skipTimer,
            onAddSeconds = viewModel::addTimerSeconds,
            onTestFeedback = viewModel::testFeedback
        )
    }

    GermanErrorDialog(
        title = "Aktion nicht vollständig ausgeführt",
        errors = listOfNotNull(state.error),
        onDismiss = viewModel::dismissError
    )

    if (showFinishDialog && plan != null && session != null) {
        FinishSessionDialog(
            currentNote = session.note,
            completedSets = state.data.sets.count { it.completed == true },
            totalSets = plan.exercises.sumOf { it.sets },
            onDismiss = { showFinishDialog = false },
            onFinish = viewModel::finishSession
        )
    }

    if (showFailedDialog) {
        AlertDialog(
            onDismissRequest = { showFailedDialog = false },
            title = { Text("Training als ausgefallen markieren?") },
            text = {
                Text(
                    "Die Sitzung wird mit Status „Ausgefallen“ gespeichert. Start, Ende und Dauer bleiben ohne Trainingsstart leer. " +
                        "Alle Planübungen werden trotzdem exportiert."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.finishSession(SessionStatus.FAILED, null, "")
                    }
                ) {
                    Text("Ausgefallen speichern")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFailedDialog = false }) { Text("Abbrechen") }
            }
        )
    }
}

private fun displayStatus(status: String): String = when (status) {
    SessionStatus.NOT_STARTED -> "Noch nicht gestartet"
    SessionStatus.IN_PROGRESS -> "In Bearbeitung"
    else -> status
}
