package com.cellclaw.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.cellclaw.config.AppConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VoiceManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appConfig: AppConfig
) {
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var initialized = false

    /** 待 TTS 就绪后播放的试听文本 */
    @Volatile
    private var pendingPreview: String? = null

    private val _isTtsReady = MutableStateFlow(false)
    val isTtsReady: StateFlow<Boolean> = _isTtsReady.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    data class Recognition(val text: String, val purpose: String)

    private val _recognitions = MutableSharedFlow<Recognition>(extraBufferCapacity = 8)
    val recognitions: SharedFlow<Recognition> = _recognitions.asSharedFlow()

    @Volatile
    private var currentPurpose: String = "chat"

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    fun initialize() {
        if (initialized) return
        initialized = true
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Log.w(TAG, "Speech recognition not available on this device")
        }

        tts = TextToSpeech(context) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            _isTtsReady.value = ttsReady
            if (ttsReady) {
                tts?.language = Locale.getDefault()
                applySpeechSettings()
                pendingPreview?.let { text ->
                    pendingPreview = null
                    speak(text)
                }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }
                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                    }
                    @Deprecated("Deprecated in API")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                    }
                })
                Log.d(TAG, "TTS initialized successfully")
            } else {
                pendingPreview = null
                Log.e(TAG, "TTS initialization failed")
            }
        }
    }

    /** 把用户设置的语速与音调应用到当前 TTS 引擎 */
    fun applySpeechSettings() {
        if (!ttsReady) return
        tts?.setSpeechRate(appConfig.ttsSpeechRate)
        tts?.setPitch(appConfig.ttsPitch)
    }

    fun setSpeechRate(rate: Float) {
        appConfig.ttsSpeechRate = rate
        applySpeechSettings()
    }

    fun setPitch(pitch: Float) {
        appConfig.ttsPitch = pitch
        applySpeechSettings()
    }

    /** 试听当前音色：TTS 未就绪时先排队，就绪后自动播放 */
    fun previewSpeech(text: String) {
        initialize()
        if (ttsReady && tts != null) {
            applySpeechSettings()
            speak(text)
        } else {
            pendingPreview = text
        }
    }

    fun startListening(purpose: String = "chat") {
        if (_isListening.value) return
        currentPurpose = purpose

        try {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                    Log.d(TAG, "Ready for speech")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    _isListening.value = false
                }
                override fun onError(error: Int) {
                    _isListening.value = false
                    Log.w(TAG, "Recognition error: $error")
                }
                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()
                    if (!text.isNullOrBlank()) {
                        _recognitions.tryEmit(Recognition(text, currentPurpose))
                        Log.d(TAG, "Recognized: $text")
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            _isListening.value = false
            Log.e(TAG, "Failed to start listening: ${e.message}")
        }
    }

    fun stopListening() {
        try {
            speechRecognizer?.stopListening()
            _isListening.value = false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop listening: ${e.message}")
        }
    }

    fun speak(text: String) {
        if (!ttsReady) {
            Log.w(TAG, "TTS not ready")
            return
        }
        val utteranceId = "cellclaw_${System.currentTimeMillis()}"
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, utteranceId)
    }

    fun stopSpeaking() {
        tts?.stop()
        _isSpeaking.value = false
    }

    fun destroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        tts?.shutdown()
        tts = null
        ttsReady = false
        _isTtsReady.value = false
        pendingPreview = null
        initialized = false
        _isListening.value = false
        _isSpeaking.value = false
    }

    companion object {
        private const val TAG = "VoiceManager"
    }
}
