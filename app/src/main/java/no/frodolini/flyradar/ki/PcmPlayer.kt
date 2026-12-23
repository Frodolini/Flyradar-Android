package no.frodolini.flyradar.ki

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import java.io.IOException
import java.io.InputStream

/**
 * Les rå 16-bits lyd og gjev han vidare i bitar. Nettet kan dele lyden midt i ei
 * lydprøve (2 byte), så ein byte til overs blir teken med til neste bit.
 */
fun readPcm(input: InputStream, onChunk: (ByteArray, Int) -> Unit) {
    val buf = ByteArray(8192)
    var kept = 0
    while (true) {
        val n = input.read(buf, kept, buf.size - kept)
        if (n < 0) return
        val have = kept + n
        val even = have - have % 2
        if (even > 0) onChunk(buf, even)
        kept = have - even
        if (kept == 1) buf[0] = buf[even]
    }
}

/**
 * Mellomlager for lyden. Nedlastinga fyller på i sin eigen fart, og spelaren les
 * etter kvart. Når alt er lasta ned, er lengda kjend, og lyden kan spelast om att.
 */
class AudioBuffer {
    private val lock = Object()
    private var data = ByteArray(1 shl 16)
    private var size = 0
    private var done = false
    private var error: Exception? = null
    // Ei lydprøve er 2 byte. Ein byte til overs ville forskyve all lyden i neste bit.
    private val whole get() = size - size % 2

    /** Tal byte når alt er lasta ned, elles null. */
    val total: Int? get() = synchronized(lock) { if (done && error == null) whole else null }
    val failed: Boolean get() = synchronized(lock) { error != null }

    fun fail(e: Exception) = synchronized(lock) { error = e; done = true; lock.notifyAll() }

    /** Ventar til det er noko å spele, eller til det er klart at det ikkje kjem noko. */
    fun awaitStart(cancelled: () -> Boolean) = synchronized(lock) {
        while (whole == 0 && !done && !cancelled()) lock.wait(200)
    }

    /** Les heile [input]. Feil blir gjevne vidare til den som spelar av. */
    fun fill(input: InputStream) {
        val buf = ByteArray(8192)
        val failure = try {
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                synchronized(lock) {
                    if (size + n > data.size) data = data.copyOf(maxOf(data.size * 2, size + n))
                    buf.copyInto(data, size, 0, n)
                    size += n
                    lock.notifyAll()
                }
            }
            null
        } catch (e: IOException) {
            e
        }
        synchronized(lock) {
            error = failure ?: if (whole == 0) KiException("Røysta gav tom lyd. Prøv igjen.") else null
            done = true
            lock.notifyAll()
        }
    }

    /** Les frå starten, og ventar når det ikkje er kome meir. Sluttar når [cancelled] blir sann. */
    fun open(cancelled: () -> Boolean = { false }): InputStream = object : InputStream() {
        private var pos = 0
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int = synchronized(lock) {
            while (pos >= whole && !done && !cancelled()) lock.wait(200)
            if (cancelled()) return -1
            if (pos >= whole) { error?.let { throw it }; return -1 }
            val n = minOf(len, whole - pos)
            data.copyInto(b, off, pos, pos + n)
            pos += n
            n
        }
    }
}

/** Spelar av rå lyd medan han blir lasta ned. Eitt objekt per avspeling. */
class PcmPlayer(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val lock = Any()
    private var track: AudioTrack? = null

    @Volatile var stopped = false; private set
    @Volatile private var paused = false

    /** Sekund som er spelte så langt. */
    val playedSec: Double get() = synchronized(lock) {
        track?.let { t -> runCatching { t.playbackHeadPosition.toDouble() / t.sampleRate }.getOrNull() } ?: 0.0
    }

    private class Stopped : RuntimeException()

    /** Blokkerer til lyden er ferdig spelt eller [stop] er kalla. Må køyrast utanfor hovudtråden. */
    fun play(input: InputStream, rate: Int, onStart: () -> Unit) {
        // Dempar musikk medan røysta snakkar. Tek pause ved korte lydar frå andre appar, og held så fram.
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener {
                when (it) {
                    AudioManager.AUDIOFOCUS_LOSS -> stop()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause(true)
                    AudioManager.AUDIOFOCUS_GAIN -> pause(false)
                }
            }
            .build()
        // Minst eitt sekund buffer, så små hakk i nettet ikkje høyrest
        val bufferBytes = maxOf(
            rate * 2,
            AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
        )
        val t = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        synchronized(lock) { track = t }
        try {
            if (stopped) return
            audio.requestAudioFocus(focus)
            t.play()
            var frames = 0
            readPcm(input) { data, n ->
                // Kastar oss ut av lesinga, så nedlastinga òg stoppar
                if (stopped) throw Stopped()
                if (frames == 0) onStart()
                writeAll(t, data, n)
                frames += n / 2
            }
            if (stopped || frames == 0) return
            // Stille på slutten fyller bufferen, så det siste ordet blir spelt heilt ut
            writeAll(t, ByteArray(bufferBytes), bufferBytes)
            var last = -1
            var still = 0
            while (!stopped && t.playbackHeadPosition < frames && still < 20) {
                val head = t.playbackHeadPosition
                still = if (head == last && !paused) still + 1 else 0
                last = head
                Thread.sleep(100)
            }
        } catch (e: Stopped) {
            // Brukaren stoppa opplesinga
        } finally {
            synchronized(lock) { track = null; t.release() }
            audio.abandonAudioFocusRequest(focus)
        }
    }

    /** Eit pausa spor kan ta imot berre delar av lyden, så resten må skrivast etterpå. */
    private fun writeAll(t: AudioTrack, data: ByteArray, n: Int) {
        var off = 0
        while (off < n && !stopped) {
            val w = if (paused) 0 else t.write(data, off, n - off)
            if (w < 0) throw IOException("AudioTrack $w")
            if (w == 0) Thread.sleep(50)
            off += w
        }
    }

    private fun pause(on: Boolean) {
        synchronized(lock) {
            if (stopped) return
            paused = on
            track?.let { runCatching { if (on) it.pause() else it.play() } }
        }
    }

    fun stop() {
        stopped = true
        synchronized(lock) {
            track?.let { runCatching { it.pause(); it.flush() } }
        }
    }
}
