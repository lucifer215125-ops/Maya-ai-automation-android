package com.maya.ai.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class VoiceRecognizer(private val context: Context) {

    private var speechRecognizer: SpeechRecognizer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var listening = false

    private val _voiceResults = MutableSharedFlow<VoiceResult>(extraBufferCapacity = 64)
    val voiceResults: Flow<VoiceResult> = _voiceResults.asSharedFlow()

    fun startListening(language: String = "en-IN") {
        mainHandler.post {
            if (listening) return@post
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _voiceResults.tryEmit(VoiceResult.Error("Speech recognition not available"))
                return@post
            }
            speechRecognizer?.destroy()
            listening = true
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { _voiceResults.tryEmit(VoiceResult.Ready) }
                    override fun onBeginningOfSpeech() { _voiceResults.tryEmit(VoiceResult.SpeechStarted) }
                    override fun onRmsChanged(rmsdB: Float) { _voiceResults.tryEmit(VoiceResult.RmsChanged(rmsdB)) }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { _voiceResults.tryEmit(VoiceResult.SpeechEnded) }
                    override fun onError(error: Int) {
                        listening = false
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                            SpeechRecognizer.ERROR_CLIENT -> "Client side error"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Insufficient permissions"
                            SpeechRecognizer.ERROR_NETWORK -> "Network error"
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout"
                            SpeechRecognizer.ERROR_NO_MATCH -> "No match found"
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "RecognitionService busy"
                            SpeechRecognizer.ERROR_SERVER -> "Server error"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech input"
                            else -> "Unknown error: $error"
                        }
                        _voiceResults.tryEmit(VoiceResult.Error(msg))
                    }
                    override fun onResults(results: Bundle?) {
                        listening = false
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val confidence = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                        if (!matches.isNullOrEmpty()) {
                            _voiceResults.tryEmit(VoiceResult.Success(matches[0], confidence?.getOrNull(0) ?: 0f, matches))
                        } else {
                            _voiceResults.tryEmit(VoiceResult.Error("No results"))
                        }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        if (!matches.isNullOrEmpty()) _voiceResults.tryEmit(VoiceResult.Partial(matches[0]))
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                }
                startListening(intent)
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            listening = false
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
            speechRecognizer = null
        }
    }

    fun destroy() = stopListening()
}

sealed class VoiceResult {
    object Ready : VoiceResult()
    object SpeechStarted : VoiceResult()
    object SpeechEnded : VoiceResult()
    data class RmsChanged(val rmsdB: Float) : VoiceResult()
    data class Success(val text: String, val confidence: Float, val alternatives: List<String>) : VoiceResult()
    data class Partial(val text: String) : VoiceResult()
    data class Error(val message: String) : VoiceResult()
}