# Frodes Flyradar for Android

Kart over fly og båtar rundt Stord, i sanntid. Ingen konto, ingen nøkkel og ingen reklame.

- **Fly** frå opne ADS-B-nettverk ([adsb.lol](https://adsb.lol), med [adsb.fi](https://adsb.fi) som reserve), oppdatert kvart 5. sekund
- **Båtar** frå Kystverket sin opne AIS-straum, oppdatert fortløpande
- **Kart** frå OpenStreetMap

## Funksjonar (versjon 1.0)

- Fly farga etter høgd og rotert etter kurs
- Båtar farga etter type (ferje, last, tank, fiske, service, fritid)
- **Innstillingar under tannhjulet** (nytt i 0.3): vis fly, båtar, båtar i ro og spor, og vel radius (25, 50, 100 eller 200 km)
- **Båtar i ro er skjulte** som standard (nytt i 0.3): fortøydde, ankra eller under 0,5 knop. Kan slåast på, og blir då viste som prikkar
- Statuslinje med tal på fly og båtar, radius og når data sist vart oppdatert
- Trykk på eit fly eller ein båt for detaljar: høgd, fart, kurs, type, destinasjon, MMSI/ICAO o.l.
- **Flyrute** (nytt i 0.2): trykk på eit rutefly for å sjå kvar det kjem frå og skal, med linje på kartet og avstand att til målet. Ruta blir slått opp på kallesignalet hos [adsbdb.com](https://www.adsbdb.com)
- **Spor** (nytt i 0.2): strek bak fly og båtar som viser kvar dei har vore dei siste 20 minutta (sidan appen vart opna). Kan slåast av under tannhjulet
- **Forventa ankomst for båtar** (nytt i 0.2), frå AIS, vist i lokal tid
- Forklaring på fargane under ⓘ-knappen
- **Om Flyradar** under tannhjulet (nytt i 0.4): versjon, lisens, datakjelder og bibliotek
- Hentar data berre medan appen er open
- Grøn tittellinje med «Frodes Flyradar»
- Krev Android 8.0 eller nyare

## KI-delen (under utprøving)

- **«Fortel om flyet»** på flykortet: ein språkmodell fortel om flytypen, posisjonen og ruta
- **«Kva skjer no?»** på kartet: eit samla bilete av trafikken rundt Stord
- **«Les høgt»** brukar Gemini 3.8 Flash TTS via OpenRouter, same talemodell som KI-debatten på imstord.no. Du kan velje mellom tre røyster, eller den gratis røysta i telefonen. Medan røysta les, krympar teksten til ei linje nedst, så du kan følgje med på kartet
- **Rosa ringar** viser flya KI-en fortel om. Den tjukke ringen følgjer røysta (omtrentleg)
- Krev din eigen nøkkel frå [OpenRouter](https://openrouter.ai/settings/keys), som du limer inn under tannhjulet → KI-innstillingar. Der vel du òg modell. Utan nøkkel verkar resten av appen som før
- Nøkkelen blir lagra kryptert på telefonen, er ikkje med i sikkerheitskopien og blir berre send til OpenRouter

Arbeidsdelinga er at **koden finn fakta, og KI-en fortel**: avstand, tid att og retning blir rekna ut i appen, og ruta kjem frå adsbdb. Stemmer ruta dårleg med posisjon og kurs, får KI-en vite at ho er usikker.

## Installere

1. Last ned `Flyradar-x.y-release.apk` frå [Releases](../../releases).
2. Opne fila på telefonen og tillat installasjon frå denne kjelda når telefonen spør.

### Automatiske oppdateringar med Obtainium

Legg til `https://github.com/Frodolini/Flyradar-Android` i [Obtainium](https://github.com/ImranR98/Obtainium).

## Byggje sjølv

Opne mappa i **Android Studio** og trykk ▶ Run. Eller frå kommandolinja:

```bash
./gradlew testDebugUnitTest   # køyr testane (og lag skjermbilete i app/build/skjermbilete/)
./gradlew assembleDebug       # byggjer testversjonen «Flyradar KI»: app/build/outputs/apk/debug/Flyradar-x.y-debug.apk
./gradlew assembleRelease     # signert versjon: app/build/outputs/apk/release/Flyradar-x.y-release.apk
```

Testversjonen (debug) har eigen app-ID, så han ligg ved sida av den vanlege Flyradar på telefonen.

Signert release-bygg krev fila `keystore.properties` i rotmappa (ligg **ikkje** i repoet):

```properties
storeFile=/sti/til/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Ved ny versjon: auk `versionCode` (og `versionName`) i `app/build.gradle.kts`, byggj med
`assembleRelease` og legg APK-fila ut som ein release med namnet «Flyradar Android x.y».

## Korleis prosjektet heng saman

| Fil | Kva han gjer |
|---|---|
| `app/build.gradle.kts` | Byggjeoppsett: namn, versjon, Android-versjonar, bibliotek, signering |
| `gradle/libs.versions.toml` | Alle bibliotek og versjonar samla på éin stad |
| `AndroidManifest.xml` | «Visittkortet» til appen, med løyve til internett |
| `MainActivity.kt` | Inngangen til appen; startar og stoppar datahentinga |
| `ui/RadarViewModel.kt` | Held på tilstanden: fly, båtar, val og brytarar. Hentar data i bakgrunnen |
| `ui/RadarScreen.kt` | Skjermbiletet: tittellinje med innstillingar, statuslinje, infokort og forklaring |
| `ui/RadarMap.kt` | Kartet (osmdroid) og markørane på det |
| `ui/AboutDialog.kt` | «Om Flyradar»: versjon, lisens, datakjelder og bibliotek |
| `ui/MapIcons.kt` | Teiknar fly- og båtikon i rett farge og retning |
| `ui/theme/Theme.kt` | Fargar, lyst/mørkt tema og den grøne tittellinja |
| `data/Aircraft.kt` | Les flydata (JSON) frå adsb.lol / adsb.fi |
| `data/AircraftClient.kt` | Hentar flydata over HTTPS |
| `data/Vessel.kt` | Båtar, båttypar og `VesselStore`, som fører saman posisjon og namn |
| `data/FlightRoute.kt` | Slår opp flyrute (frå–til) på kallesignalet hos adsbdb.com |
| `data/Trails.kt` | `TrailBook`, som hugsar posisjonar og lagar spor |
| `data/Geo.kt` | Midtpunktet (Stord) og avstandsrekning |
| `ki/KiFacts.kt` | Reknar ut og set opp faktalista KI-en får |
| `ki/KiPrompt.kt` | Instruksen til språkmodellen: tone, lengd og reglar |
| `ki/AircraftTypes.kt` | Omset flytypekodar til namn, t.d. A20N til Airbus A320neo |
| `ki/OpenRouterClient.kt` | Spør modellen via OpenRouter, og forklarer feil |
| `ki/KiSettings.kt` | Lagrar nøkkelen kryptert, og val av modell og røyst |
| `ki/KiModel.kt` | Modellane du kan velje, og tilstanden til KI-delen |
| `ki/KiMentions.kt` | Finn flya som er nemnde i svaret, til ringane på kartet |
| `ui/RouteBook.kt` | Held styr på ruteoppslag, og prøver på nytt når dei feilar |
| `ki/KiVoice.kt` | Røystene du kan velje, og regien til talemodellen |
| `ki/Narration.kt` | Deler opplesinga i bitar, så lyden kjem raskt i gang |
| `ki/PcmPlayer.kt` | Spelar av lyden medan han blir lasta ned |
| `ki/Speaker.kt` | Røysta i telefonen |
| `ui/KiDialogs.kt` | Vindauga for svar og KI-innstillingar |
| `ais/AisDecoder.kt` | Dekodar AIS-meldingar (six-bit-format) til posisjon, namn, type osv. |
| `ais/AisStream.kt` | TCP-kopling til Kystverket, med automatisk gjenoppkopling |
| `src/test/...` | Testar: AIS-dekoding, flydata, ruter, ETA, spor, båtlager og skjermbilete (Robolectric) |

## Datakjelder

- **ADS-B:** Fly sender posisjon, høgd og fart på 1090 MHz. Frivillige mottakarar over heile verda deler dette med adsb.lol og adsb.fi, som har opne API.
- **Flyruter:** ADS-B seier ikkje kvar flyet skal. adsbdb.com har ein open database over kva rute kvart kallesignal vanlegvis flyg. Ekstraflygingar kan få feil rute, og småfly og helikopter har sjeldan rute.
- **AIS:** Båtar sender posisjon og skipsdata på VHF. Kystverket samlar dette frå landstasjonar langs kysten og deler ein open straum (`153.44.253.27:5631`) under Norsk lisens for offentlege data (NLOD). Nokre mindre fartøy er filtrerte bort.

## Versjonar

- **1.0**: Første ferdige versjon, signert og lagt ut som release. Tittelen er «Frodes Flyradar»
- **0.4**: «Om Flyradar» med versjon, lisens og kjelder; lisensen er GPL-3.0
- **0.3**: Innstillingar under tannhjulet, båtar i ro skjulte som standard, tal i statuslinja
- **0.2**: Flyrute, spor bak fly og båtar, forventa ankomst for båtar
- **0.1**: Første versjon: fly og båtar på kart

Appen er skriven i **Kotlin** med **Jetpack Compose**.

## Lisens

© 2026 Frode Fjellanger

Flyradar er fri programvare: du kan dele og endre han under vilkåra i
[GNU General Public License, versjon 3](LICENSE). Det du deler vidare, må òg vere
GPL-3.0 med open kjeldekode. Programmet kjem **utan nokon form for garanti**.

Biblioteka appen brukar (osmdroid, Jetpack Compose/AndroidX og Kotlin) er under
Apache License 2.0. Kartdata © OpenStreetMap-bidragsytarar (ODbL). AIS-data frå
Kystverket under Norsk lisens for offentlege data (NLOD).
