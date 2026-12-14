package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.DEFAULT_TRENDING_CATEGORY
import io.github.theioihub.ytuber.api.ShortsSourceKind
import io.github.theioihub.ytuber.api.TrendingCategory
import io.github.theioihub.ytuber.api.mergeShortPages
import io.github.theioihub.ytuber.api.obj.PipedStream
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.api.obj.Streams
import io.github.theioihub.ytuber.api.selectShorts
import io.github.theioihub.ytuber.api.selectShortsSourceKind
import io.github.theioihub.ytuber.ui.fragments.shouldAttachShortsPage
import io.github.theioihub.ytuber.ui.models.shouldLoadShorts
import org.junit.Assert.assertEquals
import org.junit.Test

class ShortsFetcherTest {
    private fun item(id: String, isShort: Boolean = true) = StreamItem(
        url = "/watch?v=$id",
        type = StreamItem.TYPE_STREAM,
        title = "video $id",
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
    fun `mergeShortPages appends only unseen videos`() {
        val merged = mergeShortPages(listOf(item("a"), item("b")), listOf(item("b"), item("c")))

        assertEquals(listOf("a", "b", "c"), merged.map { it.url?.substringAfter("=") })
    }
}
