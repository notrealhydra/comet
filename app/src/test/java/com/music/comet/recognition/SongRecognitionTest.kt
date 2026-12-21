package com.music.comet.recognition

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SongRecognitionTest {

    @Test
    fun recogniseAndDeleteClip_deletesClipOnMatchAndRecordsHistory() = runTest {
        val clip = File.createTempFile("comet_test_match_", ".m4a").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val recorded = mutableListOf<RecognizedTrack>()
        val sink = object : RecognitionHistorySink {
            override fun add(track: RecognizedTrack) { recorded += track }
        }
        val fakeTrack = RecognizedTrack(id = "t1", title = "Sunset", artist = "The Midnight", provider = "Fake")
        val provider = FakeSongRecognitionProvider { _, _ -> RecognitionResult.Match(fakeTrack) }

        val result = recogniseAndDeleteClip(provider, clip, historyStore = sink)

        assertTrue(result is RecognitionResult.Match)
        assertFalse(clip.exists())
        assertEquals(listOf(fakeTrack), recorded)
    }

    @Test
    fun recogniseAndDeleteClip_deletesClipOnNoMatchAndFailure() = runTest {
        val clip1 = File.createTempFile("comet_test_nomatch_", ".m4a").apply { writeBytes(byteArrayOf(1)) }
        val noMatch = recogniseAndDeleteClip(
            FakeSongRecognitionProvider { _, _ -> RecognitionResult.NoMatch },
            clip1,
        )
        assertEquals(RecognitionResult.NoMatch, noMatch)
        assertFalse(clip1.exists())

        val clip2 = File.createTempFile("comet_test_err_", ".m4a").apply { writeBytes(byteArrayOf(1)) }
        val failed = recogniseAndDeleteClip(
            FakeSongRecognitionProvider { _, _ -> RecognitionResult.Failure(RecognitionError.RateLimited(30)) },
            clip2,
        )
        assertTrue(failed is RecognitionResult.Failure)
        assertFalse(clip2.exists())
    }

    @Test
    fun parseProxyResponse_handlesAllStatusCodes() {
        val unauthorized = ServerProxyRecognitionProvider.parseProxyResponse(401, null, "{}")
        assertEquals(RecognitionResult.Failure(RecognitionError.Unauthorized), unauthorized)

        val inactive = ServerProxyRecognitionProvider.parseProxyResponse(403, null, "{}")
        assertEquals(RecognitionResult.Failure(RecognitionError.AccessInactive), inactive)

        val limited = ServerProxyRecognitionProvider.parseProxyResponse(429, "45", "{}")
        assertEquals(RecognitionResult.Failure(RecognitionError.RateLimited(45)), limited)

        val noMatch = ServerProxyRecognitionProvider.parseProxyResponse(200, null, """{"match":null}""")
        assertEquals(RecognitionResult.NoMatch, noMatch)

        val match = ServerProxyRecognitionProvider.parseProxyResponse(
            200,
            null,
            """{"match":{"id":"x1","title":"Resonance","artist":"HOME","album":"Odyssey","provider":"AudD"}}""",
        )
        assertTrue(match is RecognitionResult.Match)
        assertEquals("Resonance", (match as RecognitionResult.Match).track.title)
    }

    @Test
    fun historyStore_deduplicatesAndCapsEntries() {
        val a = RecognizedTrack(id = "1", title = "Song A", artist = "Artist", isrc = "ISRC1", provider = "Fake")
        val b = RecognizedTrack(id = "2", title = "Song B", artist = "Artist", isrc = "ISRC2", provider = "Fake")
        val aAgain = a.copy(id = "3", recognizedAtMs = 999L)
        val c = RecognizedTrack(id = "4", title = "Song C", artist = "Artist", isrc = "ISRC3", provider = "Fake")

        val list = RecognitionHistoryStore.addToList(listOf(b, a), aAgain, maxEntries = 3)
        assertEquals(listOf("3", "2"), list.map { it.id })

        val capped = RecognitionHistoryStore.addToList(list, c, maxEntries = 2)
        assertEquals(listOf("4", "3"), capped.map { it.id })
    }
}
