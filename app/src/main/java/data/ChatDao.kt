package com.example.mybot.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    // ---------- 会话 ----------
    @Query("UPDATE conversations SET title = :title WHERE id = :id")
    suspend fun renameConversation(id: Long, title: String)

    @Query("UPDATE conversations SET thinking = :on WHERE id = :id")
    suspend fun setThinking(id: Long, on: Boolean)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: Long)

    @Query("SELECT * FROM conversations ORDER BY createdAt ASC")
    fun conversations(): Flow<List<Conversation>>

    @Insert
    suspend fun insertConversation(conversation: Conversation): Long

    // ---------- 消息 ----------
    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun clearMessages(conversationId: Long)

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun messagesOf(conversationId: Long): Flow<List<Message>>

    @Insert
    suspend fun insertMessage(message: Message): Long

    @Query("UPDATE messages SET imagePath = NULL WHERE id = :id")
    suspend fun clearImagePath(id: Long)

    // 取 id 大于 afterId 的消息，用于增量压缩
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND id > :afterId ORDER BY id ASC LIMIT :limit")
    suspend fun messagesAfter(conversationId: Long, afterId: Long, limit: Int): List<Message>

    @Query("SELECT COUNT(*) FROM messages WHERE conversationId = :conversationId AND id > :afterId")
    suspend fun countMessagesAfter(conversationId: Long, afterId: Long): Int

    @Query("SELECT MAX(id) FROM messages WHERE conversationId = :conversationId")
    suspend fun lastMessageId(conversationId: Long): Long?

    // ---------- 长期事实 ----------
    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC")
    fun facts(): Flow<List<MemoryFact>>

    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC")
    suspend fun allFacts(): List<MemoryFact>

    @Query("SELECT * FROM memory_facts WHERE conversationId = :conversationId ORDER BY createdAt DESC")
    suspend fun factsOf(conversationId: Long): List<MemoryFact>

    @Query("DELETE FROM memory_facts WHERE conversationId = :conversationId")
    suspend fun clearFactsOf(conversationId: Long)

    @Insert
    suspend fun insertFact(fact: MemoryFact): Long

    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun deleteFact(id: Long)

    @Query("DELETE FROM memory_facts")
    suspend fun clearFacts()

    // ---------- 会话摘要 ----------
    @Query("SELECT * FROM chat_summaries WHERE conversationId = :conversationId")
    suspend fun summaryOf(conversationId: Long): ChatSummary?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSummary(summary: ChatSummary)

    @Query("DELETE FROM chat_summaries WHERE conversationId = :conversationId")
    suspend fun deleteSummary(conversationId: Long)
    // ---------- 消息向量 ----------
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVector(v: MessageVector)

    @Query("SELECT * FROM message_vectors WHERE conversationId = :conversationId")
    suspend fun vectorsOf(conversationId: Long): List<MessageVector>

    @Query("SELECT * FROM message_vectors")
    suspend fun allVectors(): List<MessageVector>

    @Query("SELECT COUNT(*) FROM message_vectors")
    suspend fun vectorCount(): Int

    @Query("DELETE FROM message_vectors WHERE conversationId = :conversationId")
    suspend fun clearVectors(conversationId: Long)
    @Query("SELECT * FROM messages ORDER BY id ASC")
    suspend fun allMessages(): List<Message>
}
