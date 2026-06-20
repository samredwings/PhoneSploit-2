package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.api.GeminiService
import com.example.data.Task
import com.example.data.TaskRepository
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class ChatMessage(
    val sender: String, // "User" or "AI"
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

sealed interface AiOperationState {
    object Idle : AiOperationState
    data class Loading(val message: String) : AiOperationState
    data class Success(val response: String) : AiOperationState
    data class Error(val error: String) : AiOperationState
}

class TaskViewModel(private val repository: TaskRepository) : ViewModel() {

    // --- Screen State Navigation ---
    private val _currentTab = MutableStateFlow(0) // 0 = Dashboard/List, 1 = AI Coach
    val currentTab = _currentTab.asStateFlow()

    fun selectTab(tab: Int) {
        _currentTab.value = tab
    }

    // --- UI Filters ---
    private val _categoryFilter = MutableStateFlow("All")
    val categoryFilter = _categoryFilter.asStateFlow()

    private val _priorityFilter = MutableStateFlow<String?>(null)
    val priorityFilter = _priorityFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    fun selectCategory(category: String) {
        _categoryFilter.value = category
    }

    fun selectPriority(priority: String?) {
        _priorityFilter.value = priority
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    // --- State Stream of Tasks ---
    val tasksState: StateFlow<List<Task>> = repository.allTasks
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Filtered state derived from tasks, search and filters
    val filteredTasksState: StateFlow<List<Task>> = combine(
        tasksState, _categoryFilter, _priorityFilter, _searchQuery
    ) { tasks, cat, pri, query ->
        tasks.filter { task ->
            val matchCategory = cat == "All" || task.category.equals(cat, ignoreCase = true)
            val matchPriority = pri == null || task.priority.equals(pri, ignoreCase = true)
            val matchQuery = query.isEmpty() || 
                    task.title.contains(query, ignoreCase = true) || 
                    task.description.contains(query, ignoreCase = true)
            matchCategory && matchPriority && matchQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- AI Status ---
    private val _aiState = MutableStateFlow<AiOperationState>(AiOperationState.Idle)
    val aiState = _aiState.asStateFlow()

    fun clearAiState() {
        _aiState.value = AiOperationState.Idle
    }

    // --- Daily Recommendation Focus AI ---
    private val _dailyInsight = MutableStateFlow("Ready to achieve your goals? Set top items to high priority.")
    val dailyInsight = _dailyInsight.asStateFlow()

    private val _isGeneratingInsight = MutableStateFlow(false)
    val isGeneratingInsight = _isGeneratingInsight.asStateFlow()

    fun loadDailyInsight() {
        viewModelScope.launch {
            _isGeneratingInsight.value = true
            val activeList = tasksState.value.filter { !it.isCompleted }
            val prompt = if (activeList.isEmpty()) {
                "Write a short, encouraging one-sentence (maximum 80 characters) tip for a day with no pending tasks, starting with 'Aura Tip:'."
            } else {
                val listDetails = activeList.take(5).joinToString(", ") { "${it.title} (${it.priority} priority)" }
                "Write a short, direct, one-sentence (maximum 100 characters) advice for these current scheduled tasks: $listDetails. Start with 'Aura Coach:' and provide maximum motivation with action tips."
            }

            val response = GeminiService.generateContent(prompt)
            _dailyInsight.value = response
            _isGeneratingInsight.value = false
        }
    }

    // --- AI Smart Breakdown ---
    fun requestAiBreakdown(task: Task) {
        viewModelScope.launch {
            _aiState.value = AiOperationState.Loading("Breaking down \"${task.title}\" with AI...")
            val prompt = """
                You are an expert productivity coach. Break down the task titled "${task.title}" with details: "${task.description}" into exactly 3 to 4 sequential, actionable subtasks or steps.
                Reply with strictly ONLY the subtask titles, one per line. 
                Do not write numbers, checkmarks, dashes, bullets, tags, introductory text or introductory conversational lines. Just the raw tasks description, one line per step.
            """.trimIndent()

            val response = GeminiService.generateContent(prompt).trim()
            if (response.startsWith("Connection Error") || response.startsWith("Unable to connect")) {
                _aiState.value = AiOperationState.Error(response)
            } else {
                val lines = response.split("\n")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("Note:") && !it.startsWith("Step") }
                    .map { "[ ] $it" } // Format as uncompleted checklist

                if (lines.isNotEmpty()) {
                    val updatedSteps = lines.joinToString("\n")
                    val updatedTask = task.copy(aiStepsJson = updatedSteps)
                    repository.update(updatedTask)
                    _aiState.value = AiOperationState.Success("Task items created successfully.")
                } else {
                    _aiState.value = AiOperationState.Error("AI returned an empty breakdown. Please refine your task description.")
                }
            }
        }
    }

    // Toggle checklist index in task steps string
    fun toggleSubtaskStep(task: Task, stepIndex: Int) {
        viewModelScope.launch {
            val stepsList = task.aiStepsJson?.split("\n")?.toMutableList() ?: return@launch
            if (stepIndex in stepsList.indices) {
                val oldStep = stepsList[stepIndex]
                stepsList[stepIndex] = if (oldStep.startsWith("[ ] ")) {
                    oldStep.replace("[ ] ", "[x] ")
                } else if (oldStep.startsWith("[x] ")) {
                    oldStep.replace("[x] ", "[ ] ")
                } else {
                    "[x] $oldStep"
                }

                val updatedSteps = stepsList.joinToString("\n")
                repository.update(task.copy(aiStepsJson = updatedSteps))
            }
        }
    }

    // --- Tasks Database Mutation ---
    fun addTask(
        title: String,
        description: String,
        dueDate: Long,
        priority: String,
        category: String,
        autoAiBreakdown: Boolean
    ) {
        viewModelScope.launch {
            val newTask = Task(
                title = title,
                description = description,
                dueDate = dueDate,
                priority = priority,
                category = category,
                isCompleted = false,
                aiStepsJson = null
            )
            val generatedId = repository.insert(newTask)
            
            if (autoAiBreakdown) {
                val savedTask = newTask.copy(id = generatedId.toInt())
                requestAiBreakdown(savedTask)
            }
        }
    }

    fun toggleTaskCompletion(task: Task) {
        viewModelScope.launch {
            val updatedTask = task.copy(isCompleted = !task.isCompleted)
            repository.update(updatedTask)
        }
    }

    fun deleteTask(task: Task) {
        viewModelScope.launch {
            repository.delete(task)
        }
    }

    fun clearCompletedTasks() {
        viewModelScope.launch {
            repository.deleteCompleted()
        }
    }

    // --- AI Labs Coach Chat ---
    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(
        listOf(
            ChatMessage("AI", "Hello! I am your Aura Coach. Ask me how to approach your work, schedule items, or optimize your daily productivity!")
        )
    )
    val chatMessages = _chatMessages.asStateFlow()

    fun sendAiQuoteMessage(message: String) {
        if (message.trim().isEmpty()) return
        
        val userMsg = ChatMessage("User", message)
        _chatMessages.update { it + userMsg }

        _aiState.value = AiOperationState.Loading("Aura Coach is thinking...")

        viewModelScope.launch {
            val activeTasks = tasksState.value.filter { !it.isCompleted }
            val tasksContext = if (activeTasks.isEmpty()) {
                "No active tasks."
            } else {
                activeTasks.joinToString("\n") { "- ${it.title} (${it.priority} priority, category: ${it.category})" }
            }

            val systemContextPrompt = """
                You are a smart, warm, and hyper-practical Android productivity coach.
                The user has sent this query: "$message"
                
                Here is their active pending task list in the database:
                $tasksContext
                
                Help them brainstorm schedule adjustments, overcome resistance, split tasks, or prioritize items.
                Give 2-3 brief paragraphs maximum. Avoid listing ALL tasks back to them; refer to high priority items naturally.
            """.trimIndent()

            val aiResult = GeminiService.generateContent(systemContextPrompt).trim()
            _chatMessages.update { it + ChatMessage("AI", aiResult) }
            
            if (aiResult.startsWith("Connection Error") || aiResult.startsWith("Unable to connect")) {
                _aiState.value = AiOperationState.Idle
            } else {
                _aiState.value = AiOperationState.Success("Coach replied.")
            }
        }
    }
}

class TaskViewModelFactory(private val repository: TaskRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(TaskViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return TaskViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
