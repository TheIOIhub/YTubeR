package io.github.theioihub.ytuber.api

import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.api.obj.Streams
import io.github.theioihub.ytuber.extensions.toID
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.obj.ChannelIdentifier
import io.github.theioihub.ytuber.repo.FeedRefresh
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps only items explicitly flagged as shorts, drops non-stream items and
 * duplicates (by video id), preserving order.
 */
fun selectShorts(items: List<StreamItem>): List<StreamItem> =
    items.filter { it.type == StreamItem.TYPE_STREAM && it.isShort && !it.url.isNullOrBlank() }
        .distinctBy { it.url.orEmpty().toID() }

enum class ShortsSourceKind { SABR, DASH, HLS, NONE }

/**
 * Picks the playback source kind for a short, mirroring the order used by
 * `OnlinePlayerService.setStreamSource`: SABR first, then generated DASH,
 * then HLS.
 */
fun selectShortsSourceKind(streams: Streams): ShortsSourceKind = when {
    !streams.isLive && streams.serverAbrStreamingUrl != null &&
        streams.videoPlaybackUstreamerConfig != null -> ShortsSourceKind.SABR
    !streams.isLive && streams.videoStreams.any { it.url?.startsWith("sabr://") != true } ->
        ShortsSourceKind.DASH
    streams.hls != null -> ShortsSourceKind.HLS
    else -> ShortsSourceKind.NONE
}

/**
 * Appends [newPage] items that are not already in [existing] (by video id),
 * preserving order.
 */
fun mergeShortPages(existing: List<StreamItem>, newPage: List<StreamItem>): List<StreamItem> {
    val seen = existing.map { it.url.orEmpty().toID() }.toMutableSet()
    val result = existing.toMutableList()
    for (item in newPage) {
        if (item.type != StreamItem.TYPE_STREAM || item.url.isNullOrBlank()) continue
        if (seen.add(item.url.orEmpty().toID())) result += item
    }
    return result
}

/**
 * Identity of the channel a short belongs to, for feed grouping: the
 * channel URL when present, otherwise its display name, otherwise empty.
 */
fun channelKey(item: StreamItem): String {
    val urlId = item.uploaderUrl?.takeIf { it.isNotBlank() }?.trim()?.toID()
    if (!urlId.isNullOrBlank()) return urlId
    return item.uploaderName?.trim()?.lowercase() ?: ""
}

/** Whether [item]'s channel is in [blockedKeys] (blank keys are never blocked). */
fun isBlockedChannel(item: StreamItem, blockedKeys: Set<String>): Boolean {
    val key = channelKey(item)
    return key.isNotBlank() && key in blockedKeys
}

/** Drops items whose channel is blocked; identity-less items are kept. */
fun filterBlockedChannels(
    items: List<StreamItem>,
    blockedKeys: Set<String>
): List<StreamItem> =
    if (blockedKeys.isEmpty()) items else items.filterNot { isBlockedChannel(it, blockedKeys) }

/**
 * Groups [items] by [channelKey] in encounter order, capping each group at
 * [maxPerChannel] items (an uncapped subscription channel would otherwise
 * emit a long same-channel tail once the other queues run dry).
 */
fun groupShortsByChannel(
    items: List<StreamItem>,
    maxPerChannel: Int = Int.MAX_VALUE
): List<List<StreamItem>> =
    items.groupBy(::channelKey).values.map { it.take(maxPerChannel) }

/**
 * Rotates [groups] so the batch does not start with the channel that ended
 * the previous batch ([lastChannelKey]); unchanged when no group qualifies.
 */
fun rotateGroupsForBoundary(
    groups: List<List<StreamItem>>,
    lastChannelKey: String
): List<List<StreamItem>> {
    if (groups.size < 2) return groups
    val startIndex = groups.indexOfFirst { group ->
        group.firstOrNull()?.let { channelKey(it) } != lastChannelKey
    }
    if (startIndex <= 0) return groups
    return groups.drop(startIndex) + groups.take(startIndex)
}

/**
 * Round-robin [groups] (one queue per channel): takes one item from each
 * group in turn until every group is exhausted, preserving order within a
 * group. A channel therefore cannot repeat until all other channels with
 * remaining items have appeared once.
 */
fun interleaveByChannel(groups: List<List<StreamItem>>): List<StreamItem> {
    val result = mutableListOf<StreamItem>()
    var index = 0
    while (true) {
        var added = false
        for (group in groups) {
            val item = group.getOrNull(index) ?: continue
            result += item
            added = true
        }
        if (!added) break
        index++
    }
    return result
}

/**
 * Spreads up to [maxInjected] subscription shorts into a reel page: one after
 * every [everyN]-th reel item, skipping subs whose video is already in the
 * page. Leftover subs are appended at the end of a short page so they still
 * surface. Reel order is otherwise preserved.
 */
