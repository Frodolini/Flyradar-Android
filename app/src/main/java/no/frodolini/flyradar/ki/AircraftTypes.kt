package no.frodolini.flyradar.ki

/**
 * Omset ICAO-koden for flytypen (t.d. "A20N") til eit namn folk kjenner att.
 * Koden gjer dette, ikkje KI-en, så namnet alltid blir rett. Manglar ein type,
 * er det berre å leggje til ei linje.
 */
object AircraftTypes {
    private const val JET = "passasjerfly med to jetmotorar"
    private const val WIDE = "stort langdistansefly med to midtgangar og to jetmotorar"
    private const val QUAD = "stort langdistansefly med fire jetmotorar"
    private const val PROP = "passasjerfly med to propellmotorar"
    private const val HELI = "helikopter"

    private val types: Map<String, Pair<String, String>> = mapOf(
        "A318" to ("Airbus A318" to JET), "A319" to ("Airbus A319" to JET),
        "A320" to ("Airbus A320" to JET), "A321" to ("Airbus A321" to JET),
        "A19N" to ("Airbus A319neo" to JET), "A20N" to ("Airbus A320neo" to JET),
        "A21N" to ("Airbus A321neo" to JET),
        "BCS1" to ("Airbus A220-100" to JET), "BCS3" to ("Airbus A220-300" to JET),
        "A332" to ("Airbus A330-200" to WIDE), "A333" to ("Airbus A330-300" to WIDE),
        "A338" to ("Airbus A330-800neo" to WIDE), "A339" to ("Airbus A330-900neo" to WIDE),
        "A343" to ("Airbus A340-300" to QUAD), "A346" to ("Airbus A340-600" to QUAD),
        "A359" to ("Airbus A350-900" to WIDE), "A35K" to ("Airbus A350-1000" to WIDE),
        "A388" to ("Airbus A380" to QUAD),
        "B736" to ("Boeing 737-600" to JET), "B737" to ("Boeing 737-700" to JET),
        "B738" to ("Boeing 737-800" to JET), "B739" to ("Boeing 737-900" to JET),
        "B38M" to ("Boeing 737 MAX 8" to JET), "B39M" to ("Boeing 737 MAX 9" to JET),
        "B752" to ("Boeing 757-200" to JET), "B753" to ("Boeing 757-300" to JET),
        "B744" to ("Boeing 747-400" to QUAD), "B748" to ("Boeing 747-8" to QUAD),
        "B762" to ("Boeing 767-200" to WIDE), "B763" to ("Boeing 767-300" to WIDE),
        "B764" to ("Boeing 767-400" to WIDE),
        "B772" to ("Boeing 777-200" to WIDE), "B77L" to ("Boeing 777-200LR eller 777F" to WIDE),
        "B77W" to ("Boeing 777-300ER" to WIDE),
        "B788" to ("Boeing 787-8 Dreamliner" to WIDE), "B789" to ("Boeing 787-9 Dreamliner" to WIDE),
        "B78X" to ("Boeing 787-10 Dreamliner" to WIDE),
        "E170" to ("Embraer 170" to JET), "E75L" to ("Embraer 175" to JET), "E75S" to ("Embraer 175" to JET),
        "E190" to ("Embraer 190" to JET), "E195" to ("Embraer 195" to JET),
        "E290" to ("Embraer 190-E2" to JET), "E295" to ("Embraer 195-E2" to JET),
        "CRJ9" to ("Bombardier CRJ900" to JET), "CRJX" to ("Bombardier CRJ1000" to JET),
        "DH8A" to ("De Havilland Canada Dash 8-100" to PROP), "DH8B" to ("De Havilland Canada Dash 8-200" to PROP),
        "DH8C" to ("De Havilland Canada Dash 8-300" to PROP), "DH8D" to ("De Havilland Canada Dash 8-400" to PROP),
        "AT45" to ("ATR 42-500" to PROP), "AT46" to ("ATR 42-600" to PROP),
        "AT75" to ("ATR 72-500" to PROP), "AT76" to ("ATR 72-600" to PROP),
        "BE20" to ("Beechcraft King Air 200" to "lite fly med to propellmotorar"),
        "B350" to ("Beechcraft King Air 350" to "lite fly med to propellmotorar"),
        "PC12" to ("Pilatus PC-12" to "lite fly med éin propellmotor"),
        "C172" to ("Cessna 172" to "småfly med éin propellmotor"),
        "C30J" to ("Lockheed C-130J Hercules" to "militært transportfly med fire propellmotorar"),
        "P8" to ("Boeing P-8 Poseidon" to "militært overvakingsfly over hav"),
        "S92" to ("Sikorsky S-92" to HELI), "EC25" to ("Airbus H225 Super Puma" to HELI),
        "AS32" to ("Super Puma" to HELI), "AS50" to ("Airbus H125 / AS350 Écureuil" to HELI),
        "A139" to ("AgustaWestland AW139" to HELI), "A169" to ("AgustaWestland AW169" to HELI),
        "A189" to ("AgustaWestland AW189" to HELI), "EH10" to ("AgustaWestland AW101" to HELI),
        "EC35" to ("Airbus H135" to HELI), "EC45" to ("Airbus H145" to HELI),
        "R44" to ("Robinson R44" to HELI),
    )

    fun name(code: String?): String? = types[code?.uppercase()]?.first
    fun kind(code: String?): String? = types[code?.uppercase()]?.second
}
