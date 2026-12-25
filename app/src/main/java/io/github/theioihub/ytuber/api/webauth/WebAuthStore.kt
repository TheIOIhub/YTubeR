package io.github.theioihub.ytuber.api.webauth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import io.github.theioihub.ytuber.LibreTubeApp
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persists the YouTube web cookie header. The cookie is stored AES/GCM-wrapped
 * with an AndroidKeyStore key in a dedicated prefs file. A backed-up ciphertext
 * is useless without the (non-backed-up) Keystore key.
 */
object WebAuthStore {
    private const val PREFS_NAME = "youtube_web_auth"
    private const val KEY_ALIAS = "ytuber_web_cookies"
    private const val KEY_ENCRYPTED_COOKIE = "cookie_header_enc"
    private const val GCM_TAG_BITS = 128

    private val prefs by lazy {
        LibreTubeApp.instance.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
    }

    fun isLoggedIn(): Boolean {
        val cookie = getCookieHeader() ?: return false
        return extractSapisid(cookie) != null
    }

    fun saveCookieHeader(cookieHeader: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val ct = Base64.encodeToString(
            cipher.doFinal(cookieHeader.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP
        )
        prefs.edit { putString(KEY_ENCRYPTED_COOKIE, "$iv:$ct") }
    }

    fun getCookieHeader(): String? {
        val stored = prefs.getString(KEY_ENCRYPTED_COOKIE, null) ?: return null
        return try {
            val (ivB64, ctB64) = stored.split(":", limit = 2)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(GCM_TAG_BITS, Base64.decode(ivB64, Base64.NO_WRAP))
            )
            cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)).toString(Charsets.UTF_8)
        } catch (e: Exception) {
            // Keystore entry gone (e.g. restored backup) or corrupt data: treat as logged out.
            clear()
            null
        }
    }

    fun clear() {
        prefs.edit { clear() }
        try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
        } catch (e: Exception) {
            // best effort; stored ciphertext is removed above regardless
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}
