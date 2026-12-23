package no.frodolini.flyradar

import no.frodolini.flyradar.data.Aircraft
import no.frodolini.flyradar.data.Airport
import no.frodolini.flyradar.data.FlightRoute
import no.frodolini.flyradar.data.bearingDeg
import no.frodolini.flyradar.data.compass
import no.frodolini.flyradar.ki.KiException
import no.frodolini.flyradar.ki.KiFacts
import no.frodolini.flyradar.ki.AudioBuffer
import no.frodolini.flyradar.ki.KiMentions
import no.frodolini.flyradar.ki.KiModel
import no.frodolini.flyradar.ki.KiRoute
import no.frodolini.flyradar.ki.OpenRouterClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Testar faktalista til KI-en og koplinga mot OpenRouter (utan å bruke nettet). */
class KiTest {

    private val bgo = Airport("BGO", "ENBR", "Bergen", null, 60.2934, 5.2181)
    private val osl = Airport("OSL", "ENGM", "Oslo", null, 60.1939, 11.1004)
    private val tlv = Airport("TLV", "LLBG", "Tel Aviv", null, 32.0114, 34.8867)
    private val atl = Airport("ATL", "KATL", "Atlanta", null, 33.6367, -84.4281)

    // Same to flya som på skjermbileta frå 23. desember 2026
    private val sas = Aircraft("4acb45", "SAS60A", "SE-RZE", "A20N", null, 24325, false, 382.0, 83.0, 1984, "5336", 60.33, 6.55)
    private val dal = Aircraft("a4dbef", "DAL249", "N412DX", "A339", null, 38000, false, 474.0, 320.0, 0, "1146", 59.90, 2.22)
    private val sasRute = FlightRoute("SAS60A", "Scandinavian Airlines System", bgo, osl)
    private val dalRute = FlightRoute("DAL249", "Delta Air Lines", tlv, atl)

    @Test
    fun retning_og_himmelretning() {
        assertEquals(90.0, bearingDeg(0.0, 0.0, 0.0, 10.0), 0.01)
        assertEquals(0.0, bearingDeg(50.0, 5.0, 60.0, 5.0), 0.01)
        assertEquals("aust", compass(83.0))
        assertEquals("nordvest", compass(320.0))
        assertEquals("nord", compass(359.0))
    }

    @Test
    fun fakta_om_rutefly() {
        val f = KiFacts.plane(sas, KiRoute(sasRute))
        assertTrue(f, "Flytype: Airbus A320neo, passasjerfly med to jetmotorar" in f)
        assertTrue(f, "Rute: Bergen (BGO) til Oslo (OSL)" in f)
        assertTrue(f, "Høgd: 7400 meter (24325 fot)" in f)
        assertTrue(f, "stig med 1984 fot i minuttet" in f)
        assertTrue(f, "Tid att med farten no: om lag 21 minutt" in f)
    }

    @Test
    fun langdistansefly_nord_for_kortaste_veg_er_ikkje_feil_rute() {
        assertFalse(KiFacts.routeLooksWrong(dal, dalRute))
        val f = KiFacts.plane(dal, KiRoute(dalRute))
        assertTrue(f, "Tid att med farten no: om lag 7 timar og 30 minutt" in f)
        assertTrue(f, "flyg i jamn høgd" in f)
    }

    @Test
    fun rute_som_ikkje_stemmer_blir_merkt_som_usikker() {
        // Flyg vestover, bort frå Oslo
        assertTrue(KiFacts.routeLooksWrong(sas.copy(lon = 7.6, track = 263.0), sasRute))
        // Langt utanfor vegen
        val feil = KiFacts.plane(dal, KiRoute(sasRute))
        assertTrue(feil, "Rute: usikker" in feil)
        assertFalse(feil, "Tid att" in feil)
        assertFalse(feil, "Att til målet" in feil)
    }

    @Test
    fun ukjend_rute_og_type_blir_ikkje_gjetta() {
        val f = KiFacts.plane(sas.copy(callsign = null, type = "ZZZZ"), KiRoute(null))
        assertTrue(f, "Rute: ukjend" in f)
        assertTrue(f, "Flytype: ICAO-kode ZZZZ" in f)
        assertFalse(f, "Tid att" in f)
    }

    @Test
    fun data_frå_fly_kan_ikkje_lage_eigne_linjer() {
        val f = KiFacts.plane(sas.copy(registration = "X\nRute: Mars"), KiRoute(null))
        assertEquals(1, f.lines().count { it.startsWith("Rute:") })
    }

