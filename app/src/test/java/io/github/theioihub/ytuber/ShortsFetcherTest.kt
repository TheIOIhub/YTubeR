package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.DEFAULT_TRENDING_CATEGORY
import io.github.theioihub.ytuber.api.ShortsSourceKind
import io.github.theioihub.ytuber.api.SEARCH_TRENDING_CATEGORIES
import io.github.theioihub.ytuber.api.TrendingCategory
import io.github.theioihub.ytuber.api.isSearchBacked
import io.github.theioihub.ytuber.api.nextTrendingOffset
import io.github.theioihub.ytuber.api.trendingSearchQuery
import io.github.theioihub.ytuber.api.unseenTrendingItems
import io.github.theioihub.ytuber.api.decodeAllTrendingToken
import io.github.theioihub.ytuber.api.advanceAllTrendingRotation
import io.github.theioihub.ytuber.api.encodeAllTrendingToken
import io.github.theioihub.ytuber.api.interleaveTrendingStreams
import io.github.theioihub.ytuber.api.kioskId
import io.github.theioihub.ytuber.api.mergeShortPages
import io.github.theioihub.ytuber.api.obj.PipedStream
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.api.obj.Streams
import io.github.theioihub.ytuber.api.selectShorts
import io.github.theioihub.ytuber.api.selectShortsSourceKind
import io.github.theioihub.ytuber.api.channelKey
import io.github.theioihub.ytuber.api.filterBlockedChannels
import io.github.theioihub.ytuber.api.groupShortsByChannel
import io.github.theioihub.ytuber.api.injectSubscriptionShorts
import io.github.theioihub.ytuber.api.interleaveByChannel
import io.github.theioihub.ytuber.api.rotateGroupsForBoundary
import io.github.theioihub.ytuber.ui.adapters.HomeTrendingItem
import io.github.theioihub.ytuber.ui.adapters.buildHomeTrendingItems
import io.github.theioihub.ytuber.ui.fragments.resolveShortsAudioLanguage
import io.github.theioihub.ytuber.ui.fragments.shouldAttachShortsPage
import io.github.theioihub.ytuber.ui.models.shouldLoadShorts
import io.github.theioihub.ytuber.ui.models.shortsStartIndex
import org.junit.Assert.assertEquals
import org.junit.Test

class ShortsFetcherTest {
    private fun item(id: String, isShort: Boolean = true, channelId: String = "UCtest") = StreamItem(
        url = "/watch?v=$id",
        type = StreamItem.TYPE_STREAM,
        title = "video $id",
        uploaderUrl = "/channel/$channelId",
        isShort = isShort
    )

    @Test
    fun `selectShorts keeps only short stream items and dedupes by video id`() {
        val items = listOf(
            item("a"),
            item("b", isShort = false),
            item("a"),
            StreamItem(url = "/channel/UC123", type = StreamItem.TYPE_CHANNEL, isShort = true),
            item("c")
        )

        assertEquals(listOf("a", "c"), selectShorts(items).map { it.url?.substringAfter("=") })
    }

    private fun streams(
        livestream: Boolean = false,
        sabr: Boolean = false,
        videoUrls: List<String> = listOf("https://example.com/video.mp4"),
        hls: String? = null
    ) = Streams(
        title = "title",
        description = "",
        uploader = "uploader",
        uploaderUrl = null,
        thumbnailUrl = "",
        category = "category",
        uploaderVerified = false,
        duration = 30,
        livestream = livestream,
        hls = hls,
        videoStreams = videoUrls.map { PipedStream(url = it) },
        serverAbrStreamingUrl = if (sabr) "https://example.com/sabr" else null,
        videoPlaybackUstreamerConfig = if (sabr) "config" else null
    )

    @Test
    fun `selectShortsSourceKind prefers SABR then DASH then HLS`() {
        assertEquals(ShortsSourceKind.SABR, selectShortsSourceKind(streams(sabr = true)))
        assertEquals(ShortsSourceKind.DASH, selectShortsSourceKind(streams()))
        assertEquals(
            ShortsSourceKind.HLS,
            selectShortsSourceKind(streams(videoUrls = listOf("sabr://only"), hls = "https://example.com/hls.m3u8"))
        )
        assertEquals(
            ShortsSourceKind.NONE,
            selectShortsSourceKind(streams(videoUrls = listOf("sabr://only")))
        )
    }

