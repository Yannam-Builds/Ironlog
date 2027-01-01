package com.ironlog.app.services

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.ironlog.app.domain.cardio.*
import java.util.Locale

/** Cursor is seeded on attach, enable and unit change: old boundaries are never replayed. */
class CardioVoiceCursor {
    private var initialized = false
    private var unit: CardioDistanceUnit? = null
    private var count = 0
    fun reset() { initialized = false }
    fun advance(selected: CardioDistanceUnit, completed: Int): List<Int> {
        if (!initialized || unit != selected || completed < count) {
            initialized = true; unit = selected; count = completed; return emptyList()
        }
        val fresh = if (completed > count) (count + 1..completed).toList() else emptyList()
        count = completed
        return fresh
    }
}

/** Fakeable speech boundary: tests do not need an installed engine or audio device. */
interface CardioSpeechAdapter {
    val available: Boolean
    fun speak(text: String)
    fun stop()
    fun close()
}

class CardioVoiceAnnouncements(private val engine: CardioSpeechAdapter) {
    private val cursor = CardioVoiceCursor()
    private var enabled = false
    private var closed = false
    fun setEnabled(value: Boolean) {
        if (closed || enabled == value) return
        enabled = value; cursor.reset()
        if (!value) engine.stop()
    }
    fun progress(analysis: CardioRouteAnalysis, unit: CardioDistanceUnit) {
        if (closed) return
        val completed = (if (unit == CardioDistanceUnit.KILOMETERS) analysis.kilometerSplits else analysis.mileSplits).count { it.complete }
        val fresh = cursor.advance(unit, completed)
        if (enabled && engine.available) fresh.forEach { engine.speak("$it ${if (unit == CardioDistanceUnit.KILOMETERS) "kilometers" else "miles"} completed") }
    }
    fun transition(command: CardioCommandType) {
        if (closed || !enabled || !engine.available) return
        when (command) { CardioCommandType.AUTO_PAUSE -> engine.speak("Activity automatically paused")
            CardioCommandType.AUTO_RESUME -> engine.speak("Activity resumed")
            else -> Unit }
    }
    fun close() { if (!closed) { closed = true; enabled = false; cursor.reset(); engine.stop(); engine.close() } }
}

enum class CardioVoiceAvailability { OFF, INITIALIZING, AVAILABLE, UNAVAILABLE }

/** Service-owned local speech; network voices are never selected and recording never depends on speech. */
class CardioVoiceCoach(context: Context, private val onAvailability: (CardioVoiceAvailability) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                runCatching { tts?.stop() }; pending.clear(); releaseFocus()
            }
        }.build()
    private var tts: TextToSpeech? = null
    private var enabled = false
    private var ready = false
    private var closed = false
    private var utterance = 0L
    private val pending = mutableSetOf<String>()
    private val announcements = CardioVoiceAnnouncements(object : CardioSpeechAdapter {
        override val available: Boolean get() = ready
        override fun speak(text: String) = this@CardioVoiceCoach.speak(text)
        override fun stop() { runCatching { tts?.stop() }; pending.clear(); releaseFocus() }
        override fun close() { runCatching { tts?.shutdown() }; tts = null }
    })
    private var availability = CardioVoiceAvailability.OFF
    init {
        try {
            tts = TextToSpeech(context.applicationContext) { result -> main.post { initialized(result) } }
        } catch (_: Exception) { availability = CardioVoiceAvailability.UNAVAILABLE }
    }
    private fun initialized(result: Int) {
        if (closed) return
        val engine = tts ?: return
        try {
            val voice = if (result == TextToSpeech.SUCCESS) engine.voices.orEmpty().filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() && it.locale.language == Locale.ENGLISH.language }
                .sortedWith(compareByDescending<android.speech.tts.Voice> { it.locale.language == Locale.getDefault().language }
                    .thenByDescending { it.locale.language == Locale.ENGLISH.language }.thenBy { it.name }).firstOrNull() else null
            ready = voice != null && engine.setVoice(voice) == TextToSpeech.SUCCESS
            if (ready) {
                engine.setAudioAttributes(attributes)
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) { main.post { completed(utteranceId) } }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) { main.post { completed(utteranceId) } }
                    @Deprecated("Framework callback") override fun onError(utteranceId: String?) { main.post { speechFailed(utteranceId) } }
                })
            }
        } catch (_: Exception) { ready = false }
        availability = if (ready) CardioVoiceAvailability.AVAILABLE else CardioVoiceAvailability.UNAVAILABLE
        publishAvailability()
    }
    fun setEnabled(value: Boolean) {
        if (enabled == value) return
        enabled = value; announcements.setEnabled(value)
        if (!value) { runCatching { tts?.stop() }; pending.clear(); releaseFocus() }
        publishAvailability()
    }
    private fun publishAvailability() = onAvailability(if (!enabled) CardioVoiceAvailability.OFF else if (ready) CardioVoiceAvailability.AVAILABLE
        else if (availability == CardioVoiceAvailability.UNAVAILABLE) CardioVoiceAvailability.UNAVAILABLE else CardioVoiceAvailability.INITIALIZING)
    fun progress(analysis: CardioRouteAnalysis, unit: CardioDistanceUnit) = announcements.progress(analysis, unit)
    fun transition(command: CardioCommandType) = announcements.transition(command)
    private fun speak(text: String) {
        if (closed || !enabled || !ready) return
        try {
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
            val id = "cardio-${++utterance}"
            pending += id
            if (tts?.speak(text, TextToSpeech.QUEUE_ADD, null, id) != TextToSpeech.SUCCESS) {
                completed(id); ready = false; availability = CardioVoiceAvailability.UNAVAILABLE; publishAvailability()
            }
            main.postDelayed({ if (id in pending) { runCatching { tts?.stop() }; pending.clear(); releaseFocus() } }, 30000L)
        } catch (_: Exception) { pending.clear(); releaseFocus(); ready = false; availability = CardioVoiceAvailability.UNAVAILABLE; publishAvailability() }
    }
    private fun speechFailed(id: String?) {
        completed(id); pending.clear(); runCatching { tts?.stop() }; releaseFocus()
        ready = false; availability = CardioVoiceAvailability.UNAVAILABLE; publishAvailability()
    }
    private fun completed(id: String?) { pending.remove(id); if (pending.isEmpty()) releaseFocus() }
    private fun releaseFocus() { runCatching { audio.abandonAudioFocusRequest(focus) } }
    fun close() {
        closed = true; enabled = false; announcements.close(); pending.clear()
        runCatching { tts?.stop(); tts?.shutdown() }; tts = null; releaseFocus()
        onAvailability(CardioVoiceAvailability.OFF)
    }
}
