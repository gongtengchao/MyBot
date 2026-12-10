package com.example.mybot.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "message_vectors")
data class MessageVector(
    @PrimaryKey val messageId: Long,
    val conversationId: Long,
    val vector: ByteArray
)
