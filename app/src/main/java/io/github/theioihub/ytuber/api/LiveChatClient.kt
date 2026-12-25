package io.github.theioihub.ytuber.api

import io.github.theioihub.ytuber.api.webauth.buildLiveChatSendBody
import io.github.theioihub.ytuber.api.webauth.buildSapisidHashHeader
import io.github.theioihub.ytuber.api.webauth.extractSapisid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class LiveChatMessage(
    val id: String,
    val author: String,
    val text: String,
    val timestampUsec: Long,
    val isPaid: Boolean = false
)

data class LiveChatContinuation(
    val token: String,
    val timeoutMs: Long
)

data class LiveChatPollResult(
    val messages: List<LiveChatMessage>,
    val continuation: LiveChatContinuation?
)

data class LiveChatBootstrap(
    val continuation: LiveChatContinuation,
    val channelId: String?
)

/** Merges [incoming] after [existing], deduplicating by id and keeping the newest tail. */
fun mergeLiveChatMessages(
    existing: List<LiveChatMessage>,
    incoming: List<LiveChatMessage>,
    maxSize: Int = 500
): List<LiveChatMessage> = (existing + incoming).distinctBy { it.id }.takeLast(maxSize)

/**
 * Minimal innertube live-chat client.
 *
 * The bundled extractor only handles standard comments, which are empty
 * during a livestream (YouTube serves live chat instead). This client talks
 * to the same `next` / `live_chat/get_live_chat` endpoints the web client
 * uses; no account or poToken is required for reading chat.
 */
object LiveChatClient {
    private const val API_KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36"

    suspend fun fetchInitialContinuation(videoId: String): LiveChatContinuation? =
        fetchInitialBootstrap(videoId)?.continuation

