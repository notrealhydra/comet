package com.music.comet.collab

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import com.music.comet.R
import com.music.comet.data.YtMusicRepository
import com.music.comet.data.model.SearchFilter
import com.music.comet.data.model.SearchResult
import com.music.comet.data.model.Song
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollabPlaylistsSheet(
    onDismiss: () -> Unit,
    onPlaySongs: (List<Song>, Int, String) -> Unit,
    currentSong: Song? = null,
    songToAdd: Song? = null,
    initialPlaylistId: String? = null,
    initialInviteCode: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember(context) { CollabPlaylistRepository.create(context.applicationContext) }
    val uid = Firebase.auth.currentUser?.uid.orEmpty()

    var playlists by remember { mutableStateOf<List<CollabPlaylist>>(emptyList()) }
    var selectedPlaylistId by remember(initialPlaylistId) { mutableStateOf(initialPlaylistId) }
    // Keeps a newly created playlist open immediately before the first Firestore snapshot lands.
    var fallbackPlaylist by remember { mutableStateOf<CollabPlaylist?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showJoinDialog by remember { mutableStateOf(!initialInviteCode.isNullOrBlank()) }
    var joinInput by remember { mutableStateOf(initialInviteCode.orEmpty()) }
    var newTitle by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    val selectedPlaylist = playlists.firstOrNull { it.id == selectedPlaylistId }
        ?: fallbackPlaylist?.takeIf { it.id == selectedPlaylistId }

    LaunchedEffect(uid) {
        if (uid.isBlank()) {
            errorMessage = context.getString(R.string.collab_error_access_required)
            return@LaunchedEffect
        }
        repo.observeMyPlaylists(uid)
            .catch { err ->
                errorMessage = friendlyCollabError(context, err)
            }
            .collect { list ->
                playlists = list
                if (fallbackPlaylist != null && list.any { it.id == fallbackPlaylist?.id }) {
                    fallbackPlaylist = null
                }
                if (selectedPlaylistId != null &&
                    fallbackPlaylist?.id != selectedPlaylistId &&
                    list.none { it.id == selectedPlaylistId }
                ) {
                    selectedPlaylistId = null
                }
            }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectedPlaylist != null) {
                    IconButton(onClick = {
                        selectedPlaylistId = null
                        fallbackPlaylist = null
                        errorMessage = null
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
                Text(
                    text = selectedPlaylist?.title ?: stringResource(R.string.collab_playlists_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (selectedPlaylist == null) {
                    Text(
                        text = stringResource(R.string.collab_playlists_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.collab_offline_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { showCreateDialog = true },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.collab_create_action),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { showJoinDialog = true },
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.collab_join_action),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

                    if (playlists.isEmpty()) {
                        Text(
                            text = stringResource(R.string.collab_empty_playlists),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    } else {
                        playlists.forEach { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .clickable {
                                        if (songToAdd != null) {
                                            isBusy = true
                                            scope.launch {
                                                repo.addSongs(pl.id, listOf(songToAdd))
                                                    .onSuccess { (added, _) ->
                                                        errorMessage = null
                                                        Toast.makeText(
                                                            context,
                                                            if (added > 0) {
                                                                context.getString(R.string.collab_song_added, pl.title)
                                                            } else {
                                                                context.getString(R.string.song_already_in_playlist)
                                                            },
                                                            Toast.LENGTH_SHORT,
                                                        ).show()
                                                        selectedPlaylistId = pl.id
                                                    }
                                                    .onFailure { errorMessage = friendlyCollabError(context, it) }
                                                isBusy = false
                                            }
                                        } else {
                                            errorMessage = null
                                            selectedPlaylistId = pl.id
                                        }
                                    }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.Group,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(R.string.collab_members_title, pl.memberIds.size),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (pl.isOwner(uid)) {
                                    Text(
                                        text = stringResource(R.string.collab_owner_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    CollabPlaylistDetailSection(
                        playlist = selectedPlaylist,
                        currentUid = uid,
                        repo = repo,
                        currentSong = currentSong,
                        onPlaySongs = { songs, idx ->
                            onPlaySongs(songs, idx, selectedPlaylist.title)
                            onDismiss()
                        },
                        onError = { errorMessage = friendlyCollabError(context, it) },
                        onClearError = { errorMessage = null },
                        onRequestDelete = { confirmDelete = true },
                        onLeft = {
                            selectedPlaylistId = null
                            fallbackPlaylist = null
                        },
                    )
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text(stringResource(R.string.collab_create_button)) },
            text = {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { if (it.length <= 120) newTitle = it },
                    label = { Text(stringResource(R.string.collab_playlist_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val title = newTitle.trim()
                        if (title.isNotEmpty()) {
                            showCreateDialog = false
                            newTitle = ""
                            isBusy = true
                            scope.launch {
                                repo.createPlaylist(title)
                                    .onSuccess { created ->
                                        errorMessage = null
                                        fallbackPlaylist = created
                                        selectedPlaylistId = created.id
                                    }
                                    .onFailure { errorMessage = friendlyCollabError(context, it) }
                                isBusy = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.collab_create_action)) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showJoinDialog) {
        AlertDialog(
            onDismissRequest = { showJoinDialog = false },
            title = { Text(stringResource(R.string.collab_join_button)) },
            text = {
                OutlinedTextField(
                    value = joinInput,
                    onValueChange = { joinInput = it },
                    label = { Text(stringResource(R.string.collab_invite_code_label)) },
                    placeholder = { Text(stringResource(R.string.collab_invite_code_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val input = joinInput.trim()
                        showJoinDialog = false
                        isBusy = true
                        scope.launch {
                            repo.joinByInviteCode(input)
                                .onSuccess { joinedId ->
                                    errorMessage = null
                                    joinInput = ""
                                    selectedPlaylistId = joinedId
                                }
                                .onFailure { errorMessage = friendlyCollabError(context, it) }
                            isBusy = false
                        }
                    },
                ) { Text(stringResource(R.string.collab_join_action)) }
            },
            dismissButton = {
                TextButton(onClick = { showJoinDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (confirmDelete && selectedPlaylist != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.collab_delete_playlist)) },
            text = { Text(stringResource(R.string.collab_delete_confirm)) },
            confirmButton = {
                Button(
                    onClick = {
                        val target = selectedPlaylist
                        confirmDelete = false
                        isBusy = true
                        scope.launch {
                            repo.deletePlaylist(target)
                                .onSuccess {
                                    errorMessage = null
                                    selectedPlaylistId = null
                                    fallbackPlaylist = null
                                }
                                .onFailure { errorMessage = friendlyCollabError(context, it) }
                            isBusy = false
                        }
                    },
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun CollabPlaylistDetailSection(
    playlist: CollabPlaylist,
    currentUid: String,
    repo: CollabPlaylistRepository,
    currentSong: Song?,
    onPlaySongs: (List<Song>, Int) -> Unit,
    onError: (Throwable) -> Unit,
    onClearError: () -> Unit,
    onRequestDelete: () -> Unit,
    onLeft: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isOwner = playlist.isOwner(currentUid)
    val itemsFlow = remember(playlist.id) {
        repo.observePlaylistItems(playlist.id)
            .catch { onError(it) }
    }
    val items by itemsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    var searchQuery by remember(playlist.id) { mutableStateOf("") }
    var searching by remember(playlist.id) { mutableStateOf(false) }
    var searchResults by remember(playlist.id) { mutableStateOf<List<Song>>(emptyList()) }
    var searchRan by remember(playlist.id) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Invite controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.collab_invite_code_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (playlist.inviteEnabled && !playlist.inviteCode.isNullOrBlank()) {
                        playlist.inviteCode
                    } else {
                        stringResource(R.string.collab_invite_revoked)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (playlist.inviteEnabled && !playlist.inviteCode.isNullOrBlank()) {
                val code = playlist.inviteCode
                IconButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Invite Code", code))
                    Toast.makeText(context, context.getString(R.string.collab_copied), Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.collab_invite_copy))
                }
                IconButton(onClick = {
                    val link = CollabInviteLink.buildLink(code)
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(
                            Intent.EXTRA_TEXT,
                            context.getString(R.string.collab_invite_share_text, playlist.title, code, link),
                        )
                    }
                    context.startActivity(Intent.createChooser(share, context.getString(R.string.collab_invite_share)))
                }) {
                    Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.collab_invite_share))
                }
            }
            if (isOwner) {
                IconButton(onClick = {
                    scope.launch {
                        repo.regenerateInvite(playlist)
                            .onSuccess { onClearError() }
                            .onFailure(onError)
                    }
                }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.collab_invite_new))
                }
                if (playlist.inviteEnabled) {
                    IconButton(onClick = {
                        scope.launch {
                            repo.revokeInvite(playlist)
                                .onSuccess { onClearError() }
                                .onFailure(onError)
                        }
                    }) {
                        Icon(Icons.Rounded.LinkOff, contentDescription = stringResource(R.string.collab_invite_revoke))
                    }
                }
            }
        }

        // Actions row
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (items.isNotEmpty()) {
                Button(
                    onClick = { onPlaySongs(items.map { it.toSong() }, 0) },
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.collab_play_all), maxLines = 1)
                }
            }
            if (currentSong != null) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            repo.addSong(playlist.id, currentSong, items.lastOrNull()?.sortKey)
                                .onSuccess {
                                    onClearError()
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.collab_song_added, playlist.title),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                .onFailure(onError)
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.collab_add_current_song),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // In-sheet search to add any song directly
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.collab_search_song_hint)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    val q = searchQuery.trim()
                    if (q.isEmpty()) return@IconButton
                    searching = true
                    searchRan = true
                    scope.launch {
                        val rows = YtMusicRepository.search(q, SearchFilter.SONGS).getOrDefault(emptyList())
                        searchResults = rows.mapNotNull { row ->
                            when (row) {
                                is SearchResult.TopTrack -> row.song
                                is SearchResult.Track -> row.song
                                is SearchResult.Browse -> null
                            }
                        }.take(5)
                        searching = false
                    }
                },
                enabled = !searching,
            ) {
                if (searching) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.search))
                }
            }
        }
        if (searchRan && !searching && searchResults.isEmpty()) {
            Text(
                text = stringResource(R.string.collab_search_no_results),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (searchResults.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                searchResults.forEach { song ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = song.artist,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    repo.addSong(playlist.id, song, items.lastOrNull()?.sortKey)
                                        .onSuccess {
                                            onClearError()
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.collab_song_added, playlist.title),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                            searchResults = emptyList()
                                            searchQuery = ""
                                            searchRan = false
                                        }
                                        .onFailure(onError)
                                }
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.collab_add_song_button))
                        }
                    }
                }
            }
        }

        // Members list
        Text(
            text = stringResource(R.string.collab_members_title, playlist.memberIds.size),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            playlist.memberIds.forEach { memberUid ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = playlist.memberDisplayName(memberUid) +
                            if (memberUid == playlist.ownerId) " · ${stringResource(R.string.collab_owner_badge)}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isOwner && memberUid != playlist.ownerId) {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    repo.removeMember(playlist, memberUid)
                                        .onSuccess { onClearError() }
                                        .onFailure(onError)
                                }
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                Icons.Rounded.PersonRemove,
                                contentDescription = stringResource(R.string.collab_remove_member),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

        // Songs list with who added each song + reorder + remove
        Text(
            text = stringResource(R.string.collab_song_count, items.size),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (items.isEmpty()) {
            Text(
                text = stringResource(R.string.collab_empty_songs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items.forEachIndexed { index, entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPlaySongs(items.map { it.toSong() }, index) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!entry.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = entry.thumbnailUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.matchParentSize(),
                                )
                            } else {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null)
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = entry.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.collab_added_by, entry.addedByName),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    repo.reorderSong(playlist.id, items, index, index - 1)
                                        .onSuccess { onClearError() }
                                        .onFailure(onError)
                                }
                            },
                            enabled = index > 0,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                Icons.Rounded.ArrowUpward,
                                contentDescription = stringResource(R.string.collab_move_up),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    repo.reorderSong(playlist.id, items, index, index + 1)
                                        .onSuccess { onClearError() }
                                        .onFailure(onError)
                                }
                            },
                            enabled = index < items.lastIndex,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                Icons.Rounded.ArrowDownward,
                                contentDescription = stringResource(R.string.collab_move_down),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    repo.removeSong(playlist.id, entry.itemId)
                                        .onSuccess { onClearError() }
                                        .onFailure(onError)
                                }
                            },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.collab_remove_song),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        // Delete (owner) or Leave (member)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (isOwner) {
                TextButton(onClick = onRequestDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.collab_delete_playlist), color = MaterialTheme.colorScheme.error)
                }
            } else {
                TextButton(onClick = {
                    scope.launch {
                        repo.leavePlaylist(playlist)
                            .onSuccess { onLeft() }
                            .onFailure(onError)
                    }
                }) {
                    Icon(Icons.AutoMirrored.Rounded.ExitToApp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.collab_leave_playlist))
                }
            }
        }
    }
}

private fun friendlyCollabError(context: Context, error: Throwable): String {
    return when {
        error is IllegalArgumentException -> context.getString(R.string.collab_error_invalid_code)
        error.message?.contains("revoked", ignoreCase = true) == true ||
            error.message?.contains("invalid", ignoreCase = true) == true ->
            context.getString(R.string.collab_error_invite_unavailable)
        error is FirebaseFirestoreException &&
            error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            context.getString(
                R.string.collab_error_permission_detail,
                error.message?.take(80).orEmpty().ifBlank { "PERMISSION_DENIED" },
            )
        error is FirebaseFirestoreException ->
            error.message?.take(120) ?: context.getString(R.string.collab_error_generic)
        else -> error.message?.take(120) ?: context.getString(R.string.collab_error_generic)
    }
}