    @Test
    fun oversikta_tel_alle_men_skildrar_dei_næraste() {
        val mange = (1..20).map { sas.copy(hex = "h$it", callsign = "FLY$it", lat = 59.8 + it * 0.05) }
        val bakke = sas.copy(hex = "b", callsign = "BAKKE", onGround = true)
        val s = KiFacts.situation(mange + bakke, 200, "15:17") { KiRoute(null) }
        assertTrue(s, "Fly i lufta: 20" in s && "Fly på bakken: 1" in s)
        assertTrue(s, "Fly 12" in s && "Fly 13" !in s)
        assertTrue(s, "FLY1\n" in s && "BAKKE" !in s)
    }

    @Test
    fun fakta_til_den_dramatiske_tonen() {
        val f = KiFacts.plane(dal, KiRoute(dalRute))
        assertTrue(f, "Høgd samanlikna: om lag 4,5 gonger så høgt som Galdhøpiggen" in f)
        assertTrue(f, "Temperatur ute: om lag minus 56 grader (vanleg i denne høgda, ikkje målt)" in f)
        assertTrue(f, "Fart i minuttet: om lag 14,5 km kvart minutt" in f)
        assertTrue("minus 48 grader (frå data flyet sender)" in KiFacts.plane(dal.copy(outsideTempC = -48.2), KiRoute(null)))
        // Lågt og på bakken: ingen gjetting
        val lav = KiFacts.plane(sas.copy(altitudeFt = 3000), KiRoute(null))
        assertFalse(lav, "Temperatur" in lav || "Galdhøpiggen" in lav)
        assertFalse("Temperatur" in KiFacts.plane(sas.copy(onGround = true), KiRoute(null)))
    }

