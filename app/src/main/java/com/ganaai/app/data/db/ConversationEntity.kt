package com.ganaai.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local chat conversation stored in Room (SQLite).
 *
 * [ownerUid] scopes the row to the Firebase account that created it, so a second account
 * signing in on the same phone never reads the first account's history.
 * [cloudId] is a device-independent UUID used as the Firestore document id; the local
 * autoincrement [id] is never reused as a document id because two devices both start at 1.
 */
@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "''")
    val ownerUid: String = "",
    @ColumnInfo(defaultValue = "''")
    val cloudId: String = "",
)
