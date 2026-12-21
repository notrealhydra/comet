package com.music.comet.recognition

import java.io.File

/** Metadata returned when a short audio clip matches a known recording. */
data class RecognizedTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val artworkUrl: String? = null,
    val releaseDate: String? = null,
    val isrc: String? = null,
    val provider: String,
    val recognizedAtMs: Long = System.currentTimeMillis(),
)

sealed interface RecognitionError {
    data object PermissionDenied : RecognitionError
    data object NotConfigured : RecognitionError
    data object Unauthorized : RecognitionError
    data object AccessInactive : RecognitionError
    data class RateLimited(val retryAfterSeconds: Int? = null) : RecognitionError
    data object NetworkFailure : RecognitionError
    data object RecordingFailure : RecognitionError
    data class ServiceError(val message: String) : RecognitionError
}

sealed interface RecognitionResult {
    data class Match(val track: RecognizedTrack) : RecognitionResult
    data object NoMatch : RecognitionResult
    data class Failure(val error: RecognitionError) : RecognitionResult
}

/**
 * Vendor-agnostic contract for song recognition providers.
 * Implementations must NOT embed paid vendor secret keys in the Android client;
 * network calls must go through an authenticated server-side proxy.
 */
interface SongRecognitionProvider {
    val name: String
    suspend fun recognise(clipFile: File, mimeType: String = "audio/mp4"): RecognitionResult
}

/**
 * Deterministic in-memory provider used by unit tests and offline previews.
 */
class FakeSongRecognitionProvider(
    override val name: String = "Fake",
    private val responder: suspend (File, String) -> RecognitionResult = { _, _ -> RecognitionResult.NoMatch },
) : SongRecognitionProvider {
    val receivedClips = mutableListOf<File>()

    override suspend fun recognise(clipFile: File, mimeType: String): RecognitionResult {
        receivedClips += clipFile
        return responder(clipFile, mimeType)
    }
}
