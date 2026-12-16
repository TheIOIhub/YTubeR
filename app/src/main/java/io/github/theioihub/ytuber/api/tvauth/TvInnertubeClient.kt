package io.github.theioihub.ytuber.api.tvauth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
import java.util.concurrent.TimeUnit

data class TvChannel(
    val channelId: String,
    val name: String?,
    val avatarUrl: String?
)

data class TvHistoryEntry(
    val videoId: String,
    val title: String?,
    val uploaderName: String?,
    val thumbnailUrl: String?,
    val isShort: Boolean,
    val durationSec: Long? = null
)

data class TvBrowsePage<T>(
    val items: List<T>,
    val continuation: String?
)

data class TvPlaylistSummary(
    /** Browse id usable for fetching items, e.g. `VLWL`, `VLLL`, `VLPL...`. */
    val browseId: String,
    val title: String?
)

// ---------- pure parsers (live TVHTML5 shapes, see spikes/android-tv-auth/FINDINGS.md) ----------

private fun JsonElement?.obj(): JsonObject? = (this as? JsonObject)

private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull

/** Text of a `simpleText`/`runs` text object, or a primitive string. */
private fun JsonElement?.textContent(): String? {
    val obj = this?.obj() ?: return this?.str()
    obj["simpleText"]?.str()?.let { return it }
    val runs = obj["runs"] as? kotlinx.serialization.json.JsonArray ?: return null
    return runs.mapNotNull { it.obj()?.get("text")?.str() }.joinToString("").ifBlank { null }
}

private fun collectTiles(node: JsonElement, out: MutableList<JsonObject>) {
    when (node) {
        is JsonObject -> {
            node["tileRenderer"]?.obj()?.let { out += it }
            node.values.forEach { collectTiles(it, out) }
        }
        is kotlinx.serialization.json.JsonArray -> node.forEach { collectTiles(it, out) }
        else -> Unit
    }
}

private fun tileMetadata(tile: JsonObject): JsonObject? =
    tile["metadata"]?.obj()?.get("tileMetadataRenderer")?.obj()

private fun tileTitle(tile: JsonObject): String? = tileMetadata(tile)?.get("title").textContent()

private fun tileThumbnail(tile: JsonObject): String? {
    val header = tile["header"]?.obj()?.get("tileHeaderRenderer")?.obj()
    val thumbnails = header?.get("thumbnail")?.obj()?.get("thumbnails")?.jsonArray ?: return null
    // Thumbnails are ordered small→large; the last entry is the best quality.
    return thumbnails.lastOrNull()?.obj()?.get("url")?.str()
}

private fun tileOnSelect(tile: JsonObject): JsonObject? = tile["onSelectCommand"]?.obj()

fun findContinuationToken(root: JsonElement): String? {
    if (root is JsonObject) {
        for ((key, value) in root) {
            if (key == "continuation") {
                val token = value.str()
                // Real tokens are long; short strings under this key are UI labels.
                if (token != null && token.length > 30) return token
            }
            if (key == "continuationCommand") {
                value.obj()?.get("token")?.str()?.let { return it }
            }
        }
        for (value in root.values) {
            findContinuationToken(value)?.let { return it }
        }
    } else if (root is kotlinx.serialization.json.JsonArray) {
        for (value in root) {
            findContinuationToken(value)?.let { return it }
        }
    }
    return null
}

fun extractContinuation(json: String): String? =
    runCatching { findContinuationToken(Json.parseToJsonElement(json)) }.getOrNull()

fun parseTvChannelsPage(json: String): TvBrowsePage<TvChannel> {
    val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return TvBrowsePage(emptyList(), null)
    val tiles = mutableListOf<JsonObject>()
    collectTiles(root, tiles)
    val channels = tiles.mapNotNull { tile ->
        val channelId = tile["contentId"]?.str()
            ?: tileOnSelect(tile)?.get("browseEndpoint")?.obj()?.get("browseId")?.str()
            ?: return@mapNotNull null
        TvChannel(
            channelId = channelId,
            name = tileTitle(tile),
            avatarUrl = tileThumbnail(tile)
        )
    }
    return TvBrowsePage(channels, findContinuationToken(root))
}

