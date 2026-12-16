package io.github.theioihub.ytuber.api.tvauth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Android TV-style (device-code) authorisation against youtube.com/o/oauth2.
 * Port of the flow maintained in YouTube.js `OAuth2.ts`; see
 * spikes/android-tv-auth/FINDINGS.md for the live-verified behaviour.
 * The client identity is scraped from youtube.com/tv at runtime (creds rotate);
 * no secret is hard-coded in the app.
 */
data class TvDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val expiresIn: Int,
    val interval: Int
)

data class TvTokens(
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtEpochSec: Long
)

class TvAuthException(val error: String) : Exception(error)

private val CLIENT_IDENTITY_REGEX = Regex("""clientId:"([^"]+)",[^"]*?:"([^"]+)"""")
private val TV_SCRIPT_REGEX = Regex("""<script\s+id="base-js"\s+src="([^"]+)"[^>]*></script>""")

fun parseClientIdentity(baseJs: String): Pair<String, String>? {
    val match = CLIENT_IDENTITY_REGEX.find(baseJs) ?: return null
    return match.groupValues[1] to match.groupValues[2]
}

fun parseOAuthError(json: String): String? {
    val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
    return root["error"]?.jsonPrimitive?.contentOrNull
        ?: root["error_code"]?.jsonPrimitive?.contentOrNull
}

fun parseDeviceCode(json: String): TvDeviceCode? {
    val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
    val deviceCode = root["device_code"]?.jsonPrimitive?.contentOrNull ?: return null
    return TvDeviceCode(
        deviceCode = deviceCode,
        userCode = root["user_code"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        verificationUrl = root["verification_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        expiresIn = root["expires_in"]?.jsonPrimitive?.intOrNull ?: 1800,
        interval = root["interval"]?.jsonPrimitive?.intOrNull ?: 5
    )
}

fun parseTokenResponse(json: String, nowEpochSec: Long): TvTokens? {
    val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
    val accessToken = root["access_token"]?.jsonPrimitive?.contentOrNull ?: return null
    val expiresIn = root["expires_in"]?.jsonPrimitive?.intOrNull ?: 3600
    return TvTokens(
        accessToken = accessToken,
        refreshToken = root["refresh_token"]?.jsonPrimitive?.contentOrNull,
        expiresAtEpochSec = nowEpochSec + expiresIn
    )
}

object TvAuthClient {
    private const val YT_BASE = "https://www.youtube.com"
    private const val COBALT_UA = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
    private const val SCOPES =
        "http://gdata.youtube.com https://www.googleapis.com/auth/youtube-paid-content"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun fetchIdentity(): Pair<String, String> = withContext(Dispatchers.IO) {
        val (status, html) = httpGet("$YT_BASE/tv", mapOf("Referer" to "$YT_BASE/tv"))
        if (status != 200) throw TvAuthException("tv_http_$status")
        val scriptSrc = TV_SCRIPT_REGEX.find(html)?.groupValues?.get(1)
            ?: throw TvAuthException("tv_script_not_found")
        val scriptUrl = when {
            scriptSrc.startsWith("http") -> scriptSrc
            scriptSrc.startsWith("/") -> "$YT_BASE$scriptSrc"
            else -> "$YT_BASE/$scriptSrc"
        }
        val (scriptStatus, baseJs) = httpGet(scriptUrl, mapOf("Referer" to "$YT_BASE/tv"))
        if (scriptStatus != 200) throw TvAuthException("tv_script_http_$scriptStatus")
        parseClientIdentity(baseJs) ?: throw TvAuthException("client_identity_not_found")
    }

    suspend fun requestDeviceCode(clientId: String): TvDeviceCode = withContext(Dispatchers.IO) {
        val body = buildJson {
            put("client_id", clientId)
            put("scope", SCOPES)
            put("device_id", UUID.randomUUID().toString())
            put("device_model", "ytlr::")
        }
        val (status, text) = httpPost("$YT_BASE/o/oauth2/device/code", body)
        parseDeviceCode(text)
            ?: throw TvAuthException(parseOAuthError(text) ?: "device_code_http_$status")
    }

    suspend fun pollForTokens(
        clientId: String,
        clientSecret: String,
        deviceCode: String,
        intervalSec: Int,
        deadlineEpochSec: Long,
        onPending: () -> Unit = {}
    ): TvTokens {
        var interval = maxOf(intervalSec, 1)
        while (true) {
            val (status, text) = withContext(Dispatchers.IO) {
                httpPost(
                    "$YT_BASE/o/oauth2/token",
                    buildJson {
                        put("client_id", clientId)
                        put("client_secret", clientSecret)
                        put("code", deviceCode)
                        put("grant_type", "http://oauth.net/grant_type/device/1.0")
                    }
                )
            }
            parseTokenResponse(text, nowEpochSec())?.let { return it }
            when (val error = parseOAuthError(text) ?: "token_http_$status") {
                "authorization_pending" -> onPending()
                // RFC 8628: slow_down requires increasing the poll interval by 5s.
                "slow_down" -> {
                    interval += 5
                    onPending()
                }
                else -> throw TvAuthException(error)
            }
            if (nowEpochSec() >= deadlineEpochSec) throw TvAuthException("expired_token")
            delay(interval * 1000L)
        }
    }

    suspend fun refresh(clientId: String, clientSecret: String, refreshToken: String): TvTokens =
        withContext(Dispatchers.IO) {
            val (status, text) = httpPost(
                "$YT_BASE/o/oauth2/token",
                buildJson {
                    put("client_id", clientId)
                    put("client_secret", clientSecret)
                    put("refresh_token", refreshToken)
                    put("grant_type", "refresh_token")
                }
            )
            parseTokenResponse(text, nowEpochSec())
                ?: throw TvAuthException(parseOAuthError(text) ?: "refresh_http_$status")
        }

    /** Best-effort revocation; local wipe must happen regardless of outcome. */
    suspend fun revoke(refreshToken: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                httpPostRaw("https://oauth2.googleapis.com/revoke?token=$refreshToken", null)
            }
            runCatching {
                httpPost("$YT_BASE/o/oauth2/revoke", buildJson { put("token", refreshToken) })
            }
        }
    }

    private fun nowEpochSec(): Long = System.currentTimeMillis() / 1000

    private fun buildJson(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): String =
        kotlinx.serialization.json.buildJsonObject(block).toString()

    private fun httpGet(url: String, headers: Map<String, String>): Pair<Int, String> {
        val request = Request.Builder()
            .url(url)
            .addHeader("User-Agent", COBALT_UA)
            .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
            .build()
        return client.newCall(request).execute().use { resp ->
            resp.code to (resp.body?.string().orEmpty())
        }
    }

    private fun httpPost(url: String, jsonBody: String): Pair<Int, String> =
        httpPostRaw(url, jsonBody)

    private fun httpPostRaw(url: String, jsonBody: String?): Pair<Int, String> {
        val request = Request.Builder()
            .url(url)
            .addHeader("User-Agent", COBALT_UA)
            .post((jsonBody ?: "").toRequestBody("application/json".toMediaType()))
            .build()
        return client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful && resp.code >= 500) {
                throw IOException("HTTP ${resp.code} for $url")
            }
            resp.code to (resp.body?.string().orEmpty())
        }
    }
}
