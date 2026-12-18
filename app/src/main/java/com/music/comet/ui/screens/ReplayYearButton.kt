package com.music.comet.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * What Home needs to offer the Replay year story: which year, the artwork its
 * colour is taken from, and what opening it does. Null on Home means no button,
 * and the header is exactly what it was.
 */
@Immutable
class ReplayYearBadge(
    val year: Int,
    /** The year's top song's artwork, kept for badge metadata. */
    val artworkUrl: String?,
    val contentDescription: String,
    val onOpen: () -> Unit,
)

/**
 * Minimal static `REPLAY '26 ▶` pill beside the Home heading.
 */
@Composable
fun ReplayYearButton(badge: ReplayYearBadge, height: Dp, modifier: Modifier = Modifier) {
    val label = remember(badge.year) { "REPLAY '" + (badge.year % 100).toString().padStart(2, '0') }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.96f else 1f, tween(120), label = "replay-year-press")
    val haptics = LocalHapticFeedback.current
    val fontSize = with(LocalDensity.current) { (height * 0.44f).toSp() }
    val shape = RoundedCornerShape(height / 2)

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = press
                scaleY = press
            }
            .height(height)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), shape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                badge.onOpen()
            }
            .semantics { contentDescription = badge.contentDescription }
            .padding(start = height * 0.42f, end = height * 0.3f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = fontSize,
                fontWeight = FontWeight.W700,
                lineHeight = fontSize,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        Spacer(Modifier.width(height * 0.14f))
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(height * 0.54f),
        )
    }
}
