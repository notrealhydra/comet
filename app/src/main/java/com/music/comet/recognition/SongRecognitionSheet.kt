package com.music.comet.recognition

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.comet.BuildConfig
import com.music.comet.R
import com.music.comet.data.YtMusicRepository
import com.music.comet.data.model.SearchFilter
import com.music.comet.data.model.SearchResult
import com.music.comet.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface RecogniseUiState {
    data object Idle : RecogniseUiState
    data class Recording(val elapsedSeconds: Int) : RecogniseUiState
    data object Matching : RecogniseUiState
    data class Matched(val track: RecognizedTrack) : RecogniseUiState
    data object NoMatch : RecogniseUiState
    data class Failed(val error: RecognitionError) : RecogniseUiState
}

/** Compact button placed in the Search field or header to open song recognition. */
@Composable
fun RecogniseSongButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = stringResource(R.string.recognise_button),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * Foreground-only song recognition sheet.
 * Stops and deletes any temporary clip immediately on cancel, dismiss, or lifecycle pause/stop.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongRecognitionSheet(
    onDismiss: () -> Unit,
    onPlaySong: (Song) -> Unit,
    onAddSongToPlaylist: (Song) -> Unit,
    provider: SongRecognitionProvider = remember {
        ServerProxyRecognitionProvider(proxyUrl = BuildConfig.SONG_RECOGNITION_PROXY_URL)
    },
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val recorder = remember(context) { AudioClipRecorder(context) }
    val historyStore = remember(context) { RecognitionHistoryStore.get(context) }
    val history by historyStore.history.collectAsStateWithLifecycle()

    var uiState by remember { mutableStateOf<RecogniseUiState>(RecogniseUiState.Idle) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    var matchJob by remember { mutableStateOf<Job?>(null) }
    var resolving by remember { mutableStateOf(false) }
    var resolveMessage by remember { mutableStateOf<String?>(null) }

    val cancelActive: () -> Unit = {
        matchJob?.cancel()
        matchJob = null
        recorder.stopAndDelete()
        elapsedSeconds = 0
        if (uiState is RecogniseUiState.Recording || uiState is RecogniseUiState.Matching) {
            uiState = RecogniseUiState.Idle
        }
    }

    val stopAndMatch: () -> Unit = {
        val clip = recorder.stopForMatching()
        if (clip == null) {
            uiState = RecogniseUiState.Failed(RecognitionError.RecordingFailure)
        } else {
            uiState = RecogniseUiState.Matching
            matchJob?.cancel()
            matchJob = scope.launch {
                val result = try {
                    recogniseAndDeleteClip(
                        provider = provider,
                        clipFile = clip,
                        historyStore = historyStore,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    RecognitionResult.Failure(RecognitionError.ServiceError(e.message ?: "Failed"))
                }
                uiState = when (result) {
                    is RecognitionResult.Match -> RecogniseUiState.Matched(result.track)
                    RecognitionResult.NoMatch -> RecogniseUiState.NoMatch
                    is RecognitionResult.Failure -> RecogniseUiState.Failed(result.error)
                }
            }
        }
    }

    val startRecording: () -> Unit = {
        resolveMessage = null
        elapsedSeconds = 0
        recorder.start(context).onSuccess {
            uiState = RecogniseUiState.Recording(0)
        }.onFailure {
            uiState = RecogniseUiState.Failed(RecognitionError.RecordingFailure)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startRecording()
        else uiState = RecogniseUiState.Failed(RecognitionError.PermissionDenied)
    }

    val onStartClicked: () -> Unit = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startRecording()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Never record in the background: abort and delete clip immediately when leaving foreground.
    DisposableEffect(lifecycleOwner, recorder) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                cancelActive()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            matchJob?.cancel()
            recorder.stopAndDelete()
            recorder.purgeStaleClips()
        }
    }

    // Tick recording timer and auto-match after MAX_CLIP_DURATION_MS.
    LaunchedEffect(uiState is RecogniseUiState.Recording) {
        if (uiState !is RecogniseUiState.Recording) return@LaunchedEffect
        val maxSeconds = (AudioClipRecorder.MAX_CLIP_DURATION_MS / 1000).coerceAtLeast(1)
        for (sec in 1..maxSeconds) {
            delay(1_000L)
            if (uiState !is RecogniseUiState.Recording) return@LaunchedEffect
            elapsedSeconds = sec
            uiState = RecogniseUiState.Recording(sec)
        }
        stopAndMatch()
    }

    val resolveAndRun: (RecognizedTrack, (Song) -> Unit) -> Unit = { track, action ->
        if (!resolving) {
            resolving = true
            resolveMessage = null
            scope.launch {
                val query = "${track.title} ${track.artist}".trim()
                val found = YtMusicRepository.search(query, SearchFilter.SONGS).getOrNull()
                    ?.firstNotNullOfOrNull { row ->
                        when (row) {
                            is SearchResult.TopTrack -> row.song
                            is SearchResult.Track -> row.song
                            is SearchResult.Browse -> null
                        }
                    }
                resolving = false
                if (found != null) {
                    onDismiss()
                    action(found)
                } else {
                    resolveMessage = context.getString(R.string.recognise_track_not_found, track.title)
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            cancelActive()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.recognise_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    cancelActive()
                    onDismiss()
                }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
                }
            }

            when (val state = uiState) {
                RecogniseUiState.Idle -> {
                    Text(
                        text = stringResource(R.string.recognise_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onStartClicked,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.recognise_start))
                    }
                }
                is RecogniseUiState.Recording -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text(
                            text = stringResource(R.string.recognise_recording, elapsedSeconds),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = cancelActive,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(stringResource(R.string.recognise_cancel))
                        }
                        Button(
                            onClick = stopAndMatch,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(stringResource(R.string.recognise_stop_match))
                        }
                    }
                }
                RecogniseUiState.Matching -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.recognise_matching))
                    }
                }
                is RecogniseUiState.Matched -> {
                    RecognizedTrackCard(
                        track = state.track,
                        resolving = resolving,
                        onPlay = { resolveAndRun(state.track, onPlaySong) },
                        onAddToPlaylist = { resolveAndRun(state.track, onAddSongToPlaylist) },
                        onRecogniseAgain = onStartClicked,
                    )
                }
                RecogniseUiState.NoMatch -> {
                    Text(
                        text = stringResource(R.string.recognise_no_match),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onStartClicked,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.recognise_again))
                    }
                }
                is RecogniseUiState.Failed -> {
                    val errorText = when (state.error) {
                        RecognitionError.PermissionDenied -> stringResource(R.string.recognise_error_permission)
                        RecognitionError.NotConfigured -> stringResource(R.string.recognise_error_unconfigured)
                        RecognitionError.Unauthorized,
                        RecognitionError.AccessInactive,
                        -> stringResource(R.string.recognise_error_auth)
                        is RecognitionError.RateLimited -> stringResource(R.string.recognise_error_rate_limited)
                        RecognitionError.NetworkFailure -> stringResource(R.string.recognise_error_network)
                        RecognitionError.RecordingFailure -> stringResource(R.string.recognise_error_recording)
                        is RecognitionError.ServiceError -> state.error.message
                    }
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(
                        onClick = onStartClicked,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(stringResource(R.string.recognise_again))
                    }
                }
            }

            if (resolving) {
                Text(
                    text = stringResource(R.string.recognise_resolving_track),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!resolveMessage.isNullOrBlank()) {
                Text(
                    text = resolveMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.recognise_history_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (history.isNotEmpty()) {
                    TextButton(onClick = historyStore::clear) {
                        Text(stringResource(R.string.recognise_history_clear))
                    }
                }
            }

            if (history.isEmpty()) {
                Text(
                    text = stringResource(R.string.recognise_history_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(history, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { resolveAndRun(item, onPlaySong) }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TrackThumb(url = item.artworkUrl, sizeDp = 42)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { resolveAndRun(item, onAddSongToPlaylist) },
                                enabled = !resolving,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    contentDescription = stringResource(R.string.recognise_add_to_playlist),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(onClick = { historyStore.remove(item.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.recognise_history_remove),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecognizedTrackCard(
    track: RecognizedTrack,
    resolving: Boolean,
    onPlay: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRecogniseAgain: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.recognise_match_found),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TrackThumb(url = track.artworkUrl, sizeDp = 56)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOfNotNull(track.artist, track.album).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onPlay,
                enabled = !resolving,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(999.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.recognise_play))
            }
            OutlinedButton(
                onClick = onAddToPlaylist,
                enabled = !resolving,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(999.dp),
            ) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.recognise_add_to_playlist))
            }
        }
        TextButton(
            onClick = onRecogniseAgain,
            modifier = Modifier.align(Alignment.End),
        ) {
            Text(stringResource(R.string.recognise_again))
        }
    }
}

@Composable
private fun TrackThumb(url: String?, sizeDp: Int) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
