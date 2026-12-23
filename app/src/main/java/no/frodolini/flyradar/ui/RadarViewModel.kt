package no.frodolini.flyradar.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import no.frodolini.flyradar.ais.AisStream
import no.frodolini.flyradar.data.Aircraft
import no.frodolini.flyradar.data.AircraftClient
import no.frodolini.flyradar.data.FlightRoute
import no.frodolini.flyradar.data.RouteClient
import no.frodolini.flyradar.data.Stord
import no.frodolini.flyradar.data.TrailBook
import no.frodolini.flyradar.data.TrailPoint
import no.frodolini.flyradar.data.Vessel
import no.frodolini.flyradar.data.VesselStore
import no.frodolini.flyradar.ki.KiAnswer
import no.frodolini.flyradar.ki.KiException
import no.frodolini.flyradar.ki.KiFacts
import no.frodolini.flyradar.ki.KiModel
import no.frodolini.flyradar.ki.KiPanel
import no.frodolini.flyradar.ki.KiPrompt
import no.frodolini.flyradar.ki.KiSettings
import no.frodolini.flyradar.ki.KiSpeech
import no.frodolini.flyradar.ki.KiState
import no.frodolini.flyradar.ki.KiVoice
import no.frodolini.flyradar.ki.OpenRouterClient
import no.frodolini.flyradar.ki.PcmPlayer
import no.frodolini.flyradar.ki.TeeInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Kva som er valt på kartet (det som blir vist i infokortet). */
sealed interface Selection {
    data class Plane(val hex: String) : Selection
    data class Boat(val mmsi: Int) : Selection
}

/** Oppslag av flyrute for eitt kallesignal. */
sealed interface RouteLookup {
    data object Loading : RouteLookup
    data class Found(val route: FlightRoute) : RouteLookup
    data object Unknown : RouteLookup
    data object Failed : RouteLookup
}

data class RadarState(
    val showPlanes: Boolean = true,
    val showBoats: Boolean = true,
    val radiusKm: Int = 100,
    val aircraft: List<Aircraft> = emptyList(),
    val vessels: List<Vessel> = emptyList(),
    val planeSource: String? = null,
    val planeError: String? = null,
    val planeUpdated: Long? = null,
    val aisStatus: AisStream.Status? = null,
    val aisError: String? = null,
    val selection: Selection? = null,
    /** Flyruter, med kallesignal som nøkkel. */
    val routes: Map<String, RouteLookup> = emptyMap(),
    /** Spor bak fly og båtar, sjå TrailBook for nøklane. */
    val trails: Map<String, List<TrailPoint>> = emptyMap(),
    val showTrails: Boolean = true,
    /** Båtar i ro er skjulte som standard. */
    val showMoored: Boolean = false,
    /** KI-delen: om nøkkel er lagra, modellval og svaret som blir vist. */
    val ki: KiState = KiState(),
)

/**
 * Held på tilstanden til appen: kva fly og båtar som finst, kva som er slått på,
 * og kva som er valt. Hentar data berre medan appen er synleg (start/stop).
 */
class RadarViewModel(app: Application) : AndroidViewModel(app) {

    private val kiSettings = KiSettings(app)
    private val kiClient = OpenRouterClient()
    private var kiJob: Job? = null
    /** Ferske svar, så same spørsmål ikkje kostar to gonger. Verdien er tidspunkt og svar. */
    private val kiCache = HashMap<String, Pair<Long, KiAnswer.Done>>()

    private var speechJob: Job? = null
    private var costJob: Job? = null
    private var player: PcmPlayer? = null
    /** Siste opplesing, så det er gratis å høyre same teksten om att. */
    private var lastAudio: Audio? = null
    private class Audio(val voice: KiVoice, val text: String, val rate: Int, val pcm: ByteArray)

    private val _state = MutableStateFlow(
        RadarState(ki = KiState(hasKey = kiSettings.hasKey(), model = kiSettings.model, voice = kiSettings.voice))
    )
    val state: StateFlow<RadarState> = _state.asStateFlow()

    private val planes = AircraftClient()
    private val ais = AisStream()
    private val store = VesselStore()
    private val routeClient = RouteClient()
    private val trailBook = TrailBook()

