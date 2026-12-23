package no.frodolini.flyradar.ki

/**
 * Røystene som kan lese svaret høgt. [id] er namnet på røysta hos Gemini 3.8 Flash TTS,
 * same talemodell som på debattsida på imstord.no. null er røysta i telefonen.
 */
enum class KiVoice(val id: String?, val label: String, val hint: String) {
    CHARON("Charon", "Charon", "programleiaren frå KI-debatten"),
    PUCK("Puck", "Puck", "første debattant"),
    KORE("Kore", "Kore", "andre debattant"),
    PHONE(null, "Røysta i telefonen", "gratis, men meir syntetisk");

    companion object {
        const val MODEL = "google/gemini-3.8-flash-tts"

        /** Regien til talemodellen. Uttale-instruksen er den same som på debattsida. */
        const val INSTRUCTIONS = "Les på norsk nynorsk med naturleg norsk uttale. " +
            "Dramatisk og fengslande forteljar, som i ein storslagen naturfilm. Spenning og undring i stemma, " +
            "med kunstpausar og variasjon i tempoet, men uttal alle ord klart."

        fun of(name: String?): KiVoice = entries.find { it.name == name } ?: CHARON
    }
}

/** Kva opplesinga held på med. */
sealed interface KiSpeech {
    data object Idle : KiSpeech
    data object Loading : KiSpeech
    data object Playing : KiSpeech
    data class Failed(val message: String) : KiSpeech
}
