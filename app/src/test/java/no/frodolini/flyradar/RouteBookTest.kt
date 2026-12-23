package no.frodolini.flyradar

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import no.frodolini.flyradar.data.Airport
import no.frodolini.flyradar.data.FlightRoute
import no.frodolini.flyradar.ui.RouteBook
import no.frodolini.flyradar.ui.RouteLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Testar at rutene blir henta sjølv om adsbdb er treg eller feilar av og til. */
class RouteBookTest {
    private val rute = FlightRoute("DTR45S", null,
        Airport("SRP", null, "Leirvik", null, 59.79, 5.34), Airport("OSL", null, "Oslo", null, 60.19, 11.10))

    @Test
    fun nytt_forsok_ved_feil() = runBlocking {
        val state = HashMap<String, RouteLookup>()
        var kall = 0
        val b = RouteBook(this, { if (++kall == 1) throw IOException() else rute }, { c, r -> state[c] = r }, retryDelayMs = 1)
        b.await(listOf("DTR45S"), 2000)
        assertEquals(RouteLookup.Found(rute), state["DTR45S"])
        assertEquals(2, kall)
    }

    @Test
    fun feil_blir_ikkje_hugsa_men_ukjend_blir_det() = runBlocking {
        val state = HashMap<String, RouteLookup>()
        var nede = true
        var kall = 0
        val b = RouteBook(this, { kall++; if (it == "UKJEND") null else if (nede) throw IOException() else rute },
            { c, r -> state[c] = r }, retryDelayMs = 1)
        b.await(listOf("DTR45S", "UKJEND"), 2000)
        assertEquals(RouteLookup.Failed, state["DTR45S"])
        assertEquals(RouteLookup.Unknown, state["UKJEND"])
        nede = false
        kall = 0
        b.await(listOf("DTR45S", "UKJEND"), 2000)
        assertEquals(RouteLookup.Found(rute), state["DTR45S"])
        assertEquals(1, kall)
    }

    @Test
    fun eitt_tregt_oppslag_held_ikkje_att_dei_andre() = runBlocking {
        val state = HashMap<String, RouteLookup>()
        val treg = CompletableDeferred<FlightRoute?>()
        val b = RouteBook(this, { if (it == "TREG") treg.await() else { delay(1); rute } }, { c, r -> state[c] = r })
        b.await(listOf("TREG") + (1..11).map { "FLY$it" }, 500)
        assertEquals(11, state.values.count { it is RouteLookup.Found })
        assertEquals(RouteLookup.Loading, state["TREG"])
        // Det trege oppslaget held fram og blir til slutt med
        treg.complete(rute)
        b.await(listOf("TREG"), 500)
        assertTrue(state["TREG"] is RouteLookup.Found)
        coroutineContext.cancelChildren()
    }
}
