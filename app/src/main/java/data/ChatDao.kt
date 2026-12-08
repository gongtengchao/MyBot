package com.example.mybot.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("UPDATE conversations SET title = :title WHERE id = :id")
    suspend fun renameConversation(id: Long, title: String)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: Long)

    @Query("SELECT * FROM conversations ORDER BY createdAt ASC")
    fun conversations(): Flow<List<Conversation>>

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun clearMessages(conversationId: Long)

    @Insert
    suspend fun insertConversation(conversation: Conversation): Long

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun messagesOf(conversationId: Long): Flow<List<Message>>

    @Insert
    suspend fun insertMessage(message: Message): Long

    // 把某条消息的图片清掉（文字保留）
    @Query("UPDATE messages SET imagePath = NULL WHERE id = :id")
    suspend fun clearImagePath(id: Long)
}
