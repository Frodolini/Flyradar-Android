package no.frodolini.flyradar.ki

import no.frodolini.flyradar.data.Aircraft
import no.frodolini.flyradar.data.FlightRoute
import no.frodolini.flyradar.data.KM_PER_NM
import no.frodolini.flyradar.data.Stord
import no.frodolini.flyradar.data.bearingDeg
import no.frodolini.flyradar.data.compass
import no.frodolini.flyradar.data.distanceKm
import kotlin.math.abs
import kotlin.math.roundToInt

/** Ruta til eit fly, slik appen kjenner henne. [answered] er false når oppslaget ikkje gav svar. */
data class KiRoute(val route: FlightRoute?, val answered: Boolean = true)

/**
 * Lagar faktalista KI-en får. Arbeidsdelinga er: koden finn og reknar ut fakta,
 * KI-en formulerer. Difor står alt av avstand, tid og retning ferdig utrekna her.
 * Veit ingenting om Android eller nettet, så det er lett å teste.
 */
object KiFacts {

    /** Så mange fly blir skildra kvar for seg i oversikta. Resten blir berre talde. */
    const val MAX_PLANES = 12

    private class Place(val name: String, val lat: Double, val lon: Double)

    private val places = listOf(
        Place("Leirvik på Stord", 59.78, 5.50), Place("Bergen", 60.39, 5.32), Place("Haugesund", 59.41, 5.27),
        Place("Stavanger", 58.97, 5.73), Place("Rosendal", 59.99, 6.01), Place("Odda", 60.07, 6.55),
        Place("Voss", 60.63, 6.42), Place("Sauda", 59.65, 6.35), Place("Egersund", 58.45, 6.00),
        Place("Flekkefjord", 58.30, 6.66), Place("Kristiansand", 58.15, 8.00), Place("Hovden", 59.56, 7.35),
        Place("Rjukan", 59.88, 8.59), Place("Geilo", 60.53, 8.21), Place("Flåm", 60.86, 7.11),
        Place("Sogndal", 61.23, 7.10), Place("Førde", 61.45, 5.86), Place("Florø", 61.60, 5.03),
    )

    /** T.d. "om lag 20 km aust for Odda". */
    fun position(lat: Double, lon: Double): String {
        val p = places.minBy { distanceKm(lat, lon, it.lat, it.lon) }
        val km = distanceKm(lat, lon, p.lat, p.lon)
        if (km < 5) return "ved ${p.name}"
        return "om lag ${km.roundToInt()} km ${compass(bearingDeg(p.lat, p.lon, lat, lon))} for ${p.name}"
    }

    /**
     * Ruta blir slått opp på kallesignalet og kan vere feil. Ho er tvilsam viss
     * flyet er langt utanfor vegen, eller flyg bort frå målet.
     */
    fun routeLooksWrong(a: Aircraft, r: FlightRoute): Boolean {
        val from = distanceKm(r.origin.lat, r.origin.lon, a.lat, a.lon)
        val left = distanceKm(a.lat, a.lon, r.destination.lat, r.destination.lon)
        val direct = distanceKm(r.origin.lat, r.origin.lon, r.destination.lat, r.destination.lon)
        val detour = from + left - direct
        if (detour > 150 && from + left > direct * 1.3) return true
        // Nær flyplassane svingar flya mykje, så der seier kursen lite
        val track = a.track ?: return false
        if (a.onGround || from < 100 || left < 100) return false
        val diff = abs((track - bearingDeg(a.lat, a.lon, r.destination.lat, r.destination.lon) + 540) % 360 - 180)
        return diff > 90
    }

    /** Minutt att til målet med farten flyet har no. null når det ikkje gjev meining. */
    fun minutesLeft(a: Aircraft, r: FlightRoute): Int? {
        val kmh = (a.speedKnots ?: return null) * KM_PER_NM
        if (a.onGround || kmh < 185 || routeLooksWrong(a, r)) return null
        return (distanceKm(a.lat, a.lon, r.destination.lat, r.destination.lon) / kmh * 60).roundToInt()
    }

    fun duration(min: Int): String = when {
        min < 90 -> "om lag $min minutt"
        else -> {
            val r = (min / 10.0).roundToInt() * 10
            "om lag ${r / 60} timar" + if (r % 60 == 0) "" else " og ${r % 60} minutt"
        }
    }

    /** Alt me veit om eitt fly. */
    fun plane(a: Aircraft, r: KiRoute): String = plane(a, r.route, r.answered)

