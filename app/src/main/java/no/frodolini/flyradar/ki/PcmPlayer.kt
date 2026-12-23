package no.frodolini.flyradar.ki

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream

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

/** Kopierer alt som blir lese til [copy], så lyden kan spelast om att utan å hentast på nytt. */
class TeeInputStream(input: InputStream, private val copy: OutputStream) : FilterInputStream(input) {
    override fun read(): Int = super.read().also { if (it >= 0) copy.write(it) }
    override fun read(b: ByteArray, off: Int, len: Int): Int =
        super.read(b, off, len).also { if (it > 0) copy.write(b, off, it) }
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

    private class Stopped : RuntimeException()

    /** Blokkerer til lyden er ferdig spelt eller [stop] er kalla. Må køyrast utanfor hovudtråden. */
    fun play(input: InputStream, rate: Int, onStart: () -> Unit) {
        // Dempar musikk medan røysta snakkar, og tagnar viss det til dømes ringjer
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener {
                if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop()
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
                t.write(data, 0, n)
                frames += n / 2
            }
            if (stopped || frames == 0) return
            // Stille på slutten fyller bufferen, så det siste ordet blir spelt heilt ut
            t.write(ByteArray(bufferBytes), 0, bufferBytes)
            var last = -1
            var still = 0
            while (!stopped && t.playbackHeadPosition < frames && still < 20) {
                val head = t.playbackHeadPosition
                still = if (head == last) still + 1 else 0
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

    fun stop() {
        stopped = true
        synchronized(lock) {
            track?.let { runCatching { it.pause(); it.flush() } }
        }
    }
}