    @Test
    fun `shouldLoadShorts retries empty and loads when forced`() {
        assertEquals(true, shouldLoadShorts(force = false, hasValue = false, isEmpty = true))
        assertEquals(true, shouldLoadShorts(force = false, hasValue = true, isEmpty = true))
        assertEquals(false, shouldLoadShorts(force = false, hasValue = true, isEmpty = false))
        assertEquals(true, shouldLoadShorts(force = true, hasValue = true, isEmpty = false))
    }

    @Test
    fun `shouldAttachShortsPage rejects stale, off-page and stopped attaches`() {
        assertEquals(true, shouldAttachShortsPage(2, 2, 5, 5, isStarted = true))
        assertEquals(false, shouldAttachShortsPage(1, 2, 5, 5, isStarted = true))
        assertEquals(false, shouldAttachShortsPage(2, 2, 4, 5, isStarted = true))
        assertEquals(false, shouldAttachShortsPage(2, 2, 5, 5, isStarted = false))
    }

    @Test
    fun `ALL is the first and default trending category`() {
        assertEquals(TrendingCategory.ALL, TrendingCategory.entries.first())
        assertEquals(TrendingCategory.ALL, DEFAULT_TRENDING_CATEGORY)
    }

    @Test
    fun `buildHomeTrendingItems inserts a distinct shorts shelf every five videos`() {
        val videos = (1..12).map { item("v$it", isShort = false) }
        val pool = (1..40).map { item("s$it") }

        val display = buildHomeTrendingItems(videos, shownCount = 12, shortsPool = pool)

        assertEquals(14, display.size)
        val shelf0 = display[5] as HomeTrendingItem.Shelf
        val shelf1 = display[11] as HomeTrendingItem.Shelf
        assertEquals(0, shelf0.index)
        assertEquals(1, shelf1.index)
        assertEquals(
            (9..16).map { "s$it" },
            shelf0.items.map { it.url?.substringAfter("=") }
        )
        assertEquals(
            (17..24).map { "s$it" },
            shelf1.items.map { it.url?.substringAfter("=") }
        )
    }

    @Test
    fun `buildHomeTrendingItems without shorts pool returns videos only`() {
        val videos = (1..7).map { item("v$it", isShort = false) }

        val display = buildHomeTrendingItems(videos, shownCount = 7, shortsPool = emptyList())

        assertEquals(7, display.size)
        assertEquals(true, display.all { it is HomeTrendingItem.Video })
    }

    @Test
    fun `trending kiosk ids match extractor constants`() {
        assertEquals("Trending", TrendingCategory.ALL.kioskId())
        assertEquals("trending_gaming", TrendingCategory.GAMING.kioskId())
        assertEquals("trending_music", TrendingCategory.MUSIC.kioskId())
    }

    @Test
    fun `trending categories search-backed set matches current config`() {
        val noKioskCategories = listOf(
            TrendingCategory.TRAVEL,
            TrendingCategory.MIXES,
            TrendingCategory.FILMS,
            TrendingCategory.WILDLIFE,
            TrendingCategory.RECENT
        )

        noKioskCategories.forEach { category ->
            assertEquals("$category must be search-backed", true, category.isSearchBacked)
            assertEquals("", category.kioskId())
        }

        val expectedSearchBacked = setOf(
            TrendingCategory.GAMING,
            TrendingCategory.TRAILERS,
            TrendingCategory.PODCASTS,
            TrendingCategory.MUSIC,
            TrendingCategory.LIVE,
            TrendingCategory.TRAVEL,
            TrendingCategory.MIXES,
            TrendingCategory.FILMS,
            TrendingCategory.WILDLIFE,
            TrendingCategory.RECENT
        )
        assertEquals(expectedSearchBacked, SEARCH_TRENDING_CATEGORIES)
        assertEquals(TrendingCategory.ALL, TrendingCategory.entries.first())
        assertEquals(false, TrendingCategory.ALL.isSearchBacked)
        assertEquals(true, TrendingCategory.GAMING.isSearchBacked)
    }

