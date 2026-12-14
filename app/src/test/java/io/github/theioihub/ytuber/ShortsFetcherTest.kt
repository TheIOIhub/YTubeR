package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.mergeShortPages
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.api.selectShorts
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

    @Test
    fun `mergeShortPages appends only unseen videos`() {
        val merged = mergeShortPages(listOf(item("a"), item("b")), listOf(item("b"), item("c")))

        assertEquals(listOf("a", "b", "c"), merged.map { it.url?.substringAfter("=") })
    }
}
