package no.frodolini.flyradar.ki

import no.frodolini.flyradar.data.Aircraft
import kotlin.math.roundToInt

/** Eit fly som er nemnt i svaret, og kvar i teksten omtalen startar. */
data class KiMention(val hex: String, val start: Int)

/** Finn ut kva fly KI-en fortel om, så dei kan få ring på kartet. */
object KiMentions {

    /** Leitar etter kallesignal og registreringar i teksten. */
    fun find(text: String, aircraft: List<Aircraft>): List<KiMention> {
        val hits = aircraft.flatMap { a ->
            listOfNotNull(a.callsign, a.registration).distinct()
                .flatMap { name -> pattern(name).findAll(text).map { KiMention(a.hex, it.range.first) } }
        }.sortedBy { it.start }
        // Ringen skal lyse frå starten av setninga, ikkje først når kallesignalet kjem
        val used = HashSet<Int>()
        return hits.map { m ->
            val sentence = sentenceStart(text, m.start)
            if (used.add(sentence)) m.copy(start = sentence) else m
        }
    }

    /** Flyet røysta fortel om når ho har kome til teikn nummer [char]. */
    fun at(mentions: List<KiMention>, char: Int): String? = mentions.lastOrNull { it.start <= char }?.hex

    /**
     * Omtrent kor langt røysta har kome i teksten. Talemodellen seier det ikkje, så me
     * brukar delen av lyden som er spelt, eller vanleg lesefart før lengda er kjend.
     */
    fun charAt(playedSec: Double, totalSec: Double?, textLength: Int): Int {
        val c = if (totalSec != null && totalSec > 0) playedSec / totalSec * textLength else playedSec * CHARS_PER_SEC
        return c.roundToInt().coerceIn(0, textLength)
    }

    private const val CHARS_PER_SEC = 14.0

    // Toler mellomrom og bindestrek inne i kallesignalet, men ikkje treff inni eit lengre
    private fun pattern(name: String) = Regex(
        "(?<![\\p{L}\\d])" + name.filter { it.isLetterOrDigit() }.toList().joinToString("[ \\u00A0-]?") { Regex.escape(it.toString()) } +
            "(?![\\p{L}\\d])",
        RegexOption.IGNORE_CASE,
    )

    private fun sentenceStart(text: String, pos: Int): Int =
        Regex("[.!?]\\s+").findAll(text.substring(0, pos)).lastOrNull()?.range?.last?.plus(1) ?: 0
}
