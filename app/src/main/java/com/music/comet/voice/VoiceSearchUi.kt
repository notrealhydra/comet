package com.music.comet.voice

import android.Manifest
import android.content.pm.PackageManager
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.music.comet.R
import kotlinx.coroutines.delay

/** Holds an active voice search session tied to composition lifecycle. */
@Composable
fun rememberVoiceSearchController(
    onQueryRecognized: (String) -> Unit,
): VoiceSearchHandle {
    val context = LocalContext.current
    val currentCallback by rememberUpdatedState(onQueryRecognized)
    var state by remember { mutableStateOf<VoiceSearchState>(VoiceSearchState.Idle) }

    val session = remember(context) {
        AndroidVoiceSearchSession(
            context = context,
            onStateChange = { state = it },
            onQueryRecognized = { query -> currentCallback(query) },
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            session.start()
        } else {
            state = VoiceSearchState.Error(VoiceSearchError.PERMISSION_DENIED)
        }
    }

    // Clear transient "Result" banner shortly after search starts.
    LaunchedEffect(state) {
        if (state is VoiceSearchState.Result) {
            delay(2_000L)
            if (state is VoiceSearchState.Result) state = VoiceSearchState.Idle
        }
    }

    DisposableEffect(session) {
        onDispose { session.release() }
    }

    val start: () -> Unit = {
        when {
            state is VoiceSearchState.Listening -> session.cancel()
            !SpeechRecognizer.isRecognitionAvailable(context) -> {
                state = VoiceSearchState.Error(VoiceSearchError.SERVICE_UNAVAILABLE)
            }
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED -> {
                session.start()
            }
            else -> {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    return VoiceSearchHandle(
        state = state,
        onToggle = start,
        onCancel = { session.cancel() },
        onDismiss = { state = VoiceSearchState.Idle },
    )
}

data class VoiceSearchHandle(
    val state: VoiceSearchState,
    val onToggle: () -> Unit,
    val onCancel: () -> Unit,
    val onDismiss: () -> Unit,
)

@Composable
fun VoiceSearchMicButton(
    state: VoiceSearchState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isListening = state is VoiceSearchState.Listening
    val tint = if (isListening) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val icon = when {
        isListening -> Icons.Rounded.GraphicEq
        state is VoiceSearchState.Error && state.reason == VoiceSearchError.PERMISSION_DENIED ->
            Icons.Rounded.MicOff
        else -> Icons.Rounded.Mic
    }
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(
                if (isListening) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                else androidx.compose.ui.graphics.Color.Transparent,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = stringResource(
                if (isListening) R.string.voice_search_cancel else R.string.voice_search_button,
            ),
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun VoiceSearchStatusBanner(
    state: VoiceSearchState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(visible = state !is VoiceSearchState.Idle) {
        when (state) {
            VoiceSearchState.Idle -> Unit
            is VoiceSearchState.Listening -> {
                val pulse = rememberInfiniteTransition(label = "voice_pulse")
                val dotAlpha by pulse.animateFloat(
                    initialValue = 0.35f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                    label = "voice_dot_alpha",
                )
                Row(
                    modifier = modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(18.dp)
                            .alpha(dotAlpha),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = state.partial.ifBlank { stringResource(R.string.voice_search_listening) },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onCancel) {
                        Text(stringResource(R.string.voice_search_cancel))
                    }
                }
            }
            is VoiceSearchState.Result -> {
                Row(
                    modifier = modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.voice_search_result, state.query),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            is VoiceSearchState.Error -> {
                val messageRes = when (state.reason) {
                    VoiceSearchError.PERMISSION_DENIED -> R.string.voice_search_error_permission
                    VoiceSearchError.SERVICE_UNAVAILABLE -> R.string.voice_search_error_unavailable
                    VoiceSearchError.NO_NETWORK -> R.string.voice_search_error_network
                    VoiceSearchError.NO_SPEECH -> R.string.voice_search_error_no_speech
                    VoiceSearchError.UNKNOWN -> R.string.voice_search_error_generic
                }
                Row(
                    modifier = modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f))
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(messageRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.reason != VoiceSearchError.SERVICE_UNAVAILABLE) {
                        TextButton(onClick = onRetry) {
                            Text(stringResource(R.string.voice_search_retry))
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.close),
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}
