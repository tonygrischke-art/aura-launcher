package com.aetheria.aura.wakeWord

import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import com.sherpa_onnx.KeywordSpotter
import com.sherpa_onnx.OnlineStream
import java.io.File

/**
 * Keyword Spotter for "Hey Eve" wake word.
 * Uses sherpa-onnx KeywordSpotter with a zipformer English model.
 * 
 * Model files needed (must be placed in assets or appropriate directory):
 * - tokens.txt: Vocabulary file from the zipformer model
 * - encoder-*.onnx: Encoder model
 * - decoder-*.onnx: Decoder model  
 * - joiner-*.onnx: Joiner model
 * - keywords.txt: List of keywords to spot (one per line)
 * 
 * To generate keyword tokens from the model, use:
 *   sherpa_onnx.text2token(["HEY EVE"], tokens="path/to/tokens.txt")
 * 
 * The keywords_threshold controls sensitivity (0.0-1.0, lower = more sensitive).
 */
class WakeWordService : Service() {

    companion object {
        private const val TAG = "WakeWordService"
        // Keyword score - how strongly the model must match the keyword
        const val KEYWORDS_SCORE = 1.0f
        // Keyword threshold - sensitivity (lower = more sensitive, typical 0.25-0.5)
        const val KEYWORDS_THRESHOLD = 0.3f
        // Audio sample rate (16kHz is standard for sherpa-onnx)
        const val SAMPLE_RATE = 16000
        // Feature dimension (80 is standard for MFCC)
        const val FEATURE_DIM = 80
    }

    // Model file paths - these should be assets or raw resource paths
    // TODO: Replace with actual model paths bundled with the app
    private lateinit var kws: KeywordSpotter
    private lateinit var stream: OnlineStream
    private var isListening = false
    private var lastKeywordTime = 0L
    
    // Minimum time between keyword detections (prevents rapid-firing)
    private val minKeywordInterval = 1500L // 1.5 seconds

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // Initialize KeywordSpotter with model files
        initKeywordSpotter()
    }

    private fun initKeywordSpotter() {
        try {
            // Model paths - assets:// prefix for app assets
            // These models should be bundled with the app during build
            val modelDir = "sherpa-onnx-kws-zipformer-wenetspeech-3.3M-2024-01-01-mobile"
            
            kws = KeywordSpotter(
                // Path to tokens.txt from the zipformer model
                // This file maps word pieces to token IDs
                tokens = assets.openFd("${modelDir}/tokens.txt").absolutePath,
                
                // Encoder ONNX model
                encoder = assets.openFd("${modelDir}/encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx").absolutePath,
                
                // Decoder ONNX model  
                decoder = assets.openFd("${modelDir}/decoder-epoch-12-avg-2-chunk-16-left-64.onnx").absolutePath,
                
                // Joiner ONNX model
                joiner = assets.openFd("${modelDir}/joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx").absolutePath,
                
                // Keywords file listing the words/phrases to spot
                // This should contain "HEY EVE" on one line
                keywords_file = assets.openFd("${modelDir}/test_wavs/test_keywords.txt").absolutePath,
                
                // Configuration options
                num_threads = 2,
                sample_rate = SAMPLE_RATE,
                feature_dim = FEATURE_DIM,
                keywords_score = KEYWORDS_SCORE,
                keywords_threshold = KEYWORDS_THRESHOLD,
                provider = "cpu",
            )
            
            stream = kws.create_stream()
            Log.i(TAG, "KeywordSpotter initialized successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize KeywordSpotter", e)
            // Model files not found - will retry when available
        }
    }

    /**
     * Start listening for the wake word.
     * Should be called when the launcher is visible.
     */
    fun startListening() {
        isListening = true
        lastKeywordTime = 0
        Log.i(TAG, "Started keyword spotting")
    }

    /**
     * Stop listening for the wake word.
     */
    fun stopListening() {
        isListening = false
        if (kws.is_ready(stream)) {
            kws.reset_stream(stream)
        }
        Log.i(TAG, "Stopped keyword spotting")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        
        // If intent contains audio data, process it
        if (intent != null) {
            val audioData = intent.getByteArrayExtra("audio_buffer")
            if (audioData != null && isListening && kws != null) {
                processAudio(audioData)
            }
        }
        
        return START_STICKY
    }

    private fun processAudio(audioBytes: ByteArray) {
        if (kws == null || !kws.is_ready(stream)) {
            Log.w(TAG, "KeywordSpotter not ready, skipping audio")
            return
        }
        
        // Convert bytes to short array (assuming 16-bit PCM at 16kHz)
        val sampleRate = SAMPLE_RATE
        val numSamples = audioBytes.size / 2
        val audioShort = java.util.ByteBuffer.wrap(audioBytes)
            .order(java.ByteOrder.LITTLE_ENDIAN)
            .shortArray()
        
        // Trim to actual number of samples
        val trimmedAudio = if (audioBytes.size % 2 == 0) {
            audioShort.copyOfRange(0, numSamples)
        } else {
            java.util.Arrays.copyOf(audioShort, numSamples * 2)
        }
        
        // Feed audio to the keyword spotter
        kws.accept_waveform(sampleRate, stream, trimmedAudio)
        
        // Check for keyword detection
        if (kws.is_ready(stream)) {
            kws.decode_stream(stream)
            val result = kws.get_result(stream)
            
            if (result.isNotEmpty()) {
                val now = System.currentTimeMillis()
                if (lastKeywordTime == 0 || now - lastKeywordTime > minKeywordInterval) {
                    lastKeywordTime = now
                    Log.i(TAG, "Wake word detected: $result")
                    
                    // Trigger the orb to go to listening state
                    // and start the STT pipeline
                    onWakeWordDetected(result)
                }
            }
        }
        
        // Reset stream for next detection
        kws.reset_stream(stream)
    }

    private fun onWakeWordDetected(keyword: String) {
        // Orb goes to listening state
        // Start STT (Speech-to-Text)
        // After STT result, either chat or reset
        
        Log.i(TAG, "Processing wake word: $keyword")
        
        // TODO: Integrate with orb state and STT
        // - Orb goes to listening
        // - Start STT
        // - On STT result: chat with Eve
    }
}