fun parseTvHistoryPage(json: String): TvBrowsePage<TvHistoryEntry> {
    val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return TvBrowsePage(emptyList(), null)
    val tiles = mutableListOf<JsonObject>()
    collectTiles(root, tiles)
    val entries = tiles.mapNotNull { tile ->
        val onSelect = tileOnSelect(tile)
        val videoId = tile["contentId"]?.str()
            ?: onSelect?.values?.firstNotNullOfOrNull { it.obj()?.get("videoId")?.str() }
            ?: return@mapNotNull null
        val uploader = tileMetadata(tile)?.get("lines")?.jsonArray?.firstOrNull()
            ?.obj()?.get("lineRenderer")?.obj()?.get("items")?.jsonArray?.firstOrNull()
            ?.obj()?.get("lineItemRenderer")?.obj()?.get("text").textContent()
        TvHistoryEntry(
            videoId = videoId,
            title = tileTitle(tile),
            uploaderName = uploader,
            thumbnailUrl = tileThumbnail(tile),
            isShort = onSelect?.containsKey("reelWatchEndpoint") == true,
            durationSec = tileDurationSec(tile)
        )
    }
    return TvBrowsePage(entries, findContinuationToken(root))
}

/** Duration badge text ("12:34" / "2:26:15") from the tile header overlays, in seconds. */
private fun tileDurationSec(tile: JsonObject): Long? {
    val overlays = tile["header"]?.obj()?.get("tileHeaderRenderer")?.obj()
        ?.get("thumbnailOverlays")?.jsonArray ?: return null
    for (overlay in overlays) {
        val text = overlay.obj()?.get("thumbnailOverlayTimeStatusRenderer")?.obj()
            ?.get("text")?.obj()?.get("simpleText")?.str() ?: continue
        val parts = text.split(":").mapNotNull { it.toLongOrNull() }
        if (parts.size in 2..3 && parts.all { it >= 0 }) {
            return parts.reduce { acc, part -> acc * 60 + part }
        }
    }
    return null
}

/**
 * Parses a TV home (`FEwhat_to_watch`) page: only video tiles (11-char
 * contentId) are kept — channel/playlist shelf tiles are skipped.
 * Live-verified 2026-12-16 with the account Bearer token.
 */
fun parseTvHomePage(json: String): TvBrowsePage<TvHistoryEntry> {
    val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return TvBrowsePage(emptyList(), null)
    val tiles = mutableListOf<JsonObject>()
    collectTiles(root, tiles)
    val items = tiles.mapNotNull { tile ->
        val onSelect = tileOnSelect(tile)
        val videoId = tile["contentId"]?.str()?.takeIf { it.length == 11 }
            ?: onSelect?.values?.firstNotNullOfOrNull { it.obj()?.get("videoId")?.str() }
            ?: return@mapNotNull null
        val uploader = tileMetadata(tile)?.get("lines")?.jsonArray?.firstOrNull()
            ?.obj()?.get("lineRenderer")?.obj()?.get("items")?.jsonArray?.firstOrNull()
            ?.obj()?.get("lineItemRenderer")?.obj()?.get("text").textContent()
        TvHistoryEntry(
            videoId = videoId,
            title = tileTitle(tile),
            uploaderName = uploader,
            thumbnailUrl = tileThumbnail(tile),
            isShort = onSelect?.containsKey("reelWatchEndpoint") == true,
            durationSec = tileDurationSec(tile)
        )
    }
    return TvBrowsePage(items, findContinuationToken(root))
}

/**
 * Parses a `FEplaylist_aggregation` page: playlist tiles carry a
 * `VL...` browseId in `onSelectCommand.browseEndpoint` (live-verified:
 * VLWL/VLLL specials on TV; custom playlists appear here when present).
 */