    @Test
    fun `trendingSearchQuery localizes by region`() {
        assertEquals("подорожі", trendingSearchQuery(TrendingCategory.TRAVEL, "UA"))
        assertEquals("travel", trendingSearchQuery(TrendingCategory.TRAVEL, "US"))
        assertEquals("жива природа", trendingSearchQuery(TrendingCategory.WILDLIFE, "UA"))
        assertEquals("wildlife", trendingSearchQuery(TrendingCategory.WILDLIFE, "US"))
        assertEquals("нові відео", trendingSearchQuery(TrendingCategory.RECENT, "UA"))
        assertEquals("latest videos", trendingSearchQuery(TrendingCategory.RECENT, "US"))
        assertEquals("movies", trendingSearchQuery(TrendingCategory.FILMS, "US"))
        assertEquals("mix", trendingSearchQuery(TrendingCategory.MIXES, "US"))
    }

    @Test
    fun `unseenTrendingItems filters seen ids preserving order`() {
        val items = (1..30).map { item("v$it") }
        val seen = (1..10).map { "v$it" }.toSet()

        val (filtered, wrapped) = unseenTrendingItems(items, seen)

        assertEquals(false, wrapped)
        assertEquals((11..30).map { "v$it" }, idsOf(filtered))
    }

    @Test
    fun `unseenTrendingItems wraps to the full list when too few unseen remain`() {
        val items = (1..25).map { item("v$it") }
        val seen = (1..10).map { "v$it" }.toSet()

        val (filtered, wrapped) = unseenTrendingItems(items, seen)

        assertEquals(true, wrapped)
        assertEquals(items, filtered)
    }

    @Test
    fun `unseenTrendingItems keeps filtered list at exactly the minimum unseen`() {
        val items = (1..30).map { item("v$it") }
        val seen = (1..10).map { "v$it" }.toSet()

        val (filtered, wrapped) = unseenTrendingItems(items, seen, minUnseen = 20)

        assertEquals(false, wrapped)
        assertEquals(20, filtered.size)
    }

    @Test
    fun `nextTrendingOffset picks a different page on forced refresh and resets on change`() {
        repeat(20) {
            val next = nextTrendingOffset(current = 0, forceRefresh = true, changed = false)
            assertEquals(true, next in 1..3)
            assertEquals(true, next != 0)
        }
        repeat(20) {
            val next = nextTrendingOffset(current = 3, forceRefresh = true, changed = false)
            assertEquals(true, next in 0..2)
        }
        assertEquals(2, nextTrendingOffset(current = 2, forceRefresh = false, changed = false))
        assertEquals(0, nextTrendingOffset(current = 2, forceRefresh = true, changed = true))
        assertEquals(0, nextTrendingOffset(current = 2, forceRefresh = false, changed = true))
    }

    @Test
    fun `interleaveTrendingStreams round-robins and dedupes by video id`() {
        fun v(id: String) = item(id, isShort = false)
        val merged = interleaveTrendingStreams(
            listOf(listOf(v("a1"), v("a2")), listOf(v("b1")), listOf(v("a1"), v("b2")))
        )
        assertEquals(listOf("a1", "b1", "a2", "b2"), merged.map { it.url?.substringAfter("=") })
    }

    @Test
    fun `all trending token round-trips per-category page tokens`() {
        val tokens = listOf("tokA", null, "tok|with|pipes", "", "tokE")
        val encoded = encodeAllTrendingToken(2, tokens)
        assertEquals(2 to tokens, decodeAllTrendingToken(encoded))
    }

    @Test
    fun `seed channels cover at least twelve channels`() {
        assertEquals(true, io.github.theioihub.ytuber.api.ShortsFetcher.SEED_CHANNEL_NAMES.size >= 12)
    }

    @Test
    fun `interleaveByChannel rotates through channels before repeating any`() {
        val groups = listOf(
            listOf(item("a1", channelId = "A"), item("a2", channelId = "A"), item("a3", channelId = "A")),
            listOf(item("b1", channelId = "B"), item("b2", channelId = "B")),
            listOf(item("c1", channelId = "C"))
        )

        val interleaved = interleaveByChannel(groups)

        assertEquals(
            listOf("a1", "b1", "c1", "a2", "b2", "a3"),
            interleaved.map { it.url?.substringAfter("=") })
    }

