package com.music.comet.collab

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import com.music.comet.R
import com.music.comet.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Firebase Firestore repository for collaborative playlists.
 *
 * Uses a subcollection for tracks (`/collab_playlists/{id}/items/{itemId}`) with fractional
 * [CollabOrder.sortKey] values so concurrent edits (including offline edits syncing later)
 * never lose songs.
 */
class CollabPlaylistRepository(private val db: FirebaseFirestore) {

    companion object {
        const val COL_PLAYLISTS = "collab_playlists"
        const val COL_ITEMS = "items"
        const val COL_INVITES = "collab_playlist_invites"

        fun create(context: Context): CollabPlaylistRepository {
            val dbId = context.getString(R.string.firestore_database_id).trim()
            val firestore = if (dbId.isEmpty() || dbId == "(default)") {
                FirebaseFirestore.getInstance()
            } else {
                FirebaseFirestore.getInstance(dbId)
            }
            return CollabPlaylistRepository(firestore)
        }
    }

    private fun currentUser(): FirebaseUser =
        Firebase.auth.currentUser?.takeIf { it.uid.isNotBlank() }
            ?: throw IllegalStateException("Sign in required")

    private fun displayNameOf(user: FirebaseUser): String =
        (user.displayName?.trim().takeIf { !it.isNullOrEmpty() }
            ?: user.email?.substringBefore("@")?.trim().takeIf { !it.isNullOrEmpty() }
            ?: "Listener")
            .take(80)

    fun observeMyPlaylists(uid: String): Flow<List<CollabPlaylist>> {
        require(uid.isNotBlank()) { "uid must not be blank" }
        return db.collection(COL_PLAYLISTS)
            .whereArrayContains("memberIds", uid)
            .snapshots()
            .map { snapshot ->
                snapshot.documents
                    .mapNotNull { it.toCollabPlaylistOrNull() }
                    .sortedByDescending { it.updatedAtMs }
            }
    }

    fun observePlaylistItems(playlistId: String): Flow<List<CollabPlaylistItem>> {
        require(playlistId.isNotBlank()) { "playlistId must not be blank" }
        return db.collection(COL_PLAYLISTS)
            .document(playlistId)
            .collection(COL_ITEMS)
            .snapshots()
            .map { snapshot ->
                CollabOrder.sortItems(
                    snapshot.documents.mapNotNull { it.toCollabItemOrNull() },
                )
            }
    }

