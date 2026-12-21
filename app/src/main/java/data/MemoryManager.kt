package com.example.mybot.data

object MemoryManager {

    private const val COMPACT_EVERY = 16
    private const val BATCH_LIMIT = 40
    private const val MAX_FACTS = 15
    private const val TOP_K = 3
    private const val MIN_SCORE = 0.5f

    /** 拼 system prompt：人设 + 前情摘要 + 这个对话的长期事实 */
    suspend fun buildSystemPrompt(persona: String, dao: ChatDao, conversationId: Long): String {
        val sb = StringBuilder(persona)
        val summary = dao.summaryOf(conversationId)?.content
        if (!summary.isNullOrBlank()) {
            sb.append("\n\n【前情摘要】\n").append(summary)
        }
        val facts = dao.factsOf(conversationId)
        if (facts.isNotEmpty()) {
            sb.append("\n\n【关于用户的长期记忆】\n")
            facts.take(MAX_FACTS).forEach { sb.append("- ").append(it.content).append('\n') }
        }
        return sb.toString()
    }

    /** 需要时压缩一次，返回新增的事实条数 */
    suspend fun maybeCompact(settings: Settings, dao: ChatDao, conversationId: Long): Int {
        val covered = dao.summaryOf(conversationId)?.coveredUntilId ?: 0L
        if (dao.countMessagesAfter(conversationId, covered) < COMPACT_EVERY) return 0

        val batch = dao.messagesAfter(conversationId, covered, BATCH_LIMIT)
        if (batch.isEmpty()) return 0

        val transcript = batch.joinToString("\n") { m ->
            (if (m.role == "user") "用户：" else "小鲸鱼：") + m.content
        }
        val instruction = "你在帮 AI 助手整理这段对话的记忆。根据下面的对话，严格按这个格式输出两段：\n" +
                "【摘要】用 3~5 句中文概括发生了什么、用户在做什么、情绪状态，不要复述寒暄。\n" +
                "【事实】只写值得长期记住的用户信息（身份、偏好、习惯、在做的项目），每行一条以 - 开头；没有就写「无」。"

        val raw = StringBuilder()
        ApiClient(settings).chatStream(
            listOf(ChatTurn("system", instruction), ChatTurn("user", transcript))
        ).collect { raw.append(it) }

        val text = raw.toString()
        val summary = (cut(text, "【摘要】", "【事实】") ?: "").ifBlank { text.take(300) }
        val factsPart = cut(text, "【事实】", null)

        dao.upsertSummary(
            ChatSummary(
                conversationId = conversationId,
                content = summary,
                coveredUntilId = batch.last().id,
                updatedAt = System.currentTimeMillis()
            )
        )

        val existing = dao.factsOf(conversationId).map { it.content }.toSet()
        val newFacts = factsPart?.lines()
            ?.map { it.trim().removePrefix("-").trim() }
            ?.filter { it.length in 2..60 && it != "无" && it !in existing }
            ?.take(5)
            ?: emptyList()
        newFacts.forEach { dao.insertFact(MemoryFact(content = it, conversationId = conversationId)) }
        return newFacts.size
    }

    /** 语义检索：找出和这句话最相关的旧消息 */
    suspend fun recall(
        apiKey: String,
        dao: ChatDao,
        conversationId: Long,
        query: String,
        excludeIds: Set<Long> = emptySet()
    ): String {
        if (query.length < 4) return ""
        val vectors = dao.vectorsOf(conversationId).filter { it.messageId !in excludeIds }
        if (vectors.isEmpty()) return ""

        val q = EmbeddingClient.embed(apiKey, listOf(query)).firstOrNull() ?: return ""
        val hits = vectors
            .map { it.messageId to EmbeddingClient.cosine(q, EmbeddingClient.fromBytes(it.vector)) }
            .filter { it.second >= MIN_SCORE }
            .sortedByDescending { it.second }
            .take(TOP_K)
        if (hits.isEmpty()) return ""

        val wanted = hits.map { it.first }.toSet()
        val byId = dao.allMessages().filter { it.id in wanted }.associateBy { it.id }
        val lines = hits.mapNotNull { (mid, _) -> byId[mid] }.map { m ->
            (if (m.role == "user") "用户：" else "小鲸鱼：") + m.content.take(200)
        }
        if (lines.isEmpty()) return ""
        return "【可能相关的旧对话】\n" + lines.joinToString("\n")
    }

    private fun cut(text: String, start: String, end: String?): String? {
        val s = text.indexOf(start)
        if (s < 0) return null
        val from = s + start.length
        val to = if (end == null) text.length else text.indexOf(end).let { if (it < 0) text.length else it }
        return text.substring(from, maxOf(from, to)).trim()
    }
}
