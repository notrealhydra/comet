package com.music.comet.collab

import com.music.comet.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollabPlaylistTest {

    private fun item(id: String, sortKey: String, addedAtMs: Long = 1_000L) = CollabPlaylistItem(
        itemId = id,
        videoId = "v_$id",
        title = "Track $id",
        artist = "Artist",
        thumbnailUrl = null,
        durationText = "3:00",
        isVideo = false,
        addedByUid = "u1",
        addedByName = "Alice",
        sortKey = sortKey,
        addedAtMs = addedAtMs,
        updatedAtMs = addedAtMs,
    )

    @Test
    fun sortKey_generatesMonotonicAppendAndMidpointKeys() {
        val k1 = CollabOrder.keyAfter(null)
        val k2 = CollabOrder.keyAfter(k1)
        val k3 = CollabOrder.keyAfter(k2)
        assertTrue(k1 < k2 && k2 < k3)

        val mid = CollabOrder.keyBetween(k1, k2)
        assertTrue(k1 < mid && mid < k2)

        val head = CollabOrder.keyBetween(null, k1)
        assertTrue(head < k1)
    }

    @Test
    fun sortKey_handlesConcurrentDuplicateKeysDeterministically() {
        val a = item("a", "i", addedAtMs = 100L)
        val b = item("b", "i", addedAtMs = 200L)
        val c = item("c", "i", addedAtMs = 200L)

        val sorted = CollabOrder.sortItems(listOf(c, b, a))
        assertEquals(listOf("a", "b", "c"), sorted.map { it.itemId })

        val betweenSame = CollabOrder.keyBetween("i", "i")
        assertTrue(betweenSame > "i")
    }

    @Test
    fun sortKeyForMove_movesItemWithoutLosingOthers() {
        val k1 = CollabOrder.keyAfter(null)
        val k2 = CollabOrder.keyAfter(k1)
        val k3 = CollabOrder.keyAfter(k2)
        val list = listOf(item("1", k1), item("2", k2), item("3", k3))

        // Move item 3 to top (index 0)
        val newKey = CollabOrder.sortKeyForMove(list, fromIndex = 2, toIndex = 0)!!
        val updated = CollabOrder.sortItems(list.map { if (it.itemId == "3") it.copy(sortKey = newKey) else it })
        assertEquals(listOf("3", "1", "2"), updated.map { it.itemId })

        // No-op move returns null
        assertNull(CollabOrder.sortKeyForMove(list, fromIndex = 1, toIndex = 1))
        assertNull(CollabOrder.sortKeyForMove(list, fromIndex = 0, toIndex = 9))
    }

    @Test
    fun inviteCodesAndLinks_parseAndRejectInvalid() {
        val generated = CollabInviteCodes.generate()
        assertEquals(CollabInviteCodes.LENGTH, generated.length)
        assertEquals(generated, CollabInviteCodes.normalize(generated.lowercase()))

        assertEquals("ABCD2345", CollabInviteLink.parseCode("comet://playlist/abcd2345"))
        assertEquals("ABCD2345", CollabInviteLink.parseCode("comet://playlist?code=abcd2345"))
        assertEquals("ABCD2345", CollabInviteLink.parseCode("  abcd-2345  "))
        assertNull(CollabInviteLink.parseCode("12"))
        assertNull(CollabInviteLink.parseCode(""))
    }

    @Test
    fun collabItem_toSongPreservesSetVideoId() {
        val song: Song = item("it_99", "i").toSong()
        assertEquals("v_it_99", song.videoId)
        assertEquals("it_99", song.setVideoId)
        assertNotEquals("", song.title)
    }
}