fun parseTvPlaylistsPage(json: String): TvBrowsePage<TvPlaylistSummary> {
    val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return TvBrowsePage(emptyList(), null)
    val tiles = mutableListOf<JsonObject>()
    collectTiles(root, tiles)
    val playlists = tiles.mapNotNull { tile ->
        val browseId = tileOnSelect(tile)?.get("browseEndpoint")?.obj()?.get("browseId")?.str()
            ?: return@mapNotNull null
        if (!browseId.startsWith("VL")) return@mapNotNull null
        TvPlaylistSummary(browseId = browseId, title = tileTitle(tile))
    }
    return TvBrowsePage(playlists, findContinuationToken(root))
}

// ---------- write response parsers (comment posting) ----------

// Live-chat sending is intentionally absent: the 0.3.1 spike proved the TV
// token cannot send chat messages (FAILED_PRECONDITION on every body
// variant). The live-message param
// encoders in TvWriteParams.kt remain for a future cookie-auth attempt.

/** First `commentRenderer.commentId` found anywhere in the tree, or null. */
private fun findCreatedCommentId(node: JsonElement): String? {
    when (node) {
        is JsonObject -> {
            node["commentRenderer"]?.obj()?.get("commentId")?.str()?.let { return it }
            for (value in node.values) findCreatedCommentId(value)?.let { return it }
        }
        is kotlinx.serialization.json.JsonArray -> {
            for (item in node) findCreatedCommentId(item)?.let { return it }
        }
        else -> Unit
    }
    return null
}

/**
 * Parses a `comment/create_comment` response: the created comment's id on
 * `STATUS_SUCCEEDED`, null otherwise (see [parseCommentFeedbackText]).
 * A succeeded response without an echoable renderer yields null here but
 * still counts as success via [parseCommentPostSucceeded].
 */
fun parseCreateCommentResult(json: String): String? {
    if (!parseCommentPostSucceeded(json)) return null
    val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return null
    return findCreatedCommentId(root)
}

/** True when the server confirmed the comment post, regardless of id echo. */
fun parseCommentPostSucceeded(json: String): Boolean {
    val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return false
    return (root as? JsonObject)?.get("actionResult")?.obj()?.get("status")?.str() ==
        "STATUS_SUCCEEDED"
}

/**
 * Server feedback text of a failed comment post, if present: the
 * `actionResult.feedbackText` shape (HTTP 200 failures) or the top-level
 * `error.message` shape (HTTP-level errors).
 */
fun parseCommentFeedbackText(json: String): String? {
    val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return null
    val obj = root as? JsonObject ?: return null
    obj["actionResult"]?.obj()?.get("feedbackText").textContent()?.let { return it }
    return obj["error"]?.obj()?.get("message").textContent()
}

// ---------- authenticated TV browse client ----------

/**
 * Innertube client for the TVHTML5 client with the OAuth Bearer token.
 * Reads use `browse`/`account/accounts_list`; the token allowlist was
 * deliberately widened to the comment write endpoints
 * (`comment/create_comment`, `comment/create_comment_reply`) so a connected
 * account can post comments and replies from the app. Live-chat sending is
 * not here: the 0.3.1 spike proved the TV token fails its precondition.
 * This client never calls player/reel endpoints.
 */
object TvInnertubeClient {
    private const val YT_BASE = "https://www.youtube.com"
    private const val API_KEY = "AIzaSyAO_FJ2SlqU8QSTEHLGCilw_Y9_11qcW8"
    // Bump together with YouTube.js Constants.CLIENTS.TV when TV calls start failing.
    private const val CLIENT_VERSION = "7.20260311.12.00"
    private const val COBALT_UA = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val refreshMutex = Mutex()
    @Volatile private var identity: Pair<String, String>? = null
    @Volatile private var cachedAccessToken: String? = null
    @Volatile private var cachedExpiryEpochSec: Long = 0

    /** Prime the in-memory access token right after a successful device-code flow. */
    fun primeAccessToken(tokens: TvTokens) {
        cachedAccessToken = tokens.accessToken
        cachedExpiryEpochSec = tokens.expiresAtEpochSec
    }

    private suspend fun identity(): Pair<String, String> {
        identity?.let { return it }
        val fetched = TvAuthClient.fetchIdentity()
        identity = fetched
        return fetched
    }

