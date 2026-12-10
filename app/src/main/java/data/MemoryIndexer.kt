package com.example.mybot.data

import kotlinx.coroutines.delay

object MemoryIndexer {

    private const val BATCH = 16        // 每次请求最多 16 条
    private const val MAX_CHARS = 300   // 单条超过这个长度就截断

    /** 把还没索引的消息全部向量化，返回新增条数 */
    suspend fun index(
        apiKey: String,
        dao: ChatDao,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Int {
        val all = dao.allMessages().filter { it.content.isNotBlank() }
        val doneIds = dao.allVectors().map { it.messageId }.toHashSet()
        val todo = all.filter { it.id !in doneIds }
        if (todo.isEmpty()) return 0

        var finished = 0
        var inserted = 0
        for (chunk in todo.chunked(BATCH)) {
            val texts = chunk.map { it.content.take(MAX_CHARS) }
            val vecs = EmbeddingClient.embed(apiKey, texts)
            if (vecs.size == chunk.size) {
                chunk.indices.forEach { i ->
                    dao.upsertVector(
                        MessageVector(
                            messageId = chunk[i].id,
                            conversationId = chunk[i].conversationId,
                            vector = EmbeddingClient.toBytes(vecs[i])
                        )
                    )
                    inserted++
                }
            }
            finished += chunk.size
            onProgress(finished, todo.size)
            delay(150)   // 轻限速，别把接口打急
        }
        return inserted
    }
}