    private var planeJob: Job? = null
    private var aisJob: Job? = null
    private var boatTickJob: Job? = null

    /** Kalla når appen blir synleg. */
    fun start() {
        if (_state.value.showPlanes) startPlanes()
        if (_state.value.showBoats) startBoats()
    }

    /** Kalla når appen går i bakgrunnen, så han ikkje brukar data og straum. */
    fun stop() {
        planeJob?.cancel(); planeJob = null
        aisJob?.cancel(); aisJob = null
        boatTickJob?.cancel(); boatTickJob = null
        stopSpeech()
    }

    fun setShowPlanes(on: Boolean) {
        _state.update { it.copy(showPlanes = on, selection = if (!on && it.selection is Selection.Plane) null else it.selection) }
        if (on) startPlanes() else { planeJob?.cancel(); planeJob = null }
    }

    fun setShowBoats(on: Boolean) {
        _state.update { it.copy(showBoats = on, selection = if (!on && it.selection is Selection.Boat) null else it.selection) }
        if (on) startBoats() else {
            aisJob?.cancel(); aisJob = null
            boatTickJob?.cancel(); boatTickJob = null
            _state.update { it.copy(aisStatus = null) }
        }
    }

    fun setRadius(km: Int) {
        _state.update { it.copy(radiusKm = km) }
        if (_state.value.showPlanes) { planeJob?.cancel(); planeJob = null; startPlanes() }
    }

    fun select(sel: Selection?) {
        _state.update { it.copy(selection = sel) }
        if (sel is Selection.Plane) {
            _state.value.aircraft.find { it.hex == sel.hex }?.callsign?.let(::lookupRoute)
        }
    }

    fun setShowTrails(on: Boolean) = _state.update { it.copy(showTrails = on) }

    fun setShowMoored(on: Boolean) = _state.update { it.copy(showMoored = on) }

    /** Hentar ruta for eit kallesignal, berre éin gong (mislukka oppslag blir prøvde på nytt). */
    private fun lookupRoute(callsign: String) {
        val prev = _state.value.routes[callsign]
        if (prev != null && prev != RouteLookup.Failed) return
        _state.update { it.copy(routes = it.routes + (callsign to RouteLookup.Loading)) }
        viewModelScope.launch { fetchRoute(callsign) }
    }

    private suspend fun fetchRoute(callsign: String) {
        val result = try {
            withContext(Dispatchers.IO) { routeClient.fetch(callsign) }
                ?.let { RouteLookup.Found(it) } ?: RouteLookup.Unknown
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RouteLookup.Failed
        }
        _state.update { it.copy(routes = it.routes + (callsign to result)) }
    }

    // --- KI ---

    fun setKiModel(m: KiModel) {
        kiSettings.model = m
        _state.update { it.copy(ki = it.ki.copy(model = m)) }
    }

    fun setKiVoice(v: KiVoice) {
        kiSettings.voice = v
        _state.update { it.copy(ki = it.ki.copy(voice = v)) }
    }

    fun saveKiKey(key: String) {
        try {
            kiSettings.saveKey(key)
            _state.update { it.copy(ki = it.ki.copy(hasKey = true)) }
        } catch (e: Exception) {
            showKi(KiPanel("KI", KiAnswer.Failed("Telefonen klarte ikkje å lagre nøkkelen trygt, så han er ikkje lagra.")))
        }
    }

    fun removeKiKey() {
        kiSettings.removeKey()
        _state.update { it.copy(ki = it.ki.copy(hasKey = false)) }
    }

    fun closeKi() {
        kiJob?.cancel(); kiJob = null
        stopSpeech()
        costJob?.cancel(); costJob = null
        _state.update { it.copy(ki = it.ki.copy(panel = null, minimized = false, voiceCostUsd = null)) }
    }

    /** Krympar svaret til ei linje over kartet, eller opnar teksten igjen. */
    fun setKiMinimized(on: Boolean) = _state.update { it.copy(ki = it.ki.copy(minimized = on)) }