    private suspend fun accessToken(forceRefresh: Boolean = false): String {
        val now = System.currentTimeMillis() / 1000
        val cached = cachedAccessToken
        if (!forceRefresh && cached != null && now < cachedExpiryEpochSec - 60) return cached
        return refreshMutex.withLock {
            val recheckedAt = System.currentTimeMillis() / 1000
            val rechecked = cachedAccessToken
            if (!forceRefresh && rechecked != null && recheckedAt < cachedExpiryEpochSec - 60) {
                rechecked
            } else {
                val refreshToken = TvAuthStore.getRefreshToken()
                    ?: throw TvAuthException("not_connected")
                val (clientId, clientSecret) = identity()
                val tokens = TvAuthClient.refresh(clientId, clientSecret, refreshToken)
                tokens.refreshToken?.let { TvAuthStore.saveRefreshToken(it) }
                primeAccessToken(tokens)
                tokens.accessToken
            }
        }
    }

    /** Personalized home feed (`FEwhat_to_watch`) for the connected account. */
    suspend fun fetchPersonalizedHome(continuation: String?): TvBrowsePage<TvHistoryEntry> {
        val (status, text) = browseRaw("browse", browseId = "FEwhat_to_watch", continuation = continuation)
        if (status != 200) throw TvAuthException("browse_FEwhat_to_watch_http_$status")
        return parseTvHomePage(text)
    }

    suspend fun validateAccount(): Boolean {
        val (status, text) = browseRaw("account/accounts_list", browseId = null, continuation = null)
        return status == 200 && text.contains("accountItemSectionRenderer")
    }

    suspend fun fetchAllChannels(maxPages: Int = 25): List<TvChannel> {
        val byId = LinkedHashMap<String, TvChannel>()
        var continuation: String? = null
        var pages = 0
        do {
            val (status, text) = browseRaw("browse", browseId = "FEchannels", continuation = continuation)
            if (status != 200) throw TvAuthException("browse_FEchannels_http_$status")
            val page = parseTvChannelsPage(text)
            val before = byId.size
            page.items.forEach { byId.putIfAbsent(it.channelId, it) }
            continuation = page.continuation
            pages++
        } while (continuation != null && page.items.isNotEmpty() && byId.size > before && pages < maxPages)
        return byId.values.toList()
    }

    suspend fun fetchHistory(maxPages: Int = 10): List<TvHistoryEntry> {
        val byId = LinkedHashMap<String, TvHistoryEntry>()
        var continuation: String? = null
        var pages = 0
        do {
            val (status, text) = browseRaw("browse", browseId = "FEhistory", continuation = continuation)
            if (status != 200) throw TvAuthException("browse_FEhistory_http_$status")
            val page = parseTvHistoryPage(text)
            val before = byId.size
            page.items.forEach { byId.putIfAbsent(it.videoId, it) }
            continuation = page.continuation
            pages++
        } while (continuation != null && page.items.isNotEmpty() && byId.size > before && pages < maxPages)
        return byId.values.toList()
    }

    suspend fun fetchUserPlaylists(maxPages: Int = 5): List<TvPlaylistSummary> {
        val byId = LinkedHashMap<String, TvPlaylistSummary>()
        var continuation: String? = null
        var pages = 0
        do {
            val (status, text) = browseRaw(
                "browse",
                browseId = "FEplaylist_aggregation",
                continuation = continuation
            )
            if (status != 200) throw TvAuthException("browse_FEplaylist_aggregation_http_$status")
            val page = parseTvPlaylistsPage(text)
            val before = byId.size
            page.items.forEach { byId.putIfAbsent(it.browseId, it) }
            continuation = page.continuation
            pages++
        } while (continuation != null && page.items.isNotEmpty() && byId.size > before && pages < maxPages)
        return byId.values.toList()
    }

    /** Items of one playlist (`VL...` browse), in playlist order. */
    suspend fun fetchPlaylistItems(browseId: String, maxPages: Int = 10): List<TvHistoryEntry> {
        val byId = LinkedHashMap<String, TvHistoryEntry>()
        var continuation: String? = null
        var pages = 0
        do {
            val (status, text) = browseRaw("browse", browseId = browseId, continuation = continuation)
            if (status != 200) throw TvAuthException("browse_playlist_http_$status")
            val page = parseTvHistoryPage(text)
            val before = byId.size
            page.items.forEach { byId.putIfAbsent(it.videoId, it) }
            continuation = page.continuation
            pages++
        } while (continuation != null && page.items.isNotEmpty() && byId.size > before && pages < maxPages)
        return byId.values.toList()
    }

