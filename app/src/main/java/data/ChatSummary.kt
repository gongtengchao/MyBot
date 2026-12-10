package com.example.mybot.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chat_summaries")
data class ChatSummary(
    @PrimaryKey val conversationId: Long,
    val content: String,
    val coveredUntilId: Long,
    val updatedAt: Long
)
