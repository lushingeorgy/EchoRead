package com.echoread.app.tts

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import java.util.Locale

/**
 * Thin wrapper around the platform TextToSpeech engine (free, on-device).
 * All callbacks are delivered on the main thread.
 */
class TtsController(
    context: Context,
    private val onUtteranceDone: (String) -> Unit,
    private val onInit: (Boolean) -> Unit
) {
    companion object {
        private const val TAG = "TtsController"
    }

    private var tts: TextToSpeech? = null
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    var isReady: Boolean = false
        private set

    /** Utterance id currently being spoken (for cancel-callback filtering). */
    @Volatile
    private var currentUtteranceId: String? = null
    private var rate = 1.0f

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val ok = status == TextToSpeech.SUCCESS
            if (ok) {
                val lang = Locale.getDefault()
                val res = tts?.setLanguage(lang)
                if (res == TextToSpeech.LANG_MISSING_DATA ||
                    res == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    Log.w(TAG, "Language $lang not supported by the TTS engine")
                }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) = notifyDone(utteranceId)
                    override fun onError(utteranceId: String?) = notifyDone(utteranceId)
                })
            }
            isReady = ok
            handler.post { onInit(ok) }
        }
    }

    private fun notifyDone(utteranceId: String?) {
        // Ignore callbacks for utterances we already replaced (QUEUE_FLUSH
        // cancels fire asynchronously; without this guard the player would
        // advance twice on every skip).
        if (utteranceId == null || utteranceId == currentUtteranceId) {
            handler.post { onUtteranceDone(utteranceId ?: "") }
        }
    }

    fun speak(text: String, utteranceId: String) {
        val t = tts ?: return
        if (!isReady) return
        currentUtteranceId = utteranceId
        t.setSpeechRate(rate)
        val result = t.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), utteranceId)
        if (result == TextToSpeech.ERROR) {
            Log.w(TAG, "speak() failed for $utteranceId")
            handler.post { onUtteranceDone(utteranceId) }
        }
    }

    fun stop() {
        currentUtteranceId = null
        tts?.stop()
    }

    fun setRate(r: Float) {
        rate = r.coerceIn(0.5f, 2.0f)
        tts?.setSpeechRate(rate)
    }

    fun voices(): List<Voice> = tts?.voices?.toList() ?: emptyList()

    /** Selects a voice by name; null restores the engine default. */
    fun setVoice(name: String?) {
        val t = tts ?: return
        if (!isReady) return
        val all = t.voices ?: return
        if (name == null) {
            // Platform bug (API 21..34+): TextToSpeech.setVoice(null) throws
            // NPE — the framework dereferences the voice without a null check.
            // Restore the engine's default voice explicitly instead.
            t.defaultVoice?.let { t.voice = it }
            return
        }
        all.find { it.name == name }?.let { t.voice = it }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        isReady = false
    }
}