    /** «Les høgt» med ei røyst frå OpenRouter, eller stopp viss ho alt les. */
    fun toggleSpeech() {
        val ki = _state.value.ki
        if (ki.speech == KiSpeech.Loading || ki.speech == KiSpeech.Playing) { stopSpeech(); return }
        val text = (ki.panel?.answer as? KiAnswer.Done)?.text ?: return
        val voice = ki.voice
        val voiceId = voice.id ?: return
        val p = PcmPlayer(getApplication())
        player = p
        setSpeech(KiSpeech.Loading)
        setKiMinimized(true)
        speechJob = viewModelScope.launch {
            val onStart = { if (player === p && !p.stopped) setSpeech(KiSpeech.Playing) }
            val end = try {
                withContext(Dispatchers.IO) {
                    val saved = lastAudio?.takeIf { it.voice == voice && it.text == text }
                    if (saved != null) {
                        p.play(ByteArrayInputStream(saved.pcm), saved.rate, onStart)
                    } else {
                        val key = kiSettings.loadKey() ?: throw KiException(NO_KEY)
                        kiClient.speak(key, voiceId, text).use { speech ->
                            speech.generationId?.let { id -> launchCostLookup(key, id) }
                            val copy = ByteArrayOutputStream()
                            p.play(TeeInputStream(speech.input, copy), speech.rate, onStart)
                            if (copy.size() == 0 && !p.stopped) throw KiException("Røysta gav tom lyd. Prøv igjen.")
                            if (!p.stopped) lastAudio = Audio(voice, text, speech.rate, copy.toByteArray())
                        }
                    }
                }
                KiSpeech.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: KiException) {
                KiSpeech.Failed(e.message!!)
            } catch (e: IOException) {
                KiSpeech.Failed("Mista kontakten med røysta. Prøv igjen.")
            } catch (e: Exception) {
                KiSpeech.Failed("Fekk ikkje spelt av røysta.")
            }
            // Er det alt starta ei ny opplesing, skal ikkje denne røre knappen
            if (player === p) { player = null; setSpeech(end) }
        }
    }

    private fun stopSpeech() {
        player?.stop(); player = null
        speechJob?.cancel(); speechJob = null
        setSpeech(KiSpeech.Idle)
    }

    private fun setSpeech(s: KiSpeech) = _state.update { it.copy(ki = it.ki.copy(speech = s)) }

    /** Prisen for lyd er ikkje klar med ein gong, så me spør nokre gonger. */
    private fun launchCostLookup(key: String, id: String) {
        costJob?.cancel()
        costJob = viewModelScope.launch {
            for (sec in listOf(3, 6, 12)) {
                delay(sec * 1000L)
                val usd = withContext(Dispatchers.IO) { kiClient.cost(key, id) } ?: continue
                _state.update { it.copy(ki = it.ki.copy(voiceCostUsd = usd)) }
                return@launch
            }
        }
    }

    /** «Fortel om flyet» */
    fun explainPlane(hex: String) {
        val a = _state.value.aircraft.find { it.hex == hex } ?: return
        askKi("plane:$hex", a.label) {
            ensureRoutes(listOf(a))
            KiPrompt.plane(KiFacts.plane(a, foundRoute(a)))
        }
    }

