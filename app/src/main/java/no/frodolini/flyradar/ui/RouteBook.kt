package no.frodolini.flyradar.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import no.frodolini.flyradar.data.FlightRoute

/**
 * Held styr på oppslag av flyruter. Skil mellom «ruta finst ikkje i databasen»
 * (Unknown, blir hugsa) og «fekk ikkje svar» (Failed, blir prøvd på nytt).
 * Skal brukast frå éin tråd, i appen hovudtråden.
 */
class RouteBook(
    private val scope: CoroutineScope,
    /** Slår opp eitt kallesignal. null når ruta er ukjend, unntak ved feil. */
    private val fetch: suspend (String) -> FlightRoute?,
    private val onChange: (String, RouteLookup) -> Unit,
    private val retryDelayMs: Long = 700,
) {
    private val results = HashMap<String, RouteLookup>()
    private val jobs = HashMap<String, Job>()
    // Fire om gongen, så me er greie mot adsbdb
    private val gate = Semaphore(4)

    /** true når kallesignalet aldri har vore prøvd. */
    fun isNew(callsign: String) = callsign !in results

    /** Startar oppslag viss det trengst. Returnerer jobben viss eit oppslag er i gang. */
    fun request(callsign: String): Job? {
        jobs[callsign]?.let { return it }
        when (results[callsign]) {
            is RouteLookup.Found, RouteLookup.Unknown -> return null
            else -> {}
        }
        set(callsign, RouteLookup.Loading)
        val job = scope.launch {
            val r = gate.withPermit { lookup(callsign) }
            jobs.remove(callsign)
            set(callsign, r)
        }
        if (job.isActive) jobs[callsign] = job
        return job
    }

    /** Ventar til alle rutene er slått opp, men aldri lenger enn [timeoutMs]. Trege oppslag held fram i bakgrunnen. */
    suspend fun await(callsigns: List<String>, timeoutMs: Long) {
        val pending = callsigns.distinct().mapNotNull(::request)
        withTimeoutOrNull(timeoutMs) { pending.joinAll() }
    }

    private suspend fun lookup(callsign: String): RouteLookup {
        repeat(2) { attempt ->
            try {
                return fetch(callsign)?.let { RouteLookup.Found(it) } ?: RouteLookup.Unknown
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt == 0) delay(retryDelayMs)
            }
        }
        return RouteLookup.Failed
    }

    private fun set(callsign: String, r: RouteLookup) {
        results[callsign] = r
        onChange(callsign, r)
    }
}
