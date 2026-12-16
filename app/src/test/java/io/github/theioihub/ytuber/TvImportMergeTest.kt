package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.tvauth.TvChannel
import io.github.theioihub.ytuber.api.tvauth.mergeChannels
import io.github.theioihub.ytuber.db.obj.LocalSubscription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvImportMergeTest {

    @Test
    fun `mergeChannels inserts new, updates changed meta, never deletes`() {
        val existing = mapOf(
            "UCkeep" to LocalSubscription("UCkeep", name = "Old Name", avatar = "old.jpg", verified = true),
            "UClocalonly" to LocalSubscription("UClocalonly", name = "Local Only", avatar = null)
        )
        val imported = listOf(
            TvChannel("UCkeep", name = "New Name", avatarUrl = null),
            TvChannel("UCnew", name = "Brand New", avatarUrl = "new.jpg")
        )

        val (toInsert, toUpdate) = mergeChannels(existing, imported)

        // only the genuinely new channel is inserted
        assertEquals(listOf("UCnew"), toInsert.map { it.channelId })
        assertEquals("Brand New", toInsert[0].name)

        // changed name updates, null avatar keeps old, verified preserved
        assertEquals(1, toUpdate.size)
        assertEquals("UCkeep", toUpdate[0].channelId)
        assertEquals("New Name", toUpdate[0].name)
        assertEquals("old.jpg", toUpdate[0].avatar)
        assertEquals(true, toUpdate[0].verified)

        // local-only channel is untouched (additive-only merge)
        assertTrue(toInsert.none { it.channelId == "UClocalonly" })
        assertTrue(toUpdate.none { it.channelId == "UClocalonly" })
    }

    @Test
    fun `mergeChannels is a no-op when nothing changed`() {
        val existing = mapOf("UCkeep" to LocalSubscription("UCkeep", name = "Same", avatar = "a.jpg"))
        val (toInsert, toUpdate) = mergeChannels(existing, listOf(TvChannel("UCkeep", "Same", "a.jpg")))
        assertTrue(toInsert.isEmpty())
        assertTrue(toUpdate.isEmpty())
    }
}
