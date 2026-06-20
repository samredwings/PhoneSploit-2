package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.AppDatabase
import com.example.data.TaskRepository
import com.example.ui.TaskViewModel
import com.example.ui.TaskViewModelFactory
import com.example.ui.screens.AddTaskSheet
import com.example.ui.screens.AiCoachScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                // Initialize database and repository layers cleanly inside Composable scope
                val database = recuerdeDatabase()
                val repository = remember { TaskRepository(database.taskDao()) }
                
                // Fetch constructor-injected TaskViewModel
                val viewModel: TaskViewModel = viewModel(
                    factory = TaskViewModelFactory(repository)
                )

                val currentSelectedTab by viewModel.currentTab.collectAsState()
                var showAddTaskDialog by remember { mutableStateOf(false) }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = {
                        NavigationBar(
                            modifier = Modifier.testTag("bottom_nav_bar")
                        ) {
                            NavigationBarItem(
                                selected = currentSelectedTab == 0,
                                onClick = { viewModel.selectTab(0) },
                                icon = { Icon(Icons.Default.Home, contentDescription = "Tasks List") },
                                label = { Text("Planner") },
                                modifier = Modifier.testTag("tab_planner")
                            )

                            NavigationBarItem(
                                selected = currentSelectedTab == 1,
                                onClick = { viewModel.selectTab(1) },
                                icon = { Icon(Icons.Default.Face, contentDescription = "AI Assistant Coach") },
                                label = { Text("AI Coach") },
                                modifier = Modifier.testTag("tab_coach")
                            )
                        }
                    }
                ) { innerPadding ->
                    // Switch screen layout based on active tab state
                    if (currentSelectedTab == 0) {
                        DashboardScreen(
                            viewModel = viewModel,
                            onAddTaskClick = { showAddTaskDialog = true },
                            modifier = Modifier.padding(innerPadding)
                        )
                    } else {
                        AiCoachScreen(
                            viewModel = viewModel,
                            modifier = Modifier.padding(innerPadding)
                        )
                    }

                    // Display 'Add Task' Dialog if activated
                    if (showAddTaskDialog) {
                        AddTaskSheet(
                            onDismiss = { showAddTaskDialog = false },
                            onAddTask = { title, desc, dueDate, priority, category, autoAi ->
                                viewModel.addTask(
                                    title = title,
                                    description = desc,
                                    dueDate = dueDate,
                                    priority = priority,
                                    category = category,
                                    autoAiBreakdown = autoAi
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun recuerdeDatabase(): AppDatabase {
        val context = androidx.compose.ui.platform.LocalContext.current
        return remember { AppDatabase.getDatabase(context) }
    }
}
