package com.maya.ai.ai.voice

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.net.Uri
import com.maya.ai.ai.AIManager
import com.maya.ai.data.datastore.PreferencesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class VoiceManager(
    private val context: Context,
    private val aiManager: AIManager,
    private val preferencesManager: PreferencesManager
) {
    private val scope = CoroutineScope(Dispatchers.Main)
    private val voiceRecognizer = VoiceRecognizer(context)
    private val voiceSynthesizer = VoiceSynthesizer(context)
    private val wakeWordDetector = WakeWordDetector(voiceRecognizer)
    private val audioPlayer = AudioPlayer()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening
    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking
    private val _currentTranscript = MutableStateFlow("")
    val currentTranscript: StateFlow<String> = _currentTranscript

    private var awaitingCommand = false
    private var wakeModeOn = false

    init {
        voiceSynthesizer.initialize { }
        scope.launch {
            wakeWordDetector.wakeWordDetected.collect { detected ->
                if (detected && !awaitingCommand) onWakeWordDetected()
            }
        }
        scope.launch {
            voiceRecognizer.voiceResults.collect { result -> handleVoiceResult(result) }
        }
        scope.launch {
            voiceSynthesizer.events.collect { event ->
                when (event) {
                    is TTSEvent.Started -> _isSpeaking.value = true
                    is TTSEvent.Completed -> _isSpeaking.value = false
                    is TTSEvent.Error -> _isSpeaking.value = false
                }
            }
        }
    }

    suspend fun startWakeWordDetection() {
        if (preferencesManager.wakeWordEnabled.first()) {
            wakeModeOn = true
            wakeWordDetector.startDetection()
        }
    }

    fun stopWakeWordDetection() {
        wakeModeOn = false
        awaitingCommand = false
        wakeWordDetector.stopDetection()
    }

    fun startListening() {
        _isListening.value = true
        voiceRecognizer.startListening("en-IN")
    }

    fun stopListening() {
        _isListening.value = false
        voiceRecognizer.stopListening()
        _currentTranscript.value = ""
    }

    fun speak(text: String) {
        scope.launch {
            val language = preferencesManager.ttsLanguage.first()
            val speed = preferencesManager.ttsSpeed.first()
            voiceSynthesizer.speak(text, language, speed)
        }
    }

    fun speakWithCartesia(text: String) {
        scope.launch {
            val language = preferencesManager.ttsLanguage.first()
            aiManager.synthesizeSpeech(text, language).fold(
                onSuccess = { audioPlayer.playAudio(it); _isSpeaking.value = true },
                onFailure = { speak(text) }
            )
        }
    }

    fun stopSpeaking() {
        voiceSynthesizer.stop()
        audioPlayer.stop()
        _isSpeaking.value = false
    }

    private fun onWakeWordDetected() {
        awaitingCommand = true
        wakeWordDetector.stopDetection()
        scope.launch {
            speak("Yes?")
            delay(1200)
            startListening()
        }
    }

    private fun resumeWakeWord() {
        awaitingCommand = false
        _isListening.value = false
        if (wakeModeOn) scope.launch { delay(500); wakeWordDetector.startDetection() }
    }

    private fun handleVoiceResult(result: VoiceResult) {
        if (!awaitingCommand) return
        when (result) {
            is VoiceResult.Success -> {
                _currentTranscript.value = result.text
                val cmd = result.text.lowercase().replace("hey maya", "").replace("maya", "").trim()
                if (cmd.isBlank()) {
                    scope.launch { delay(300); startListening() }
                } else {
                    processVoiceCommand(cmd)
                }
            }
            is VoiceResult.Partial -> _currentTranscript.value = result.text
            is VoiceResult.Error -> resumeWakeWord()
            else -> {}
        }
    }

    private fun processVoiceCommand(command: String) {
        scope.launch {
            val cmdReply = runPhoneCommand(command)
            if (cmdReply != null) {
                speak(cmdReply)
                delay(2000)
                resumeWakeWord()
                return@launch
            }
            aiManager.sendMessage(command).fold(
                onSuccess = { response ->
                    if (preferencesManager.ttsEnabled.first()) speak(response.take(500))
                },
                onFailure = { speak("Sorry, I encountered an error: ${it.message}") }
            )
            delay(3000)
            resumeWakeWord()
        }
    }

    private fun runPhoneCommand(raw: String): String? {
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
                    context.startActivity(
                        Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    return "Calling $number"
                }
                return "Say the number too"
            }
            val appName = when {
                text.startsWith("open ") -> text.removePrefix("open ").trim()
                text.startsWith("launch ") -> text.removePrefix("launch ").trim()
                else -> null
            }
            if (appName != null) {
                val pm = context.packageManager
                val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                val app = apps.firstOrNull { pm.getApplicationLabel(it).toString().lowercase() == appName }
                    ?: apps.firstOrNull { appName in pm.getApplicationLabel(it).toString().lowercase() }
                    ?: return "I could not find an app called $appName"
                val launch = pm.getLaunchIntentForPackage(app.packageName)
                    ?: return "That app cannot be opened"
                context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return "Opening ${pm.getApplicationLabel(app)}"
            }
        } catch (e: Exception) {
            return "Command failed: ${e.message}"
        }
        return null
    }

    fun destroy() {
        stopListening()
        stopWakeWordDetection()
        voiceRecognizer.destroy()
        voiceSynthesizer.shutdown()
        audioPlayer.stop()
    }
}