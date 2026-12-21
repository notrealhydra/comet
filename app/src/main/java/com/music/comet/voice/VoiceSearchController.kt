package com.music.comet.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

enum class VoiceSearchError {
    PERMISSION_DENIED,
    SERVICE_UNAVAILABLE,
    NO_NETWORK,
    NO_SPEECH,
    UNKNOWN,
}

sealed interface VoiceSearchState {
    data object Idle : VoiceSearchState
    data class Listening(val partial: String = "") : VoiceSearchState
    data class Result(val query: String) : VoiceSearchState
    data class Error(val reason: VoiceSearchError) : VoiceSearchState
}

/** Pure mapping helpers kept separate from Android framework objects for unit testing. */
object VoiceSearchLogic {
    fun mapRecognizerError(errorCode: Int): VoiceSearchError = when (errorCode) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceSearchError.PERMISSION_DENIED
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        -> VoiceSearchError.NO_NETWORK
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
        -> VoiceSearchError.NO_SPEECH
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
        -> VoiceSearchError.SERVICE_UNAVAILABLE
        else -> VoiceSearchError.UNKNOWN
    }

    fun pickBestTranscript(matches: List<String>?): String? =
        matches
            ?.asSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }

    /** Builds a clean search query from `MEDIA_PLAY_FROM_SEARCH` extras. */
    fun extractPlayFromSearchQuery(
        rawQuery: String?,
        mediaTitle: String?,
        mediaArtist: String?,
        mediaAlbum: String?,
    ): String {
        val direct = rawQuery?.trim().orEmpty()
        if (direct.isNotEmpty()) return direct
        val title = mediaTitle?.trim().orEmpty()
        val artist = mediaArtist?.trim().orEmpty()
        val album = mediaAlbum?.trim().orEmpty()
        return listOf(title, artist).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { album }
    }
}

/**
 * Lifecycle-safe wrapper around Android's [SpeechRecognizer].
 * All [SpeechRecognizer] calls are marshaled onto the main thread.
 */
class AndroidVoiceSearchSession(
    context: Context,
    private val onStateChange: (VoiceSearchState) -> Unit,
    private val onQueryRecognized: (String) -> Unit,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false

    fun start(locale: Locale = Locale.getDefault()) {
        runOnMain {
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                active = false
                onStateChange(VoiceSearchState.Error(VoiceSearchError.SERVICE_UNAVAILABLE))
                return@runOnMain
            }
            stopInternal(notifyIdle = false)
            active = true
            onStateChange(VoiceSearchState.Listening())

            val instance = runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
            if (instance == null) {
                active = false
                onStateChange(VoiceSearchState.Error(VoiceSearchError.SERVICE_UNAVAILABLE))
                return@runOnMain
            }
            recognizer = instance
            instance.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (active) onStateChange(VoiceSearchState.Listening())
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit

                override fun onError(error: Int) {
                    if (!active) return
                    active = false
                    val mapped = VoiceSearchLogic.mapRecognizerError(error)
                    destroyRecognizerOnly()
                    onStateChange(VoiceSearchState.Error(mapped))
                }

                override fun onResults(results: Bundle?) {
                    if (!active) return
                    active = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = VoiceSearchLogic.pickBestTranscript(matches)
                    destroyRecognizerOnly()
                    if (text == null) {
                        onStateChange(VoiceSearchState.Error(VoiceSearchError.NO_SPEECH))
                    } else {
                        onStateChange(VoiceSearchState.Result(text))
                        onQueryRecognized(text)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!active) return
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val partial = VoiceSearchLogic.pickBestTranscript(matches).orEmpty()
                    onStateChange(VoiceSearchState.Listening(partial))
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            runCatching {
                instance.startListening(intent)
            }.onFailure {
                active = false
                destroyRecognizerOnly()
                onStateChange(VoiceSearchState.Error(VoiceSearchError.SERVICE_UNAVAILABLE))
            }
        }
    }

    fun cancel() {
        runOnMain { stopInternal(notifyIdle = true) }
    }

    fun release() {
        runOnMain { stopInternal(notifyIdle = false) }
    }

    private fun stopInternal(notifyIdle: Boolean) {
        active = false
        val current = recognizer
        recognizer = null
        if (current != null) {
            runCatching { current.cancel() }
            runCatching { current.destroy() }
        }
        if (notifyIdle) onStateChange(VoiceSearchState.Idle)
    }

    private fun destroyRecognizerOnly() {
        val current = recognizer
        recognizer = null
        if (current != null) {
            runCatching { current.destroy() }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else mainHandler.post(block)
    }
}
