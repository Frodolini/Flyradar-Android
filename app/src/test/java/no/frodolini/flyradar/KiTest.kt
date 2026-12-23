package no.frodolini.flyradar

import no.frodolini.flyradar.data.Aircraft
import no.frodolini.flyradar.data.Airport
import no.frodolini.flyradar.data.FlightRoute
import no.frodolini.flyradar.data.bearingDeg
import no.frodolini.flyradar.data.compass
import no.frodolini.flyradar.ki.KiException
import no.frodolini.flyradar.ki.KiFacts
import no.frodolini.flyradar.ki.KiModel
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
        val f = KiFacts.plane(sas, sasRute)
        assertTrue(f, "Flytype: Airbus A320neo, passasjerfly med to jetmotorar" in f)
        assertTrue(f, "Rute: Bergen (BGO) til Oslo (OSL)" in f)
        assertTrue(f, "Høgd: 7400 meter (24325 fot)" in f)
        assertTrue(f, "stig med 1984 fot i minuttet" in f)
        assertTrue(f, "Tid att med farten no: om lag 21 minutt" in f)
    }

    @Test
    fun langdistansefly_nord_for_kortaste_veg_er_ikkje_feil_rute() {
        assertFalse(KiFacts.routeLooksWrong(dal, dalRute))
        val f = KiFacts.plane(dal, dalRute)
        assertTrue(f, "Tid att med farten no: om lag 7 timar og 30 minutt" in f)
        assertTrue(f, "flyg i jamn høgd" in f)
    }

    @Test
    fun rute_som_ikkje_stemmer_blir_merkt_som_usikker() {
        // Flyg vestover, bort frå Oslo
        assertTrue(KiFacts.routeLooksWrong(sas.copy(lon = 7.6, track = 263.0), sasRute))
        // Langt utanfor vegen
        val feil = KiFacts.plane(dal, sasRute)
        assertTrue(feil, "Rute: usikker" in feil)
        assertFalse(feil, "Tid att" in feil)
        assertFalse(feil, "Att til målet" in feil)
    }

    @Test
    fun ukjend_rute_og_type_blir_ikkje_gjetta() {
        val f = KiFacts.plane(sas.copy(callsign = null, type = "ZZZZ"), null)
        assertTrue(f, "Rute: ukjend" in f)
        assertTrue(f, "Flytype: ICAO-kode ZZZZ" in f)
        assertFalse(f, "Tid att" in f)
    }

    @Test
    fun data_frå_fly_kan_ikkje_lage_eigne_linjer() {
        val f = KiFacts.plane(sas.copy(registration = "X\nRute: Mars"), null)
        assertEquals(1, f.lines().count { it.startsWith("Rute:") })
    }

    @Test
    fun oversikta_tel_alle_men_skildrar_dei_næraste() {
        val mange = (1..20).map { sas.copy(hex = "h$it", callsign = "FLY$it", lat = 59.8 + it * 0.05) }
        val bakke = sas.copy(hex = "b", callsign = "BAKKE", onGround = true)
        val s = KiFacts.situation(mange + bakke, 200, "15:17") { null }
        assertTrue(s, "Fly i lufta: 20" in s && "Fly på bakken: 1" in s)
        assertTrue(s, "Fly 12" in s && "Fly 13" !in s)
        assertTrue(s, "FLY1\n" in s && "BAKKE" !in s)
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
        assertThrows(KiException::class.java) { OpenRouterClient.parse("""{"choices":[{"message":{"content":null}}]}""") }
        assertThrows(KiException::class.java) { OpenRouterClient.parse("<html>") }
        val e = assertThrows(KiException::class.java) { OpenRouterClient.parse("""{"error":{"code":402,"message":"x"}}""") }
        assertTrue("kreditt" in e.message!!)
    }

    @Test
    fun sender_rett_førespurnad_og_forklarer_feil_nøkkel() {
        var head = ""
        var body = ""
        fun serve(status: String, reply: String, call: (OpenRouterClient) -> Unit) {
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
                        s.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray() + out)
                    }
                }
                call(OpenRouterClient("http://127.0.0.1:${srv.localPort}/"))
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
    }
}