    suspend fun fetchInitialBootstrap(videoId: String): LiveChatBootstrap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val response = postNext(videoId)
                val continuation = findInitialContinuation(response) ?: return@runCatching null
                LiveChatBootstrap(continuation, findChannelId(response))
            }.getOrNull()
        }

    suspend fun poll(continuation: LiveChatContinuation): LiveChatPollResult =
        withContext(Dispatchers.IO) {
            val response = post(
                "/youtubei/v1/live_chat/get_live_chat",
                buildJsonObject {
                    put("context", clientContext())
                    put("continuation", continuation.token)
                }
            )
            parseLiveChatPoll(response)
        }

    suspend fun sendMessage(
        videoId: String,
        channelId: String,
        messageText: String,
        cookieHeader: String
    ) = withContext(Dispatchers.IO) {
        val sapisid = extractSapisid(cookieHeader)
            ?: throw IOException("Missing SAPISID cookie; sign in again")
        val body = buildLiveChatSendBody(
            videoId = videoId,
            channelId = channelId,
            messageText = messageText,
            clientMessageId = UUID.randomUUID().toString(),
            context = clientContext()
        )
        val response = post(
            "/youtubei/v1/live_chat/send_message",
            body,
            mapOf(
                "Cookie" to cookieHeader,
                "Authorization" to buildSapisidHashHeader(sapisid),
                "Origin" to "https://www.youtube.com",
                "Referer" to "https://www.youtube.com/watch?v=$videoId",
                "X-Youtube-Client-Name" to "1",
                "X-Youtube-Client-Version" to "2.20241220.01.00"
            )
        )
        throwIfInnertubeError(response, "Send failed")
    }

    private fun postNext(videoId: String): JsonElement = post(
        "/youtubei/v1/next",
        buildJsonObject {
            put("context", clientContext())
            put("videoId", videoId)
            put("playbackContext", buildJsonObject {
                put("contentPlaybackContext", buildJsonObject {
                    put("vis", 0)
                    put("splay", false)
                    put("autoplay", true)
                    put("html5Playback", true)
                })
            })
        }
    )

    /** Finds the first `liveChatRenderer` in a `next` response and its bootstrap (reload) token. */
    fun findInitialContinuation(nextResponse: JsonElement): LiveChatContinuation? {
        val renderer = findFirstWithKey(nextResponse, "liveChatRenderer") ?: return null
        val continuations = (renderer as? JsonObject)?.get("continuations") ?: return null
        return extractContinuation(continuations, preferReload = true)
    }

    fun findChannelId(nextResponse: JsonElement): String? {
        val owner = findFirstWithKey(nextResponse, "videoOwnerRenderer") as? JsonObject ?: return null
        return owner["navigationEndpoint"]
            ?.jsonObjectOrNull()?.get("browseEndpoint")
            ?.jsonObjectOrNull()?.get("browseId")
            ?.jsonPrimitiveOrNull()?.contentOrNull
            ?.takeIf { it.isNotBlank() }
    }

    fun throwIfInnertubeError(response: JsonElement, action: String = "Request failed") {
        val root = response.jsonObjectOrNull() ?: return
        val errorElement = root["error"] ?: return
        val errorObject = errorElement.jsonObjectOrNull()
        val message = errorObject?.get("message")?.jsonPrimitiveOrNull()?.contentOrNull
            ?: errorElement.jsonPrimitiveOrNull()?.contentOrNull
            ?: errorObject?.get("status")?.jsonPrimitiveOrNull()?.contentOrNull
            ?: "unknown error"
        val code = errorObject?.get("code")?.jsonPrimitiveOrNull()?.longOrNull
        throw IOException(if (code != null) "$action ($code): $message" else "$action: $message")
    }

    fun extractContinuation(
        continuations: JsonElement?,
        preferReload: Boolean = false
    ): LiveChatContinuation? {
        val array = continuations as? JsonArray ?: return null
        val kinds = if (preferReload) {
            listOf("reloadContinuationData", "timedContinuationData", "invalidationContinuationData")
        } else {
            listOf("timedContinuationData", "invalidationContinuationData", "reloadContinuationData")
        }
        for (kind in kinds) {
            for (entry in array) {
                val data = (entry as? JsonObject)?.get(kind) as? JsonObject ?: continue
                val token = data["continuation"]?.jsonPrimitiveOrNull()?.contentOrNull
                    ?.takeIf { it.isNotBlank() } ?: continue
                val timeoutMs = data["timeoutMs"]?.jsonPrimitiveOrNull()?.longOrNull ?: 5000L
                return LiveChatContinuation(token, timeoutMs)
            }
        }
        return null
    }

    fun parseLiveChatPoll(pollResponse: JsonElement): LiveChatPollResult {
        val continuationObject = pollResponse
            .jsonObjectOrNull()?.get("continuationContents")
            ?.jsonObjectOrNull()?.get("liveChatContinuation")
            ?.jsonObjectOrNull()
            ?: return LiveChatPollResult(emptyList(), null)

        val messages = mutableListOf<LiveChatMessage>()
        val actions = continuationObject["actions"] as? JsonArray ?: JsonArray(emptyList())
        for (action in actions) {
            val item = (action as? JsonObject)
                ?.get("addChatItemAction")?.jsonObjectOrNull()
                ?.get("item")?.jsonObjectOrNull() ?: continue
            val textRenderer = item["liveChatTextMessageRenderer"]?.jsonObjectOrNull()
            val paidRenderer = item["liveChatPaidMessageRenderer"]?.jsonObjectOrNull()
            val renderer = textRenderer ?: paidRenderer ?: continue

            val timestampUsec = renderer["timestampUsec"]?.jsonPrimitiveOrNull()?.contentOrNull
                ?.toLongOrNull() ?: 0L
            val author = renderer["authorName"]?.let { parseRunsOrText(it) }.orEmpty()
            val id = renderer["id"]?.jsonPrimitiveOrNull()?.contentOrNull
                ?: "${timestampUsec}_${author.hashCode()}"
            messages += LiveChatMessage(
                id = id,
                author = author,
                text = renderer["message"]?.let { parseRunsOrText(it) }.orEmpty(),
                timestampUsec = timestampUsec,
                isPaid = paidRenderer != null
            )
        }

        return LiveChatPollResult(
            messages,
            extractContinuation(continuations = continuationObject["continuations"])
        )
    }

    private fun findFirstWithKey(element: JsonElement, key: String): JsonElement? {
        when (element) {
            is JsonObject -> {
                element[key]?.let { return it }
                for (value in element.values) {
                    findFirstWithKey(value, key)?.let { return it }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    findFirstWithKey(item, key)?.let { return it }
                }
            }
            else -> Unit
        }
        return null
    }

    private fun parseRunsOrText(element: JsonElement): String {
        val obj = element.jsonObjectOrNull() ?: return ""
        obj["simpleText"]?.jsonPrimitiveOrNull()?.contentOrNull?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return ""
        return runs.joinToString("") { run ->
            val runObj = run.jsonObjectOrNull() ?: return@joinToString ""
            runObj["text"]?.jsonPrimitiveOrNull()?.contentOrNull
                ?: runObj["emoji"]?.jsonObjectOrNull()
                    ?.get("shortcuts")?.jsonArrayOrNull()
                    ?.firstOrNull()?.jsonPrimitiveOrNull()?.contentOrNull
                ?: ""
        }
    }

    private fun clientContext() = buildJsonObject {
        put("client", buildJsonObject {
            put("clientName", "WEB")
            put("clientVersion", "2.20241220.01.00")
            put("hl", "en")
            put("gl", "US")
        })
    }

    private fun post(
        path: String,
        body: JsonObject,
        extraHeaders: Map<String, String> = emptyMap()
    ): JsonElement {
        val connection = (URL("https://www.youtube.com$path?key=$API_KEY&prettyPrint=false")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Origin", "https://www.youtube.com")
            setRequestProperty("Referer", "https://www.youtube.com/")
            extraHeaders.forEach { (key, value) -> setRequestProperty(key, value) }
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IOException("HTTP $code")
            if (code !in 200..299) throw IOException("HTTP $code: ${text.take(200)}")
            return Json.parseToJsonElement(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.jsonArrayOrNull(): JsonArray? = this as? JsonArray
    private fun JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive
}
