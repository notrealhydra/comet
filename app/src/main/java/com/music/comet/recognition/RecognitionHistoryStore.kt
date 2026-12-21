package com.music.comet.recognition

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local-only history of recognised songs, kept on-device in SharedPreferences JSON.
 * Audio clips are never stored here.
 */
class RecognitionHistoryStore(
    private val prefs: SharedPreferences? = null,
    private val maxEntries: Int = MAX_HISTORY_ENTRIES,
) : RecognitionHistorySink {

    private val _history = MutableStateFlow<List<RecognizedTrack>>(emptyList())
    val history: StateFlow<List<RecognizedTrack>> = _history.asStateFlow()

    init {
        load()
    }

    override fun add(track: RecognizedTrack) {
        val updated = addToList(_history.value, track, maxEntries)
        _history.value = updated
        persist(updated)
    }

    fun remove(id: String) {
        val updated = _history.value.filterNot { it.id == id }
        _history.value = updated
        persist(updated)
    }

    fun clear() {
        _history.value = emptyList()
        persist(emptyList())
    }

    private fun load() {
        val raw = prefs?.getString(KEY_HISTORY, null) ?: return
        _history.value = decodeJson(raw, maxEntries)
    }

    private fun persist(list: List<RecognizedTrack>) {
        val p = prefs ?: return
        p.edit().putString(KEY_HISTORY, encodeJson(list)).apply()
    }

    companion object {
        private const val PREF_NAME = "comet_recognition_history"
        private const val KEY_HISTORY = "history_json"
        const val MAX_HISTORY_ENTRIES = 100

        @Volatile
        private var instance: RecognitionHistoryStore? = null

        fun get(context: Context): RecognitionHistoryStore {
            return instance ?: synchronized(this) {
                instance ?: RecognitionHistoryStore(
                    context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE),
                ).also { instance = it }
            }
        }

        /** Moves duplicate tracks to the top and trims to [maxEntries]. */
        fun addToList(
            current: List<RecognizedTrack>,
            track: RecognizedTrack,
            maxEntries: Int = MAX_HISTORY_ENTRIES,
        ): List<RecognizedTrack> {
            val key = dedupKey(track)
            return (listOf(track) + current.filterNot { dedupKey(it) == key }).take(maxEntries)
        }

        private fun dedupKey(track: RecognizedTrack): String =
            track.isrc?.takeIf { it.isNotBlank() }?.lowercase()
                ?: "${track.title.trim().lowercase()}|${track.artist.trim().lowercase()}"

        fun encodeJson(list: List<RecognizedTrack>): String {
            val array = JSONArray()
            for (item in list) {
                array.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("artist", item.artist)
                        put("album", item.album ?: JSONObject.NULL)
                        put("artworkUrl", item.artworkUrl ?: JSONObject.NULL)
                        put("releaseDate", item.releaseDate ?: JSONObject.NULL)
                        put("isrc", item.isrc ?: JSONObject.NULL)
                        put("provider", item.provider)
                        put("recognizedAtMs", item.recognizedAtMs)
                    },
                )
            }
            return array.toString()
        }

        fun decodeJson(raw: String, maxEntries: Int = MAX_HISTORY_ENTRIES): List<RecognizedTrack> =
            runCatching {
                val array = JSONArray(raw)
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val title = obj.optString("title").trim()
                        val artist = obj.optString("artist").trim()
                        if (title.isEmpty() || artist.isEmpty()) continue
                        add(
                            RecognizedTrack(
                                id = obj.optString("id").ifBlank { "${title.lowercase()}|${artist.lowercase()}" },
                                title = title,
                                artist = artist,
                                album = obj.optString("album").takeIf { it.isNotBlank() && it != "null" },
                                artworkUrl = obj.optString("artworkUrl").takeIf { it.isNotBlank() && it != "null" },
                                releaseDate = obj.optString("releaseDate").takeIf { it.isNotBlank() && it != "null" },
                                isrc = obj.optString("isrc").takeIf { it.isNotBlank() && it != "null" },
                                provider = obj.optString("provider").ifBlank { "AudD" },
                                recognizedAtMs = obj.optLong("recognizedAtMs", 0L),
                            ),
                        )
                    }
                }.take(maxEntries)
            }.getOrDefault(emptyList())
    }
}