    @Test
    fun `interleaveByChannel ignores empty groups`() {
        val groups = listOf(
            emptyList(),
            listOf(item("a1", channelId = "A")),
            emptyList()
        )

        assertEquals(listOf("a1"), interleaveByChannel(groups).map { it.url?.substringAfter("=") })
        assertEquals(emptyList<StreamItem>(), interleaveByChannel(emptyList()))
    }

    @Test
    fun `channelKey falls back from url to name to empty`() {
        val byUrl = StreamItem(
            url = "/watch?v=x",
            type = StreamItem.TYPE_STREAM,
            uploaderUrl = "/channel/A",
            uploaderName = "Channel A"
        )
        val byName = byUrl.copy(uploaderUrl = " ")
        val byNothing = byName.copy(uploaderName = null)

        assertEquals("A", channelKey(byUrl))
        assertEquals("channel a", channelKey(byName))
        assertEquals("", channelKey(byNothing))
    }

    @Test
    fun `channelKey normalizes equivalent channel url forms`() {
        val pipedForm = item("x", channelId = "UC1")
        val bareForm = pipedForm.copy(uploaderUrl = "UC1")

        assertEquals(channelKey(pipedForm), channelKey(bareForm))
    }

    @Test
    fun `groupShortsByChannel groups in encounter order and caps per channel`() {
        val items = listOf(
            item("a1", channelId = "A"), item("b1", channelId = "B"),
            item("a2", channelId = "A"), item("a3", channelId = "A"),
            item("b2", channelId = "B")
        )

        val groups = groupShortsByChannel(items, maxPerChannel = 2)

        assertEquals(
            listOf(listOf("a1", "a2"), listOf("b1", "b2")),
            groups.map { group -> group.map { it.url?.substringAfter("=") } }
        )
    }

    @Test
    fun `rotateGroupsForBoundary starts the batch on a different channel`() {
        val groups = listOf(
            listOf(item("a1", channelId = "A"), item("a2", channelId = "A")),
            listOf(item("b1", channelId = "B"))
        )

        val rotated = rotateGroupsForBoundary(groups, lastChannelKey = "A")

        assertEquals("b1", rotated.first().first().url?.substringAfter("="))
        // No different channel available: order unchanged.
        assertEquals(groups, rotateGroupsForBoundary(groups, lastChannelKey = ""))
    }

    @Test
    fun `advanceAllTrendingRotation preserves failed category token and tries next`() {
        val tokens = listOf("t0", "t1", null, null, null)
        val fetched = mutableListOf<Int>()
        val (items, nextToken) = advanceAllTrendingRotation(0, tokens) { index, token ->
            fetched += index
            when (index) {
                0 -> null // failure: token must be preserved
                1 -> listOf(item("b1", isShort = false)) to "t1next"
                else -> error("unexpected category $index")
            }
        }

        assertEquals(listOf("b1"), items.map { it.url?.substringAfter("=") })
        assertEquals(listOf(0, 1), fetched)
        val (nextIndex, nextTokens) = decodeAllTrendingToken(nextToken!!)
        assertEquals(2, nextIndex)
        assertEquals("t0", nextTokens[0])
        assertEquals("t1next", nextTokens[1])
    }

    @Test
    fun `advanceAllTrendingRotation advances past empty pages in same call`() {
        val tokens = listOf("t0", "t1", null, null, null)
        val (items, nextToken) = advanceAllTrendingRotation(0, tokens) { index, _ ->
            when (index) {
                0 -> emptyList<StreamItem>() to "t0next"
                1 -> listOf(item("b1", isShort = false)) to null
                else -> error("unexpected category $index")
            }
        }

        assertEquals(listOf("b1"), items.map { it.url?.substringAfter("=") })
        val (nextIndex, nextTokens) = decodeAllTrendingToken(nextToken!!)
        assertEquals(2, nextIndex)
        assertEquals("t0next", nextTokens[0])
        assertEquals(null, nextTokens[1])
    }

    @Test
    fun `advanceAllTrendingRotation returns null token when all exhausted`() {
        val tokens = listOf("t0", null, null, null, null)
        val (items, nextToken) = advanceAllTrendingRotation(0, tokens) { _, _ ->
            emptyList<StreamItem>() to null
        }

        assertEquals(emptyList<StreamItem>(), items)
        assertEquals(null, nextToken)
    }

