package com.music.comet.data.spotify

import com.music.comet.data.Http
import com.music.comet.data.YtMusicRepository
import com.music.comet.data.model.SearchFilter
import com.music.comet.data.model.SearchResult
import com.music.comet.data.model.Song
import com.music.comet.data.sources.TrackMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Single track metadata extracted from a Spotify playlist. */
data class SpotifyImportTrack(
    val title: String,
    val artist: String,
    val durationMs: Int = 0,
)

/** The result of fetching and resolving a Spotify playlist's tracks. */
data class SpotifyImportResult(
    val title: String,
    val description: String,
    val thumbnailUrl: String?,
    val totalTracks: Int,
    val resolvedVideoIds: List<String>,
    val unmatchedTracks: List<SpotifyImportTrack>,
)

object SpotifyImporter {

    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** A Spotify playlist id is 22 base-62 characters. */
    private val PLAYLIST_ID = Regex("""[A-Za-z0-9]{22}""")

    private fun isSpotifyHost(host: String) =
        host == "spotify.com" || host.endsWith(".spotify.com")

    /** Parses a raw user string or link into a Spotify playlist ID if valid. */
    fun extractPlaylistId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("spotify:playlist:")) {
            val id = trimmed.removePrefix("spotify:playlist:").substringBefore("?").substringBefore("/")
            return id.takeIf { PLAYLIST_ID.matches(it) }
        }

        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
        if (!isSpotifyHost(uri.host?.lowercase().orEmpty())) return null
        val segments = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        val playlistIdx = segments.indexOf("playlist")
        if (playlistIdx == -1 || playlistIdx + 1 >= segments.size) return null
        return segments[playlistIdx + 1].takeIf { PLAYLIST_ID.matches(it) }
    }

    /**
     * Fetches public Spotify playlist details from Spotify's embed endpoint.
     */
    suspend fun fetchPlaylistTracks(playlistId: String): Pair<String, List<SpotifyImportTrack>> =
        withContext(Dispatchers.IO) {
            val url = "https://open.spotify.com/embed/playlist/$playlistId"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()

            val html = Http.client.newCall(request).execute().use { response ->
                val body = response.body.string().orEmpty()
                if (!response.isSuccessful || body.isBlank()) {
                    error("Failed to load Spotify playlist (HTTP ${response.code})")
                }
                body
            }

            // Extract <script id="__NEXT_DATA__" type="application/json">...</script>
            val scriptRegex = Regex("""<script id="__NEXT_DATA__" type="application/json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            val match = scriptRegex.find(html)
                ?: error("Could not parse Spotify playlist metadata. Make sure the playlist is public.")

            val jsonString = match.groupValues[1]
            val root = json.parseToJsonElement(jsonString).jsonObject

            val props = root["props"]?.jsonObject
                ?.get("pageProps")?.jsonObject
            val stateData = props?.get("state")?.jsonObject
                ?.get("data")?.jsonObject
                ?.get("entity")?.jsonObject
                ?: props?.get("entity")?.jsonObject
                ?: error("Spotify playlist entity missing or private")

            val playlistTitle = stateData["name"]?.jsonPrimitive?.content
                ?: stateData["title"]?.jsonPrimitive?.content
                ?: "Imported Spotify Playlist"

            val trackListJson = stateData["trackList"]?.jsonArray
                ?: stateData["tracks"]?.jsonArray
                ?: JsonArray(emptyList())

            val tracks = mutableListOf<SpotifyImportTrack>()
            for (element in trackListJson) {
                val obj = element.jsonObject
                val title = obj["title"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull
                    ?: obj["name"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull
                    ?: continue
                val subtitle = obj["subtitle"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull
                    ?: obj["artists"]?.takeIf { it !is JsonNull }?.jsonArray?.mapNotNull {
                        it.jsonObject["name"]?.takeIf { n -> n !is JsonNull }?.jsonPrimitive?.contentOrNull
                            ?.let(::cleanSpotifyText)
                            ?.takeIf(String::isNotBlank)
                    }?.joinToString(", ")
                    ?: ""
                val durationMs = obj["duration"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.longOrNull
                    ?.takeIf { it > 0L && it <= Int.MAX_VALUE }
                    ?.toInt()
                    ?: 0
                val cleanTitle = cleanSpotifyText(title)
                if (cleanTitle.isNotBlank()) {
                    tracks.add(
                        SpotifyImportTrack(
                            title = cleanTitle,
                            artist = cleanSpotifyText(subtitle),
                            durationMs = durationMs,
                        ),
                    )
                }
            }

            if (tracks.isEmpty()) {
                error("No tracks found in public Spotify playlist.")
            }

            // The embed page stops at its first 100 tracks. The web player's
            // own query, with the anonymous token the embed hands out, pages
            // through the rest; if it refuses, the 100 already read stand.
            if (tracks.size >= EMBED_TRACK_LIMIT) {
                val token = props?.get("state")?.jsonObject
                    ?.get("settings")?.jsonObject
                    ?.get("session")?.jsonObject
                    ?.get("accessToken")?.jsonPrimitive?.content
                if (token != null) {
                    runCatching { fetchRemainingTracks(playlistId, token, tracks.size) }
                        .getOrNull()
                        ?.let { tracks.addAll(it) }
                }
            }

            Pair(playlistTitle, tracks)
        }

    /**
     * The YouTube Music song that is [track], or null if no catalogue or video
     * match could be found after query cleanup, filter fallbacks, and retries.
     */
    suspend fun matchTrack(track: SpotifyTrack): Song? =
        resolveSingleTrack(
            target = TrackMatcher.Target(
                title = cleanSpotifyText(track.title),
                artist = cleanSpotifyText(track.artist),
                durationSec = track.durationMs.takeIf { it > 0 }?.div(1000),
                album = track.album,
            ),
            cleanLang = null,
            deepFallback = true,
        )

    /** Tracks the embed page lists before it cuts off. */
    private const val EMBED_TRACK_LIMIT = 100
    private const val PAGE_SIZE = 100
    private const val PATHFINDER_URL = "https://api-partner.spotify.com/pathfinder/v1/query"
    private const val FETCH_PLAYLIST_HASH = "19ff1327c29e99c208c86d7a9d8f1929cfdf3d3202a0ff4253c821f1901aa94d"

    /** Tracks from [start] to the end of the playlist, a page at a time. */
    private fun fetchRemainingTracks(
        playlistId: String,
        token: String,
        start: Int,
    ): List<SpotifyImportTrack> {
        val out = mutableListOf<SpotifyImportTrack>()
        var offset = start
        while (true) {
            val variables = """{"uri":"spotify:playlist:$playlistId","offset":$offset,"limit":$PAGE_SIZE,"enableWatchFeedEntrypoint":false}"""
            val extensions = """{"persistedQuery":{"version":1,"sha256Hash":"$FETCH_PLAYLIST_HASH"}}"""
            val url = PATHFINDER_URL.toHttpUrl().newBuilder()
                .addQueryParameter("operationName", "fetchPlaylist")
                .addQueryParameter("variables", variables)
                .addQueryParameter("extensions", extensions)
                .build()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Authorization", "Bearer $token")
                .header("App-platform", "WebPlayer")
                .header("Accept", "application/json")
                .build()
            val body = Http.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                response.body.string().orEmpty()
            }
            val content = json.parseToJsonElement(body).jsonObject["data"]?.jsonObject
                ?.get("playlistV2")?.jsonObject?.get("content")?.jsonObject
                ?: break
            val items = content["items"]?.jsonArray ?: break
            for (item in items) {
                val data = item.jsonObject["itemV2"]?.takeIf { it !is JsonNull }?.jsonObject
                    ?.get("data")?.takeIf { it !is JsonNull }?.jsonObject ?: continue
                val title = data["name"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull
                    ?.let(::cleanSpotifyText).orEmpty()
                if (title.isEmpty()) continue
                val artist = data["artists"]?.takeIf { it !is JsonNull }?.jsonObject
                    ?.get("items")?.takeIf { it !is JsonNull }?.jsonArray
                    ?.mapNotNull {
                        it.jsonObject["profile"]?.takeIf { p -> p !is JsonNull }?.jsonObject
                            ?.get("name")?.takeIf { n -> n !is JsonNull }?.jsonPrimitive?.contentOrNull
                            ?.let(::cleanSpotifyText)
                            ?.takeIf(String::isNotBlank)
                    }
                    ?.joinToString(", ")
                    .orEmpty()
                val durationMs = (data["trackDuration"] ?: data["duration"])
                    ?.takeIf { it !is JsonNull }?.jsonObject
                    ?.get("totalMilliseconds")?.takeIf { it !is JsonNull }?.jsonPrimitive?.intOrNull
                    ?.takeIf { it > 0 }
                    ?: 0
                out.add(SpotifyImportTrack(title = title, artist = artist, durationMs = durationMs))
            }
            val total = content["totalCount"]?.jsonPrimitive?.content?.toIntOrNull() ?: break
            offset += items.size
            if (items.isEmpty() || offset >= total) break
        }
        return out
    }

    private val KNOWN_LANGUAGES = listOf(
        "Tamil", "Telugu", "Kannada", "Malayalam", "Hindi",
        "English", "Punjabi", "Marathi", "Bengali", "Bhojpuri", "Gujarati",
    )

    private const val SEARCH_CONCURRENCY = 3
    private const val SEARCH_MAX_RETRIES = 2
    private const val SECOND_PASS_DELAY_MS = 400L

    private fun cleanSpotifyText(raw: String): String =
        raw.replace('\u00A0', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun normalizeCacheKey(title: String, artist: String): String =
        "${cleanSpotifyText(title).lowercase()}|${cleanSpotifyText(artist).lowercase()}"

    private fun extractSongs(results: List<SearchResult>?): List<Song> =
        results.orEmpty().mapNotNull { result ->
            when (result) {
                is SearchResult.TopTrack -> result.song
                is SearchResult.Track -> result.song
                is SearchResult.Browse -> null
            }
        }.distinctBy { it.videoId }

    private fun isNonConflictingLanguage(song: Song, cleanLang: String): Boolean {
        val conflictingLangs = KNOWN_LANGUAGES.filter { !it.equals(cleanLang, ignoreCase = true) }
        val meta = "${song.title} ${song.artist} ${song.albumName.orEmpty()}".lowercase()
        return conflictingLangs.none { lang ->
            val l = lang.lowercase()
            meta.contains("($l)") || meta.contains("$l version") || meta.contains("$l song")
        }
    }

    /**
     * Ordered, deduplicated search queries for [target]:
     * cleaned title + primary artist first (via [TrackMatcher.queries]),
     * then optional language-qualified, raw-title, and reversed fallbacks.
     */
    internal fun buildSearchQueries(target: TrackMatcher.Target, cleanLang: String?): List<String> {
        val out = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        fun add(q: String) {
            val cleaned = cleanSpotifyText(q)
            if (cleaned.isNotEmpty() && seen.add(cleaned.lowercase())) out += cleaned
        }

        val cleanedQueries = TrackMatcher.queries(target)
        val primaryArtist = TrackMatcher.primaryArtist(target.artist)
        val rawTitle = cleanSpotifyText(target.title)
        val rawArtist = cleanSpotifyText(target.artist)

        // 1. Best cleaned queries first (strips "(From ...)", "(feat. ...)", etc.).
        cleanedQueries.forEach(::add)

        // 2. Language-scoped bonus query only as a fallback (never poisons query #1).
        if (cleanLang != null && cleanedQueries.isNotEmpty()) {
            add("${cleanedQueries.first()} $cleanLang")
        }

        // 3. Raw title + primary artist (helps when brackets carry the searchable name).
        if (rawTitle.isNotEmpty()) {
            if (primaryArtist.isNotEmpty()) add("$rawTitle $primaryArtist")
            add(rawTitle)
        }

        // 4. Full credited artist string + cleaned title (last resort before dropping artist).
        val cleanTitle = TrackMatcher.searchableTitle(target.title, target.artist)
        if (cleanTitle.isNotEmpty() && rawArtist.isNotEmpty()) {
            add("$cleanTitle $rawArtist")
            if (primaryArtist.isNotEmpty()) add("$primaryArtist $cleanTitle")
        }

        return out
    }

    /** Searches YouTube Music with retry/backoff for transient errors (429/timeouts/5xx). */
    private suspend fun searchSongsWithRetry(query: String, filter: SearchFilter): List<Song> {
        var attempt = 0
        while (true) {
            val result = try {
                YtMusicRepository.search(query, filter)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (result.isSuccess) return extractSongs(result.getOrNull())
            if (attempt >= SEARCH_MAX_RETRIES) return emptyList()
            val delayMs = if (attempt == 0) 350L else 900L
            attempt++
            delay(delayMs)
        }
    }

    /**
     * Picks the best song across [candidates]:
     * prefers verified [TrackMatcher] matches (honouring [cleanLang] when set),
     * otherwise returns the best fallback candidate so a hit is never dropped.
     */
    private fun pickBestCandidate(
        candidates: List<Song>,
        target: TrackMatcher.Target,
        cleanLang: String?,
        requireStrict: Boolean,
    ): Song? {
        if (candidates.isEmpty()) return null
        val bestMatch = TrackMatcher.best(candidates, target)
        if (cleanLang != null) {
            val nonConflicting = candidates.filter { isNonConflictingLanguage(it, cleanLang) }
            val langMatch = TrackMatcher.best(nonConflicting, target)
            if (langMatch != null) return langMatch
            if (requireStrict) return bestMatch
            return bestMatch ?: nonConflicting.firstOrNull() ?: candidates.firstOrNull()
        }
        return if (requireStrict) bestMatch else bestMatch ?: candidates.firstOrNull()
    }

    /**
     * Resolves one track across cleaned/fallback queries and
     * `SONGS -> VIDEOS -> ALL`, stopping early on a verified [TrackMatcher] match.
     */
    private suspend fun resolveSingleTrack(
        target: TrackMatcher.Target,
        cleanLang: String?,
        deepFallback: Boolean,
    ): Song? {
        val queries = buildSearchQueries(target, cleanLang)
        if (queries.isEmpty()) return null

        val songQueries = if (deepFallback) queries else queries.take(4)
        val songCandidates = mutableListOf<Song>()
        val seenIds = mutableSetOf<String>()
        fun recordSongs(list: List<Song>, dest: MutableList<Song>) {
            for (s in list) if (seenIds.add(s.videoId)) dest += s
        }

        // Stage 1: SONGS shelf across ordered queries (stops on first verified match).
        for (q in songQueries) {
            val hits = searchSongsWithRetry(q, SearchFilter.SONGS)
            recordSongs(hits, songCandidates)
            val strict = pickBestCandidate(songCandidates, target, cleanLang, requireStrict = true)
            if (strict != null) {
                if (cleanLang == null || isNonConflictingLanguage(strict, cleanLang)) return strict
            }
        }

        // Verified SONGS match (even if language metadata didn't match).
        pickBestCandidate(songCandidates, target, cleanLang, requireStrict = true)?.let { return it }

        // Stage 2: VIDEOS shelf (catches indie uploads, OSTs, regional songs, remixes).
        val videoCandidates = mutableListOf<Song>()
        val videoTarget = target.copy(isVideo = true)
        val videoQueries = if (deepFallback) queries.take(3) else queries.take(2)
        for (q in videoQueries) {
            val hits = searchSongsWithRetry(q, SearchFilter.VIDEOS)
            recordSongs(hits, videoCandidates)
            val strict = pickBestCandidate(videoCandidates, videoTarget, cleanLang, requireStrict = true)
            if (strict != null) return strict
        }

        // If SONGS had any candidate at all, prefer it over an unverified video.
        pickBestCandidate(songCandidates, target, cleanLang, requireStrict = false)?.let { return it }
        pickBestCandidate(videoCandidates, videoTarget, cleanLang, requireStrict = false)?.let { return it }

        // Stage 3: Unfiltered ALL search (includes TopTrack cards).
        val allCandidates = mutableListOf<Song>()
        for (q in queries.take(2)) {
            val hits = searchSongsWithRetry(q, SearchFilter.ALL)
            recordSongs(hits, allCandidates)
            val strict = pickBestCandidate(allCandidates, target, cleanLang, requireStrict = true)
            if (strict != null) return strict
        }
        return pickBestCandidate(allCandidates, target, cleanLang, requireStrict = false)
    }

    /**
     * Resolves a list of Spotify tracks to full Song objects using Innertube search.
     * Optionally filters or prioritizes matches by specified [language].
     * Uses cleaned queries, `SONGS -> VIDEOS -> ALL` fallback, retries with backoff,
     * duplicate caching, and a second-chance sequential retry pass for missed tracks.
     * Reports real-time progress via [onProgress].
     */
    suspend fun resolveToSongs(
        tracks: List<SpotifyImportTrack>,
        language: String? = null,
        onProgress: (completed: Int, total: Int) -> Unit,
    ): Pair<List<Song>, List<SpotifyImportTrack>> = coroutineScope {
        val total = tracks.size
        val completedCount = AtomicInteger(0)
        val semaphore = Semaphore(SEARCH_CONCURRENCY)
        val cache = ConcurrentHashMap<String, Song>()

        val cleanLang = language?.trim()?.takeIf {
            !it.equals("No Preference", ignoreCase = true) &&
                !it.equals("Multilingual", ignoreCase = true) &&
                it.isNotBlank()
        }

        val resolvedByIndex = arrayOfNulls<Song>(total)

        // Pass 1: Bounded parallel lookup with cleaned queries + VIDEOS/ALL fallbacks.
        tracks.mapIndexed { index, track ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val key = normalizeCacheKey(track.title, track.artist)
                    val target = TrackMatcher.Target(
                        title = cleanSpotifyText(track.title),
                        artist = cleanSpotifyText(track.artist),
                        durationSec = track.durationMs.takeIf { it > 0 }?.div(1000),
                    )
                    val matched = cache[key] ?: resolveSingleTrack(
                        target = target,
                        cleanLang = cleanLang,
                        deepFallback = false,
                    )?.also { cache[key] = it }

                    resolvedByIndex[index] = matched
                    onProgress(completedCount.incrementAndGet(), total)
                }
            }
        }.awaitAll()

        // Pass 2: Sequential second-chance pass for any misses (avoids rate-limit bursts).
        val missedIndices = tracks.indices.filter { resolvedByIndex[it] == null }
        if (missedIndices.isNotEmpty()) {
            delay(SECOND_PASS_DELAY_MS)
            for (index in missedIndices) {
                val track = tracks[index]
                val key = normalizeCacheKey(track.title, track.artist)
                val target = TrackMatcher.Target(
                    title = cleanSpotifyText(track.title),
                    artist = cleanSpotifyText(track.artist),
                    durationSec = track.durationMs.takeIf { it > 0 }?.div(1000),
                )
                val rescued = cache[key] ?: resolveSingleTrack(
                    target = target,
                    cleanLang = cleanLang,
                    deepFallback = true,
                )?.also { cache[key] = it }
                if (rescued != null) {
                    resolvedByIndex[index] = rescued
                }
            }
        }

        val songs = mutableListOf<Song>()
        val unmatched = mutableListOf<SpotifyImportTrack>()
        for (i in tracks.indices) {
            val song = resolvedByIndex[i]
            if (song != null) songs += song else unmatched += tracks[i]
        }
        Pair(songs, unmatched)
    }
}
