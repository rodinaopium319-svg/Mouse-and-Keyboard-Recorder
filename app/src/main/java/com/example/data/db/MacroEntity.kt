package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "macro_recordings")
data class MacroEntity(
    @PrimaryKey val id: String,
    val name: String,
    val locationPath: String,
    val commandsJson: String,
    val settingsJson: String,
    val commandCount: Int,
    val totalDurationMs: Long,
    val createdAt: Long,
    val updatedAt: Long
)
