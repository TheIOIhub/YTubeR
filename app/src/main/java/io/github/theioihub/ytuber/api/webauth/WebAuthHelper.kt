package io.github.theioihub.ytuber.api.webauth

import io.github.theioihub.ytuber.api.tvauth.liveMessageParamsRaw
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest

fun parseCookieValue(cookieHeader: String, name: String): String? {
    return cookieHeader.split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("$name=") }
        ?.substringAfter('=')
        ?.takeIf { it.isNotBlank() }
}

fun extractSapisid(cookieHeader: String): String? {
    return parseCookieValue(cookieHeader, "__Secure-3PAPISID")
        ?: parseCookieValue(cookieHeader, "SAPISID")
        ?: parseCookieValue(cookieHeader, "__Secure-1PAPISID")
}

fun sha1Hex(input: String): String {
    val bytes = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
}

fun buildSapisidHashHeader(
    sapisid: String,
    origin: String = "https://www.youtube.com",
    nowEpochSec: Long = System.currentTimeMillis() / 1000
): String {
    val hash = sha1Hex("$nowEpochSec $sapisid $origin")
    val token = "${nowEpochSec}_$hash"
    return "SAPISIDHASH $token SAPISID3PHASH $token SAPISID1PHASH $token"
}

fun buildLiveChatSendBody(
    videoId: String,
    channelId: String,
    messageText: String,
    clientMessageId: String,
    context: JsonObject
): JsonObject = buildJsonObject {
    put("context", context)
    put("params", liveMessageParamsRaw(videoId, channelId))
    put("clientMessageId", clientMessageId)
    put("richMessage", buildJsonObject {
        put("textSegments", buildJsonArray {
            add(buildJsonObject { put("text", messageText) })
        })
    })
}