fun injectSubscriptionShorts(
    reelItems: List<StreamItem>,
    subscriptionItems: List<StreamItem>,
    maxInjected: Int = 4,
    everyN: Int = 4
): List<StreamItem> {
    if (subscriptionItems.isEmpty() || maxInjected <= 0) return reelItems
    val reelIds = reelItems.map { it.url.orEmpty().toID() }.toSet()
    val pending = subscriptionItems.filter { item ->
        val id = item.url.orEmpty().toID()
        id.isNotBlank() && id !in reelIds
    }.distinctBy { it.url.orEmpty().toID() }.iterator()
    var injected = 0

    fun nextSub(): StreamItem? =
        if (injected < maxInjected && pending.hasNext()) pending.next().also { injected++ } else null

    val result = mutableListOf<StreamItem>()
    reelItems.forEachIndexed { index, item ->
        result += item
        if ((index + 1) % everyN == 0) nextSub()?.let { result += it }
    }
    while (true) {
        result += nextSub() ?: break
    }
    return result
}

data class ShortsPage(
    val items: List<StreamItem>,
    val nextPage: String?,
    val query: String,
    val filter: String,
    /** Channel Shorts-tab data → token of its next page, for pagination. */
    val channelNextPages: Map<String, String> = emptyMap(),
    /** Innertube reel continuation token (`sequenceParams` for the next page). */
    val reelContinuation: String? = null
)

private data class ChannelShortsResult(
    val tabData: String,
    val items: List<StreamItem>,
    val nextPage: String?,
    val channelKey: String = ""
)

/**
 * Fetches shorts for the home shelf and the Shorts tab.
 *
 * Primary discovery is the Innertube reel sequence (`ReelShortsFetcher`):
 * open-ended, fresh on every load, paginated by continuation token, with a
 * persistent seen-store so shown shorts do not repeat across sessions.
 * The bundled extractor has no working `shorts` search filter (searching
 * with it returns nothing, and results are not flagged `isShort`), so the
 * fallback aggregates each seed channel's Shorts tab — the same data the
 * channel page shows — interleaved round-robin with subscription-feed
 * shorts. Resolved tab tokens are cached in-process so repeat loads cost
 * one extractor call per channel instead of three. Channels that fail to
 * resolve/load are skipped individually.
 */
object ShortsFetcher {
    val SEED_CHANNEL_NAMES = listOf(
        "MrBeast", "Blender", "NBA", "National Geographic",
        "ESPN", "Red Bull", "TED", "BBC Earth",
        "Discovery", "NASA", "MrBallen", "How Ridiculous"
    )
    private const val ITEMS_PER_CHANNEL = 5
    private const val NEXT_ITEMS_PER_CHANNEL = 3

    private val tabDataCache = mutableMapOf<String, String>()

    suspend fun fetchFirstPage(): ShortsPage {
        // Primary discovery: the Innertube reel sequence. The channel-tab
        // aggregation below is the fallback when the reel endpoint fails.
        runCatching { ReelShortsFetcher.fetchFirstPage() }.getOrNull()
            ?.takeIf { it.items.isNotEmpty() }
            ?.let { return it }
        val repository = MediaServiceRepository.instance

        val blockedKeys = PreferenceHelper.getBlockedChannelKeys()

        val feedShorts = withTimeoutOrNull(10_000) {
            runCatching { SubscriptionHelper.getFeed(FeedRefresh.Automatically) }
                .getOrNull().orEmpty()
        }?.let { filterBlockedChannels(selectShorts(it), blockedKeys) }.orEmpty()

        val seedResults = coroutineScope {
            SEED_CHANNEL_NAMES.shuffled().map { name ->
                async {
                    runCatching { fetchChannelShorts(repository, name) }.getOrNull()
                }
            }.awaitAll().filterNotNull()
        }.filter { result ->
            result.channelKey !in blockedKeys
        }.map { result ->
            result.copy(items = filterBlockedChannels(result.items, blockedKeys))
        }

        // One queue per channel across both sources, so subscription shorts
        // are spread through the feed instead of forming an opening block.
        // Seed results keep their structural per-channel queue (tab items may
        // carry blank uploader fields); they only merge into a feed queue
        // when the channel key is known and matches.
        val feedQueues = LinkedHashMap<String, MutableList<StreamItem>>()
        groupShortsByChannel(feedShorts, maxPerChannel = ITEMS_PER_CHANNEL).forEach { group ->
            feedQueues[channelKey(group.first())] = group.toMutableList()
        }
        val groups = feedQueues.values.toMutableList()
        seedResults.forEach { result ->
            val key = result.items.firstOrNull()?.let(::channelKey)?.takeIf { it.isNotBlank() }
            val existingQueue = key?.let { feedQueues[it] }
            if (existingQueue != null) {
                existingQueue.addAll(result.items)
            } else {
                groups += result.items.toMutableList()
            }
        }

        val items = mergeShortPages(emptyList(), interleaveByChannel(groups.shuffled()))
        // Record (but do not filter) seen ids on the legacy path: its pool is
        // fixed, so filtering would eventually empty the fallback feed.
        PreferenceHelper.recordSeenShorts(items.map { it.url.orEmpty().toID() })
        val channelNextPages = seedResults
            .mapNotNull { result -> result.nextPage?.let { result.tabData to it } }
            .toMap()
        return ShortsPage(
            items,
            nextPage = null,
            query = "",
            filter = "channels",
            channelNextPages = channelNextPages
        )
    }