    @Test
    fun `mergeShortPages appends only unseen videos`() {
        val merged = mergeShortPages(listOf(item("a"), item("b")), listOf(item("b"), item("c")))

        assertEquals(listOf("a", "b", "c"), merged.map { it.url?.substringAfter("=") })
    }

    @Test
    fun `shortsStartIndex finds the tapped short in the feed`() {
        val items = listOf(item("a"), item("b"), item("c"))

        assertEquals(1, shortsStartIndex(items, item("b")))
    }

    @Test
    fun `filterBlockedChannels drops items from blocked channels by normalized key`() {
        val items = listOf(
            item("a1", channelId = "UC1"),
            item("b1", channelId = "UC2"),
            item("a2", channelId = "UC1")
        )

        val filtered = filterBlockedChannels(items, setOf("UC1"))

        assertEquals(listOf("b1"), filtered.map { it.url?.substringAfter("=") })
    }

    @Test
    fun `filterBlockedChannels keeps items with blank channel identity`() {
        val unidentified = StreamItem(url = "/watch?v=x", type = StreamItem.TYPE_STREAM)

        assertEquals(
            listOf(unidentified),
            filterBlockedChannels(listOf(unidentified), setOf("UC1"))
        )
        assertEquals(
            listOf(unidentified),
            filterBlockedChannels(listOf(unidentified), setOf(""))
        )
    }

    @Test
    fun `resolveShortsAudioLanguage prefers the persisted choice over the device language`() {
        assertEquals("uk", resolveShortsAudioLanguage("uk", "en"))
        assertEquals("es", resolveShortsAudioLanguage("es", "uk"))
    }

    @Test
    fun `resolveShortsAudioLanguage falls back to the device language`() {
        assertEquals("uk", resolveShortsAudioLanguage(null, "uk"))
        assertEquals("uk", resolveShortsAudioLanguage("", "uk"))
        assertEquals("uk", resolveShortsAudioLanguage("  ", "uk"))
    }

    private fun idsOf(items: List<StreamItem>) = items.map { it.url?.substringAfter("=") }

    @Test
    fun `injectSubscriptionShorts returns reel unchanged without subs`() {
        val reel = (1..4).map { item("r$it") }

        assertEquals(reel, injectSubscriptionShorts(reel, emptyList()))
    }

    @Test
    fun `injectSubscriptionShorts spreads subs after every fourth reel item capped`() {
        val reel = (1..16).map { item("r$it") }
        val subs = (1..6).map { item("s$it", channelId = "SUB$it") }

        val merged = injectSubscriptionShorts(reel, subs)

        assertEquals(20, merged.size)
        assertEquals("s1", merged[4].url?.substringAfter("="))
        assertEquals("s2", merged[9].url?.substringAfter("="))
        assertEquals("s3", merged[14].url?.substringAfter("="))
        assertEquals("s4", merged[19].url?.substringAfter("="))
        assertEquals(
            (1..16).map { "r$it" },
            idsOf(merged.filter { it.url?.substringAfter("=")?.startsWith("r") == true })
        )
    }

    @Test
    fun `injectSubscriptionShorts skips subs already in the reel page`() {
        val reel = (1..8).map { item("r$it") }
        val subs = listOf(item("r2", channelId = "SUB"), item("s1", channelId = "SUB"))

        val merged = injectSubscriptionShorts(reel, subs)

        assertEquals(listOf("s1"), idsOf(merged).filter { it?.startsWith("s") == true })
        assertEquals(9, merged.size)
    }

    @Test
    fun `injectSubscriptionShorts appends subs at end of a short reel page`() {
        val reel = (1..3).map { item("r$it") }
        val subs = listOf(item("s1", channelId = "SUB1"), item("s2", channelId = "SUB2"))

        val merged = injectSubscriptionShorts(reel, subs)

        assertEquals(listOf("r1", "r2", "r3", "s1", "s2"), idsOf(merged))
    }

    @Test
    fun `shortsStartIndex defaults to the first short without a pending start`() {
        val items = listOf(item("a"), item("b"))

        assertEquals(0, shortsStartIndex(items, null))
        assertEquals(0, shortsStartIndex(items, item("missing")))
        assertEquals(0, shortsStartIndex(emptyList(), item("a")))
    }
}