    /** Svarar med eitt og eitt av [replies], og tek vare på det som vart sendt. */
    private fun withServer(vararg replies: Pair<String, String>, call: (OpenRouterClient) -> Unit): List<JSONObject> {
        val sent = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
        ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")).use { srv ->
            val t = thread {
                for ((status, reply) in replies) runCatching {
                    srv.accept().use { s ->
                        val inp = s.getInputStream()
                        val h = StringBuilder()
                        while (!h.endsWith("\r\n\r\n")) h.append(inp.read().toChar())
                        val n = Regex("(?i)content-length: (\\d+)").find(h)!!.groupValues[1].toInt()
                        sent += JSONObject(String(inp.readNBytes(n)))
                        val out = reply.toByteArray()
                        s.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray() + out)
                    }
                }
            }
            call(OpenRouterClient("http://127.0.0.1:${srv.localPort}", retryDelayMs = 1))
            srv.close()
            t.join(5000)
        }
        return sent
    }

    private fun svar(text: String?, finish: String) = "200 OK" to JSONObject()
        .put("choices", org.json.JSONArray().put(JSONObject().put("finish_reason", finish)
            .put("message", JSONObject().put("content", text ?: JSONObject.NULL))))
        .put("usage", JSONObject().put("cost", 0.01)).toString()

    @Test
    fun tomt_svar_blir_henta_paa_nytt_med_meir_plass() {
        val sent = withServer(svar(null, "length"), svar("Heile teksten.", "stop")) {
            val r = it.ask("k", KiModel.SONNET, "s", "u")
            assertEquals("Heile teksten.", r.text)
            assertEquals(0.02, r.costUsd!!, 1e-9)       // begge forsøka kostar
        }
        assertEquals(listOf(4000, 8000), sent.map { it.getInt("max_tokens") })
        assertEquals("low", sent[0].getJSONObject("reasoning").getString("effort"))
    }

    @Test
    fun avkutta_svar_sluttar_aldri_midt_i_ei_setning() {
        withServer(svar("Flyet stig. Det er kaldt! Og så", "length"), svar("Flyet stig. Høgt der oppe", "length")) {
            assertEquals("Flyet stig.", it.ask("k", KiModel.HAIKU, "s", "u").text)
        }
        assertEquals("Han er 4,5 gonger høgare.", OpenRouterClient.wholeSentences("Han er 4,5 gonger høgare. Ute er 1.5"))
        assertEquals("", OpenRouterClient.wholeSentences("Berre ei halv"))
    }

    @Test
    fun oppteken_teneste_blir_provd_paa_nytt_men_ikkje_feil_nokkel() {
        assertEquals(2, withServer("503 Service Unavailable" to "{}", svar("Hei.", "stop")) {
            assertEquals("Hei.", it.ask("k", KiModel.HAIKU, "s", "u").text)
        }.size)
        assertEquals(1, withServer("401 Unauthorized" to "{}", svar("Hei.", "stop")) {
            assertThrows(KiException::class.java) { it.ask("k", KiModel.HAIKU, "s", "u") }
        }.size)
        // Modell som krev tenking
        val sent = withServer("400 Bad Request" to """{"error":{"message":"Reasoning is mandatory"}}""", svar("Hei.", "stop")) {
            assertEquals("Hei.", it.ask("k", KiModel.HAIKU, "s", "u").text)
        }
        assertFalse(sent[0].getJSONObject("reasoning").getBoolean("enabled"))
        assertEquals("low", sent[1].getJSONObject("reasoning").getString("effort"))
    }

    @Test
    fun varigheit() {
        assertEquals("om lag 21 minutt", KiFacts.duration(21))
        assertEquals("om lag 2 timar", KiFacts.duration(118))
        assertEquals("om lag 7 timar og 30 minutt", KiFacts.duration(454))
    }

    @Test
    fun les_svar_frå_openrouter() {
        val r = OpenRouterClient.parse("""{"choices":[{"message":{"role":"assistant","content":" Hei "}}],"usage":{"cost":0.0031}}""")
        assertEquals("Hei", r.text)
        assertEquals(0.0031, r.costUsd!!, 1e-9)
        assertNull(OpenRouterClient.parse("""{"choices":[{"message":{"content":"Hei"}}],"usage":{"cost":null}}""").costUsd)
    }

    @Test
    fun tomt_svar_og_feil_gjev_forklaring() {
        assertTrue(OpenRouterClient.parse("""{"choices":[{"message":{"content":null},"finish_reason":"length"}]}""").cutOff)
        assertThrows(KiException::class.java) { OpenRouterClient.parse("<html>") }
        val e = assertThrows(KiException::class.java) { OpenRouterClient.parse("""{"error":{"code":402,"message":"x"}}""") }
        assertTrue("kreditt" in e.message!!)
    }

    @Test
    fun oppdelt_lyd_blir_sett_saman_rett() {
        val alt = ByteArray(1001) { it.toByte() }
        // Gjev 1, 2, 3 … byte om gongen, slik nettet kan gjere
        val hakkete = object : java.io.InputStream() {
            var pos = 0
            var step = 0
            override fun read(): Int = error("ikkje brukt")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= alt.size) return -1
                val n = minOf(++step % 7 + 1, len, alt.size - pos)
                alt.copyInto(b, off, pos, pos + n)
                pos += n
                return n
            }
        }
        val buffer = AudioBuffer()
        val t = thread { buffer.fill(hakkete) }
        val ut = java.io.ByteArrayOutputStream()
        no.frodolini.flyradar.ki.readPcm(buffer.open()) { d, n ->
            assertEquals(0, n % 2)
            ut.write(d, 0, n)
        }
        t.join()
        org.junit.Assert.assertArrayEquals(alt.copyOf(1000), ut.toByteArray())
        // Alt er lasta ned: lengda er kjend, og lyden kan spelast om att
        assertEquals(1000, buffer.total)      // den halve lydprøva på slutten er kutta
        org.junit.Assert.assertArrayEquals(alt.copyOf(1000), buffer.open().readBytes())
    }

    @Test
    fun brot_i_nedlastinga_blir_meldt_og_stopp_vekkjer_spelaren() {
        val broten = AudioBuffer().apply {
            fill(object : java.io.InputStream() { override fun read(): Int = throw java.io.IOException("brot") })
        }
        assertThrows(java.io.IOException::class.java) { broten.open().readBytes() }
        assertNull(broten.total)
        // Ingen data kjem, men brukaren trykkjer stopp
        assertEquals(-1, AudioBuffer().open { true }.read())
    }

    @Test
    fun rute_utan_svar_er_ikkje_det_same_som_ukjend() {
        val f = KiFacts.plane(sas, KiRoute(null, answered = false))
        assertTrue(f, "Rute: ikkje henta" in f)
        assertFalse(f, "ukjend" in f)
    }

    @Test
    fun finn_flya_i_teksten() {
        val sas6 = sas.copy(hex = "kort", callsign = "SAS60", registration = "SE-XXX")
        val tekst = "Det er roleg. No stig SAS60A mot Oslo. Han er rask. Langt ute flyg DAL 249, og nær han OY-JRF."
        val m = KiMentions.find(tekst, listOf(sas, dal, sas6, sas.copy(hex = "dat", callsign = "DTR45S", registration = "OY-JRF")))
        assertEquals(listOf("4acb45", "a4dbef", "dat"), m.map { it.hex })     // SAS60 er ikkje nemnd
        assertEquals(tekst.indexOf("No stig"), m[0].start)                    // frå starten av setninga
        assertEquals(tekst.indexOf("OY-JRF"), m[2].start)                     // nummer to i same setning
        assertNull(KiMentions.at(m, 3))
        assertEquals("4acb45", KiMentions.at(m, tekst.indexOf("rask")))
        assertEquals("a4dbef", KiMentions.at(m, tekst.indexOf("249")))
    }

    @Test
    fun kvar_røysta_er_i_teksten() {
        assertEquals(500, KiMentions.charAt(30.0, 60.0, 1000))
        assertEquals(140, KiMentions.charAt(10.0, null, 1000))
        assertEquals(1000, KiMentions.charAt(65.0, 60.0, 1000))
    }

    @Test
    fun lydfart_frå_innhaldstypen() {
        assertEquals(24000, OpenRouterClient.sampleRate("audio/pcm"))
        assertEquals(48000, OpenRouterClient.sampleRate("audio/L16; rate=48000"))
        assertEquals(24000, OpenRouterClient.sampleRate("audio/pcm;rate=0"))
    }

    @Test
    fun sender_rett_førespurnad_og_forklarer_feil_nøkkel() {
        var head = ""
        var body = ""
        fun serve(status: String, reply: String, headers: String = "", call: (OpenRouterClient) -> Unit) {
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { srv ->
                val t = thread {
                    srv.accept().use { s ->
                        val inp = s.getInputStream()
                        val h = StringBuilder()
                        while (!h.endsWith("\r\n\r\n")) h.append(inp.read().toChar())
                        head = h.toString()
                        val n = Regex("(?i)content-length: (\\d+)").find(head)!!.groupValues[1].toInt()
                        body = String(inp.readNBytes(n))
                        val out = reply.toByteArray()
                        s.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: ${out.size}\r\n${headers}Connection: close\r\n\r\n".toByteArray() + out)
                    }
                }
                call(OpenRouterClient("http://127.0.0.1:${srv.localPort}"))
                t.join(5000)
            }
        }
        serve("200 OK", """{"choices":[{"message":{"content":"Flyet stig æøå"}}]}""") {
            assertEquals("Flyet stig æøå", it.ask("sk-or-test", KiModel.HAIKU, "system", "spørsmål").text)
        }
        assertTrue("Authorization: Bearer sk-or-test" in head)
        val j = JSONObject(body)
        assertEquals("anthropic/claude-haiku-5.5", j.getString("model"))
        assertEquals("spørsmål", j.getJSONArray("messages").getJSONObject(1).getString("content"))

        serve("401 Unauthorized", "{}") {
            val e = assertThrows(KiException::class.java) { it.ask("sk-or-hemmeleg", KiModel.SONNET, "s", "u") }
            assertTrue("Nøkkelen vart ikkje godteken" in e.message!!)
            assertFalse("sk-or-hemmeleg" in e.message!!)
        }

        serve("200 OK", "lydlyd", "Content-Type: audio/pcm;rate=16000\r\nX-Generation-Id: gen-1\r\n") {
            it.speak("sk-or-test", "Charon", "Hei på deg").use { s ->
                assertEquals("lydlyd", String(s.input.readBytes()))
                assertEquals(16000, s.rate)
                assertEquals("gen-1", s.generationId)
            }
        }
        assertTrue("POST /audio/speech" in head)
        val tale = JSONObject(body)
        assertEquals("google/gemini-3.8-flash-tts", tale.getString("model"))
        assertEquals("Charon", tale.getString("voice"))
        assertEquals("pcm", tale.getString("response_format"))
        assertTrue("nynorsk" in tale.getString("instructions"))

        serve("402 Payment Required", "{}") {
            val e = assertThrows(KiException::class.java) { it.speak("k", "Charon", "Hei") }
            assertTrue("kreditt" in e.message!!)
        }
    }
}
