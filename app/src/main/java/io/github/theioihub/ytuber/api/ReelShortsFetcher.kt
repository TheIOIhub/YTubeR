package io.github.theioihub.ytuber.api

import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.api.obj.Streams
import io.github.theioihub.ytuber.extensions.parallelMap
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.repo.FeedRefresh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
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
 * Discovery of shorts through the Innertube `reel/reel_watch_sequence`
 * endpoint — the same sequence the official YouTube Shorts tab paginates —
 * instead of aggregating per-channel Shorts tabs. Playback is unchanged:
 * candidates are enriched through the existing `getStreams` pipeline and
 * played by the existing player, so this only replaces *discovery*.
 *
 * Verified against the live endpoint (2026-12-15): unauthenticated WEB
 * context works, a raw (not URL-encoded) continuation token paginates, and
 * fresh calls return fresh sequences (refresh works). Entries carry only
 * videoId + thumbnail; title/channel are filled from `getStreams`.
 * `ShortsFetcher` falls back to channel-tab aggregation on any failure.
 */

data class ReelCandidate(val videoId: String, val thumbnailUrl: String?)

data class ReelPageData(val candidates: List<ReelCandidate>, val continuationToken: String?)

/** Protobuf varint encoding, no library needed (message is tiny). */
private fun encodeVarint(value: Int): ByteArray {
    var v = value
    val out = mutableListOf<Byte>()
    while (true) {
        val b = v and 0x7F
        v = v ushr 7
        if (v == 0) {
            out += b.toByte()
            return out.toByteArray()
        }
        out += (b or 0x80).toByte()
    }
}

private fun encodeLengthField(fieldNumber: Int, payload: ByteArray): ByteArray =
    encodeVarint((fieldNumber shl 3) or 2) + encodeVarint(payload.size) + payload

private fun encodeVarintField(fieldNumber: Int, value: Int): ByteArray =
    encodeVarint(fieldNumber shl 3) + encodeVarint(value)

/**
 * Encodes `ReelSequence` (fields per YouTube.js `ReelSequence` proto):
 * field 1 = shortId (omitted when empty), field 5 = params { field 3 = count },
 * field 10 = feature2 (25 in YouTube.js `getShortsVideoInfo`).
 * Returns standard Base64 of the message bytes.
 */
fun encodeReelSequenceParams(shortId: String?, number: Int, feature2: Int = 25): String {
    var message = ByteArray(0)
    if (!shortId.isNullOrEmpty()) {
        message += encodeLengthField(1, shortId.toByteArray(Charsets.UTF_8))
    }
    message += encodeLengthField(5, encodeVarintField(3, number))
    if (feature2 != 0) {
        message += encodeVarintField(10, feature2)
    }
    return java.util.Base64.getEncoder().encodeToString(message)
}

/** Parses one `reel_watch_sequence` response page. Pure, for unit tests. */
fun parseReelPage(json: String): ReelPageData {
    val root = kotlinx.serialization.json.Json.parseToJsonElement(json).jsonObject
    val candidates = root["entries"]?.jsonArray.orEmpty().mapNotNull { entry ->
        val endpoint = entry.jsonObject["command"]?.jsonObject
            ?.get("reelWatchEndpoint")?.jsonObject ?: return@mapNotNull null
        val videoId = endpoint["videoId"]?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val thumbnailUrl = endpoint["thumbnail"]?.jsonObject
            ?.get("thumbnails")?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
        ReelCandidate(videoId, thumbnailUrl)
    }
    val token = root["continuationEndpoint"]?.jsonObject
        ?.get("continuationCommand")?.jsonObject
        ?.get("token")?.jsonPrimitive?.contentOrNull
    return ReelPageData(candidates, token)
}

object ReelShortsFetcher {
    private const val API_KEY = "AIzaSyAO_FJ2SlqU8QSTEHLGCilw_Y9_11qcW8F"

    // Verified working 2026-12-15. If reel calls start failing (HTTP 400),
    // bump this to a current WEB clientVersion — a one-line maintenance fix;
    // until then ShortsFetcher's legacy fallback keeps the tab functional.
    private const val CLIENT_VERSION = "2.20260708.00.00"
    private const val FIRST_PAGE_TARGET = 16
    private const val NEXT_PAGE_TARGET = 16
    private const val ENRICH_CONCURRENCY = 4
    private const val STREAMS_CACHE_CAP = 32

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // Streams fetched during enrichment, so the player fragment does not have
    // to call getStreams again for items already enriched here.
    private val streamsCache = LinkedHashMap<String, Streams>()

    fun getCachedStreams(videoId: String): Streams? =
        synchronized(streamsCache) { streamsCache[videoId] }

    private fun putCachedStreams(videoId: String, streams: Streams) {
        synchronized(streamsCache) {
            streamsCache[videoId] = streams
            while (streamsCache.size > STREAMS_CACHE_CAP) {
                streamsCache.remove(streamsCache.keys.first())
            }
        }
    }

