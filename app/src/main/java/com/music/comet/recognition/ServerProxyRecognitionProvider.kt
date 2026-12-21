package com.music.comet.recognition

import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Calls Comet's server-side recognition proxy (backed by AudD or any configured adapter).
 * Carries NO vendor secret key; authenticates strictly with the signed-in user's Firebase ID token.
 */
class ServerProxyRecognitionProvider(
    private val proxyUrl: String,
    private val idTokenProvider: suspend () -> String? = ::defaultFirebaseIdToken,
    private val client: OkHttpClient = defaultClient,
    override val name: String = "Comet Proxy",
) : SongRecognitionProvider {

    override suspend fun recognise(clipFile: File, mimeType: String): RecognitionResult {
        val url = proxyUrl.trim()
        if (url.isEmpty() || !url.startsWith("https://")) {
            return RecognitionResult.Failure(RecognitionError.NotConfigured)
        }
        if (!clipFile.exists() || clipFile.length() == 0L) {
            return RecognitionResult.Failure(RecognitionError.RecordingFailure)
        }

        val token = try {
            idTokenProvider()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (token.isNullOrBlank()) {
            return RecognitionResult.Failure(RecognitionError.Unauthorized)
        }

        return withContext(Dispatchers.IO) {
            try {
                val body = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart(
                        name = "audio",
                        filename = "clip.m4a",
                        body = clipFile.asRequestBody(mimeType.toMediaType()),
                    )
                    .build()

                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .post(body)
                    .build()

                client.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    parseProxyResponse(
                        code = response.code,
                        retryAfterHeader = response.header("Retry-After"),
                        body = raw,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                RecognitionResult.Failure(RecognitionError.NetworkFailure)
            } catch (e: Exception) {
                RecognitionResult.Failure(RecognitionError.ServiceError(e.message ?: "Recognition failed"))
            }
        }
    }

    companion object {
        private val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .build()
        }

        private suspend fun defaultFirebaseIdToken(): String? {
            val user = Firebase.auth.currentUser ?: return null
            return user.getIdToken(false).await().token
        }

        /** Pure response parser exposed for unit testing. */
        fun parseProxyResponse(
            code: Int,
            retryAfterHeader: String?,
            body: String,
        ): RecognitionResult {
            return when (code) {
                401 -> RecognitionResult.Failure(RecognitionError.Unauthorized)
                403 -> RecognitionResult.Failure(RecognitionError.AccessInactive)
                429 -> RecognitionResult.Failure(
                    RecognitionError.RateLimited(retryAfterHeader?.trim()?.toIntOrNull()),
                )
                in 200..299 -> {
                    val json = runCatching { JSONObject(body) }.getOrNull()
                        ?: return RecognitionResult.Failure(RecognitionError.ServiceError("Invalid server response"))
                    val matchObj = json.optJSONObject("match")
                        ?: return RecognitionResult.NoMatch
                    val title = matchObj.optString("title").trim()
                    val artist = matchObj.optString("artist").trim()
                    if (title.isEmpty() || artist.isEmpty()) {
                        return RecognitionResult.NoMatch
                    }
                    val id = matchObj.optString("id").trim().ifEmpty {
                        "${title.lowercase()}|${artist.lowercase()}"
                    }
                    RecognitionResult.Match(
                        RecognizedTrack(
                            id = id,
                            title = title,
                            artist = artist,
                            album = matchObj.optString("album").trim().ifEmpty { null },
                            artworkUrl = matchObj.optString("artworkUrl").trim().ifEmpty { null },
                            releaseDate = matchObj.optString("releaseDate").trim().ifEmpty { null },
                            isrc = matchObj.optString("isrc").trim().ifEmpty { null },
                            provider = matchObj.optString("provider").trim().ifEmpty { "AudD" },
                        ),
                    )
                }
                else -> {
                    val msg = runCatching { JSONObject(body).optString("error") }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: "HTTP $code"
                    RecognitionResult.Failure(RecognitionError.ServiceError(msg))
                }
            }
        }
    }
}
