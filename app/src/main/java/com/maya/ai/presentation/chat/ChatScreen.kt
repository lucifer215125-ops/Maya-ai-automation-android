package com.maya.ai.presentation.chat

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.core.content.ContextCompat
import com.maya.ai.ai.providers.OpenAIClient
import com.maya.ai.ai.voice.VoiceRecognizer
import com.maya.ai.ai.voice.VoiceResult
import com.maya.ai.data.models.Message
import com.maya.ai.services.VoiceAssistantService
import kotlinx.coroutines.launch
import java.util.Locale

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
    val recognizer = remember { VoiceRecognizer(context) }

    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = engine?.setLanguage(Locale("bn", "IN"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
                    engine?.setLanguage(Locale("en", "IN"))
                tts = engine
            }
        }
        onDispose { engine?.shutdown(); recognizer.destroy() }
    }
    fun speak(text: String) {
        tts?.speak(text.take(500), TextToSpeech.QUEUE_FLUSH, null, "maya")
    }

    fun handleText(text: String, fromVoice: Boolean) {
        if (text.isBlank()) return
        messages = messages + Message(content = text, isFromUser = true)
        val cmdReply = runPhoneCommand(context, text)
        if (cmdReply != null) {
            messages = messages + Message(content = cmdReply, isFromUser = false)
            if (fromVoice) speak(cmdReply)
            return
        }
        if (apiKey.isBlank()) {
            messages = messages + Message(content = "Please save your Gemini API key first.", isFromUser = false)
            return
        }
        val history = messages.dropLast(1)
        isAiThinking = true
        scope.launch {
            val client = OpenAIClient(apiKey, "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-3.5-flash-lite")
            val reply = client.sendMessage(text, history).getOrElse { "Error: ${it.message}" }
            isAiThinking = false
            messages = messages + Message(content = reply, isFromUser = false, aiProvider = "gemini")
            if (fromVoice) speak(reply)
        }
    }
    val currentHandle by rememberUpdatedState<(String) -> Unit> { handleText(it, true) }

    LaunchedEffect(recognizer) {
        recognizer.voiceResults.collect { result ->
            when (result) {
                is VoiceResult.Success -> { isListening = false; currentHandle(result.text) }
                is VoiceResult.Partial -> messageText = result.text
                is VoiceResult.Error -> {
                    isListening = false
                    messages = messages + Message(content = "Mic: ${result.message}. Try again.", isFromUser = false)
                }
                is VoiceResult.SpeechEnded -> isListening = false
                else -> {}
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { isListening = true; recognizer.startListening("en-IN") }
        else messages = messages + Message(content = "Microphone permission denied.", isFromUser = false)
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.surface)))) {
        if (apiKey.isBlank()) {
            Column(Modifier.padding(16.dp)) {
                Text("Paste your Gemini API key", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(keyInput, { keyInput = it }, Modifier.fillMaxWidth(), placeholder = { Text("AQ....") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { apiKey = keyInput.trim(); prefs.edit().putString("gemini_key", apiKey).apply() }, enabled = keyInput.isNotBlank()) { Text("Save Key") }
            }
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(messages) { MessageBubble(it) }
            if (isAiThinking) item { ThinkingIndicator() }
        }
        Button(
            onClick = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    ContextCompat.startForegroundService(context, Intent(context, VoiceAssistantService::class.java))
                    messages = messages + Message(content = "Hey Maya listening started. Say: Hey Maya", isFromUser = false)
                } else {
                    permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        ) { Text("Start Hey Maya") }
        if (isListening) VoiceWaveAnimation(Modifier.fillMaxWidth().height(60.dp))
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, tonalElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FloatingActionButton(
                    onClick = {
                        if (isListening) { recognizer.stopListening(); isListening = false }
                        else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            isListening = true; recognizer.startListening("en-IN")
                        } else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    containerColor = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp)
                ) { Icon(Icons.Default.Mic, "Voice Input", Modifier.size(24.dp)) }
                OutlinedTextField(messageText, { messageText = it }, Modifier.weight(1f), placeholder = { Text("Type or say: open WhatsApp") }, shape = RoundedCornerShape(24.dp))
                IconButton(onClick = { val t = messageText.trim(); messageText = ""; handleText(t, false) }, enabled = messageText.isNotBlank() && !isAiThinking) {
                    Icon(Icons.Default.Send, "Send", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

private fun runPhoneCommand(context: Context, raw: String): String? {
    val text = raw.lowercase().trim().trimEnd('.')
    try {
        if ("flashlight" in text || "torch" in text) {
            val cm = context.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull() ?: return "No flashlight found"
            val on = "off" !in text
            cm.setTorchMode(id, on)
            return if (on) "Flashlight on" else "Flashlight off"
        }
        if (text.startsWith("call ")) {
            val number = text.removePrefix("call ").filter { it.isDigit() || it == '+' }
            if (number.length >= 5) {
                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return "Calling $number"
            }
            return "Say the number too, like: call 9876543210"
        }
        val appName = when {
            text.startsWith("open ") -> text.removePrefix("open ")
            text.startsWith("launch ") -> text.removePrefix("launch ")
            else -> null
        }
        if (appName != null) {
            val pm = context.packageManager
            val app = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .firstOrNull { pm.getApplicationLabel(it).toString().lowercase() == appName }
                ?: pm.getInstalledApplications(PackageManager.GET_META_DATA)
                    .firstOrNull { appName in pm.getApplicationLabel(it).toString().lowercase() }
                ?: return "I couldn't find an app called $appName"
            val launch = pm.getLaunchIntentForPackage(app.packageName) ?: return "That app can't be opened"
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Opening ${pm.getApplicationLabel(app)}"
        }
    } catch (e: Exception) { return "Command failed: ${e.message}" }
    return null
}

@Composable
fun MessageBubble(message: Message) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.isFromUser) Arrangement.End else Arrangement.Start) {
        Surface(Modifier.widthIn(max = 280.dp), shape = RoundedCornerShape(20.dp, 20.dp, if (message.isFromUser) 4.dp else 20.dp, if (message.isFromUser) 20.dp else 4.dp), color = if (message.isFromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 2.dp) {
            Column(Modifier.padding(12.dp)) {
                Text(message.content, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(4.dp))
                Text(formatTimestamp(message.timestamp), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun ThinkingIndicator() {
    Row(Modifier.fillMaxWidth().padding(8.dp)) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 2.dp) {
            Text("Maya is thinking...", Modifier.padding(16.dp))
        }
    }
}

@Composable
fun VoiceWaveAnimation(modifier: Modifier = Modifier) {
    Row(modifier.padding(horizontal = 32.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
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