    suspend fun fetchFirstPage(): ShortsPage = coroutineScope {
        val seeded = PreferenceHelper.getShortsSeedId()?.let { seedId ->
            runCatching {
                collectPages(encodeReelSequenceParams(seedId, number = 10), FIRST_PAGE_TARGET, maxCalls = 3)
            }.getOrNull()
        }
        val (candidates, token) = seeded?.takeIf { it.first.isNotEmpty() }
            ?: collectPages(encodeReelSequenceParams(shortId = null, number = 10), FIRST_PAGE_TARGET, maxCalls = 4)

        // Enrichment and the (10s-capped) subscription feed read run in parallel.
        val enrichedDeferred = async { enrich(candidates) }
        val excludedIds = candidates.map { it.videoId }.toSet()
        val subsDeferred = async { fetchSubscriptionShorts(excludedIds) }
        val enriched = enrichedDeferred.await()
        val merged = injectSubscriptionShorts(enriched, subsDeferred.await())
        PreferenceHelper.recordSeenShorts(merged.map { it.url.orEmpty().toID() })
        ShortsPage(
            items = merged,
            nextPage = null,
            query = "",
            filter = "reel",
            channelNextPages = emptyMap(),
            reelContinuation = token
        )
    }

    suspend fun fetchNextPage(page: ShortsPage): ShortsPage {
        val token = page.reelContinuation ?: return page.copy(items = emptyList())
        val (candidates, nextToken) = collectPages(token, NEXT_PAGE_TARGET, maxCalls = 3)
        val enriched = enrich(candidates)
        return page.copy(items = enriched, reelContinuation = nextToken)
    }

    /**
     * Subscription shorts from the local feed DB (never blocks the page:
     * 10s timeout, any failure yields none), capped at 2 per channel and
     * excluding ids already on the page or in the seen-store window.
     */
    private suspend fun fetchSubscriptionShorts(excludeIds: Set<String>): List<StreamItem> {
        val feed = withTimeoutOrNull(10_000) {
            runCatching { SubscriptionHelper.getFeed(FeedRefresh.Automatically) }
                .getOrNull().orEmpty()
        }?.let {
            filterBlockedChannels(selectShorts(it), PreferenceHelper.getBlockedChannelKeys())
        }.orEmpty()
        if (feed.isEmpty()) return emptyList()
        val seenIds = PreferenceHelper.getSeenShortIds() + excludeIds
        return groupShortsByChannel(feed, maxPerChannel = 2).flatten()
            .filter { it.url.orEmpty().toID() !in seenIds }
    }

    /** Follows continuation pages until [target] unseen candidates or [maxCalls] calls. */
    private suspend fun collectPages(
        firstParams: String,
        target: Int,
        maxCalls: Int
    ): Pair<List<ReelCandidate>, String?> {
        val (hl, gl) = localeParams()
        val excluded = PreferenceHelper.getSeenShortIds().toMutableSet()
        val collected = mutableListOf<ReelCandidate>()
        var params: String? = firstParams
        var calls = 0
        while (params != null && collected.size < target && calls < maxCalls) {
            val page = fetchReelPage(params, hl, gl)
            calls++
            val fresh = unseenCandidates(page.candidates, excluded)
            excluded += fresh.map { it.videoId }
            collected += fresh
            params = page.continuationToken
        }
        PreferenceHelper.recordSeenShorts(collected.map { it.videoId })
        return collected to params
    }

    private suspend fun fetchReelPage(sequenceParams: String, hl: String, gl: String): ReelPageData =
        withContext(Dispatchers.IO) {
            val context = buildJsonObject {
                put("client", buildJsonObject {
                    put("clientName", "WEB")
                    put("clientVersion", CLIENT_VERSION)
                    put("hl", hl)
                    put("gl", gl)
                })
            }
            val body = buildJsonObject {
                put("context", context)
                put("sequenceParams", sequenceParams)
            }.toString()
            val request = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/reel/reel_watch_sequence?key=$API_KEY&prettyPrint=false")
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
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                if (!response.isSuccessful) {
                    throw IOException("reel_watch_sequence HTTP ${response.code}: ${text.take(300)}")
                }
                parseReelPage(text)
            }
        }

    /** Fills title/channel/etc. via the existing extractor player call, batched. */
    private suspend fun enrich(candidates: List<ReelCandidate>): List<StreamItem> {
        if (candidates.isEmpty()) return emptyList()
        val repository = MediaServiceRepository.instance
        val blockedKeys = PreferenceHelper.getBlockedChannelKeys()
        val items = candidates.chunked(ENRICH_CONCURRENCY).flatMap { batch ->
            batch.parallelMap { candidate ->
                runCatching { repository.getStreams(candidate.videoId) }.getOrNull()
                    ?.let { streams ->
                        putCachedStreams(candidate.videoId, streams)
                        candidate.toShortStreamItem(streams)
                    }
            }.filterNotNull()
        }
        return filterBlockedChannels(items, blockedKeys)
    }

    private fun ReelCandidate.toShortStreamItem(streams: Streams): StreamItem = StreamItem(
        url = "/watch?v=$videoId",
        type = StreamItem.TYPE_STREAM,
        title = streams.title,
        thumbnail = thumbnailUrl ?: streams.thumbnailUrl,
        uploaderName = streams.uploader,
        uploaderUrl = streams.uploaderUrl,
        uploaderAvatar = streams.uploaderAvatar,
        duration = streams.duration,
        views = streams.views,
        uploaderVerified = streams.uploaderVerified,
        uploaded = streams.uploaded ?: streams.uploadTimestamp?.toEpochMilliseconds() ?: 0,
        isShort = true
    )

    private fun localeParams(): Pair<String, String> {
        val locale = Locale.getDefault()
        val hl = locale.language.takeIf { it.isNotBlank() } ?: "en"
        val gl = locale.country.takeIf { it.isNotBlank() } ?: "US"
        return hl to gl
    }
}
