package com.maya.ai.presentation.chat

import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.maya.ai.ai.providers.OpenAIClient
import com.maya.ai.data.models.Message
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("maya", Context.MODE_PRIVATE) }
    var apiKey by remember { mutableStateOf(prefs.getString("gemini_key", "") ?: "") }
    var keyInput by remember { mutableStateOf("") }
    var messageText by remember { mutableStateOf("") }
    var messages by remember { mutableStateOf(listOf<Message>()) }
    var isListening by remember { mutableStateOf(false) }
    var isAiThinking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Column(
        modifier = Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.surface))
        )
    ) {
        if (apiKey.isBlank()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Paste your Gemini API key", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = keyInput, onValueChange = { keyInput = it },
                    modifier = Modifier.fillMaxWidth(), placeholder = { Text("AQ....") },
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = {
                    apiKey = keyInput.trim()
                    prefs.edit().putString("gemini_key", apiKey).apply()
                }, enabled = keyInput.isNotBlank()) { Text("Save Key") }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(messages) { message -> MessageBubble(message) }
            if (isAiThinking) item { ThinkingIndicator() }
        }

        if (isListening) VoiceWaveAnimation(Modifier.fillMaxWidth().height(60.dp))

        Surface(color = MaterialTheme.colorScheme.surfaceVariant, tonalElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FloatingActionButton(
                    onClick = { isListening = !isListening },
                    containerColor = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp)
                ) { Icon(Icons.Default.Mic, contentDescription = "Voice Input", modifier = Modifier.size(24.dp)) }

                OutlinedTextField(
                    value = messageText, onValueChange = { messageText = it },
                    modifier = Modifier.weight(1f), placeholder = { Text("Type a message...") },
                    shape = RoundedCornerShape(24.dp)
                )

                IconButton(
                    onClick = {
                        val text = messageText.trim()
                        if (text.isBlank()) return@IconButton
                        if (apiKey.isBlank()) {
                            messages = messages + Message(content = "Please save your Gemini API key first.", isFromUser = false)
                            return@IconButton
                        }
                        val userMsg = Message(content = text, isFromUser = true)
                        val history = messages
                        messages = messages + userMsg
                        messageText = ""
                        isAiThinking = true
                        scope.launch {
                            val client = OpenAIClient(
                                apiKey = apiKey,
                                baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
                                model = "gemini-3.5-flash-lite"
                            )
                            val result = client.sendMessage(text, history)
                            isAiThinking = false
                            val reply = result.getOrElse { "Error: ${it.message}" }
                            messages = messages + Message(content = reply, isFromUser = false, aiProvider = "gemini")
                        }
                    },
                    enabled = messageText.isNotBlank() && !isAiThinking
                ) {
                    Icon(Icons.Default.Send, contentDescription = "Send", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
fun MessageBubble(message: Message) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = if (message.isFromUser) Arrangement.End else Arrangement.Start) {
        Surface(
            modifier = Modifier.widthIn(max = 280.dp),
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = if (message.isFromUser) 20.dp else 4.dp, bottomEnd = if (message.isFromUser) 4.dp else 20.dp),
            color = if (message.isFromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
            tonalElevation = 2.dp
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(message.content, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(4.dp))
                Text(formatTimestamp(message.timestamp), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun ThinkingIndicator() {
    Row(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 2.dp) {
            Text("Maya is thinking...", modifier = Modifier.padding(16.dp))
        }
    }
}

@Composable
fun VoiceWaveAnimation(modifier: Modifier = Modifier) {
    Row(modifier = modifier.padding(horizontal = 32.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        repeat(20) { index ->
            val t = rememberInfiniteTransition(label = "wave$index")
            val height by t.animateFloat(0.2f, 1f, infiniteRepeatable(tween(500 + index * 50, easing = LinearEasing), RepeatMode.Reverse), label = "h$index")
            Box(Modifier.width(3.dp).height(40.dp * height).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary))
        }
    }
}

private fun formatTimestamp(timestamp: Long): String {
    val diff = System.currentTimeMillis() - timestamp
    return when {
        diff < 60000 -> "Just now"
        diff < 3600000 -> "${diff / 60000}m ago"
        diff < 86400000 -> "${diff / 3600000}h ago"
        else -> "${diff / 86400000}d ago"
    }
}