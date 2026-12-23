package no.frodolini.flyradar.ki

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/** Feil med ei forklaring som kan visast til brukaren. Nøkkelen er aldri med i teksten. */
class KiException(message: String) : Exception(message)

/** Spør ein språkmodell via openrouter.ai, med nøkkelen til brukaren. */
class OpenRouterClient(private val endpoint: String = "https://openrouter.ai/api/v1/chat/completions") {

    data class Reply(val text: String, val costUsd: Double?)

    /** Kallar nettet, så må køyrast utanfor hovudtråden. */
    fun ask(key: String, model: KiModel, system: String, user: String): Reply {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 60_000
            doOutput = true
            // Nøkkelen skal ikkje følgje med til ei anna adresse
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("X-Title", "Frodes Flyradar")
        }
        try {
            conn.outputStream.use { it.write(body(model, system, user).toByteArray()) }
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

    companion object {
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
