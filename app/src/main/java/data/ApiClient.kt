package com.example.mybot.data

import kotlinx.coroutines.Dispatchers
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

    /** 发整段历史，返回模型回复的纯文本 */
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
}