    suspend fun fetchNextPage(page: ShortsPage): ShortsPage {
        if (page.reelContinuation != null) {
            runCatching { ReelShortsFetcher.fetchNextPage(page) }.getOrNull()?.let { return it }
        }
        if (page.channelNextPages.isEmpty()) {
            return page.copy(items = emptyList(), channelNextPages = emptyMap())
        }
        val repository = MediaServiceRepository.instance
        val results = coroutineScope {
            page.channelNextPages.entries.map { (tabData, token) ->
                async {
                    val fetched = runCatching {
                        fetchChannelTabItems(
                            repository,
                            tabData,
                            nextPage = token,
                            limit = NEXT_ITEMS_PER_CHANNEL
                        )
                    }.getOrNull()
                    tabData to (token to fetched)
                }
            }.awaitAll()
        }

        val blockedKeys = PreferenceHelper.getBlockedChannelKeys()
        val successes = results.mapNotNull { (tabData, pair) ->
            pair.second?.let { tabData to it }
        }
        val lastChannelKey = page.items.lastOrNull()?.let(::channelKey) ?: ""
        val batchGroups = rotateGroupsForBoundary(
            successes.map { (_, fetched) ->
                filterBlockedChannels(fetched.first, blockedKeys)
            },
            lastChannelKey
        )
        val items = mergeShortPages(emptyList(), interleaveByChannel(batchGroups))
        PreferenceHelper.recordSeenShorts(items.map { it.url.orEmpty().toID() })
        // Preserve a failed channel's token for a later retry; a successful
        // fetch without a next token means that channel is exhausted.
        val channelNextPages = results
            .mapNotNull { (tabData, pair) ->
                val (oldToken, fetched) = pair
                val nextToken = if (fetched == null) oldToken else fetched.second
                nextToken?.let { tabData to it }
            }
            .toMap()
        return page.copy(items = items, channelNextPages = channelNextPages)
    }

    private suspend fun fetchChannelShorts(
        repository: MediaServiceRepository,
        channelName: String
    ): ChannelShortsResult? {
        val cachedData = synchronized(tabDataCache) { tabDataCache[channelName] }
        val (tabData, resolvedKey) = if (cachedData != null) {
            cachedData to ""
        } else {
            resolveShortsTabData(repository, channelName)?.also { (data, _) ->
                synchronized(tabDataCache) { tabDataCache[channelName] = data }
            } ?: return null
        }

        val (items, nextPage) = try {
            fetchChannelTabItems(repository, tabData, nextPage = null, limit = ITEMS_PER_CHANNEL)
        } catch (e: Exception) {
            // Cached tab token may have expired: evict, re-resolve once, retry.
            synchronized(tabDataCache) { tabDataCache.remove(channelName) }
            val (freshData, freshKey) = resolveShortsTabData(repository, channelName) ?: throw e
            synchronized(tabDataCache) { tabDataCache[channelName] = freshData }
            val (freshItems, freshNextPage) = fetchChannelTabItems(
                repository,
                freshData,
                nextPage = null,
                limit = ITEMS_PER_CHANNEL
            )
            val key = freshKey.ifBlank {
                freshItems.firstOrNull()?.let(::channelKey).orEmpty()
            }
            return ChannelShortsResult(freshData, freshItems, freshNextPage, key)
        }
        val channelKey = resolvedKey.ifBlank {
            items.firstOrNull()?.let(::channelKey).orEmpty()
        }
        return ChannelShortsResult(tabData, items, nextPage, channelKey)
    }

    private suspend fun fetchChannelTabItems(
        repository: MediaServiceRepository,
        tabData: String,
        nextPage: String?,
        limit: Int
    ): Pair<List<StreamItem>, String?> {
        val tab = repository.getChannelTab(tabData, nextPage)
        val items = mergeShortPages(emptyList(), tab.content.map { it.toStreamItem() })
            .take(limit)
        return items to tab.nextpage
    }

    /** Returns the channel's Shorts tab data paired with its normalized channel key. */
    private suspend fun resolveShortsTabData(
        repository: MediaServiceRepository,
        channelName: String
    ): Pair<String, String>? {
        val search = repository.getSearchResults(channelName, "channels")
        val channelItem = search.items.firstOrNull { it.type == StreamItem.TYPE_CHANNEL }
            ?: return null
        val identifier = channelItem.url.toChannelIdentifier() ?: return null

        val channel = repository.getChannel(identifier)
        val tabData = channel.tabs.firstOrNull {
            it.name.equals("shorts", ignoreCase = true) && it.data.isNotEmpty()
        }?.data ?: return null
        return tabData to channelItem.url.trim().toID()
    }

    private fun String.toChannelIdentifier(): ChannelIdentifier? {
        val id = trim()
        return when {
            id.isBlank() -> null
            id.startsWith("@") -> ChannelIdentifier.Handle(id.removePrefix("@"))
            id.startsWith("/") -> ChannelIdentifier.Handle(id.removePrefix("/@"))
            else -> ChannelIdentifier.Id(id.toID())
        }
    }
}
