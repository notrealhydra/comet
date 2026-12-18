package com.music.comet.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.music.comet.R
import com.music.comet.data.OfflinePlaylists
import com.music.comet.data.model.Song
import com.music.comet.data.model.UserPlaylist
import com.music.comet.data.spotify.LocalPlaylistStore
import com.music.comet.ui.MainViewModel

/**
 * One picker transaction over a frozen queue selection. Submission removes the
 * sheet, not this host: only an acknowledged result calls [onComplete]. The
 * base sheet's asynchronous hide callback must never turn submission into a
 * cancellation while account writes are still in flight.
 */
@Composable
fun QueuePlaylistPicker(
    songs: List<Song>,
    viewModel: MainViewModel,
    onNotice: (String) -> Unit,
    onComplete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val selected = remember { songs.toList() }
    val device = remember { selected.isNotEmpty() && selected.all(::usesDevicePlaylist) }
    val compatible = remember { if (device) selected else selected.filterNot(::usesDevicePlaylist) }
    val incompatible = selected.size - compatible.size
    var submitted by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    val cancel: () -> Unit = {
        if (!submitted && !finished) {
            finished = true
            onDismiss()
        }
    }
    val complete: (Int, Int, Int) -> Unit = { added, alreadyThere, failed ->
        if (!finished) {
            finished = true
            val base = context.getString(R.string.queue_playlist_added, added, selected.size)
            onNotice(
                if (incompatible == 0 && alreadyThere == 0 && failed == 0) base else context.getString(
                    R.string.queue_playlist_partial, base, incompatible, alreadyThere, failed,
                ),
            )
            onComplete()
        }
    }

    val signedIn by viewModel.signedIn.collectAsState()
    LaunchedEffect(Unit) {
        if (selected.isEmpty()) cancel() else if (!device && signedIn) viewModel.loadPlaylists()
    }
    // Keep the transaction composed even though the picker is no longer drawn.
    if (submitted || finished || selected.isEmpty()) return

    val localPlaylists by LocalPlaylistStore.playlists.collectAsState()
    val remotePlaylists by viewModel.playlists.collectAsState()
    val choices = if (device) {
        val playlists by OfflinePlaylists.playlists.collectAsState()
        remember(playlists, context) {
            playlists.map { playlist ->
                UserPlaylist(
                    playlistId = playlist.id,
                    title = playlist.title,
                    subtitle = context.resources.getQuantityString(
                        R.plurals.song_count_plural, playlist.songs.size, playlist.songs.size,
                    ),
                    thumbnailUrl = playlist.songs.firstNotNullOfOrNull { it.thumbnailUrl }
                        .takeUnless { playlist.isLiked },
                )
            }
        }
    } else {
        remember(localPlaylists, remotePlaylists, signedIn, context) {
            val localChoices = localPlaylists.map { playlist ->
                UserPlaylist(
                    playlistId = playlist.browseId,
                    title = playlist.title,
                    subtitle = context.resources.getQuantityString(
                        R.plurals.song_count_plural, playlist.songs.size, playlist.songs.size,
                    ),
                    thumbnailUrl = playlist.songs.firstNotNullOfOrNull { it.thumbnailUrl },
                )
            }
            if (signedIn) localChoices + remotePlaylists else localChoices
        }
    }
    val loading = if (device || !signedIn) false else viewModel.playlistsLoading.collectAsState().value

    PlaylistPickerSheet(
        playlists = choices,
        loading = loading,
        songs = selected,
        offline = device || !signedIn,
        onDismiss = cancel,
        onAdd = { picked ->
            if (!submitted && !finished) {
                submitted = true
                when {
                    compatible.isEmpty() -> complete(0, 0, 0)
                    device -> {
                        val counts = addToDevicePlaylists(picked, compatible)
                        complete(counts.first, counts.second, counts.third)
                    }
                    else -> {
                        val (localPicked, remotePicked) = picked.partition {
                            it.playlistId.startsWith("local:playlist:")
                        }
                        var localAdded = 0
                        var localAlready = 0
                        localPicked.forEach { lp ->
                            val (a, d) = LocalPlaylistStore.addSongs(lp.playlistId, compatible)
                            localAdded += a
                            localAlready += d
                            if (a > 0) viewModel.reloadLocalDetail(lp.playlistId)
                        }
                        if (remotePicked.isNotEmpty()) {
                            viewModel.addSongsToPlaylists(remotePicked, compatible) { added, alreadyThere, failed ->
                                complete(localAdded + added, localAlready + alreadyThere, failed)
                            }
                        } else {
                            complete(localAdded, localAlready, 0)
                        }
                    }
                }
            }
        },
        onCreate = { title, privacy ->
            if (!submitted && !finished) {
                submitted = true
                when {
                    compatible.isEmpty() -> complete(0, 0, 0)
                    device -> {
                        // A new playlist holds each file once; a repeated queue row is already there.
                        val created = runCatching { OfflinePlaylists.create(title, compatible) }.isSuccess
                        val distinct = compatible.distinctBy { it.localUri }.size
                        if (created) complete(distinct, compatible.size - distinct, 0)
                        else complete(0, 0, compatible.size)
                    }
                    !signedIn -> {
                        val name = title.trim().ifBlank { context.getString(R.string.new_playlist) }
                        val distinct = compatible.distinctBy { it.videoId }
                        LocalPlaylistStore.savePlaylist(name, distinct)
                        complete(distinct.size, compatible.size - distinct.size, 0)
                    }
                    else -> viewModel.createPlaylist(title, privacy, compatible, complete)
                }
            }
        },
    )
}

/** Match MainActivity's existing single-song dispatcher, not generic locality. */
private fun usesDevicePlaylist(song: Song): Boolean = song.localUri != null &&
    (song.videoId.startsWith("content://") || song.videoId.startsWith("file://"))

/**
 * Adds [songs] to the device playlists picked, counting songs rather than
 * playlists: one every picked playlist already held is already there, and a
 * repeated queue row counts once.
 */
private fun addToDevicePlaylists(
    picked: List<UserPlaylist>,
    songs: List<Song>,
): Triple<Int, Int, Int> {
    val ids = picked.map { it.playlistId }.distinct()
    if (ids.isEmpty()) return Triple(0, 0, songs.size)
    val held = OfflinePlaylists.playlists.value.filter { it.id in ids }
        .map { playlist -> playlist.songs.mapNotNullTo(HashSet()) { it.localUri } }
    val distinct = songs.distinctBy { it.localUri }
    val alreadyThere = distinct.count { song -> held.isNotEmpty() && held.all { song.localUri in it } }
    if (runCatching { OfflinePlaylists.add(ids, songs) }.isFailure) return Triple(0, 0, songs.size)
    return Triple(distinct.size - alreadyThere, alreadyThere + songs.size - distinct.size, 0)
}
