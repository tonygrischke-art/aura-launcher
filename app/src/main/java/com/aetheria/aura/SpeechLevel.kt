package com.aetheria.aura

/**
 * SpeechLevel — process-wide, real audio-state feed for the orb's animation.
 *
 *  VoiceRecognizer writes micLevel on every onRmsChanged (normalized 0..1,
 *  smoothed RMS of the live mic) and back to 0 when the session ends.
 *  Commands.speak flips ttsSpeaking true/false from a real TextToSpeech
 *  utterance-progress listener.
 *
 *  The floating orb reads both every frame, so the ribbons react to the
 *  actual voice/TTS state instead of a wall clock. TextToSpeech exposes no
 *  amplitude of its own — TTS drives a "speaking" pulse, mic drives a real
 *  level.
 */
object SpeechLevel {
    /** Normalized live mic level 0..1. 0 when no session is active. */
    @Volatile
    var micLevel: Float = 0f

    /** True while TextToSpeech is actually speaking an utterance. */
    @Volatile
    var ttsSpeaking: Boolean = false

    /** Normalize Android's rmsDB (roughly -2..-45) into 0..1. */
    fun normalizeRms(rmsDb: Float): Float =
        ((rmsDb + 45f) / 43f).coerceIn(0f, 1f)
}
