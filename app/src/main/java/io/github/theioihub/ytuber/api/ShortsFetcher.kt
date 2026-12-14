package io.github.theioihub.ytuber.api

import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.api.obj.Streams
import io.github.theioihub.ytuber.extensions.toID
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

data class ShortsPage(
    val items: List<StreamItem>,
    val nextPage: String?,
    val query: String,
    val filter: String
)

/**
 * Fetches shorts for the home shelf and the Shorts tab.
 *
 * The bundled extractor has no working `shorts` search filter (searching
 * with it returns nothing, and results are not flagged `isShort`), so the
 * reliable source is each channel's Shorts tab — the same data the channel
 * page shows. Shorts from the user's subscription feed are merged first
 * when available; otherwise a small set of seed channels is resolved by
 * name and their Shorts tabs are aggregated (round-robin interleaved).
 * Channels that fail to resolve/load are skipped individually.
 */
object ShortsFetcher {
    val SEED_CHANNEL_NAMES = listOf(
        "MrBeast", "Blender", "NBA", "National Geographic",
        "ESPN", "Red Bull", "TED", "BBC Earth",
        "Discovery", "NASA", "MrBallen", "How Ridiculous"
    )
    private const val ITEMS_PER_CHANNEL = 10

    suspend fun fetchFirstPage(): ShortsPage {
        val repository = MediaServiceRepository.instance

        val feedShorts = withTimeoutOrNull(10_000) {
            runCatching { SubscriptionHelper.getFeed(FeedRefresh.Automatically) }
                .getOrNull().orEmpty()
        }?.let { selectShorts(it) }.orEmpty()

        val perChannel = coroutineScope {
            SEED_CHANNEL_NAMES.shuffled().map { name ->
                async {
                    runCatching { fetchChannelShorts(repository, name) }.getOrDefault(emptyList())
                }
            }.awaitAll()
        }

        val interleaved = mutableListOf<StreamItem>()
        var index = 0
        var added = true
        while (added) {
            added = false
            for (channelItems in perChannel) {
                channelItems.getOrNull(index)?.let {
                    interleaved += it
                    added = true
                }
            }
            index++
        }

        val items = mergeShortPages(feedShorts, interleaved)
        return ShortsPage(items, nextPage = null, query = "", filter = "channels")
    }

    suspend fun fetchNextPage(page: ShortsPage): ShortsPage {
        val token = page.nextPage ?: return page.copy(items = emptyList(), nextPage = null)
        val repository = MediaServiceRepository.instance
        val result = runCatching {
            repository.getSearchResultsNextPage(page.query, page.filter, token)
        }.getOrNull() ?: return page.copy(items = emptyList(), nextPage = null)

        val items = mergeShortPages(emptyList(), result.items.map { it.toStreamItem() })
        return ShortsPage(items, result.nextpage, page.query, page.filter)
    }

    private suspend fun fetchChannelShorts(
        repository: MediaServiceRepository,
        channelName: String
    ): List<StreamItem> {
        val search = repository.getSearchResults(channelName, "channels")
        val channelItem = search.items.firstOrNull { it.type == StreamItem.TYPE_CHANNEL }
            ?: return emptyList()
        val identifier = channelItem.url.toChannelIdentifier() ?: return emptyList()

        val channel = repository.getChannel(identifier)
        val shortsTab = channel.tabs.firstOrNull {
            it.name.equals("shorts", ignoreCase = true) && it.data.isNotEmpty()
        } ?: return emptyList()

        val tab = repository.getChannelTab(shortsTab.data)
        return mergeShortPages(emptyList(), tab.content.map { it.toStreamItem() })
            .take(ITEMS_PER_CHANNEL)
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
