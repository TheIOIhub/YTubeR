package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.ui.adapters.HomeTrendingItem
import io.github.theioihub.ytuber.ui.adapters.homeTrendingSpanSize
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeTrendingSpanTest {
    private fun video(id: String) = HomeTrendingItem.Video(
        StreamItem(url = "/watch?v=$id", type = StreamItem.TYPE_STREAM, title = "video $id")
    )

    private val shelf = HomeTrendingItem.Shelf(index = 0, items = emptyList())

    @Test
    fun `shelf span never exceeds the grid span count`() {
        // Regression: after a portrait-to-landscape config change the grid
        // still had spanCount=1 while the lookup returned the landscape
        // value 2, crashing with "Item at position 5 requires 2 spans but
        // GridLayoutManager has only 1 spans".
        assertEquals(1, homeTrendingSpanSize(shelf, gridSpanCount = 1))
        assertEquals(2, homeTrendingSpanSize(shelf, gridSpanCount = 2))
    }

    @Test
    fun `video items always span a single column`() {
        assertEquals(1, homeTrendingSpanSize(video("a"), gridSpanCount = 1))
        assertEquals(1, homeTrendingSpanSize(video("a"), gridSpanCount = 2))
    }
}
