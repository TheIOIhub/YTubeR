package io.github.theioihub.ytuber.api.tvauth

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
 * Persists the YouTube TV refresh token. Only the refresh token is stored
 * long-term, AES/GCM-wrapped with an AndroidKeyStore key, in a dedicated
 * prefs file. The access token lives in memory only ([TvInnertubeClient]).
 * A backed-up ciphertext is useless without the (non-backed-up) Keystore key.
 */
object TvAuthStore {
    private const val PREFS_NAME = "youtube_tv_auth"
    private const val KEY_ALIAS = "ytuber_tv_refresh_token"
    private const val KEY_ENCRYPTED_REFRESH = "refresh_token_enc"
    private const val KEY_ACCOUNT_NAME = "account_name"
    private const val KEY_LAST_IMPORT_SUMMARY = "last_import_summary"
    private const val KEY_LAST_SYNC_EPOCH_SEC = "last_sync_epoch_sec"

    /** Auto-syncs run at most every 15 minutes (app-start/manual pulls share the throttle). */
    const val AUTO_SYNC_INTERVAL_SEC = 900L
    private const val GCM_TAG_BITS = 128

    private val prefs by lazy {
        LibreTubeApp.instance.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
    }

    fun isConnected(): Boolean = prefs.getString(KEY_ENCRYPTED_REFRESH, null) != null

    fun saveRefreshToken(refreshToken: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val ct = Base64.encodeToString(cipher.doFinal(refreshToken.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        prefs.edit { putString(KEY_ENCRYPTED_REFRESH, "$iv:$ct") }
    }

    fun getRefreshToken(): String? {
        val stored = prefs.getString(KEY_ENCRYPTED_REFRESH, null) ?: return null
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
            // Keystore entry gone (e.g. restored backup) or corrupt data: treat as disconnected.
            clear()
            null
        }
    }

    fun setAccountName(name: String) {
        prefs.edit { putString(KEY_ACCOUNT_NAME, name) }
    }

    fun getAccountName(): String = prefs.getString(KEY_ACCOUNT_NAME, "").orEmpty()

    /** Human-readable result of the last import pull, shown in Settings. Not secret. */
    fun setLastImportSummary(summary: String) {
        prefs.edit { putString(KEY_LAST_IMPORT_SUMMARY, summary) }
    }

    fun getLastImportSummary(): String = prefs.getString(KEY_LAST_IMPORT_SUMMARY, "").orEmpty()

    fun getLastSyncEpochSec(): Long = prefs.getLong(KEY_LAST_SYNC_EPOCH_SEC, 0L)

    fun setLastSyncEpochSec(epochSec: Long) {
        prefs.edit { putLong(KEY_LAST_SYNC_EPOCH_SEC, epochSec) }
    }

    fun isSyncDue(nowEpochSec: Long = System.currentTimeMillis() / 1000): Boolean =
        isConnected() && isTvSyncDue(getLastSyncEpochSec(), nowEpochSec, AUTO_SYNC_INTERVAL_SEC)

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

/** Pure throttle check for auto-sync (unit-testable). */
fun isTvSyncDue(lastSyncEpochSec: Long, nowEpochSec: Long, intervalSec: Long): Boolean =
    lastSyncEpochSec <= 0L || nowEpochSec - lastSyncEpochSec >= intervalSec
