package com.music.comet.access

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

const val PRIMARY_DEVELOPER_EMAIL = "srijangurungplaysdrum@gmail.com"

enum class AccessStatus(val wireValue: String) {
    PENDING("pending"),
    APPROVED("approved"),
    REVOKED("revoked"),
    ;

    companion object {
        fun fromWire(value: String?): AccessStatus =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: PENDING
    }
}

@Keep
@IgnoreExtraProperties
data class UserAccess(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val accessStatus: String = AccessStatus.PENDING.wireValue,
    val accessExpiresAt: Timestamp? = null,
    val accessGrantedAt: Timestamp? = null,
    val durationLabel: String? = null,
    val paymentNote: String? = null,
    val developerNote: String? = null,
    val accessRequestedAt: Timestamp? = null,
    val activeSessionId: String? = null,
    val boundDeviceId: String? = null,
    val boundDeviceName: String? = null,
    val deviceBoundAt: Timestamp? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null,
) {
    val status: AccessStatus get() = AccessStatus.fromWire(accessStatus)

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        val exp = accessExpiresAt?.toDate()?.time ?: return false
        return exp <= nowMs
    }

    fun isActiveApproved(nowMs: Long = System.currentTimeMillis()): Boolean =
        status == AccessStatus.APPROVED && !isExpired(nowMs)

    fun isExpiringSoon(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isActiveApproved(nowMs)) return false
        val exp = accessExpiresAt?.toDate()?.time ?: return false
        return exp - nowMs <= TimeUnit.DAYS.toMillis(3)
    }
}

@Keep
@IgnoreExtraProperties
data class PreApprovedInvite(
    @DocumentId val id: String = "",
    val email: String = "",
    val isLifetime: Boolean = false,
    val durationSeconds: Long? = null,
    val fixedExpiresAt: Timestamp? = null,
    val durationLabel: String = "30 Days",
    val developerNote: String? = null,
    val createdBy: String = "",
    val createdAt: Timestamp? = null,
    val consumedBy: String? = null,
    val consumedAt: Timestamp? = null,
) {
    val isConsumed: Boolean get() = !consumedBy.isNullOrBlank()
}

@Keep
@IgnoreExtraProperties
data class PaywallConfig(
    val paywallEnabled: Boolean = true,
    val priceLabel: String = "Developer Access",
    val headline: String = "Comet Developer Access",
    val instructions: String = "Your account needs developer approval to unlock full music playback on Comet.",
    val contactInfo: String = "https://github.com/sshcomet",
    val updatedBy: String = "",
    val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class AdminRole(
    @DocumentId val id: String = "",
    val email: String = "",
    val displayName: String? = null,
    val grantedBy: String = "",
    val createdAt: Timestamp? = null,
)

enum class AccessDurationPreset(val label: String, val durationSeconds: Long?) {
    ONE_DAY("1 Day", TimeUnit.DAYS.toSeconds(1)),
    SEVEN_DAYS("7 Days", TimeUnit.DAYS.toSeconds(7)),
    THIRTY_DAYS("30 Days", TimeUnit.DAYS.toSeconds(30)),
    NINETY_DAYS("90 Days", TimeUnit.DAYS.toSeconds(90)),
    ONE_YEAR("1 Year", TimeUnit.DAYS.toSeconds(365)),
    LIFETIME("Lifetime", null),
}

fun formatRemainingDuration(expiresAt: Timestamp?, nowMs: Long = System.currentTimeMillis()): String? {
    val expMs = expiresAt?.toDate()?.time ?: return null
    val diff = expMs - nowMs
    if (diff <= 0L) return "Expired"
    val days = TimeUnit.MILLISECONDS.toDays(diff)
    val hours = TimeUnit.MILLISECONDS.toHours(diff) % 24
    val minutes = TimeUnit.MILLISECONDS.toMinutes(diff) % 60
    return when {
        days >= 1 -> "${days}d ${hours}h"
        hours >= 1 -> "${hours}h ${minutes}m"
        else -> "${minutes.coerceAtLeast(1)}m"
    }
}

fun formatExpiryTimestamp(expiresAt: Timestamp?): String {
    val date = expiresAt?.toDate() ?: return "Lifetime"
    return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(date)
}

@Immutable
data class CometAccessUiBridge(
    val signedInEmail: String = "",
    val displayName: String = "",
    val isDeveloperAdmin: Boolean = false,
    val durationSummary: String? = null,
    val boundDeviceName: String? = null,
    val onOpenDeveloperConsole: () -> Unit = {},
    val onSignOut: () -> Unit = {},
)

val LocalCometAccessUi = staticCompositionLocalOf<CometAccessUiBridge?> { null }
