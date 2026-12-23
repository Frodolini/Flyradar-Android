package no.frodolini.flyradar.ki

import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ei opplesing, delt i nokre få bitar. Den første er kort, så lyden kjem raskt i gang.
 * Resten blir henta samstundes og er klar når den første er ferdig lesen.
 */
class Narration(val voice: KiVoice, val text: String, private val retryDelayMs: Long = 500) {

    class Part(val text: String, val start: Int) {
        val buffer = AudioBuffer()
        internal val taken = AtomicBoolean()
        @Volatile internal var speech: OpenRouterClient.Speech? = null
    }

    val parts: List<Part> = split(text)

    /** Lydprøver i sekundet. Rett verdi er på plass når den første biten har byrja å kome. */
    @Volatile var rate = 24000; private set
    @Volatile private var closed = false

    val complete: Boolean get() = parts.all { it.buffer.total != null }
    val failed: Boolean get() = closed || parts.any { it.buffer.failed }

    /** Hentar ein bit, og gjer ingenting viss han alt er henta. Blokkerer, så køyr utanfor hovudtråden. */
    fun load(part: Part, speak: (String) -> OpenRouterClient.Speech, onGeneration: (String) -> Unit) {
        if (!part.taken.compareAndSet(false, true)) return
        for (attempt in 0..1) {
            try {
                speak(part.text).use { s ->
                    part.speech = s
                    if (closed) { part.buffer.fail(KiException("Avbroten")); return }
                    rate = s.rate
                    s.generationId?.let(onGeneration)
                    part.buffer.fill(s.input)
                }
                return
            } catch (e: Exception) {
                val again = attempt == 0 && !closed && (e as? KiException)?.temporary == true
                if (!again) { part.buffer.fail(e); return }
                Thread.sleep(retryDelayMs)
            }
        }
    }

    /** Ventar til det er lyd å spele, og gjev alle bitane som éin samanhengande straum. */
    fun open(cancelled: () -> Boolean): InputStream {
        val streams = parts.map { it.buffer.open(cancelled) }
        parts.first().buffer.awaitStart(cancelled)
        return object : InputStream() {
            private var i = 0
            override fun read(): Int = error("Bruk read(ByteArray)")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                while (i < streams.size) {
                    val n = streams[i].read(b, off, len)
                    if (n >= 0 || cancelled()) return n
                    i++
                }
                return -1
            }
        }
    }

    /**
     * Omtrent kva teikn røysta er på. Lengda på kvar ferdige bit er kjend,
     * så feilen veks ikkje gjennom heile teksten.
     */
    fun charAt(playedSec: Double): Int {
        var from = 0.0
        for (p in parts) {
            val sec = p.buffer.total?.let { it / 2.0 / rate }
            if (sec == null || playedSec < from + sec)
                return p.start + KiMentions.charAt(playedSec - from, sec, p.text.length)
            from += sec
        }
        return text.length
    }

    /** Stoppar nedlastingar som er i gang. */
    fun close() {
        closed = true
        parts.forEach { p -> runCatching { p.speech?.close() } }
    }

    companion object {
        /** Minste lengd på kvar bit. Resten av teksten blir den siste. */
        private val SIZES = listOf(90, 260)
        private const val SHORTEST_LAST = 60

        // Berre der ei ny setning tek til, så «ca. 5 km» ikkje blir delt
        private val BREAK = Regex("(?<=[.!?…»])\\s+(?=[\\p{Lu}«])")

        fun split(text: String): List<Part> {
            val cuts = ArrayList<IntRange>()
            var start = 0
            for (m in BREAK.findAll(text)) {
                val min = SIZES.getOrNull(cuts.size) ?: break
                if (m.range.first - start < min) continue
                if (text.length - m.range.last < SHORTEST_LAST) break
                cuts += start until m.range.first
                start = m.range.last + 1
            }
            cuts += start until text.length
            return cuts.map { Part(text.substring(it), it.first) }
        }
    }
}
