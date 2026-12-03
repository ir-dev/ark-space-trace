package ark.spacetrace.app.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * "Read it to me". Uses an on-device voice only: a voice that needs a network connection, or whose
 * data are not installed, is never chosen, so narration works offline and sends nothing anywhere.
 * When no such voice exists the app shows the text and says reading aloud is unavailable.
 * One utterance at a time (QUEUE_FLUSH): narration never overlaps itself.
 */
class Narrator(context: Context) {

    data class State(
        val ready: Boolean = false,
        /** False when the device has no offline English voice; the text is shown instead. */
        val available: Boolean = false,
        val speakingId: String? = null,
        /** Character range of the word being spoken, for highlighting (Android 8+). */
        val range: IntRange? = null,
        val voiceName: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) configure() else _state.value = State(ready = true, available = false)
        }
    }

    private fun configure() {
        val engine = tts ?: return
        val voice = pickOfflineVoice(engine.voices.orEmpty())
        if (voice == null) {
            _state.value = State(ready = true, available = false)
            return
        }
        engine.voice = voice
        engine.setSpeechRate(0.9f)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) { _state.value = _state.value.copy(speakingId = id, range = null) }
            override fun onDone(id: String) { if (_state.value.speakingId == id) _state.value = _state.value.copy(speakingId = null, range = null) }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String) { _state.value = _state.value.copy(speakingId = null, range = null) }
            override fun onStop(id: String, interrupted: Boolean) { if (_state.value.speakingId == id) _state.value = _state.value.copy(speakingId = null, range = null) }
            override fun onRangeStart(id: String, start: Int, end: Int, frame: Int) {
                if (_state.value.speakingId == id) _state.value = _state.value.copy(range = start until end)
            }
        })
        _state.value = State(ready = true, available = true, voiceName = voice.name)
    }

    fun speak(id: String, text: String) {
        val engine = tts ?: return
        if (!_state.value.available) return
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    fun stop() {
        tts?.stop()
        _state.value = _state.value.copy(speakingId = null, range = null)
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
    }

    companion object {
        /** English voices that work offline and are installed, best quality first. */
        fun pickOfflineVoice(voices: Set<Voice>): Voice? = voices
            .filter { it.locale.language == Locale.ENGLISH.language }
            .filter { !it.isNetworkConnectionRequired }
            .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
            .sortedWith(compareByDescending<Voice> { it.quality }.thenBy { if (it.locale.country == "GB" || it.locale.country == "US") 0 else 1 })
            .firstOrNull()
    }
}
