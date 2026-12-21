package com.music.comet.collab

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.music.comet.R
import com.music.comet.data.model.Song
import com.music.comet.data.model.UserPlaylist
import com.music.comet.ui.components.PAGE_GUTTER
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

const val COLLAB_PLAYLIST_PREFIX = "collab:playlist:"

@Composable
fun rememberCollabPlaylists(repo: CollabPlaylistRepository): List<CollabPlaylist> {
    var firebaseUid by remember {
        mutableStateOf(FirebaseAuth.getInstance().currentUser?.uid.orEmpty())
    }
    DisposableEffect(Unit) {
        val auth = FirebaseAuth.getInstance()
        val listener = FirebaseAuth.AuthStateListener { a ->
            firebaseUid = a.currentUser?.uid.orEmpty()
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }
    var collabPlaylists by remember { mutableStateOf<List<CollabPlaylist>>(emptyList()) }
    LaunchedEffect(firebaseUid, repo) {
        if (firebaseUid.isBlank()) {
            collabPlaylists = emptyList()
            return@LaunchedEffect
        }
        repo.observeMyPlaylists(firebaseUid)
            .catch { collabPlaylists = emptyList() }
            .collect { collabPlaylists = it }
    }
    return collabPlaylists
}

@Composable
fun CollabPlaylistsSection(
    playlists: List<CollabPlaylist>,
    onManageClick: () -> Unit,
    onPlaylistClick: (CollabPlaylist) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER)
            .padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .clickable(onClick = onManageClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Groups,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.collab_playlists_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (playlists.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.collab_playlist_count, playlists.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = stringResource(R.string.collab_manage_action),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        playlists.forEach { cp ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onPlaylistClick(cp) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Groups,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = cp.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = stringResource(R.string.collab_shared_subtitle, cp.memberIds.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

fun collabPickerChoices(context: Context, playlists: List<CollabPlaylist>): List<UserPlaylist> =
    playlists.map { cp ->
        UserPlaylist(
            playlistId = COLLAB_PLAYLIST_PREFIX + cp.id,
            title = cp.title,
            subtitle = context.getString(R.string.collab_shared_subtitle, cp.memberIds.size),
            thumbnailUrl = null,
        )
    }

fun finishPlaylistPickerAdd(
    context: Context,
    scope: CoroutineScope,
    collabRepo: CollabPlaylistRepository,
    collabPicked: List<UserPlaylist>,
    songs: List<Song>,
    baseAdded: Int,
    baseAlready: Int,
    baseFailed: Int,
    pluralNotice: Boolean,
    showNotice: (String) -> Unit,
) {
    fun formatNotice(totalAdded: Int, totalAlready: Int, totalFailed: Int): String = when {
        pluralNotice && totalAdded > 1 -> context.resources.getQuantityString(
            R.plurals.added_to_playlists_notice,
            totalAdded,
            totalAdded,
        )
        totalAdded >= 1 -> context.getString(R.string.song_added_to_playlist)
        totalAlready > 0 && totalFailed == 0 -> context.getString(R.string.song_already_in_playlist)
        else -> context.getString(R.string.failed)
    }

    if (collabPicked.isEmpty()) {
        showNotice(formatNotice(baseAdded, baseAlready, baseFailed))
        return
    }
    scope.launch {
        var cAdded = 0
        var cAlready = 0
        var cFailed = 0
        collabPicked.forEach { cp ->
            val id = cp.playlistId.removePrefix(COLLAB_PLAYLIST_PREFIX)
            collabRepo.addSongs(id, songs)
                .onSuccess { (a, d) ->
                    cAdded += a
                    cAlready += d
                }
                .onFailure { cFailed++ }
        }
        showNotice(formatNotice(baseAdded + cAdded, baseAlready + cAlready, baseFailed + cFailed))
    }
}
