package com.example

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.database.DatabaseProvider
import com.example.repository.NoodleRepository
import com.example.ui.screens.*
import com.example.ui.theme.NoodleTheme
import com.example.viewmodel.NoodleViewModel
import com.example.viewmodel.NoodleViewModelFactory
import com.example.viewmodel.ThemeMode
import com.example.utils.NotificationHelper

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Initialize Database, Repository, and ViewModel using simple Constructor Injection
        val database = DatabaseProvider.getDatabase(this)
        val repository = NoodleRepository(
            database.folderDao(),
            database.noteDao(),
            database.taskDao()
        )
        val factory = NoodleViewModelFactory(application, repository)
        val viewModel: NoodleViewModel by viewModels { factory }

        // Initialize local notification system
        NotificationHelper.createNotificationChannel(this)

        // Request POST_NOTIFICATIONS permission dynamically on Android 13+ (API 33+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                101
            )
        }

        setContent {
            val themeMode by viewModel.themeMode.collectAsState()
            val darkTheme = when (themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            NoodleTheme(darkTheme = darkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize()
                ) {
                    val navController = rememberNavController()
                    
                    NavHost(
                        navController = navController,
                        startDestination = "dashboard"
                    ) {
                        composable("dashboard") {
                            DashboardScreen(
                                viewModel = viewModel,
                                onNavigateToEditor = { noteId ->
                                    viewModel.startEditingNote(noteId)
                                    navController.navigate("editor")
                                },
                                onNavigateToTasks = { navController.navigate("tasks") },
                                onNavigateToFolders = { navController.navigate("folders") },
                                onNavigateToSettings = { navController.navigate("settings") }
                            )
                        }
                        
                        composable("editor") {
                            EditorScreen(
                                viewModel = viewModel,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }
                        
                        composable("tasks") {
                            TaskManagerScreen(
                                viewModel = viewModel,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }
                        
                        composable("folders") {
                            FoldersScreen(
                                viewModel = viewModel,
                                onNavigateBack = { navController.popBackStack() },
                                onNavigateToEditor = { noteId ->
                                    viewModel.startEditingNote(noteId)
                                    navController.navigate("editor")
                                }
                            )
                        }
                        
                        composable("settings") {
                            SettingsScreen(
                                viewModel = viewModel,
                                onNavigateBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
