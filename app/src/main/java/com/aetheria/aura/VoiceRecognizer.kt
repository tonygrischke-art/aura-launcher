package com.aetheria.aura

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Hands-free voice capture with NO system dialog.
 *
 * The old path launched ACTION_RECOGNIZE_SPEECH, which always pops the Google
 * speech UI (and a chooser when several recognizers exist). This wrapper drives
 * the SpeechRecognizer service directly, so the launcher stays on screen and
 * the orb shows the listening state instead.
 *
 * Contract: call start() from the main thread; results arrive on the main
 * thread. A recognition session is one utterance: it ends on a result or an
 * error, and the caller taps the mic again for the next one.
 */
class VoiceRecognizer(private val context: Context) {

    companion object {
        private const val TAG = "AURA_VOICE"
    }

    private var recognizer: SpeechRecognizer? = null

    /** True from start() until a result, an error, or stop(). */
    var listening: Boolean = false
        private set

    /** Live partial text while the user speaks. */
    var onPartial: ((String) -> Unit)? = null
    /** Final utterance text (best confidence alternative). */
    var onResult: ((String) -> Unit)? = null
    /** Human-readable failure text ready to show in chat status. */
    var onError: ((String) -> Unit)? = null
    /** Fired when the recognizer begins actually hearing (mic open). */
    var onReady: (() -> Unit)? = null
    /** Fired on every listening state change, in both directions. */
    var onListeningChanged: ((Boolean) -> Unit)? = null

    val isAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(context)

    fun start() {
        if (listening) return
        if (!isAvailable) {
            onError?.invoke("No speech service on this device")
            return
        }
        teardownRecognizer()
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                listening = true
                onListeningChanged?.invoke(true)
                onReady?.invoke()
            }

            override fun onBeginningOfSpeech() = Unit

            override fun onRmsChanged(rmsDB: Float) {
                // Real mic level for the orb's animation (Chat102).
                com.aetheria.aura.SpeechLevel.micLevel =
                    com.aetheria.aura.SpeechLevel.normalizeRms(rmsDB)
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                // mic closed; result or error follows
            }

            override fun onError(error: Int) {
                listening = false
                com.aetheria.aura.SpeechLevel.micLevel = 0f
                onListeningChanged?.invoke(false)
                Log.i(TAG, "onError code=$error")
                onError?.invoke(describe(error))
                teardownRecognizer()
            }

            override fun onResults(results: Bundle?) {
                listening = false
                com.aetheria.aura.SpeechLevel.micLevel = 0f
                onListeningChanged?.invoke(false)
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                // Chat23 FIX 3: log the raw transcript for the contact evidence.
                Log.i(TAG, "raw transcript: '$text'")
                teardownRecognizer()
                if (!text.isNullOrEmpty()) onResult?.invoke(text)
                else onError?.invoke("I didn't catch that")
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                if (!partial.isNullOrEmpty()) onPartial?.invoke(partial)
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        Log.i(TAG, "startListening (no dialog)")
        sr.startListening(intent)
    }

    /** Cancel the session without reporting an error (user tapped stop). */
    fun stop() {
        listening = false
        com.aetheria.aura.SpeechLevel.micLevel = 0f
        onListeningChanged?.invoke(false)
        try {
            recognizer?.cancel()
        } catch (_: Exception) {
        }
        teardownRecognizer()
    }

    fun destroy() {
        stop()
    }

    private fun teardownRecognizer() {
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private fun describe(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "I couldn't hear anything"
        SpeechRecognizer.ERROR_CLIENT -> "Voice capture failed to start"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied"
        SpeechRecognizer.ERROR_NETWORK -> "Voice needs the network right now"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "The voice service timed out"
        SpeechRecognizer.ERROR_NO_MATCH -> "I didn't catch that"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "I'm still listening to the last try"
        SpeechRecognizer.ERROR_SERVER -> "The voice service had an error"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't hear you in time"
        else -> "Voice capture failed (code $code)"
    }
}