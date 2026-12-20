package com.maya.ai.ai.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class WakeWordDetector(
    private val voiceRecognizer: VoiceRecognizer,
    private val wakeWords: List<String> = listOf("hey maya", "maya", "ok maya")
) {
    private val scope = CoroutineScope(Dispatchers.Main)
    private var detectionJob: Job? = null

    private val _wakeWordDetected = MutableStateFlow(false)
    val wakeWordDetected: StateFlow<Boolean> = _wakeWordDetected

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening

    fun startDetection() {
        if (_isListening.value) return
        _isListening.value = true

        detectionJob = scope.launch {
            voiceRecognizer.voiceResults.collect { result ->
                if (!_isListening.value) return@collect
                when (result) {
                    is VoiceResult.Success -> {
                        checkForWakeWord(result.text)
                        delay(300)
                        if (_isListening.value) voiceRecognizer.startListening("en-IN")
                    }
                    is VoiceResult.Partial -> checkForWakeWord(result.text)
                    is VoiceResult.Error -> {
                        if (!result.message.contains("permission", ignoreCase = true)) {
                            delay(1000)
                            if (_isListening.value) voiceRecognizer.startListening("en-IN")
                        }
                    }
                    else -> {}
                }
            }
        }
        voiceRecognizer.startListening("en-IN")
    }

    fun stopDetection() {
        _isListening.value = false
        detectionJob?.cancel()
        detectionJob = null
        voiceRecognizer.stopListening()
        _wakeWordDetected.value = false
    }

    private fun checkForWakeWord(text: String) {
        val normalizedText = text.lowercase().trim()
        val detected = wakeWords.any { normalizedText.contains(it) }
        if (detected && !_wakeWordDetected.value) {
            _wakeWordDetected.value = true
            scope.launch {
                delay(3000)
                _wakeWordDetected.value = false
            }
        }
    }

    fun destroy() {
        stopDetection()
    }
}