    /** «Kva skjer no?» */
    fun explainSituation() {
        val st = _state.value
        askKi("situation:${st.radiusKm}", "Kva skjer no?") {
            if (st.planeUpdated == null) throw KiException("Appen har ikkje fått flydata enno. Prøv igjen om litt.")
            ensureRoutes(KiFacts.picked(st.aircraft))
            val clock = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(st.planeUpdated))
            KiPrompt.situation(KiFacts.situation(st.aircraft, st.radiusKm, clock, ::foundRoute))
        }
    }

    private fun askKi(id: String, title: String, question: suspend () -> String) {
        // Eit nytt spørsmål kan kome medan det førre blir lese høgt
        kiJob?.cancel()
        stopSpeech()
        costJob?.cancel(); costJob = null
        _state.update { it.copy(ki = it.ki.copy(minimized = false, voiceCostUsd = null)) }
        val model = _state.value.ki.model
        val cacheKey = "${model.id}|$id"
        val now = System.currentTimeMillis()
        kiCache.values.removeAll { now - it.first > KI_CACHE_MS }
        kiCache[cacheKey]?.let { showKi(KiPanel(title, it.second)); return }

        showKi(KiPanel(title, KiAnswer.Loading))
        kiJob = viewModelScope.launch {
            val answer = try {
                val key = withContext(Dispatchers.IO) { kiSettings.loadKey() }
                    ?: throw KiException(NO_KEY)
                val q = question()
                val r = withContext(Dispatchers.IO) { kiClient.ask(key, model, KiPrompt.SYSTEM, q) }
                KiAnswer.Done(r.text, model, r.costUsd).also { kiCache[cacheKey] = System.currentTimeMillis() to it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                KiAnswer.Failed((e as? KiException)?.message ?: "Noko gjekk gale. Prøv igjen.")
            }
            showKi(KiPanel(title, answer))
        }
    }

    private fun showKi(p: KiPanel) = _state.update { it.copy(ki = it.ki.copy(panel = p)) }

    private fun foundRoute(a: Aircraft): FlightRoute? =
        (a.callsign?.let { _state.value.routes[it] } as? RouteLookup.Found)?.route

    /** Slår opp ruter som manglar, fire om gongen. Startar ikkje nye oppslag etter 8 sekund. */
    private suspend fun ensureRoutes(planes: List<Aircraft>) {
        withTimeoutOrNull(8000) {
            planes.mapNotNull { it.callsign }.distinct()
                .filter { cs -> _state.value.routes[cs].let { it !is RouteLookup.Found && it != RouteLookup.Unknown } }
                .chunked(4)
                .forEach { group -> group.map { async { fetchRoute(it) } }.awaitAll() }
        }
    }

    /** Oppdaterer spora med siste posisjonar. Kalla etter kvar oppdatering. */
    @Synchronized
    private fun updateTrails(): Map<String, List<TrailPoint>> {
        val st = _state.value
        val now = System.currentTimeMillis()
        val alive = HashSet<String>()
        for (a in st.aircraft) {
            val k = TrailBook.planeKey(a.hex); alive += k
            trailBook.add(k, a.lat, a.lon, now, minMeters = 150.0)
        }
        for (v in st.vessels) {
            val k = TrailBook.boatKey(v.mmsi); alive += k
            trailBook.add(k, v.lat, v.lon, now, minMeters = 25.0)
        }
        trailBook.prune(now, alive)
        return trailBook.snapshot()
    }

    private fun startPlanes() {
        if (planeJob?.isActive == true) return
        planeJob = viewModelScope.launch {
            while (isActive) {
                val r = _state.value.radiusKm
                try {
                    val res = withContext(Dispatchers.IO) { planes.fetch(Stord.LAT, Stord.LON, r) }
                    _state.update {
                        it.copy(
                            aircraft = res.aircraft, planeSource = res.source,
                            planeError = null, planeUpdated = System.currentTimeMillis(),
                        )
                    }
                    _state.update { it.copy(trails = updateTrails()) }
                } catch (e: Exception) {
                    _state.update { it.copy(planeError = e.message ?: "Nettverksfeil") }
                }
                delay(5000)
            }
        }
    }

    private fun startBoats() {
        if (aisJob?.isActive != true) {
            aisJob = viewModelScope.launch {
                ais.run(
                    onStatus = { s, err -> _state.update { it.copy(aisStatus = s, aisError = err) } },
                    // Tek med båtar litt utanfor radius, så dei ikkje blinkar inn og ut i kanten
                    onMessage = { store.add(it, Stord.LAT, Stord.LON, _state.value.radiusKm * 1.2) },
                )
            }
        }
        if (boatTickJob?.isActive != true) {
            // Oppdaterer kartet kvart 2. sekund i staden for for kvar melding
            boatTickJob = viewModelScope.launch {
                while (isActive) {
                    val list = withContext(Dispatchers.Default) { store.snapshot() }
                    _state.update { it.copy(vessels = list) }
                    _state.update { it.copy(trails = updateTrails()) }
                    delay(2000)
                }
            }
        }
    }

    override fun onCleared() = stop()

    private companion object {
        /** Kor lenge eit svar blir brukt om att. */
        const val KI_CACHE_MS = 90_000L
        const val NO_KEY = "Fekk ikkje opna nøkkelen. Lim han inn på nytt under tannhjulet → KI-innstillingar."
    }
}
