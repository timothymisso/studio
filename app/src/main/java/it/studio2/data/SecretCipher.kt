package it.studio2.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifratura AES-GCM "a riposo" per i segreti dell'app (chiave Groq, API key
 * dei provider AI). La chiave di cifratura vive nell'Android Keystore ed è
 * device-specific: i valori sono salvati in Room come `Base64(iv):Base64(ct)`.
 *
 * Tutti i metodi sono fail-safe: in caso di errore (Keystore non disponibile,
 * dati non cifrati legacy, ecc.) ritornano `null`, e il chiamante ripiega sul
 * valore in chiaro. Questo garantisce che:
 * - i dati già salvati in chiaro continuino a funzionare;
 * - nessuna scrittura venga mai persa o resa illeggibile.
 */
object SecretCipher {

    private const val KEY_ALIAS = "studio2_secret_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    /** Cifra una stringa. Ritorna `null` in caso di errore (fallback in chiaro). */
    fun encrypt(plain: String): String? = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    } catch (e: Exception) {
        null
    }

    /** Decifra una stringa cifrata con [encrypt]. Ritorna `null` se non è cifrata/decifrabile. */
    fun decrypt(enc: String): String? {
        return try {
            val parts = enc.split(":")
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ct = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    /** Decifra se possibile, altrimenti restituisce il valore così com'è. */
    fun decryptOrPlain(enc: String): String = decrypt(enc) ?: enc

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }
}