    /** One browse call; on HTTP 401 refreshes the access token once and retries. */
    private suspend fun browseRaw(path: String, browseId: String?, continuation: String?): Pair<Int, String> {
        val (status, text) = browseOnce(path, browseId, continuation, accessToken())
        if (status == 401) {
            return browseOnce(path, browseId, continuation, accessToken(forceRefresh = true))
        }
        return status to text
    }

    private suspend fun browseOnce(
        path: String,
        browseId: String?,
        continuation: String?,
        token: String
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("context", tvContext())
            if (browseId != null) put("browseId", browseId)
            if (continuation != null) put("continuation", continuation)
        }.toString()
        executePost(path, body, token)
    }

    /** Shared TVHTML5 context object for every authenticated POST. */
    private fun tvContext() = buildJsonObject {
        val locale = java.util.Locale.getDefault()
        val hl = locale.language.takeIf { it.isNotBlank() } ?: "en"
        val gl = locale.country.takeIf { it.isNotBlank() } ?: "US"
        put("client", buildJsonObject {
            put("clientName", "TVHTML5")
            put("clientVersion", CLIENT_VERSION)
            put("hl", hl)
            put("gl", gl)
            put("userAgent", COBALT_UA)
        })
    }

    private fun executePost(path: String, body: String, token: String): Pair<Int, String> {
        val request = Request.Builder()
            .url("$YT_BASE/youtubei/v1/$path?key=$API_KEY&prettyPrint=false")
            .addHeader("Content-Type", "application/json")
            .addHeader("Authorization", "Bearer $token")
            .addHeader("X-YouTube-Client-Name", "7")
            .addHeader("X-YouTube-Client-Version", CLIENT_VERSION)
            .addHeader("User-Agent", COBALT_UA)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(request).execute().use { resp ->
            resp.code to (resp.body?.string().orEmpty())
        }
    }

    /** One write POST; on HTTP 401 refreshes the access token once and retries. */
    private suspend fun postRaw(path: String, body: JsonObject): Pair<Int, String> {
        val (status, text) = withContext(Dispatchers.IO) {
            executePost(path, body.toString(), accessToken())
        }
        if (status == 401) {
            return withContext(Dispatchers.IO) {
                executePost(path, body.toString(), accessToken(forceRefresh = true))
            }
        }
        return status to text
    }

    /**
     * Posts a top-level comment as the connected account.
     * @return the created comment's id, or empty if the server confirmed
     * success without echoing the comment (callers must not treat empty as failure)
     * @throws TvAuthException with the server feedback text on failure
     */
    suspend fun createComment(videoId: String, text: String): String =
        postComment("comment/create_comment", "createCommentParams", createCommentParams(videoId), text)

    /**
     * Posts a reply to a top-level comment as the connected account.
     * @return the created reply's id, or empty if the server confirmed
     * success without echoing the comment (callers must not treat empty as failure)
     * @throws TvAuthException with the server feedback text on failure
     */
    suspend fun createReply(videoId: String, parentCommentId: String, text: String): String =
        postComment(
            "comment/create_comment_reply", "createReplyParams",
            createReplyParams(videoId, parentCommentId), text
        )

    private suspend fun postComment(
        path: String,
        paramsField: String,
        params: String,
        text: String
    ): String {
        val body = buildJsonObject {
            put("context", tvContext())
            put(paramsField, params)
            put("commentText", text)
        }
        val (status, response) = postRaw(path, body)
        // STATUS_SUCCEEDED is success even if no comment renderer is echoed
        // back; reporting it as failure would invite a duplicate post on retry.
        if (parseCommentPostSucceeded(response)) {
            return parseCreateCommentResult(response).orEmpty()
        }
        throw TvAuthException(parseCommentFeedbackText(response) ?: "comment_http_$status")
    }
}
