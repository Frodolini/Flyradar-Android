package no.frodolini.flyradar.ki

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Lagrar OpenRouter-nøkkelen modellvalet og røysta på telefonen.
 *
 * API-nøkkelen blir kryptert (AES-GCM) med ein nøkkel frå Android Keystore, som
 * ikkje kan hentast ut av telefonen. Fila er halden utanfor sikkerheitskopien
 * til Google (sjå res/xml/backup_rules.xml).
 */
class KiSettings(context: Context) {
    private val prefs = context.getSharedPreferences("ki", Context.MODE_PRIVATE)

    var model: KiModel
        get() = KiModel.of(prefs.getString("model", null))
        set(v) = prefs.edit().putString("model", v.id).apply()

    var voice: KiVoice
        get() = KiVoice.of(prefs.getString("voice", null))
        set(v) = prefs.edit().putString("voice", v.name).apply()

    fun hasKey(): Boolean = prefs.contains("key")

    /** null når ingen nøkkel er lagra, eller han ikkje lèt seg opne (t.d. etter flytting til ny telefon). */
    fun loadKey(): String? {
        val raw = prefs.getString("key", null) ?: return null
        return try {
            val (iv, data) = raw.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
            val c = Cipher.getInstance(TRANSFORMATION)
            c.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, iv))
            String(c.doFinal(data))
        } catch (e: Exception) {
            null
        }
    }

    /** Kastar unntak viss telefonen ikkje klarer å kryptere. Då blir ingenting lagra. */
    fun saveKey(key: String) {
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.ENCRYPT_MODE, secret())
        val data = c.doFinal(key.toByteArray())
        val raw = listOf(c.iv, data).joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
        prefs.edit().putString("key", raw).apply()
    }

    fun removeKey() = prefs.edit().remove("key").apply()

    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
    }

    private companion object {
        const val ALIAS = "flyradar_ki"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
