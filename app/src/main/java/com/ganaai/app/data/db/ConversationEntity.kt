package com.ganaai.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local chat conversation stored in Room (SQLite).
 */
@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)
