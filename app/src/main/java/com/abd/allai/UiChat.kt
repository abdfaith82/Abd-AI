package com.abd.allai

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ChatScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val listState = rememberLazyListState()

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) vm.input = spoken
        }
    }
    val imageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) vm.attachImage(uri) }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var name: String? = null
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) name = cursor.getString(idx)
            }
            vm.attachTextFile(uri, name)
        }
    }

    LaunchedEffect(vm.messages.size, vm.messages.lastOrNull()?.text) {
        if (vm.messages.isNotEmpty()) {
            listState.animateScrollToItem(vm.messages.lastIndex)
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Modes
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { vm.newChat() }) {
                Icon(Icons.Filled.AddComment, contentDescription = "محادثة جديدة", tint = Gold)
            }
            Modes.all.forEach { mode ->
                FilterChip(
                    selected = vm.mode.id == mode.id,
                    onClick = { vm.setMode(mode) },
                    label = { Text(mode.title) }
                )
            }
        }

        if (vm.engineState !is EngineState.Ready) {
            EngineBanner(vm)
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (vm.messages.isEmpty()) {
                EmptyChat(vm)
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(vm.messages) { index, message ->
                        MessageBubble(
                            message = message,
                            isStreaming = vm.isGenerating && index == vm.messages.lastIndex,
                            onCopy = { copyText(context, message.text); vm.notice = "نُسخ الرد." },
                            onShare = { shareText(context, message.text) },
                            onSpeak = { vm.speak(message.text) }
                        )
                    }
                    item { Spacer(Modifier.height(4.dp)) }
                }
            }
        }

        if (vm.attachedImagePath != null || vm.attachedFileName != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    buildString {
                        if (vm.attachedImagePath != null) append("صورة مرفقة  ")
                        vm.attachedFileName?.let { append("ملف: $it") }
                    },
                    color = Teal,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { vm.clearAttachments() }) {
                    Icon(Icons.Filled.Close, contentDescription = "إزالة المرفقات", tint = TextMuted)
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            IconButton(onClick = { imageLauncher.launch("image/*") }) {
                Icon(Icons.Filled.Image, contentDescription = "إرفاق صورة", tint = TextMuted)
            }
            IconButton(
                onClick = {
                    fileLauncher.launch(
                        arrayOf("text/plain", "text/markdown", "text/*")
                    )
                }
            ) {
                Icon(Icons.Filled.AttachFile, contentDescription = "إرفاق ملف نصي", tint = TextMuted)
            }
            IconButton(
                onClick = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                        )
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "تحدث الآن…")
                    }
                    runCatching { voiceLauncher.launch(intent) }
                        .onFailure { vm.notice = "الإدخال الصوتي غير متوفر على هذا الهاتف." }
                }
            ) {
                Icon(Icons.Filled.Mic, contentDescription = "إدخال صوتي", tint = TextMuted)
            }
            OutlinedTextField(
                value = vm.input,
                onValueChange = { vm.input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("اسأل عبد AI…", color = TextMuted) },
                maxLines = 5,
                shape = RoundedCornerShape(20.dp)
            )
            Spacer(Modifier.width(6.dp))
            if (vm.isGenerating) {
                Button(
                    onClick = { vm.stopGeneration() },
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = "إيقاف")
                    Spacer(Modifier.width(4.dp))
                    Text("إيقاف")
                }
            } else {
                Button(
                    onClick = { vm.send() },
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "إرسال")
                    Spacer(Modifier.width(4.dp))
                    Text("إرسال")
                }
            }
        }
    }
}

@Composable
private fun EngineBanner(vm: AppViewModel) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            when (val state = vm.engineState) {
                EngineState.NoModel -> {
                    Text(
                        "ابدأ بتنزيل نموذج مرة واحدة، ثم يعمل الذكاء الاصطناعي على هاتفك دون إنترنت ودون أي اشتراك.",
                        color = TextMain, fontSize = 15.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { vm.tab = Tab.MODELS }) { Text("اختيار النموذج وتنزيله") }
                }
                EngineState.Loading -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = Teal)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "جارٍ تحميل ${vm.activeModel?.nameEn ?: "النموذج"} على الجهاز… قد يستغرق لحظات.",
                            color = TextMain, fontSize = 15.sp
                        )
                    }
                }
                is EngineState.Failed -> {
                    Text(state.message, color = Color(0xFFFFB4A2), fontSize = 15.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.retryEngine() }) { Text("إعادة المحاولة") }
                        Button(onClick = { vm.tab = Tab.MODELS }) { Text("النماذج") }
                        Button(onClick = { vm.tab = Tab.SETTINGS }) { Text("الإعدادات") }
                    }
                }
                is EngineState.Ready -> Unit
            }
        }
    }
}

@Composable
private fun EmptyChat(vm: AppViewModel) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            "مرحبًا عبد",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = Gold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "ذكاء اصطناعي شامل على هاتفك — مجاني بالكامل، خصوصيتك محفوظة، ويعمل دون إنترنت بعد تنزيل النموذج.",
            color = TextMuted,
            fontSize = 15.sp
        )
        Spacer(Modifier.height(20.dp))
        Text(
            "جرّب أحد هذه الأسئلة (${vm.mode.title}):",
            color = TextMain,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        vm.mode.suggestions.forEach { suggestion ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable { vm.send(suggestion) },
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    suggestion,
                    color = TextMain,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    isStreaming: Boolean,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onSpeak: () -> Unit
) {
    val isUser = message.role == "user"
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.Start else Arrangement.End
    ) {
        Column(
            Modifier
                .widthIn(max = 340.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 18.dp, topEnd = 18.dp,
                        bottomStart = if (isUser) 4.dp else 18.dp,
                        bottomEnd = if (isUser) 18.dp else 4.dp
                    )
                )
                .background(if (isUser) Color(0xFF14532D) else SurfaceCard)
                .padding(12.dp)
        ) {
            Text(
                if (isUser) "أنت" else "عبد AI",
                color = if (isUser) Teal else Gold,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            if (message.text.isEmpty() && isStreaming) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = Teal)
                    Spacer(Modifier.width(8.dp))
                    Text("يفكّر…", color = TextMuted, fontSize = 14.sp)
                }
            } else {
                SelectionContainer {
                    Text(
                        message.text + if (isStreaming) " ▍" else "",
                        color = TextMain,
                        fontSize = 16.sp,
                        lineHeight = 24.sp
                    )
                }
            }
            if (!isUser && message.text.isNotBlank() && !isStreaming) {
                Row {
                    IconButton(onClick = onCopy, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Filled.ContentCopy,
                            contentDescription = "نسخ الرد",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = "مشاركة الرد",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onSpeak, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Filled.VolumeUp,
                            contentDescription = "نطق الرد",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard?.setPrimaryClip(ClipData.newPlainText("عبد AI", text))
}

private fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "مشاركة الرد"))
}