    private fun plane(a: Aircraft, route: FlightRoute?, answered: Boolean): String = lines(
        "Kallesignal" to (a.callsign ?: "manglar"),
        "Registrering" to a.registration,
        "Flytype" to typeText(a),
        "Flyselskap" to route?.airline,
        "Rute" to if (answered) routeText(a, route) else "ikkje henta",
        "Posisjon" to position(a.lat, a.lon),
        "Avstand frå Stord" to "${distanceKm(Stord.LAT, Stord.LON, a.lat, a.lon).roundToInt()} km",
        "Høgd" to altitudeText(a),
        "Høgd samanlikna" to mountainText(a),
        "Temperatur ute" to temperatureText(a),
        "Stig eller søkk" to verticalText(a),
        "Fart" to a.speedKnots?.let { "${(it * KM_PER_NM).roundToInt()} km/t (${it.roundToInt()} knop)" },
        "Fart i minuttet" to a.speedKnots?.takeIf { !a.onGround && it > 100 }
            ?.let { "om lag ${number(it * KM_PER_NM / 60)} km kvart minutt" },
        "Kurs" to a.track?.let { "${it.roundToInt()} grader (${compass(it)})" },
        "Retning rett mot målet" to route?.takeIf { !a.onGround && !routeLooksWrong(a, it) }?.let {
            val b = bearingDeg(a.lat, a.lon, it.destination.lat, it.destination.lon)
            "${b.roundToInt()} grader (${compass(b)})"
        },
        "Att til målet" to route?.takeIf { !routeLooksWrong(a, it) }?.let {
            "${distanceKm(a.lat, a.lon, it.destination.lat, it.destination.lon).roundToInt()} km i luftlinje"
        },
        "Tid att med farten no" to route?.let { minutesLeft(a, it) }
            ?.let { duration(it) + " (innflyging og landing kjem i tillegg)" },
    )

    /** Flya som blir skildra i oversikta: dei i lufta, nærast Stord først. */
    fun picked(all: List<Aircraft>): List<Aircraft> =
        all.filter { !it.onGround }
            .sortedBy { distanceKm(Stord.LAT, Stord.LON, it.lat, it.lon) }
            .take(MAX_PLANES)

    /** Oversikt over alle flya innanfor radiusen. */
    fun situation(all: List<Aircraft>, radiusKm: Int, clock: String, route: (Aircraft) -> KiRoute): String {
        val air = all.filter { !it.onGround }
        val chosen = picked(all)
        return buildString {
            appendLine("Klokka: $clock")
            appendLine("Område: innanfor $radiusKm km frå Stord")
            appendLine("Fly i lufta: ${air.size}")
            appendLine("Fly på bakken: ${all.size - air.size}")
            appendLine("I lufta over 25 000 fot: ${air.count { (it.altitudeFt ?: 0) >= 25000 }}")
            if (chosen.size < air.size) appendLine("Under er berre dei ${chosen.size} nærast Stord skildra.")
            chosen.forEachIndexed { i, a ->
                appendLine()
                appendLine("Fly ${i + 1}")
                appendLine(plane(a, route(a)))
            }
        }.trim()
    }

    private fun typeText(a: Aircraft): String {
        val name = AircraftTypes.name(a.type) ?: a.description ?: a.type?.let { "ICAO-kode $it" } ?: return "ukjend"
        return name + (AircraftTypes.kind(a.type)?.let { ", $it" } ?: "")
    }

    private fun routeText(a: Aircraft, r: FlightRoute?): String = when {
        r == null -> "ukjend"
        routeLooksWrong(a, r) ->
            "usikker. Oppslaget seier ${r.origin.label} til ${r.destination.label}, men det stemmer dårleg med posisjon og kurs"
        else -> "${r.origin.label} til ${r.destination.label}"
    }

    private fun altitudeText(a: Aircraft): String? =
        if (a.onGround) "på bakken"
        else a.altitudeFt?.let { "${(it * 0.3048 / 100).roundToInt() * 100} meter ($it fot)" }

    private fun mountainText(a: Aircraft): String? {
        val times = (a.altitudeFt?.takeIf { !a.onGround } ?: return null) * 0.3048 / GALDHOPIGGEN_M
        return if (times < 1.25) null else "om lag ${number(times)} gonger så høgt som Galdhøpiggen"
    }

    /** Målt viss flyet sender det, elles kva som er vanleg i høgda (standardatmosfæren). */
    private fun temperatureText(a: Aircraft): String? {
        if (a.onGround) return null
        a.outsideTempC?.let { return "om lag ${degrees(it)} (frå data flyet sender)" }
        val km = (a.altitudeFt ?: return null) * 0.3048 / 1000
        if (km < 2) return null     // nær bakken avgjer vêret meir enn høgda
        return "om lag ${degrees(maxOf(15 - 6.5 * km, -56.5))} (vanleg i denne høgda, ikkje målt)"
    }

    private fun degrees(c: Double): String = c.roundToInt().let { if (it < 0) "minus ${-it} grader" else "$it grader" }

    /** Næraste halve, med komma: 4,5 eller 15. */
    private fun number(v: Double): String {
        val halves = (v * 2).roundToInt()
        return if (halves % 2 == 0) "${halves / 2}" else "${halves / 2},5"
    }

    private const val GALDHOPIGGEN_M = 2469.0

    private fun verticalText(a: Aircraft): String? {
        if (a.onGround) return null
        val v = a.verticalRate ?: return null
        return if (abs(v) < 250) "flyg i jamn høgd" else "${if (v > 0) "stig" else "søkk"} med ${abs(v)} fot i minuttet"
    }

    private fun lines(vararg f: Pair<String, String?>): String =
        f.filter { !it.second.isNullOrBlank() }
            // Éi linje per felt, uansett kva flyet sender
            .joinToString("\n") { "${it.first}: ${it.second!!.replace(Regex("\\s+"), " ")}" }
}
