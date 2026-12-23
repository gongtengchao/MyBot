package com.example.mybot

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.mybot.data.ApiClient
import com.example.mybot.data.ChatTurn
import com.example.mybot.data.ImageClient
import com.example.mybot.data.Settings
import com.example.mybot.data.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import com.example.mybot.data.ChatDatabase
import com.example.mybot.data.MemoryIndexer
import com.example.mybot.data.MemoryFact
import androidx.compose.foundation.layout.imePadding
import com.example.mybot.data.providerOf
import androidx.compose.material3.Switch
import android.graphics.BitmapFactory
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale




class MainActivity : ComponentActivity() {
    private var screenState by mutableStateOf("chat")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra("open_chat", false) == true) {
            screenState = "chat"
        }
        val repository = SettingsRepository(applicationContext)
        setContent {
            MaterialTheme {
                if (screenState == "chat") {
                    ChatScreen(repository = repository, onBack = { screenState = "settings" })
                } else {
                    SettingsScreen(repository = repository, onOpenChat = { screenState = "chat" })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("open_chat", false)) {
            screenState = "chat"
        }
    }
}

@Composable
fun SettingsScreen(repository: SettingsRepository, onOpenChat: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var baseUrl by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var imageApiKey by remember { mutableStateOf("") }
    var persona by remember { mutableStateOf("") }
    var avatarPath by remember { mutableStateOf("") }
    var providerKeys by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var testing by remember { mutableStateOf(false) }
    var lastReply by remember { mutableStateOf("") }
    var drawingTest by remember { mutableStateOf(false) }

    // 通知权限（Android 13+）：授权完成后再执行真正的动作
    var pendingAction by remember { mutableStateOf("") }
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            when (pendingAction) {
                "ten" -> enqueueTenSeconds(context)
                "daily" -> {
                    ReminderScheduler.schedule(context)
                    Toast.makeText(context, "已开启：每天早上 8 点左右会找你", Toast.LENGTH_LONG).show()
                }
            }
        } else {
            Toast.makeText(context, "没给通知权限，提醒弹不出来", Toast.LENGTH_LONG).show()
        }
        pendingAction = ""
    }
    val avatarPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val path = saveAvatarFromUri(context, uri)
            if (path != null) {
                avatarPath = path
                scope.launch { repository.saveAvatar(path) }
                Toast.makeText(context, "头像已设置", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        val s = repository.settings.first()
        baseUrl = s.baseUrl
        apiKey = s.apiKey
        model = s.model
        imageApiKey = s.imageApiKey
        persona = s.persona
        avatarPath = s.avatarPath
        var keys = s.providerKeys
        if (keys.isEmpty() && s.apiKey.isNotBlank()) {
            val pv = providerOf(s.baseUrl)
            if (pv.isNotEmpty()) {
                repository.saveKey(pv, s.apiKey)
                keys = mapOf(pv to s.apiKey)
            }
        }
        providerKeys = keys
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("设置", style = MaterialTheme.typography.headlineSmall)
        // 服务商预设：点一下自动填 Base URL 和模型名（Key 还是要自己填）
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                baseUrl = "https://api.deepseek.com/v1"
                model = "deepseek-v4-flash"
                apiKey = providerKeys["deepseek"] ?: ""
            }) { Text("DeepSeek", fontSize = 13.sp) }
            TextButton(onClick = {
                baseUrl = "https://api.siliconflow.cn/v1"
                model = "deepseek-ai/DeepSeek-V3"
                apiKey = providerKeys["siliconflow"] ?: ""
            }) { Text("硅基流动", fontSize = 13.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                baseUrl = "https://api.moonshot.cn/v1"
                model = "moonshot-v1-8k"
                apiKey = providerKeys["moonshot"] ?: ""
            }) { Text("Kimi", fontSize = 13.sp) }
            TextButton(onClick = {
                baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1"
                model = "qwen-plus"
                apiKey = providerKeys["dashscope"] ?: ""
            }) { Text("通义千问", fontSize = 13.sp) }
        }


        OutlinedTextField(
            value = baseUrl, onValueChange = { baseUrl = it },
            label = { Text("Base URL") }, singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = apiKey, onValueChange = { apiKey = it },
            label = { Text("API Key") }, singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = model, onValueChange = { model = it },
            label = { Text("模型名") }, singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = imageApiKey, onValueChange = { imageApiKey = it },
            label = { Text("画图 Key（硅基流动）") }, singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = persona,
            onValueChange = { persona = it },
            label = { Text("人设（留空 = 默认小鲸鱼）") },
            modifier = Modifier.fillMaxWidth(),
            maxLines = 4
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("小鲸鱼头像", modifier = Modifier.weight(1f))
            if (avatarPath.isNotBlank()) {
                val bmp = remember(avatarPath) { BitmapFactory.decodeFile(avatarPath) }
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "头像",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.padding(end = 8.dp).size(40.dp).clip(CircleShape)
                    )
                }
            }
            TextButton(onClick = {
                avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Text("选择头像", fontSize = 13.sp) }
            if (avatarPath.isNotBlank()) {
                TextButton(onClick = {
                    avatarPath = ""
                    scope.launch { repository.saveAvatar("") }
                }) { Text("清除", fontSize = 13.sp) }
            }
        }



        Button(
            onClick = {
                scope.launch {
                    repository.save(
                        baseUrl.trim(), apiKey.trim(), model.trim(), imageApiKey.trim()
                    )
                    repository.saveKey(providerOf(baseUrl.trim()), apiKey.trim())
                    repository.savePersona(persona.trim())
                    Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("保存")
        }

        Button(
            onClick = {
                val cfg = Settings(baseUrl.trim(), apiKey.trim(), model.trim(), imageApiKey.trim())
                scope.launch {
                    testing = true
                    lastReply = ""
                    try {
                        val reply = ApiClient(cfg).chat(listOf(ChatTurn("user", "你好，请用一句话回复")))
                        lastReply = reply
                        Toast.makeText(context, "连接成功", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        lastReply = "失败：${e.message}"
                        Toast.makeText(context, "失败：${e.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        testing = false
                    }
                }
            },
            enabled = !testing,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (testing) "测试中…" else "测试连接")
        }


        Button(
            onClick = {
                scope.launch {
                    drawingTest = true
                    val r = ImageClient.generate("a cute whale, cartoon style", imageApiKey.trim())
                    r.onSuccess {
                        Toast.makeText(context, "画图成功 ✅", Toast.LENGTH_SHORT).show()
                    }
                    r.onFailure { e ->
                        Toast.makeText(context, "画图失败：${e.message}", Toast.LENGTH_LONG).show()
                    }
                    drawingTest = false
                }
            },
            enabled = !drawingTest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (drawingTest) "画图中…" else "测试画图")
        }

        Button(
            onClick = onOpenChat,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("开始聊天")
        }

        Button(
            onClick = {
                if (!hasNotifPermission(context)) {
                    pendingAction = "ten"
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    enqueueTenSeconds(context)
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("10 秒后提醒我")
        }

        Button(
            onClick = {
                if (!hasNotifPermission(context)) {
                    pendingAction = "daily"
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    ReminderScheduler.schedule(context)
                    Toast.makeText(context, "已开启：每天早上 8 点左右会找你", Toast.LENGTH_LONG).show()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("开启每日提醒")
        }

        Button(
            onClick = {
                ReminderScheduler.cancel(context)
                Toast.makeText(context, "已关闭每日提醒", Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("关闭每日提醒")
        }
        // ---------- 长期记忆 ----------
        val dao = remember { ChatDatabase.get(context).chatDao() }

        var indexing by remember { mutableStateOf(false) }
        var indexMsg by remember { mutableStateOf("") }
        Button(
            onClick = {
                scope.launch {
                    indexing = true
                    indexMsg = "准备中…"
                    try {
                        val s = repository.settings.first()
                        val n = MemoryIndexer.index(s.imageApiKey, dao) { done, total ->
                            indexMsg = "已索引 $done / $total"
                        }
                        indexMsg = "完成：本次新增 $n 条，库里共 ${dao.vectorCount()} 条"
                        Toast.makeText(context, "索引完成 🐋", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        indexMsg = "失败：${e.message}"
                    } finally {
                        indexing = false
                    }
                }
            },
            enabled = !indexing,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (indexing) "建立索引中…" else "建立记忆索引")
        }
        if (indexMsg.isNotBlank()) {
            Text(indexMsg, fontSize = 12.sp)
        }

        if (lastReply.isNotBlank()) {
            Text("回复：\n$lastReply", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun hasNotifPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
        context, Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED

private fun enqueueTenSeconds(context: Context) {
    val request = OneTimeWorkRequestBuilder<ReminderWorker>()
        .setInitialDelay(10, TimeUnit.SECONDS)
        .build()
    WorkManager.getInstance(context).enqueue(request)
    Toast.makeText(context, "10 秒后给你发消息", Toast.LENGTH_SHORT).show()
}
private fun saveAvatarFromUri(context: Context, uri: android.net.Uri): String? {
    return try {
        val bmp = BitmapFactory.decodeStream(context.contentResolver.openInputStream(uri))
            ?: return null
        val dir = java.io.File(context.filesDir, "images").apply { mkdirs() }
        val file = java.io.File(dir, "avatar_${System.currentTimeMillis()}.jpg")
        file.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        file.absolutePath
    } catch (e: Exception) {
        null
    }
}

