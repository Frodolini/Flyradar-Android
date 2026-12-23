package no.frodolini.flyradar.data

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Stord, midtpunktet for kartet. */
object Stord {
    const val LAT = 59.78
    const val LON = 5.50
}

/** Avstand i km mellom to punkt på jorda (haversine-formelen). */
fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return 2 * r * asin(sqrt(a))
}

const val KM_PER_NM = 1.852

/** Retninga (0–360°) du må starte i for å ta kortaste veg frå punkt 1 til punkt 2. */
fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val a1 = Math.toRadians(lat1)
    val a2 = Math.toRadians(lat2)
    val dLon = Math.toRadians(lon2 - lon1)
    val y = sin(dLon) * cos(a2)
    val x = cos(a1) * sin(a2) - sin(a1) * cos(a2) * cos(dLon)
    return (Math.toDegrees(atan2(y, x)) + 360) % 360
}

/** Gjer grader om til ord, t.d. 83° til "aust". */
fun compass(deg: Double): String =
    listOf("nord", "nordaust", "aust", "søraust", "sør", "sørvest", "vest", "nordvest")[
        (((deg % 360 + 360) % 360) / 45.0).roundToInt() % 8]
