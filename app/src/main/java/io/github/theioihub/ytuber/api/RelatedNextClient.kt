package io.github.theioihub.ytuber.api

import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.extensions.toID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Paginated "Up next" recommendations via the Innertube `next` endpoint.
 * The extractor's StreamInfo only exposes the first related page, so the
 * watch page paginates through this client instead (unauthenticated WEB,
 * same public API key / client version as [ReelShortsFetcher]).
 *
 * Live-verified 2026-12-16: page 1 returns ~20 `lockupViewModel` items +
 * a `continuationItemRenderer` token under secondaryResults; later pages
 * carry the token under `appendContinuationItemsAction`. Pages are
 * disjoint (except the current video). See spikes/android-tv-auth/next_probe*.py.
 */
object RelatedNextClient {
    private const val API_KEY = "AIzaSyAO_FJ2SlqU8QSTEHLGCilw_Y9_11qcW8"
    // Bump together with ReelShortsFetcher.CLIENT_VERSION when calls start failing (HTTP 400).
    private const val CLIENT_VERSION = "2.20260708.00.00"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun fetchNext(videoId: String, continuation: String?): Pair<List<StreamItem>, String?> =
        withContext(Dispatchers.IO) {
            val (hl, gl) = Locale.getDefault().let {
                (it.language.takeIf { l -> l.isNotBlank() } ?: "en") to
                    (it.country.takeIf { c -> c.isNotBlank() } ?: "US")
            }
            val body = buildJsonObject {
                put("context", buildJsonObject {
                    put("client", buildJsonObject {
                        put("clientName", "WEB")
                        put("clientVersion", CLIENT_VERSION)
                        put("hl", hl)
                        put("gl", gl)
                    })
                })
                put("videoId", videoId)
                if (continuation != null) put("continuation", continuation)
            }.toString()
            val request = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/next?key=$API_KEY&prettyPrint=false")
                .addHeader("Content-Type", "application/json")
                .addHeader("X-YouTube-Client-Name", "1")
                .addHeader("X-YouTube-Client-Version", CLIENT_VERSION)
                .addHeader(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/126.0 Safari/537.36"
                )
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            val (status, text) = client.newCall(request).execute().use { resp ->
                resp.code to (resp.body?.string().orEmpty())
            }
            if (status != 200) throw IOException("youtubei/v1/next HTTP $status")
            parseRelatedNextPage(text)
        }

    /** Parses one `next` response page. Pure, for unit tests. */
    fun parseRelatedNextPage(json: String): Pair<List<StreamItem>, String?> {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull()
            ?: return emptyList<StreamItem>() to null
        val lockups = mutableListOf<JsonObject>()
        collectLockups(root, lockups)
        val items = lockups.mapNotNull { it.toStreamItemOrNull() }
        return items to extractUpNextContinuation(root)
    }

    /** Appends [incoming] to [existing], dropping duplicates and the current video. Pure. */
    fun mergeRelated(
        existing: List<StreamItem>,
        incoming: List<StreamItem>,
        currentVideoId: String
    ): List<StreamItem> {
        val seen = existing.mapTo(mutableSetOf()) { it.url.orEmpty().toID() }
        seen += currentVideoId
        val result = existing.toMutableList()
        for (item in incoming) {
            val id = item.url.orEmpty().toID()
            if (id.isNotBlank() && seen.add(id)) result += item
        }
        return result
    }

    private fun collectLockups(node: JsonElement, out: MutableList<JsonObject>) {
        when (node) {
            is JsonObject -> {
                node["lockupViewModel"]?.jsonObject?.let { out += it }
                node.values.forEach { collectLockups(it, out) }
            }
            is JsonArray -> node.forEach { collectLockups(it, out) }
            else -> Unit
        }
    }

    /** Longest `continuationItemRenderer` token wins (page 1 also carries short decoy tokens). */
    private fun extractUpNextContinuation(root: JsonElement): String? {
        var best: String? = null

        fun walk(node: JsonElement) {
            when (node) {
                is JsonObject -> {
                    val token = node["continuationItemRenderer"]?.jsonObject
                        ?.get("continuationEndpoint")?.jsonObject
                        ?.get("continuationCommand")?.jsonObject
                        ?.get("token")?.jsonPrimitive?.contentOrNull
                    if (token != null && (best == null || token.length > best!!.length)) {
                        best = token
                    }
                    node.values.forEach { walk(it) }
                }
                is JsonArray -> node.forEach { walk(it) }
                else -> Unit
            }
        }

        walk(root)
        return best
    }

    private fun JsonObject.metadataViewModel(): JsonObject? =
        this["metadata"]?.jsonObject?.get("lockupMetadataViewModel")?.jsonObject

    private fun JsonObject.toStreamItemOrNull(): StreamItem? {
        val videoId = this["contentId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return null
        val metadata = metadataViewModel()
        val title = metadata?.get("title")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
        val rows = metadata?.get("metadata")?.jsonObject
            ?.get("contentMetadataViewModel")?.jsonObject
            ?.get("metadataRows")?.jsonArray
        val uploaderName = rows?.firstOrNull().textOfFirstPart()
        val views = rows?.getOrNull(1).textOfFirstPart()?.let { parseViews(it) }
        return StreamItem(
            url = "/watch?v=$videoId",
            type = StreamItem.TYPE_STREAM,
            title = title,
            thumbnail = bestThumbnail(),
            uploaderName = uploaderName,
            views = views
        )
    }

    private fun JsonObject.bestThumbnail(): String? {
        val sources = this["contentImage"]?.jsonObject
            ?.get("thumbnailViewModel")?.jsonObject
            ?.get("image")?.jsonObject
            ?.get("sources")?.jsonArray ?: return null
        return sources.maxByOrNull {
            it.jsonObject["width"]?.jsonPrimitive?.intOrNull ?: 0
        }?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
    }

    /** Text of the first metadata part of a metadata row (`simpleText` or joined `runs`). */
    private fun JsonElement?.textOfFirstPart(): String? {
        val part = (this as? JsonObject)?.get("metadataParts")?.jsonArray?.firstOrNull() ?: return null
        val text = (part as? JsonObject)?.get("text") ?: return null
        val obj = text as? JsonObject ?: return (text as? JsonPrimitive)?.contentOrNull
        obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { return it }
        val runs = obj["runs"]?.jsonArray ?: return null
        return runs.mapNotNull {
            (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
        }.joinToString("").ifBlank { null }
    }

    /** Parses view-count text like "1.2M views", "345K views", "123 views". */
    internal fun parseViews(text: String): Long? {
        val match = Regex("""([\d.,]+)\s*([KMB])?""", RegexOption.IGNORE_CASE).find(text) ?: return null
        val value = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val multiplier = when (match.groupValues[2].uppercase(Locale.US)) {
            "K" -> 1_000.0
            "M" -> 1_000_000.0
            "B" -> 1_000_000_000.0
            else -> 1.0
        }
        return (value * multiplier).toLong()
    }
}
