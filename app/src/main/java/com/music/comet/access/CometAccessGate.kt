package com.music.comet.access

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.music.comet.R
import kotlinx.coroutines.launch

/**
 * Root Firebase authentication and developer-managed access gate for Comet.
 * Deliberately renders NO floating top-right overlay button when unlocked; instead it
 * provides [LocalCometAccessUi] so the single account menu and Settings integrate cleanly.
 */
@Composable
fun CometAccessGate(
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }
    var sessionNotice by remember { mutableStateOf<String?>(null) }
    var skipAutoSignIn by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null || user.uid.isBlank()) {
        AuthScreen(
            sessionNotice = sessionNotice,
            skipAutoSignIn = skipAutoSignIn,
            onAuthSuccess = {
                sessionNotice = null
                skipAutoSignIn = false
                currentUser = Firebase.auth.currentUser
            },
        )
        return
    }

    val uid = user.uid
    key(uid) {
        val repository = remember(context) { AccessRepository.create(context.applicationContext) }
        val factory = remember(uid) {
            viewModelFactory {
                initializer {
                    AccessGateViewModel(
                        appContext = context.applicationContext,
                        user = user,
                        repository = repository,
                    )
                }
            }
        }
        val vm: AccessGateViewModel = viewModel(key = "comet_access_$uid", factory = factory)
        val uiState by vm.uiState.collectAsStateWithLifecycle()

        // Enforce single-device session: if another device claims the session, sign out cleanly.
        LaunchedEffect(uiState.kickedByOtherDeviceName) {
            val otherDevice = uiState.kickedByOtherDeviceName ?: return@LaunchedEffect
            sessionNotice = if (otherDevice.isNotBlank()) {
                context.getString(R.string.access_signed_out_other_device_named, otherDevice)
            } else {
                context.getString(R.string.access_signed_out_other_device_generic)
            }
            skipAutoSignIn = true
            signOutCometAccount(context, credentialManager)
        }

        val triggerSignOut: () -> Unit = {
            skipAutoSignIn = true
            sessionNotice = null
            scope.launch {
                signOutCometAccount(context, credentialManager)
            }
        }

        val durationSummary = remember(uiState.userAccess, uiState.effectiveNowMs) {
            val access = uiState.userAccess
            when {
                uiState.isDeveloperAdmin -> "Developer"
                access == null -> null
                access.accessExpiresAt == null -> context.getString(R.string.access_menu_lifetime)
                else -> formatRemainingDuration(access.accessExpiresAt, uiState.effectiveNowMs)?.let {
                    context.getString(R.string.access_menu_remaining, it)
                }
            }
        }

        val bridge = remember(
            user.email,
            user.displayName,
            uiState.isDeveloperAdmin,
            durationSummary,
            uiState.userAccess?.boundDeviceName,
        ) {
            CometAccessUiBridge(
                signedInEmail = user.email.orEmpty(),
                displayName = user.displayName.orEmpty(),
                isDeveloperAdmin = uiState.isDeveloperAdmin,
                durationSummary = durationSummary,
                boundDeviceName = uiState.userAccess?.boundDeviceName,
                onSignOut = triggerSignOut,
            )
        }

        when {
            uiState.isLoading && !uiState.isDeveloperAdmin -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CircularProgressIndicator(color = Color.White)
                        Text(
                            text = stringResource(R.string.access_loading),
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            uiState.errorMessage != null && !uiState.isUnlocked -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = uiState.errorMessage.orEmpty(),
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(
                            onClick = vm::retry,
                            modifier = Modifier.testTag("access_retry_button"),
                        ) {
                            Text(stringResource(R.string.access_retry))
                        }
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = triggerSignOut,
                            modifier = Modifier.testTag("access_error_sign_out_button"),
                        ) {
                            Text(stringResource(R.string.locked_sign_out), color = Color.White)
                        }
                    }
                }
            }

            !uiState.isUnlocked -> {
                PaywallScreen(
                    uiState = uiState,
                    userEmail = user.email.orEmpty(),
                    onSubmitNote = vm::submitRequestNote,
                    onSignOut = triggerSignOut,
                )
            }

            else -> {
                val reminder = uiState.expiryReminder
                val milestone = reminder.activeMilestone
                val defaultRenewalNote = stringResource(R.string.expiry_renewal_note_default)
                CompositionLocalProvider(LocalCometAccessUi provides bridge) {
                    if (reminder.shouldShowBanner && milestone != null && uiState.userAccess?.accessExpiresAt != null) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            AccessExpiryBanner(
                                milestone = milestone,
                                expiresAt = uiState.userAccess?.accessExpiresAt,
                                effectiveNowMs = uiState.effectiveNowMs,
                                renewalRequested = reminder.renewalAlreadyRequested,
                                isSubmitting = uiState.isSubmittingNote,
                                onRequestRenewal = { vm.requestRenewal(defaultRenewalNote) },
                                onDismiss = vm::dismissExpiryBanner,
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                content()
                            }
                        }
                    } else {
                        content()
                    }
                }
            }
        }
    }
}
