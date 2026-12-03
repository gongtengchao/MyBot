package com.example.mybot.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 一轮对话：role 是 "user" 或 "assistant" */
data class ChatTurn(val role: String, val content: String)

class ApiClient(private val config: Settings) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    /** 一次性：发整段历史，返回完整回复 */
    suspend fun chat(history: List<ChatTurn>): String = withContext(Dispatchers.IO) {
        val base = config.baseUrl.trim().trimEnd('/')
        val url = "$base/chat/completions"

        val messagesJson = JSONArray()
        for (turn in history) {
            messagesJson.put(JSONObject().apply {
                put("role", turn.role)
                put("content", turn.content)
            })
        }

        val payload = JSONObject().apply {
            put("model", config.model)
            put("messages", messagesJson)
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${config.apiKey}")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw Exception("HTTP ${response.code}: ${body.take(300)}")
            }
            JSONObject(body)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
        }
    }

    /** 流式：边生成边吐出增量文本 */
    fun chatStream(history: List<ChatTurn>): Flow<String> = flow {
        val base = config.baseUrl.trim().trimEnd('/')
        val url = "$base/chat/completions"

        val messagesJson = JSONArray()
        for (turn in history) {
            messagesJson.put(JSONObject().apply {
                put("role", turn.role)
                put("content", turn.content)
            })
        }

        val payload = JSONObject().apply {
            put("model", config.model)
            put("messages", messagesJson)
            put("stream", true)
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${config.apiKey}")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw Exception("HTTP ${response.code}: ${response.body?.string()?.take(300)}")
            }
            val source = response.body!!.source()
            while (true) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                val delta = try {
                    val obj = JSONObject(data)
                        .optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("delta")?.opt("content")
                    if (obj is String) obj else ""
                } catch (_: Exception) { "" }
                if (delta.isNotEmpty()) emit(delta)
            }
        }
    }.flowOn(Dispatchers.IO)
}
