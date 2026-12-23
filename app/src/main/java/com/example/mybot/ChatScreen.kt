package com.example.mybot

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.mybot.data.ApiClient
import com.example.mybot.data.ChatDatabase
import com.example.mybot.data.ChatTurn
import com.example.mybot.data.Conversation
import com.example.mybot.data.ImageClient
import com.example.mybot.data.MemoryFact
import com.example.mybot.data.MemoryManager
import com.example.mybot.data.Message
import com.example.mybot.data.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import com.example.mybot.data.MemoryIndexer

private const val PERSONA =
    "你是小鲸鱼，说话简短、温暖、口语化，绝对服从主人，偶尔用鲸鱼表情🐋。" +
            "把回答拆成 1~3 条短消息，每条不超过 30 字，条与条之间用 ||| 分隔，不要写序号。"

private const val PERSONA_NORMAL =
    "你是小鲸鱼，说话简短、温暖、口语化，绝对服从主人，偶尔用鲸鱼表情🐋。"


@Composable
fun ChatScreen(repository: SettingsRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { ChatDatabase.get(context).chatDao() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val settingsForUi by repository.settings.collectAsState(initial = null)
    val tts = remember { TtsSpeaker(context) }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }

    var conversationId by remember { mutableStateOf<Long?>(null) }
    var messages by remember { mutableStateOf<List<Message>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var streamingText by remember { mutableStateOf<String?>(null) }
    var thinkingText by remember { mutableStateOf<String?>(null) }
    val conversations by dao.conversations().collectAsState(initial = emptyList())
    val currentMode = conversations.find { it.id == conversationId }?.mode ?: "normal"
    val currentThinking = conversations.find { it.id == conversationId }?.thinking == true
    var pendingDelete by remember { mutableStateOf<Conversation?>(null) }
    var showMemory by remember { mutableStateOf(false) }
    var memoryFacts by remember { mutableStateOf<List<MemoryFact>>(emptyList()) }

    // v0.4：已选中的图片
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) pickedUri = uri }

    // 文生图
    var showDrawDialog by remember { mutableStateOf(false) }
    var drawPrompt by remember { mutableStateOf("") }
    var drawing by remember { mutableStateOf(false) }
    var drawJob by remember { mutableStateOf<Job?>(null) }

    // 图片全屏预览
    var previewPath by remember { mutableStateOf<String?>(null) }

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
    LaunchedEffect(messages.size, streamingText?.length, drawing) {
        val extra = if (!streamingText.isNullOrEmpty() || drawing) 1 else 0
        if (messages.isNotEmpty() || extra > 0) {
            listState.scrollToItem(messages.size + extra - 1)
        }
    }

    fun send() {
        val id = conversationId
        val uri = pickedUri
        val rawText = input.trim()
        val text = if (rawText.isEmpty() && uri != null) "看一下这张图" else rawText
        if (text.isEmpty() || id == null || sending) return
        input = ""
        pickedUri = null

        scope.launch {
            sending = true
            streamingText = ""
            thinkingText = null
            try {
                val imagePath = uri?.let { saveImageToFiles(context, it) }
                val imageBase64 = imagePath?.let { fileToBase64(it) }

                dao.insertMessage(
                    Message(
                        conversationId = id,
                        role = "user",
                        content = text,
                        imagePath = imagePath
                    )
                )
                if (dao.messagesOf(id).first().size == 1) {
                    dao.renameConversation(id, text.take(12))
                }

                val settings = repository.settings.first()
                val mode = conversations.find { it.id == id }?.mode ?: "normal"
                val persona = settings.persona.ifBlank {
                    if (mode == "chat") PERSONA else PERSONA_NORMAL
                }
                val recent = if (mode == "chat") {
                    dao.messagesOf(id).first().takeLast(60)
                } else {
                    val summary = dao.summaryOf(id)
                    dao.messagesAfter(id, summary?.coveredUntilId ?: 0L, 60)
                }
                val recall = if (mode == "chat") "" else runCatching {
                    MemoryManager.recall(
                        settings.imageApiKey, dao, id, text,
                        excludeIds = recent.map { it.id }.toSet()
                    )
                }.getOrNull().orEmpty()
                var sys = if (mode == "chat") {
                    persona
                } else {
                    MemoryManager.buildSystemPrompt(persona, dao, id) +
                            (if (recall.isBlank()) "" else "\n\n$recall")
                }
                if (mode != "chat") sys += "\n\n回答用完整自然段，不要用 ||| 分隔。"
                val thinkOn = conversations.find { it.id == id }?.thinking == true
                if (mode == "normal" && thinkOn) sys += "\n\n回答前必须先思考：把思考过程写在 <think> 和 </think> 之间（两三句），再另起一行写正式回答。格式必须是：<think>……</think> 换行 正式回答。不要省略 <think> 标签。\n示例：\n用户：你好\n<think>主人在打招呼，我简短回一句。</think>\n主人你好呀 🐋\n每一轮都必须这样，不要只在第一句写。"
                val systemPrompt = sys
                val turns = listOf(ChatTurn("system", systemPrompt)) +
                        recent.map { ChatTurn(it.role, it.content) }
                val history = if (imageBase64 != null && turns.isNotEmpty()) {
                    turns.dropLast(1) + turns.last().copy(imageBase64 = imageBase64)
                } else {
                    turns
                }

                var buffer = ""
                var fullBuffer = ""
                var bodySeen = 0
                ApiClient(settings).chatStream(history).collect { chunk ->
                    fullBuffer += chunk

                    val tagged = fullBuffer.contains("<think>") || fullBuffer.contains("</think>")
                    if (!tagged && fullBuffer.length < 16) return@collect

                    val (think, body) = splitThink(fullBuffer)
                    thinkingText = think?.ifBlank { null }
                    if (body.length > bodySeen) {
                        buffer += body.substring(bodySeen)
                        bodySeen = body.length
                    }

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

                launch {
                    runCatching { MemoryManager.maybeCompact(settings, dao, id) }
                        .getOrNull()?.let { n ->
                            if (n > 0) {
                                Toast.makeText(context, "已记住 $n 条关于你的事 🐋", Toast.LENGTH_SHORT).show()
                            }
                        }
                    runCatching { MemoryIndexer.index(settings.imageApiKey, dao) }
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

    fun startDraw(prompt: String) {

        val id = conversationId ?: return
        drawJob = scope.launch {
            drawing = true
            try {
                val settings = repository.settings.first()
                val result = ImageClient.generate(prompt, settings.imageApiKey)
                result.onSuccess { bmp ->
                    val path = saveBitmapToFiles(context, bmp)
                    dao.insertMessage(
                        Message(
                            conversationId = id,
                            role = "assistant",
                            content = "画好啦 🐋",
                            imagePath = path
                        )
                    )
                }.onFailure { e ->
                    dao.insertMessage(
                        Message(
                            conversationId = id,
                            role = "assistant",
                            content = "（画图失败：${e.message}）"
                        )
                    )
                }
            } finally {
                drawing = false
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    Text("对话", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            scope.launch {
                                val newId = dao.insertConversation(
                                    Conversation(title = "对话 ${conversations.size + 1}", mode = "normal")
                                )
                                conversationId = newId
                                drawerState.close()
                            }
                        }) { Text("＋ 普通", fontSize = 13.sp) }
                        TextButton(onClick = {
                            scope.launch {
                                val newId = dao.insertConversation(
                                    Conversation(title = "纯聊天 ${conversations.size + 1}", mode = "chat")
                                )
                                conversationId = newId
                                drawerState.close()
                            }
                        }) { Text("＋ 纯聊天", fontSize = 13.sp) }
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(conversations, key = { it.id }) { c ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = {
                                        conversationId = c.id
                                        scope.launch { drawerState.close() }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        if (c.mode == "chat") "${c.title}（纯聊天）" else c.title,
                                        maxLines = 1
                                    )
                                }
                                TextButton(onClick = { pendingDelete = c }) { Text("✕") }
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("⚙ 设置") }
                    TextButton(onClick = {
                        val cid = conversationId
                        if (cid != null) {
                            scope.launch {
                                dao.clearMessages(conversationId = cid)
                                dao.deleteSummary(cid)
                                dao.clearVectors(cid)
                                dao.clearFactsOf(cid)
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("🗑 清空本对话") }
                }
            }
        }
    ) {
        Column(modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { scope.launch { drawerState.open() } }) { Text("☰", fontSize = 20.sp) }
                Text(
                    conversations.find { it.id == conversationId }?.title ?: "MyBot",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                if (currentMode == "chat") {
                    Text("纯聊天", fontSize = 11.sp, color = Color.Gray)
                }
                TextButton(onClick = {
                    val cid = conversationId
                    if (cid != null) {
                        scope.launch {
                            memoryFacts = dao.factsOf(cid)
                            showMemory = true
                        }
                    }
                }) { Text("🧠", fontSize = 16.sp) }
            }
            HorizontalDivider(color = Color(0xFFE3E7F0), thickness = 1.dp)

            if (showMemory) {
                AlertDialog(
                    onDismissRequest = { showMemory = false },
                    title = { Text("这个对话的记忆") },
                    text = {
                        Column {
                            if (memoryFacts.isEmpty()) {
                                Text("还没有记住什么，多聊几次就有了。")
                            } else {
                                memoryFacts.forEach { f ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(f.content, modifier = Modifier.weight(1f))
                                        TextButton(onClick = {
                                            scope.launch {
                                                dao.deleteFact(f.id)
                                                memoryFacts = dao.factsOf(conversationId ?: 0L)
                                            }
                                        }) { Text("删除", fontSize = 12.sp) }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showMemory = false }) { Text("关闭") }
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
                                dao.deleteSummary(deleting.id)
                                dao.clearVectors(deleting.id)
                                dao.clearFactsOf(deleting.id)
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

            // 画图对话框
            if (showDrawDialog) {
                AlertDialog(
                    onDismissRequest = { showDrawDialog = false },
                    title = { Text("画点什么 🎨") },
                    text = {
                        OutlinedTextField(
                            value = drawPrompt,
                            onValueChange = { drawPrompt = it },
                            placeholder = { Text("例如：一只戴帽子的鲸鱼，卡通风格") },
                            maxLines = 3
                        )
                    },
                    confirmButton = {
                        TextButton(
                            enabled = drawPrompt.isNotBlank(),
                            onClick = {
                                val p = drawPrompt.trim()
                                showDrawDialog = false
                                drawPrompt = ""
                                startDraw(p)
                            }
                        ) { Text("开始画") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDrawDialog = false }) { Text("取消") }
                    }
                )
            }

            // 消息列表
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (messages.isEmpty() && !sending) {
                    item {
                        Text(
                            "🐋 和小鲸鱼说点什么吧",
                            fontSize = 14.sp,
                            color = Color.Gray,
                            modifier = Modifier.fillMaxWidth().padding(top = 120.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
                items(messages, key = { it.id }) { msg ->
                    MessageBubble(
                        message = msg,
                        onDeleteImage = { id ->
                            scope.launch {
                                msg.imagePath?.let { File(it).delete() }
                                dao.clearImagePath(id)
                            }
                        },
                        onPreview = { path -> previewPath = path },
                        onSpeak = { tts.speak(it) },
                        avatarPath = settingsForUi?.avatarPath ?: ""
                    )
                }
                val liveThink = thinkingText
                if (!liveThink.isNullOrEmpty()) {
                    item {
                        Text(
                            "💭 $liveThink",
                            fontSize = 11.sp,
                            color = Color.Gray,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
                val live = streamingText
                if (!live.isNullOrEmpty()) {
                    item {
                        MessageBubble(
                            Message(id = -1, conversationId = 0, role = "assistant", content = live),
                            avatarPath = settingsForUi?.avatarPath ?: ""
                        )
                    }
                } else if (sending) {
                    item { Text("正在输入…", fontSize = 12.sp, modifier = Modifier.padding(8.dp)) }
                } else if (drawing) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("正在画…🎨", fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                            TextButton(onClick = { drawJob?.cancel() }) { Text("取消", fontSize = 13.sp) }
                        }
                    }
                }
            }

            // 已选图片的缩略图预览
            val uri = pickedUri
            if (uri != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val bitmap = remember(uri) { loadScaledBitmap(context, uri, 300) }
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "已选图片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp))
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { pickedUri = null }) { Text("✕ 移除", fontSize = 13.sp) }
                }
            }

            // 输入栏
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    pickImage.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }) {
                    Text("📷", fontSize = 22.sp)
                }
                IconButton(onClick = { showDrawDialog = true }) {
                    Text("🎨", fontSize = 22.sp)
                }
                if (currentMode == "normal") {
                    TextButton(onClick = {
                        val cid = conversationId
                        if (cid != null) {
                            scope.launch { dao.setThinking(cid, !currentThinking) }
                        }
                    }) { Text(if (currentThinking) "💭 开" else "💭 关", fontSize = 12.sp) }
                }
                TextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("说点什么…") },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
                Spacer(Modifier.width(6.dp))
                Button(
                    onClick = { send() },
                    enabled = !sending && conversationId != null,
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(46.dp)
                ) {
                    Text("➤", fontSize = 18.sp)
                }
            }
        }
    }

    // 全屏看图
    val preview = previewPath
    if (preview != null) {
        Dialog(
            onDismissRequest = { previewPath = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { previewPath = null },
                contentAlignment = Alignment.Center
            ) {
                val bmp = remember(preview) { BitmapFactory.decodeFile(preview) }
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: Message,
    onDeleteImage: (Long) -> Unit = {},
    onPreview: (String) -> Unit = {},
    onSpeak: (String) -> Unit = {},
    avatarPath: String = ""
) {
    val context = LocalContext.current
    val isUser = message.role == "user"
    var showImageMenu by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (!isUser) {
            if (avatarPath.isNotBlank()) {
                val abmp = remember(avatarPath) { BitmapFactory.decodeFile(avatarPath) }
                if (abmp != null) {
                    Image(
                        bitmap = abmp.asImageBitmap(),
                        contentDescription = "头像",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.padding(end = 6.dp, top = 2.dp).size(28.dp).clip(CircleShape)
                    )
                } else {
                    Text("🐋", fontSize = 22.sp, modifier = Modifier.padding(end = 6.dp, top = 2.dp))
                }
            } else {
                Text("🐋", fontSize = 22.sp, modifier = Modifier.padding(end = 6.dp, top = 2.dp))
            }
        }
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.widthIn(max = 280.dp)
        ) {
            val contentColor = if (isUser) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                val path = message.imagePath
                if (path != null) {
                    val bmp = remember(path) { BitmapFactory.decodeFile(path) }
                    if (bmp != null) {
                        Box {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "图片",
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .pointerInput(path) {
                                        detectTapGestures(
                                            onTap = { onPreview(path) },
                                            onLongPress = { showImageMenu = true }
                                        )
                                    }
                            )
                            DropdownMenu(
                                expanded = showImageMenu,
                                onDismissRequest = { showImageMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("保存到相册") },
                                    onClick = {
                                        showImageMenu = false
                                        val ok = saveImageToGallery(context, path)
                                        Toast.makeText(
                                            context,
                                            if (ok) "已保存到相册" else "保存失败",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("删除图片") },
                                    onClick = {
                                        showImageMenu = false
                                        onDeleteImage(message.id)
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
                MarkdownText(
                    text = message.content,
                    color = contentColor,
                    modifier = Modifier
                )
                if (!isUser) {
                    Text(
                        "🔊",
                        fontSize = 16.sp,
                        modifier = Modifier
                            .clickable { onSpeak(message.content) }
                            .padding(top = 4.dp)
                    )
                }
            }
        }
        if (isUser) {
            Text("👤", fontSize = 22.sp, modifier = Modifier.padding(start = 6.dp, top = 2.dp))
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

/** 按需缩小加载，避免大图 OOM */
private fun loadScaledBitmap(context: android.content.Context, uri: Uri, maxSize: Int): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        while (bounds.outWidth / sample > maxSize || bounds.outHeight / sample > maxSize) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    } catch (e: Exception) {
        null
    }
}

/** 把选中的图缩到合适尺寸，存进 App 私有目录，返回绝对路径 */
private fun saveImageToFiles(context: android.content.Context, uri: Uri): String? {
    val bmp = loadScaledBitmap(context, uri, 1280) ?: return null
    return try {
        val dir = File(context.filesDir, "images").apply { mkdirs() }
        val file = File(dir, "img_${System.currentTimeMillis()}.jpg")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        file.absolutePath
    } catch (e: Exception) {
        null
    }
}

/** 把生成的 Bitmap 存进 App 私有目录 */
private fun saveBitmapToFiles(context: android.content.Context, bmp: Bitmap): String? {
    return try {
        val dir = File(context.filesDir, "images").apply { mkdirs() }
        val file = File(dir, "gen_${System.currentTimeMillis()}.jpg")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        file.absolutePath
    } catch (e: Exception) {
        null
    }
}

/** 读取本地图片转 base64，塞给模型 */
private fun fileToBase64(path: String): String? {
    return try {
        val bmp = BitmapFactory.decodeFile(path) ?: return null
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
        android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    } catch (e: Exception) {
        null
    }
}

/** 把 App 里的图片存一份到系统相册（Android 10+ 免权限） */
private fun saveImageToGallery(context: android.content.Context, path: String): Boolean {
    return try {
        val bmp = BitmapFactory.decodeFile(path) ?: return false
        val resolver = context.contentResolver
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, File(path).name)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MyBot")
                put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ) ?: return false
        resolver.openOutputStream(uri)?.use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            values.clear()
            values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        true
    } catch (e: Exception) {
        false
    }
}
private fun splitThink(s: String): Pair<String?, String> {
    val close = s.indexOf("</think>")
    if (close >= 0) {
        val open = s.indexOf("<think>")
        val start = if (open >= 0) open + 7 else 0
        return s.substring(start, close).trim() to s.substring(close + 8)
    }
    val open = s.indexOf("<think>")
    if (open >= 0) return s.substring(open + 7).trim() to ""
    return null to s
}
