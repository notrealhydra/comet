package com.music.comet.voice

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceSearchTest {

    @Test
    fun mapRecognizerError_mapsExpectedCodes() {
        assertEquals(
            VoiceSearchError.PERMISSION_DENIED,
            VoiceSearchLogic.mapRecognizerError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS),
        )
        assertEquals(
            VoiceSearchError.NO_NETWORK,
            VoiceSearchLogic.mapRecognizerError(SpeechRecognizer.ERROR_NETWORK),
        )
        assertEquals(
            VoiceSearchError.NO_NETWORK,
            VoiceSearchLogic.mapRecognizerError(SpeechRecognizer.ERROR_NETWORK_TIMEOUT),
        )
        assertEquals(
            VoiceSearchError.NO_SPEECH,
            VoiceSearchLogic.mapRecognizerError(SpeechRecognizer.ERROR_NO_MATCH),
        )
        assertEquals(
            VoiceSearchError.NO_SPEECH,
            VoiceSearchLogic.mapRecognizerError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT),
        )
        assertEquals(
            VoiceSearchError.SERVICE_UNAVAILABLE,
            VoiceSearchLogic.mapRecognizerError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED),
        )
        assertEquals(
            VoiceSearchError.SERVICE_UNAVAILABLE,
            VoiceSearchLogic.mapRecognizerError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE),
        )
        assertEquals(
            VoiceSearchError.UNKNOWN,
            VoiceSearchLogic.mapRecognizerError(SpeechRecognizer.ERROR_AUDIO),
        )
    }

    @Test
    fun pickBestTranscript_skipsBlankAndTrims() {
        assertNull(VoiceSearchLogic.pickBestTranscript(null))
        assertNull(VoiceSearchLogic.pickBestTranscript(emptyList()))
        assertNull(VoiceSearchLogic.pickBestTranscript(listOf("  ", "")))
        assertEquals(
            "midnight city",
            VoiceSearchLogic.pickBestTranscript(listOf("   ", "  midnight city  ", "other")),
        )
    }

    @Test
    fun extractPlayFromSearchQuery_handlesDirectAndMediaExtras() {
        assertEquals(
            "Blinding Lights",
            VoiceSearchLogic.extractPlayFromSearchQuery("  Blinding Lights  ", "Ignored", "Artist", "Album"),
        )
        assertEquals(
            "Time Pink Floyd",
            VoiceSearchLogic.extractPlayFromSearchQuery("", "Time", "Pink Floyd", "Dark Side"),
        )
        assertEquals(
            "Time",
            VoiceSearchLogic.extractPlayFromSearchQuery(null, "Time", null, null),
        )
        assertEquals(
            "Random Access Memories",
            VoiceSearchLogic.extractPlayFromSearchQuery(" ", "", " ", "Random Access Memories"),
        )
        assertEquals(
            "",
            VoiceSearchLogic.extractPlayFromSearchQuery(null, null, null, null),
        )
    }
}
