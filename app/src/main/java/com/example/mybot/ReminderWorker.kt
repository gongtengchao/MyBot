package com.example.mybot

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.mybot.data.ApiClient
import com.example.mybot.data.ChatDatabase
import com.example.mybot.data.ChatTurn
import com.example.mybot.data.Conversation
import com.example.mybot.data.Message
import com.example.mybot.data.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlin.random.Random

class ReminderWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // 20% 概率这次沉默，像真人一样不会天天准点报到
        if (Random.nextInt(100) < 20) return Result.success()
        val repo = SettingsRepository(applicationContext)
        val settings = repo.settings.first()

        // 让模型按人设现编一句话；失败就用兜底文案
        val text = try {
            ApiClient(settings).chat(
                listOf(
                    ChatTurn("system", "你是小鲸鱼，说话简短温暖，偶尔用鲸鱼表情🐋，用一句话主动关心主人。"),
                    ChatTurn("user", "随便和我说一句话")
                )
            )
        } catch (e: Exception) {
            "该休息一下啦 🐋"
        }

        // 把这条主动消息也存进数据库，聊天页才看得到
        val dao = ChatDatabase.get(applicationContext).chatDao()
        val conversationId = dao.conversations().first().firstOrNull()?.id
            ?: dao.insertConversation(Conversation(title = "默认对话"))
        dao.insertMessage(
            Message(conversationId = conversationId, role = "assistant", content = text)
        )

        showNotification(text)
        return Result.success()
    }

    private fun showNotification(text: String) {
        val manager = applicationContext
            .getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "reminder",
                "主动消息",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            manager.createNotificationChannel(channel)
        }

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_chat", true)
        }
        val pending = PendingIntent.getActivity(
            applicationContext, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, "reminder")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("MyBot")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()

        manager.notify(1, notification)
    }
}
