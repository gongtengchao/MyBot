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
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

private const val PERSONA =
    "你是小鲸鱼，说话简短、温暖、口语化，偶尔用鲸鱼表情🐋。" +
            "把回答拆成 1~3 条短消息，每条不超过 30 字，条与条之间用 ||| 分隔，不要写序号。"
@Composable
fun ChatScreen(repository: SettingsRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { ChatDatabase.get(context).chatDao() }

    var conversationId by remember { mutableStateOf<Long?>(null) }
    var messages by remember { mutableStateOf<List<Message>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var streamingText by remember { mutableStateOf<String?>(null) }
    val conversations by dao.conversations().collectAsState(initial = emptyList())
    var showHistory by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Conversation?>(null) }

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
    LaunchedEffect(messages.size, streamingText?.length) {
        val extra = if (!streamingText.isNullOrEmpty()) 1 else 0
        if (messages.isNotEmpty() || extra > 0) {
            listState.scrollToItem(messages.size + extra - 1)
        }
    }

    fun send() {
        val text = input.trim()
        val id = conversationId
        if (text.isEmpty() || id == null || sending) return
        input = ""
        scope.launch {
            sending = true
            streamingText = ""
            try {
                dao.insertMessage(Message(conversationId = id, role = "user", content = text))
                if (dao.messagesOf(id).first().size == 1) {
                    dao.renameConversation(id, text.take(12))
                }

                val settings = repository.settings.first()
                val history = listOf(ChatTurn("system", PERSONA)) +
                        dao.messagesOf(id).first().map { ChatTurn(it.role, it.content) }

                var buffer = ""
                ApiClient(settings).chatStream(history).collect { chunk ->
                    buffer += chunk
                    while (buffer.contains("|||")) {
                        val idx = buffer.indexOf("|||")
                        val done = buffer.substring(0, idx).trim()
                        buffer = buffer.substring(idx + 3)
                        if (done.isNotEmpty()) {
                            dao.insertMessage(
                                Message(conversationId = id, role = "assistant", content = done)
                            )
                            delay(600)
                        }
                    }
                    streamingText = buffer.ifEmpty { null }
                }

                val rest = buffer.trim()
                if (rest.isNotEmpty()) {
                    dao.insertMessage(
                        Message(conversationId = id, role = "assistant", content = rest)
                    )
                }
            } catch (e: Exception) {
                dao.insertMessage(
                    Message(conversationId = id, role = "assistant", content = "（出错了：${e.message}）")
                )
            } finally {
                streamingText = null
                sending = false
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("← 返回") }
            Spacer(Modifier.width(8.dp))
            Text(
                conversations.find { it.id == conversationId }?.title ?: "MyBot",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1
            )
            TextButton(onClick = { showHistory = true }) { Text("历史", fontSize = 13.sp) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                val cid = conversationId
                if (cid != null) {
                    scope.launch { dao.clearMessages(conversationId = cid) }
                }
            }) {
                Text("清空${conversationId ?: "?"}", fontSize = 13.sp)
            }
        }
        if (showHistory) {
            AlertDialog(
                onDismissRequest = { showHistory = false },
                title = { Text("历史对话") },
                text = {
                    Column {
                        conversations.forEach { c ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = {
                                        conversationId = c.id
                                        showHistory = false
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(c.title, maxLines = 1)
                                }
                                TextButton(onClick = {
                                    showHistory = false
                                    pendingDelete = c
                                }) { Text("✕") }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            val newId = dao.insertConversation(
                                Conversation(title = "对话 ${conversations.size + 1}")
                            )
                            conversationId = newId
                            showHistory = false
                        }
                    }) { Text("＋ 新对话") }
                },
                dismissButton = {
                    TextButton(onClick = { showHistory = false }) { Text("关闭") }
                }
            )
        }

        val deleting = pendingDelete
        if (deleting != null) {
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = { Text("删除对话") },
                text = { Text("删除「${deleting.title}」？消息会一起删掉，不能恢复。") },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            dao.deleteConversation(deleting.id)
                            if (conversationId == deleting.id) {
                                val rest = dao.conversations().first().firstOrNull()
                                conversationId = rest?.id
                                    ?: dao.insertConversation(Conversation(title = "新对话"))
                            }
                            pendingDelete = null
                        }
                    }) { Text("删除") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDelete = null }) { Text("取消") }
                }
            )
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
            val live = streamingText
            if (!live.isNullOrEmpty()) {
                item {
                    MessageBubble(
                        Message(id = -1, conversationId = 0, role = "assistant", content = live)
                    )
                }
            } else if (sending) {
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
            val contentColor = if (isUser) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant
            MarkdownText(
                text = message.content,
                color = contentColor,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun MarkdownText(text: String, color: Color, modifier: Modifier = Modifier) {
    val parts = remember(text) { text.split("```") }
    Column(modifier = modifier) {
        parts.forEachIndexed { index, part ->
            if (index % 2 == 1) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                ) {
                    Text(
                        text = part.trim('\n'),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            } else if (part.isNotBlank()) {
                Text(text = inlineStyled(part.trim()), color = color)
            }
        }
    }
}

private fun inlineStyled(src: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < src.length) {
        when {
            src.startsWith("**", i) -> {
                val end = src.indexOf("**", i + 2)
                if (end == -1) {
                    append(src.substring(i)); i = src.length
                } else {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(src.substring(i + 2, end))
                    }
                    i = end + 2
                }
            }
            src[i] == '`' -> {
                val end = src.indexOf('`', i + 1)
                if (end == -1) {
                    append(src.substring(i)); i = src.length
                } else {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                        append(src.substring(i + 1, end))
                    }
                    i = end + 1
                }
            }
            else -> { append(src[i]); i++ }
        }
    }
}