    suspend fun createPlaylist(title: String): Result<CollabPlaylist> = guard {
        val user = currentUser()
        val uid = user.uid
        val ownerName = displayNameOf(user)
        val cleanTitle = title.trim().ifEmpty { "Shared Playlist" }.take(120)
        val playlistId = "cp_" + UUID.randomUUID().toString().replace("-", "").take(20)
        val inviteCode = CollabInviteCodes.generate()

        val playlistRef = db.collection(COL_PLAYLISTS).document(playlistId)
        val inviteRef = db.collection(COL_INVITES).document(inviteCode)

        val batch = db.batch()
        batch.set(
            playlistRef,
            mapOf(
                "id" to playlistId,
                "title" to cleanTitle,
                "ownerId" to uid,
                "ownerName" to ownerName,
                "memberIds" to listOf(uid),
                "memberNames" to mapOf(uid to ownerName),
                "inviteCode" to inviteCode,
                "inviteEnabled" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        )
        batch.set(
            inviteRef,
            mapOf(
                "code" to inviteCode,
                "playlistId" to playlistId,
                "playlistTitle" to cleanTitle,
                "ownerId" to uid,
                "active" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        )
        batch.commit().await()

        val now = System.currentTimeMillis()
        CollabPlaylist(
            id = playlistId,
            title = cleanTitle,
            ownerId = uid,
            ownerName = ownerName,
            memberIds = listOf(uid),
            memberNames = mapOf(uid to ownerName),
            inviteCode = inviteCode,
            inviteEnabled = true,
            createdAtMs = now,
            updatedAtMs = now,
        )
    }

    suspend fun joinByInviteCode(rawInput: String): Result<String> = guard {
        val user = currentUser()
        val uid = user.uid
        val memberName = displayNameOf(user)
        val code = CollabInviteLink.parseCode(rawInput)
            ?: throw IllegalArgumentException("Invalid invite code")

        val inviteSnap = db.collection(COL_INVITES).document(code).get().await()
        if (!inviteSnap.exists() || inviteSnap.getBoolean("active") != true) {
            throw IllegalStateException("Invite code is invalid or revoked")
        }
        val playlistId = inviteSnap.getString("playlistId")?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Invite is missing playlist reference")

        // Do not read the playlist doc first: non-members cannot read it under firestore.rules.
        // The security rule validates inviteEnabled, matching inviteCode == lastJoinCode, and the
        // active invite document atomically on the server during the update.
        val playlistRef = db.collection(COL_PLAYLISTS).document(playlistId)
        playlistRef.update(
            mapOf(
                "memberIds" to FieldValue.arrayUnion(uid),
                "memberNames.$uid" to memberName,
                "lastJoinCode" to code,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        playlistId
    }

    suspend fun revokeInvite(playlist: CollabPlaylist): Result<Unit> = guard {
        val user = currentUser()
        require(playlist.isOwner(user.uid)) { "Only the owner can revoke invites" }
        val cleanCode = playlist.inviteCode?.takeIf { it.isNotBlank() }
        val oldInviteExists = if (cleanCode != null) {
            runCatching { db.collection(COL_INVITES).document(cleanCode).get().await().exists() }
                .getOrDefault(false)
        } else {
            false
        }
        val batch = db.batch()
        batch.update(
            db.collection(COL_PLAYLISTS).document(playlist.id),
            mapOf(
                "inviteEnabled" to false,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        )
        if (cleanCode != null && oldInviteExists) {
            batch.update(
                db.collection(COL_INVITES).document(cleanCode),
                mapOf(
                    "active" to false,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
        }
        batch.commit().await()
    }

    suspend fun regenerateInvite(playlist: CollabPlaylist): Result<String> = guard {
        val user = currentUser()
        require(playlist.isOwner(user.uid)) { "Only the owner can manage invites" }
        val newCode = CollabInviteCodes.generate()
        val oldCode = playlist.inviteCode?.takeIf { it.isNotBlank() }
        val oldInviteExists = if (oldCode != null) {
            runCatching { db.collection(COL_INVITES).document(oldCode).get().await().exists() }
                .getOrDefault(false)
        } else {
            false
        }
        val batch = db.batch()
        if (oldCode != null && oldInviteExists) {
            batch.update(
                db.collection(COL_INVITES).document(oldCode),
                mapOf(
                    "active" to false,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
        }
        batch.set(
            db.collection(COL_INVITES).document(newCode),
            mapOf(
                "code" to newCode,
                "playlistId" to playlist.id,
                "playlistTitle" to playlist.title,
                "ownerId" to user.uid,
                "active" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        )
        batch.update(
            db.collection(COL_PLAYLISTS).document(playlist.id),
            mapOf(
                "inviteCode" to newCode,
                "inviteEnabled" to true,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        )
        batch.commit().await()
        newCode
    }

    suspend fun removeMember(playlist: CollabPlaylist, memberUid: String): Result<Unit> = guard {
        val user = currentUser()
        require(playlist.isOwner(user.uid)) { "Only the owner can remove members" }
        require(memberUid != playlist.ownerId) { "Owner cannot remove themselves" }
        val updatedMembers = playlist.memberIds.filterNot { it == memberUid }
        val updatedNames = playlist.memberNames.filterKeys { it != memberUid }
        db.collection(COL_PLAYLISTS).document(playlist.id).update(
            mapOf(
                "memberIds" to updatedMembers,
                "memberNames" to updatedNames,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
    }

    suspend fun leavePlaylist(playlist: CollabPlaylist): Result<Unit> = guard {
        val user = currentUser()
        require(!playlist.isOwner(user.uid)) { "Owner must delete playlist instead of leaving" }
        val updatedMembers = playlist.memberIds.filterNot { it == user.uid }
        val updatedNames = playlist.memberNames.filterKeys { it != user.uid }
        db.collection(COL_PLAYLISTS).document(playlist.id).update(
            mapOf(
                "memberIds" to updatedMembers,
                "memberNames" to updatedNames,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
    }

    suspend fun deletePlaylist(playlist: CollabPlaylist): Result<Unit> = guard {
        val user = currentUser()
        require(playlist.isOwner(user.uid)) { "Only the owner can delete this playlist" }
        val playlistRef = db.collection(COL_PLAYLISTS).document(playlist.id)
        val items = runCatching { playlistRef.collection(COL_ITEMS).get().await().documents }
            .getOrDefault(emptyList())
        // Delete items in chunks under Firestore's 500-op batch ceiling.
        items.chunked(400).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { batch.delete(it.reference) }
            batch.commit().await()
        }
        val inviteCode = playlist.inviteCode?.takeIf { it.isNotBlank() }
        val inviteExists = if (inviteCode != null) {
            runCatching { db.collection(COL_INVITES).document(inviteCode).get().await().exists() }
                .getOrDefault(false)
        } else {
            false
        }
        val finalBatch = db.batch()
        if (inviteCode != null && inviteExists) {
            finalBatch.delete(db.collection(COL_INVITES).document(inviteCode))
        }
        finalBatch.delete(playlistRef)
        finalBatch.commit().await()
    }

    suspend fun addSong(
        playlistId: String,
        song: Song,
        lastSortKey: String?,
    ): Result<CollabPlaylistItem> = guard {
        val user = currentUser()
        val uid = user.uid
        val name = displayNameOf(user)
        val itemId = "it_" + UUID.randomUUID().toString().replace("-", "").take(20)
        val sortKey = CollabOrder.keyAfter(lastSortKey)
        val safeTitle = song.title.trim().ifEmpty { "Unknown track" }.take(200)
        val safeArtist = song.artist.trim().take(200)
        val safeVideoId = song.videoId.trim().ifEmpty { itemId }.take(128)
        val payload = buildItemPayload(
            videoId = safeVideoId,
            title = safeTitle,
            artist = safeArtist,
            thumbnailUrl = song.thumbnailUrl,
            durationText = song.durationText,
            isVideo = song.isVideo,
            addedByUid = uid,
            addedByName = name,
            sortKey = sortKey,
        )
        // Individual document write so concurrent or offline additions never clobber one another.
        db.collection(COL_PLAYLISTS)
            .document(playlistId)
            .collection(COL_ITEMS)
            .document(itemId)
            .set(payload, SetOptions.merge())
            .await()

        val now = System.currentTimeMillis()
        CollabPlaylistItem(
            itemId = itemId,
            videoId = safeVideoId,
            title = safeTitle,
            artist = safeArtist,
            thumbnailUrl = sanitizeHttpUrl(song.thumbnailUrl),
            durationText = song.durationText?.take(30),
            isVideo = song.isVideo,
            addedByUid = uid,
            addedByName = name,
            sortKey = sortKey,
            addedAtMs = now,
            updatedAtMs = now,
        )
    }

    /**
     * Appends [songs] to a collaborative playlist (skipping videoIds already present).
     * Returns `(addedCount, alreadyThereCount)` to match `LocalPlaylistStore.addSongs`.
     */
    suspend fun addSongs(
        playlistId: String,
        songs: List<Song>,
    ): Result<Pair<Int, Int>> = guard {
        if (songs.isEmpty()) return@guard 0 to 0
        val user = currentUser()
        val uid = user.uid
        val name = displayNameOf(user)
        val itemsRef = db.collection(COL_PLAYLISTS).document(playlistId).collection(COL_ITEMS)
        val existingSnap = runCatching { itemsRef.get().await().documents }.getOrDefault(emptyList())
        val existingItems = CollabOrder.sortItems(existingSnap.mapNotNull { it.toCollabItemOrNull() })
        val existingVideoIds = existingItems.mapTo(HashSet()) { it.videoId }
        var lastSortKey = existingItems.lastOrNull()?.sortKey

        var added = 0
        var alreadyThere = 0
        val toWrite = mutableListOf<Pair<String, Map<String, Any>>>()
        songs.distinctBy { it.videoId }.forEach { song ->
            val safeVideoId = song.videoId.trim().take(128)
            if (safeVideoId.isEmpty()) return@forEach
            if (safeVideoId in existingVideoIds) {
                alreadyThere++
            } else {
                existingVideoIds.add(safeVideoId)
                val itemId = "it_" + UUID.randomUUID().toString().replace("-", "").take(20)
                val sortKey = CollabOrder.keyAfter(lastSortKey)
                lastSortKey = sortKey
                toWrite += itemId to buildItemPayload(
                    videoId = safeVideoId,
                    title = song.title.trim().ifEmpty { "Unknown track" }.take(200),
                    artist = song.artist.trim().take(200),
                    thumbnailUrl = song.thumbnailUrl,
                    durationText = song.durationText,
                    isVideo = song.isVideo,
                    addedByUid = uid,
                    addedByName = name,
                    sortKey = sortKey,
                )
                added++
            }
        }
        toWrite.chunked(400).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { (itemId, payload) ->
                batch.set(itemsRef.document(itemId), payload, SetOptions.merge())
            }
            batch.commit().await()
        }
        added to alreadyThere
    }

    private fun sanitizeHttpUrl(raw: String?): String? =
        raw?.trim()
            ?.takeIf { (it.startsWith("http://") || it.startsWith("https://")) && it.length <= 500 }

    private fun buildItemPayload(
        videoId: String,
        title: String,
        artist: String,
        thumbnailUrl: String?,
        durationText: String?,
        isVideo: Boolean,
        addedByUid: String,
        addedByName: String,
        sortKey: String,
    ): Map<String, Any> = buildMap {
        put("videoId", videoId)
        put("title", title)
        put("artist", artist)
        sanitizeHttpUrl(thumbnailUrl)?.let { put("thumbnailUrl", it) }
        durationText?.trim()?.takeIf { it.isNotEmpty() }?.let { put("durationText", it.take(30)) }
        put("isVideo", isVideo)
        put("addedByUid", addedByUid.take(128))
        put("addedByName", addedByName.trim().ifEmpty { "Listener" }.take(80))
        put("sortKey", sortKey.take(CollabOrder.MAX_KEY_LENGTH))
        put("addedAt", FieldValue.serverTimestamp())
        put("updatedAt", FieldValue.serverTimestamp())
    }

    suspend fun removeSong(playlistId: String, itemId: String): Result<Unit> = guard {
        currentUser()
        db.collection(COL_PLAYLISTS)
            .document(playlistId)
            .collection(COL_ITEMS)
            .document(itemId)
            .delete()
            .await()
    }

    suspend fun reorderSong(
        playlistId: String,
        items: List<CollabPlaylistItem>,
        fromIndex: Int,
        toIndex: Int,
    ): Result<Unit> = guard {
        currentUser()
        val moved = items.getOrNull(fromIndex) ?: return@guard
        val newSortKey = CollabOrder.sortKeyForMove(items, fromIndex, toIndex) ?: return@guard
        db.collection(COL_PLAYLISTS)
            .document(playlistId)
            .collection(COL_ITEMS)
            .document(moved.itemId)
            .update(
                mapOf(
                    "sortKey" to newSortKey,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
            .await()
    }

    private suspend inline fun <T> guard(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: FirebaseFirestoreException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun DocumentSnapshot.toCollabPlaylistOrNull(): CollabPlaylist? {
        if (!exists()) return null
        val ownerId = getString("ownerId").orEmpty()
        if (ownerId.isBlank()) return null
        @Suppress("UNCHECKED_CAST")
        val memberIds = (get("memberIds") as? List<String>).orEmpty()
        @Suppress("UNCHECKED_CAST")
        val memberNames = (get("memberNames") as? Map<String, String>).orEmpty()
        return CollabPlaylist(
            id = getString("id") ?: id,
            title = getString("title").orEmpty(),
            ownerId = ownerId,
            ownerName = getString("ownerName").orEmpty(),
            memberIds = memberIds,
            memberNames = memberNames,
            inviteCode = getString("inviteCode"),
            inviteEnabled = getBoolean("inviteEnabled") ?: false,
            createdAtMs = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?.toDate()?.time ?: 0L,
            updatedAtMs = getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?.toDate()?.time ?: 0L,
        )
    }

    private fun DocumentSnapshot.toCollabItemOrNull(): CollabPlaylistItem? {
        if (!exists()) return null
        val videoId = getString("videoId").orEmpty()
        if (videoId.isBlank()) return null
        return CollabPlaylistItem(
            itemId = id,
            videoId = videoId,
            title = getString("title").orEmpty(),
            artist = getString("artist").orEmpty(),
            thumbnailUrl = getString("thumbnailUrl"),
            durationText = getString("durationText"),
            isVideo = getBoolean("isVideo") ?: false,
            addedByUid = getString("addedByUid").orEmpty(),
            addedByName = getString("addedByName").orEmpty(),
            sortKey = getString("sortKey") ?: "i",
            addedAtMs = getTimestamp("addedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?.toDate()?.time ?: 0L,
            updatedAtMs = getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?.toDate()?.time ?: 0L,
        )
    }
}
