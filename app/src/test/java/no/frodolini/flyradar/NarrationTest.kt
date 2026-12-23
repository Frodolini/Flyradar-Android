package no.frodolini.flyradar

import no.frodolini.flyradar.ki.KiException
import no.frodolini.flyradar.ki.KiVoice
import no.frodolini.flyradar.ki.Narration
import no.frodolini.flyradar.ki.OpenRouterClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import kotlin.concurrent.thread

/** Testar at opplesinga blir delt rett, og at bitane kjem i rett rekkjefølgje. */
class NarrationTest {
    private val tekst = "Høyr! Høgt over fjella, i ei luft så kald at ho bit, dundrar SAS60A mot aust i 708 kilometer i timen. " +
        "Inne sit folk med kaffikoppen. Ute er det minus 40 grader, og Galdhøpiggen ligg langt der nede som ein liten stein. " +
        "Han er ca. 5 km frå Odda. Lenger vest kjem DAL249, ein gigant på veg frå Tel Aviv til Atlanta. " +
        "Under vengene hans rullar Nordsjøen, svart og endelaus. Og nede ved Haugesund " +
        "stig eit helikopter opp frå mørkret, med kurs ut mot plattformene. Slik ser desemberkvelden ut over Stord."

    private fun lyd(b: ByteArray, rate: Int = 24000) = OpenRouterClient.Speech(b.inputStream(), rate, "gen", {})
    private fun les(n: Narration) = n.open { false }.let { s ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(7)
        while (true) { val k = s.read(buf, 0, 7); if (k < 0) break; out.write(buf, 0, k) }
        String(out.toByteArray())
    }

    @Test
    fun kort_opning_og_heile_setningar() {
        val p = Narration.split(tekst)
        assertEquals(3, p.size)
        assertTrue("${p[0].text.length}", p[0].text.length in 90..200)
        p.forEach { assertTrue(it.text, it.text.last() == '.') }
        // Ingenting forsvinn, og startane stemmer
        assertEquals(tekst, p.joinToString(" ") { it.text })
        p.forEach { assertTrue(tekst.startsWith(it.text, it.start)) }
        assertTrue(p.none { it.text.endsWith("ca.") })
        assertEquals(1, Narration.split("Ein kort tekst. Berre det.").size)
    }

    @Test
    fun rett_rekkjefolgje_sjolv_om_den_siste_kjem_forst() {
        val n = Narration(KiVoice.CHARON, tekst)
        val hastar = listOf(60L, 30L, 0L)
        n.parts.forEachIndexed { i, p -> thread { Thread.sleep(hastar[i]); n.load(p, { lyd("$i$i$i$i".toByteArray()) }, {}) } }
        assertEquals("000011112222", les(n))
        assertTrue(n.complete)
        assertEquals("000011112222", les(n))     // om att, utan ny henting
    }

    @Test
    fun ein_bit_blir_henta_berre_ein_gong_men_provd_paa_nytt_ved_feil() {
        val n = Narration(KiVoice.CHARON, "Ein kort tekst.", retryDelayMs = 1)
        val kall = Collections.synchronizedList(mutableListOf<String>())
        val speak = { t: String -> kall += t; if (kall.size == 1) throw KiException("x", temporary = true); lyd("ab".toByteArray()) }
        n.load(n.parts[0], speak, {})
        n.load(n.parts[0], speak, {})
        assertEquals(2, kall.size)
        assertEquals("ab", les(n))
    }

    @Test
    fun varig_feil_naar_fram_til_spelaren() {
        val n = Narration(KiVoice.CHARON, "Ein kort tekst.")
        n.load(n.parts[0], { throw KiException("Tomt for kreditt") }, {})
        assertTrue(n.failed)
        assertEquals("Tomt for kreditt", assertThrows(KiException::class.java) { les(n) }.message)
        val tom = Narration(KiVoice.CHARON, "Ein kort tekst.")
        tom.load(tom.parts[0], { lyd(ByteArray(0)) }, {})
        assertTrue(tom.failed)
    }

    @Test
    fun plassen_i_teksten_folgjer_bitane() {
        val n = Narration(KiVoice.CHARON, tekst)
        // Første bit varer 10 sekund, resten er ikkje komen
        n.load(n.parts[0], { lyd(ByteArray(10 * 2 * 1000), rate = 1000) }, {})
        assertFalse(n.complete)
        assertEquals(n.parts[0].text.length / 2.0, n.charAt(5.0).toDouble(), 1.0)
        assertEquals(n.parts[1].start, n.charAt(10.0))
        assertEquals(n.parts[1].start + 28, n.charAt(12.0))
    }
}
