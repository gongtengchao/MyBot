package com.example.mybot

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mybot.data.ApiClient
import com.example.mybot.data.ChatDatabase
import com.example.mybot.data.ChatTurn
import com.example.mybot.data.Conversation
import com.example.mybot.data.Message
import com.example.mybot.data.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(repository: SettingsRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { ChatDatabase.get(context).chatDao() }

    var conversationId by remember { mutableStateOf<Long?>(null) }
    var messages by remember { mutableStateOf<List<Message>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    // 首次进入：没有会话就建一个「默认对话」
    LaunchedEffect(Unit) {
        val existing = dao.conversations().first().firstOrNull()
        conversationId = existing?.id ?: dao.insertConversation(Conversation(title = "默认对话"))
    }

    // 数据库里一有变化，界面自动刷新
    LaunchedEffect(conversationId) {
        val id = conversationId ?: return@LaunchedEffect
        dao.messagesOf(id).collect { messages = it }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    fun send() {
        val text = input.trim()
        val id = conversationId
        if (text.isEmpty() || id == null || sending) return
        input = ""
        scope.launch {
            sending = true
            try {
                // 1. 先存下自己说的话
                dao.insertMessage(Message(conversationId = id, role = "user", content = text))
                // 2. 取出全部历史 + 设置，发给模型
                val settings = repository.settings.first()
                val history = dao.messagesOf(id).first().map { ChatTurn(it.role, it.content) }
                val reply = ApiClient(settings).chat(history)
                // 3. 把回复也存下来
                dao.insertMessage(Message(conversationId = id, role = "assistant", content = reply))
            } catch (e: Exception) {
                dao.insertMessage(
                    Message(conversationId = id, role = "assistant", content = "（出错了：${e.message}）")
                )
            } finally {
                sending = false
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 顶栏
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回") }
            Spacer(Modifier.weight(1f))
            Text("MyBot", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(72.dp))
        }

        // 消息列表
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                MessageBubble(msg)
            }
            if (sending) {
                item { Text("正在输入…", fontSize = 12.sp, modifier = Modifier.padding(8.dp)) }
            }
        }

        // 输入栏
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("说点什么…") },
                maxLines = 4
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { send() }, enabled = !sending && conversationId != null) {
                Text("发送")
            }
        }
    }
}

@Composable
private fun MessageBubble(message: Message) {
    val isUser = message.role == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.widthIn(max = 280.dp)
        ) {
            Text(
                text = message.content,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                color = if (isUser) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
