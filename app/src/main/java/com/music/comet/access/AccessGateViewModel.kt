package com.music.comet.access

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AccessGateUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val userAccess: UserAccess? = null,
    val paywallConfig: PaywallConfig = PaywallConfig(),
    val isDeveloperAdmin: Boolean = false,
    val kickedByOtherDeviceName: String? = null,
    val nowMs: Long = System.currentTimeMillis(),
    val actionFeedback: String? = null,
    val isSubmittingNote: Boolean = false,
) {
    val isUnlocked: Boolean
        get() {
            if (isDeveloperAdmin) return true
            if (!paywallConfig.paywallEnabled) return true
            return userAccess?.isActiveApproved(nowMs) == true
        }
}

class AccessGateViewModel(
    private val appContext: Context,
    private val user: FirebaseUser,
    private val repository: AccessRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AccessGateUiState(
            isDeveloperAdmin = repository.isPrimaryDeveloper(user),
        ),
    )
    val uiState: StateFlow<AccessGateUiState> = _uiState.asStateFlow()

    private val localDeviceId: String = DeviceIdentity.getDeviceId(appContext)
    private val localDeviceName: String = DeviceIdentity.getDeviceName()
    private val localSessionId: String = DeviceIdentity.getOrCreateSessionId(appContext)

    private var sessionClaimed: Boolean = false

    init {
        startSessionAndObservers()
        startClockTicker()
    }

    private fun startClockTicker() {
        viewModelScope.launch {
            while (isActive) {
                delay(30_000L)
                _uiState.update { it.copy(nowMs = System.currentTimeMillis()) }
            }
        }
    }

    fun retry() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        startSessionAndObservers()
    }

    private fun startSessionAndObservers() {
        val uid = user.uid
        if (uid.isBlank()) {
            _uiState.update { it.copy(isLoading = false, errorMessage = "Invalid user session.") }
            return
        }

        viewModelScope.launch {
            val claimResult = repository.ensureUserRecordAndClaimSession(
                user = user,
                deviceId = localDeviceId,
                deviceName = localDeviceName,
                sessionId = localSessionId,
            )
            claimResult.onSuccess {
                sessionClaimed = true
            }.onFailure { err ->
                _uiState.update { it.copy(isLoading = false, errorMessage = err.message) }
            }
        }

        viewModelScope.launch {
            repository.observeOwnAccess(uid)
                .catch { cause ->
                    val unwrapped = unwrapFirestoreException(cause)
                    if (cause is CancellationException && unwrapped == null) throw cause
                    val msg = handleFirestoreError(unwrapped ?: cause, FirestoreOperationType.GET, "user_access/$uid")
                    _uiState.update { it.copy(isLoading = false, errorMessage = msg) }
                }
                .collect { access ->
                    val kickedName = if (
                        sessionClaimed &&
                        access != null &&
                        !access.activeSessionId.isNullOrBlank() &&
                        access.activeSessionId != localSessionId &&
                        !_uiState.value.isDeveloperAdmin
                    ) {
                        access.boundDeviceName?.takeIf { it.isNotBlank() } ?: ""
                    } else {
                        null
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = null,
                            userAccess = access,
                            kickedByOtherDeviceName = kickedName,
                            nowMs = System.currentTimeMillis(),
                        )
                    }
                }
        }

        viewModelScope.launch {
            repository.observePaywallConfig()
                .catch { cause ->
                    val unwrapped = unwrapFirestoreException(cause)
                    if (cause is CancellationException && unwrapped == null) throw cause
                    handleFirestoreError(unwrapped ?: cause, FirestoreOperationType.GET, "app_config/paywall")
                }
                .collect { config ->
                    _uiState.update { it.copy(paywallConfig = config) }
                }
        }

        viewModelScope.launch {
            repository.observeOwnAdminRole(uid)
                .catch { cause ->
                    val unwrapped = unwrapFirestoreException(cause)
                    if (cause is CancellationException && unwrapped == null) throw cause
                    handleFirestoreError(unwrapped ?: cause, FirestoreOperationType.GET, "admins/$uid")
                }
                .collect { hasAdminDoc ->
                    val isAdmin = repository.isPrimaryDeveloper(user) || hasAdminDoc
                    _uiState.update { it.copy(isDeveloperAdmin = isAdmin) }
                }
        }
    }

    fun submitRequestNote(note: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingNote = true) }
            val result = repository.submitAccessRequestNote(note)
            _uiState.update {
                it.copy(
                    isSubmittingNote = false,
                    actionFeedback = if (result.isSuccess) {
                        "Request sent to developer."
                    } else {
                        result.exceptionOrNull()?.message ?: "Could not send request."
                    },
                )
            }
        }
    }

    private fun unwrapFirestoreException(t: Throwable): FirebaseFirestoreException? {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is FirebaseFirestoreException) return cur
            cur = cur.cause
        }
        return null
    }
}
