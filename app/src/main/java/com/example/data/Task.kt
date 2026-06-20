package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tasks")
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val description: String,
    val dueDate: Long,
    val priority: String, // "High", "Medium", "Low"
    val category: String, // "Work", "Personal", "Health", "Shopping", "Finance"
    val isCompleted: Boolean = false,
    val aiStepsJson: String? = null // Stored as a serialized JSON or simple delimiter-separated text of broken-down steps
)
