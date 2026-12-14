package com.music.comet.access

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.comet.R
import com.music.comet.ui.onboarding.ConnectPalettes
import com.music.comet.ui.onboarding.EndedPalettes
import com.music.comet.ui.onboarding.WelcomeMeshBackdrop
import com.music.comet.ui.player.cyclingMeshPalette

@Composable
fun PaywallScreen(
    uiState: AccessGateUiState,
    userEmail: String,
    onSubmitNote: (String) -> Unit,
    onExitPreview: () -> Unit,
    onSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val access = uiState.userAccess
    val config = uiState.paywallConfig
    val isExpired = access?.status == AccessStatus.APPROVED && access.isExpired(uiState.nowMs)
    val isRevoked = access?.status == AccessStatus.REVOKED
    val palettes = if (isExpired || isRevoked) EndedPalettes else ConnectPalettes
    val palette = cyclingMeshPalette(palettes)

    var noteText by rememberSaveable(access?.paymentNote) { mutableStateOf(access?.paymentNote.orEmpty()) }

    val statusTitle = when {
        isRevoked -> stringResource(R.string.access_status_revoked)
        isExpired -> stringResource(R.string.access_status_expired)
        !access?.paymentNote.isNullOrBlank() || access?.accessRequestedAt != null ->
            stringResource(R.string.access_status_pending_review)
        else -> config.headline.ifBlank { stringResource(R.string.locked_waiting_heading).replace("\n", " ") }
    }

    val statusBody = when {
        isRevoked -> stringResource(R.string.locked_ended_body)
        isExpired -> stringResource(R.string.access_expired_instructions)
        else -> config.instructions.ifBlank { stringResource(R.string.locked_waiting_body) }
    }

    WelcomeMeshBackdrop(
        palette = palette,
        trackKey = statusTitle,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (uiState.isPreviewingPaywall) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.14f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.access_preview_banner),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onExitPreview,
                        modifier = Modifier.testTag("exit_paywall_preview_button"),
                    ) {
                        Text(stringResource(R.string.access_exit_preview), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            Spacer(Modifier.height(24.dp))

            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }

            Spacer(Modifier.height(16.dp))

            Text(
                text = statusTitle,
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = statusBody,
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 460.dp),
            )

            if (isExpired && access?.accessExpiresAt != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.access_expired_on_label, formatExpiryTimestamp(access.accessExpiresAt)),
                    color = Color(0xFFFFB4AB),
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            Spacer(Modifier.height(24.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.Black.copy(alpha = 0.42f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!access?.developerNote.isNullOrBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.access_developer_message_label),
                            color = Color.White.copy(alpha = 0.65f),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Text(
                            text = access.developerNote.orEmpty(),
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.access_signed_in_as),
                            color = Color.White.copy(alpha = 0.65f),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Text(
                            text = userEmail.ifBlank { access?.email.orEmpty() },
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    IconButton(
                        onClick = {
                            copyToClipboard(context, "Comet Account", userEmail)
                            Toast.makeText(context, context.getString(R.string.locked_copied), Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.testTag("copy_account_email_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.access_copy_account),
                            tint = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }

                if (config.contactInfo.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.locked_contact_developer),
                                color = Color.White.copy(alpha = 0.65f),
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Text(
                                text = config.contactInfo,
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        IconButton(
                            onClick = {
                                copyToClipboard(context, "Developer Contact", config.contactInfo)
                                Toast.makeText(context, context.getString(R.string.locked_copied), Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("copy_developer_contact_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = stringResource(R.string.locked_contact_developer),
                                tint = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { if (it.length <= 300) noteText = it },
                    label = { Text(stringResource(R.string.access_payment_note_label)) },
                    placeholder = {
                        Text(
                            stringResource(
                                if (isExpired) R.string.access_renewal_note_hint else R.string.access_payment_note_hint,
                            ),
                        )
                    },
                    singleLine = false,
                    maxLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.White.copy(alpha = 0.7f),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.28f),
                        focusedLabelColor = Color.White.copy(alpha = 0.85f),
                        unfocusedLabelColor = Color.White.copy(alpha = 0.6f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("access_request_note_input"),
                )

                Button(
                    onClick = { onSubmitNote(noteText) },
                    enabled = !uiState.isSubmittingNote && !uiState.isPreviewingPaywall,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color.Black,
                    ),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("submit_access_request_button"),
                ) {
                    Text(
                        text = stringResource(
                            if (isExpired) R.string.access_request_renewal_button
                            else if (!access?.paymentNote.isNullOrBlank()) R.string.access_update_request_button
                            else R.string.access_request_button,
                        ),
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (!uiState.actionFeedback.isNullOrBlank()) {
                    Text(
                        text = uiState.actionFeedback,
                        color = Color(0xFFB9F6CA),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = stringResource(R.string.access_auto_unlock_note),
                color = Color.White.copy(alpha = 0.65f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 440.dp),
            )

            Spacer(Modifier.height(18.dp))

            OutlinedButton(
                onClick = onSignOut,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("paywall_sign_out_button"),
            ) {
                Text(stringResource(R.string.access_sign_out_switch))
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, value: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, value))
}
