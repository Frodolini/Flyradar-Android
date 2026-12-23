package no.frodolini.flyradar.ki

/** Språkmodellane du kan velje mellom. [id] er namnet modellen har hos OpenRouter. */
enum class KiModel(
    val id: String, val label: String, val hint: String,
    /** Skal modellen tenkje før han svarar? Tenkinga tel med i taket på lengda, så Sonnet får tenkje lite. */
    val thinks: Boolean,
) {
    SONNET("anthropic/claude-sonnet-5.6", "Claude Sonnet 5.6", "grundigast", thinks = true),
    HAIKU("anthropic/claude-haiku-5.5", "Claude Haiku 5.5", "raskast og billegast", thinks = false);

    companion object {
        fun of(id: String?): KiModel = entries.find { it.id == id } ?: SONNET
    }
}

/** Alt skjermen treng å vite om KI-delen. Sjølve nøkkelen er aldri med her. */
data class KiState(
    val hasKey: Boolean = false,
    val model: KiModel = KiModel.SONNET,
    val voice: KiVoice = KiVoice.CHARON,
    val panel: KiPanel? = null,
    /** true når svaret er krympa til ei linje, så kartet er fritt. */
    val minimized: Boolean = false,
    val speech: KiSpeech = KiSpeech.Idle,
    /** Flyet røysta fortel om akkurat no (ICAO-koden). */
    val speakingHex: String? = null,
    /** Prisen for opplesinga. Kjem nokre sekund etter lyden. */
    val voiceCostUsd: Double? = null,
)

/** Vindauget med svaret frå KI-en. */
data class KiPanel(val title: String, val answer: KiAnswer)

sealed interface KiAnswer {
    data object Loading : KiAnswer
    data class Done(
        val text: String, val model: KiModel, val costUsd: Double?,
        /** Flya som er nemnde i teksten. Dei får ring på kartet. */
        val mentions: List<KiMention> = emptyList(),
    ) : KiAnswer
    data class Failed(val message: String) : KiAnswer
}
