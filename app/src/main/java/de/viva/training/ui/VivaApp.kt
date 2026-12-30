package de.viva.training.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import de.viva.training.data.TrainingRepository
import de.viva.training.viewmodel.ExportViewModel
import de.viva.training.viewmodel.HomeViewModel
import de.viva.training.viewmodel.TrainingViewModel

@Composable
fun VivaApp(repository: TrainingRepository, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val navController = rememberNavController()
    var notificationsGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> notificationsGranted = granted }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationsGranted = hasNotificationPermission(context)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (!notificationsGranted) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Erlaube Benachrichtigungen, damit der Trainings-Timer auch bei gesperrtem Bildschirm gut sichtbar bleibt. " +
                            "Ton und Vibration werden beim Zeitablauf ausgelöst.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(
                        onClick = { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .height(52.dp)
                    ) {
                        Text("Benachrichtigungen erlauben")
                    }
                }
            }
        }
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.weight(1f)
        ) {
            composable("home") {
                val viewModel: HomeViewModel = viewModel(
                    factory = HomeViewModel.factory(context, repository)
                )
                HomeScreen(
                    viewModel = viewModel,
                    onOpenTraining = { sessionId ->
                        navController.navigate("training/${Uri.encode(sessionId)}")
                    },
                    onOpenExport = { sessionId ->
                        navController.navigate("export/${Uri.encode(sessionId)}")
                    }
                )
            }
            composable(
                route = "training/{sessionId}",
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
            ) { entry ->
                val sessionId = checkNotNull(entry.arguments?.getString("sessionId"))
                val viewModel: TrainingViewModel = viewModel(
                    key = "training-$sessionId",
                    factory = TrainingViewModel.factory(context, repository, sessionId)
                )
                TrainingScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                    onExport = { navController.navigate("export/${Uri.encode(sessionId)}") }
                )
            }
            composable(
                route = "export/{sessionId}",
                arguments = listOf(navArgument("sessionId") { type = NavType.StringType })
            ) { entry ->
                val sessionId = checkNotNull(entry.arguments?.getString("sessionId"))
                val viewModel: ExportViewModel = viewModel(
                    key = "export-$sessionId",
                    factory = ExportViewModel.factory(context, repository, sessionId)
                )
                ExportScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
            }
        }
    }
}

private fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
