package no.frodolini.flyradar.ki

import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder

/** Feil med ei forklaring som kan visast til brukaren. Nøkkelen er aldri med i teksten. */
class KiException(message: String) : Exception(message)

/** Spør ein språkmodell via openrouter.ai, med nøkkelen til brukaren. */
class OpenRouterClient(private val base: String = "https://openrouter.ai/api/v1") {

    data class Reply(val text: String, val costUsd: Double?)

    /** Kallar nettet, så må køyrast utanfor hovudtråden. */
    fun ask(key: String, model: KiModel, system: String, user: String): Reply {
        val conn = open("/chat/completions", key)
        try {
            post(conn, body(model, system, user))
            val code = conn.responseCode
            if (code != 200) throw KiException(errorText(code))
            return parse(conn.inputStream.bufferedReader().use { it.readText() })
        } catch (e: SocketTimeoutException) {
            throw KiException("KI-en brukte for lang tid. Prøv igjen.")
        } catch (e: IOException) {
            throw KiException("Fekk ikkje kontakt med OpenRouter. Er telefonen på nett?")
        } finally {
            conn.disconnect()
        }
    }

    /** Lyden frå talemodellen, klar til å spelast av medan han kjem. */
    class Speech(val input: InputStream, val rate: Int, val generationId: String?, private val conn: HttpURLConnection) : Closeable {
        override fun close() = conn.disconnect()
    }

    /** Bed talemodellen lese [text]. Den som kallar, må lukke svaret. */
    fun speak(key: String, voice: String, text: String): Speech {
        val conn = open("/audio/speech", key)
        try {
            post(conn, speechBody(voice, text))
            val code = conn.responseCode
            if (code == 400 || code == 404)
                throw KiException("Røysta er ikkje tilgjengeleg no. Vel ei anna under tannhjulet → KI-innstillingar.")
            if (code != 200) throw KiException(errorText(code))
            val type = conn.contentType.orEmpty()
            if ("json" in type || "mpeg" in type) throw KiException("Fekk ikkje lyd eg kan spele av. Prøv igjen.")
            return Speech(conn.inputStream, sampleRate(type), conn.getHeaderField("X-Generation-Id"), conn)
        } catch (e: Exception) {
            conn.disconnect()
            throw when (e) {
                is SocketTimeoutException -> KiException("Røysta brukte for lang tid. Prøv igjen.")
                is IOException -> KiException("Fekk ikkje kontakt med OpenRouter. Er telefonen på nett?")
                else -> e
            }
        }
    }

    /** Kva eit svar kosta. null når prisen ikkje er klar enno. */
    fun cost(key: String, generationId: String): Double? {
        val conn = open("/generation?id=" + URLEncoder.encode(generationId, "UTF-8"), key)
        return try {
            if (conn.responseCode != 200) null
            else (JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                .optJSONObject("data")?.opt("total_cost") as? Number)?.toDouble()
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun open(path: String, key: String) = (URL(base + path).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 60_000
        // Nøkkelen skal ikkje følgje med til ei anna adresse
        instanceFollowRedirects = false
        setRequestProperty("Authorization", "Bearer $key")
        setRequestProperty("X-Title", "Frodes Flyradar")
    }

    private fun post(conn: HttpURLConnection, json: String) {
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.outputStream.use { it.write(json.toByteArray()) }
    }

    companion object {
        fun speechBody(voice: String, text: String): String = JSONObject()
            .put("model", KiVoice.MODEL)
            .put("input", text)
            .put("voice", voice)
            .put("instructions", KiVoice.INSTRUCTIONS)
            .put("response_format", "pcm")
            .toString()

        /** Lydprøver i sekundet, frå t.d. "audio/pcm;rate=24000". Gemini brukar 24 kHz. */
        fun sampleRate(contentType: String): Int =
            Regex("rate=(\\d+)", RegexOption.IGNORE_CASE).find(contentType)?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { it in 8000..96000 } ?: 24000

        fun body(model: KiModel, system: String, user: String): String = JSONObject()
            .put("model", model.id)
            .put("max_tokens", 1500)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", user)))
            .toString()

        fun parse(json: String): Reply {
            val root = try { JSONObject(json) } catch (e: org.json.JSONException) {
                throw KiException("Fekk eit svar eg ikkje forstod. Prøv igjen.")
            }
            // OpenRouter kan melde feil i svaret sjølv om statuskoden er 200
            root.optJSONObject("error")?.let { throw KiException(errorText(it.optInt("code"))) }
            val choice = root.optJSONArray("choices")?.optJSONObject(0)
            val content = choice?.optJSONObject("message")?.opt("content") as? String
            val text = content?.trim().orEmpty()
            if (text.isEmpty()) throw KiException("KI-en svarte utan tekst. Prøv igjen.")
            val cost = (root.optJSONObject("usage")?.opt("cost") as? Number)?.toDouble()
            return Reply(text, cost)
        }

        fun errorText(code: Int): String = when (code) {
            401 -> "Nøkkelen vart ikkje godteken. Sjekk han under tannhjulet → KI-innstillingar."
            402 -> "Det er ikkje nok kreditt på OpenRouter-kontoen."
            403 -> "Nøkkelen har nådd kredittgrensa si, eller han har ikkje tilgang til modellen."
            404 -> "Fann ikkje modellen hos OpenRouter. Prøv den andre under tannhjulet → KI-innstillingar."
            408, 504, 524 -> "KI-en brukte for lang tid. Prøv igjen."
            429 -> "For mange spørsmål på kort tid. Vent litt og prøv igjen."
            in 500..599 -> "OpenRouter eller modellen har problem akkurat no. Prøv igjen om litt."
            else -> "Noko gjekk gale (feil $code)."
        }
    }
}
