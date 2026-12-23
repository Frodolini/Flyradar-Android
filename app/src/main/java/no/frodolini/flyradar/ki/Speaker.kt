package no.frodolini.flyradar.ki

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** Les tekst høgt med den norske røysta i telefonen. Gratis, og går ikkje over nettet via oss. */
class Speaker(context: Context) {
    /** true når telefonen har ei norsk røyst. */
    var ready by mutableStateOf(false); private set
    var speaking by mutableStateOf(false); private set

    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val t = tts
            if (status == TextToSpeech.SUCCESS && t != null) {
                // Få telefonar har nynorsk røyst, så me brukar den norske som finst
                ready = listOf(Locale("nb", "NO"), Locale("no", "NO"))
                    .any { t.setLanguage(it) >= TextToSpeech.LANG_AVAILABLE }
            }
        }.also {
            it.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { speaking = true }
                override fun onDone(id: String?) { speaking = false }
                override fun onStop(id: String?, interrupted: Boolean) { speaking = false }
                @Deprecated("Kravd av Android") override fun onError(id: String?) { speaking = false }
            })
        }
    }

    fun speak(text: String) {
        speaking = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ki") == TextToSpeech.SUCCESS
    }

    fun stop() { tts?.stop(); speaking = false }

    fun close() { stop(); tts?.shutdown(); tts = null }
}
