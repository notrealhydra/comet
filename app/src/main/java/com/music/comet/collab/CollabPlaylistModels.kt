package com.music.comet.collab

import com.music.comet.data.model.Song
import java.security.SecureRandom

data class CollabPlaylist(
    val id: String,
    val title: String,
    val ownerId: String,
    val ownerName: String,
    val memberIds: List<String>,
    val memberNames: Map<String, String>,
    val inviteCode: String?,
    val inviteEnabled: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long,
) {
    fun isOwner(uid: String?): Boolean = !uid.isNullOrBlank() && uid == ownerId
    fun isMember(uid: String?): Boolean = !uid.isNullOrBlank() && uid in memberIds
    fun memberDisplayName(uid: String): String =
        memberNames[uid]?.takeIf { it.isNotBlank() }
            ?: if (uid == ownerId) ownerName else uid.take(8)
}

data class CollabPlaylistItem(
    val itemId: String,
    val videoId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
    val durationText: String?,
    val isVideo: Boolean,
    val addedByUid: String,
    val addedByName: String,
    val sortKey: String,
    val addedAtMs: Long,
    val updatedAtMs: Long,
) {
    fun toSong(): Song = Song(
        videoId = videoId,
        title = title,
        artist = artist,
        thumbnailUrl = thumbnailUrl,
        durationText = durationText,
        isVideo = isVideo,
        setVideoId = itemId,
    )
}

/**
 * Deterministic ordering and conflict-free fractional key generator for collaborative playlists.
 *
 * Storing tracks as individual documents ordered by [sortKey] allows two users to add, remove,
 * or reorder different songs concurrently (or while offline) without overwriting one another.
 */
object CollabOrder {
    private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz"
    private const val BASE = ALPHABET.length
    private const val MID_CHAR_INDEX = BASE / 2 // 'i'
    const val MAX_KEY_LENGTH = 64

    /** Deterministic sort matching concurrent edits identically across clients. */
    fun sortItems(items: List<CollabPlaylistItem>): List<CollabPlaylistItem> =
        items.sortedWith(
            compareBy<CollabPlaylistItem>({ it.sortKey }, { it.addedAtMs }, { it.itemId }),
        )

    /** Returns a key strictly between [before] and [after] (either may be null). */
    fun keyBetween(before: String?, after: String?): String {
        val lo = before?.lowercase()?.filter { it in ALPHABET }.orEmpty()
        val hi = after?.lowercase()?.filter { it in ALPHABET }.orEmpty()

        if (lo.isEmpty() && hi.isEmpty()) return ALPHABET[MID_CHAR_INDEX].toString()

        if (hi.isNotEmpty() && lo >= hi) {
            // Tie recovery when two concurrent offline edits picked the same key.
            return (lo + ALPHABET[MID_CHAR_INDEX]).take(MAX_KEY_LENGTH)
        }

        val sb = StringBuilder()
        var i = 0
        while (sb.length < MAX_KEY_LENGTH) {
            val dLo = if (i < lo.length) ALPHABET.indexOf(lo[i]) else 0
            val dHi = if (hi.isNotEmpty() && i < hi.length) ALPHABET.indexOf(hi[i]) else BASE
            if (dLo == dHi) {
                sb.append(ALPHABET[dLo])
                i++
                continue
            }
            if (dHi - dLo > 1) {
                val mid = dLo + (dHi - dLo) / 2
                sb.append(ALPHABET[mid])
                return sb.toString()
            }
            // Digits are adjacent (e.g. 'a' and 'b'); carry digit from lo and go deeper.
            sb.append(ALPHABET[dLo])
            i++
        }
        return sb.toString()
    }

    /** Generates a key strictly after [lastKey] for appending a song. */
    fun keyAfter(lastKey: String?): String = keyBetween(before = lastKey, after = null)

    /** Computes the updated sortKey when moving item at [fromIndex] to [toIndex]. */
    fun sortKeyForMove(items: List<CollabPlaylistItem>, fromIndex: Int, toIndex: Int): String? {
        if (fromIndex !in items.indices || toIndex !in items.indices || fromIndex == toIndex) return null
        val without = items.toMutableList().apply { removeAt(fromIndex) }
        val before = without.getOrNull(toIndex - 1)?.sortKey
        val after = without.getOrNull(toIndex)?.sortKey
        return keyBetween(before, after)
    }
}

object CollabInviteCodes {
    const val LENGTH = 8
    // Omits visually ambiguous characters (0, O, 1, I).
    private const val CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val VALID_CODE = Regex("^[A-Z0-9]{6,16}$")
    private val random = SecureRandom()

    fun generate(length: Int = LENGTH): String =
        buildString(length) {
            repeat(length) { append(CHARS[random.nextInt(CHARS.length)]) }
        }

    fun normalize(raw: String?): String? {
        val cleaned = raw?.trim()?.uppercase()?.filter { it.isLetterOrDigit() }.orEmpty()
        return cleaned.takeIf { VALID_CODE.matches(it) }
    }
}
