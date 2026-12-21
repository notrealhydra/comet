package com.music.comet.access

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.music.comet.MainActivity
import com.music.comet.R
import java.util.concurrent.TimeUnit

enum class ExpiryMilestone(val days: Int) {
    DAYS_1(1),
    DAYS_3(3),
    DAYS_7(7),
    ;

    val windowMs: Long get() = TimeUnit.DAYS.toMillis(days.toLong())
}

data class ExpiryReminderEvaluation(
    val activeMilestone: ExpiryMilestone? = null,
    val expiresAtMs: Long? = null,
    val remainingMs: Long = 0L,
    val shouldNotify: Boolean = false,
    val shouldShowBanner: Boolean = false,
    val shouldCancelNotification: Boolean = false,
    val renewalAlreadyRequested: Boolean = false,
)

/**
 * Computes effective UTC time by correcting for skewed device clocks using a server timestamp
 * observed from Firestore metadata (never from local cache).
 */
object AccessExpiryClock {
    /** Maximum plausible skew corrected automatically (30 days) to guard against corrupt inputs. */
    private const val MAX_REASONABLE_OFFSET_MS = 30L * 24L * 60L * 60L * 1000L

    fun computeServerOffsetMs(
        serverTimestampMs: Long?,
        deviceNowMs: Long,
    ): Long {
        if (serverTimestampMs == null || serverTimestampMs <= 0L) return 0L
        val raw = serverTimestampMs - deviceNowMs
        return raw.coerceIn(-MAX_REASONABLE_OFFSET_MS, MAX_REASONABLE_OFFSET_MS)
    }

    fun effectiveNowMs(
        deviceNowMs: Long,
        serverOffsetMs: Long,
    ): Long = deviceNowMs + serverOffsetMs
}

/**
 * Pure, timezone-safe reminder evaluator reusing [UserAccess.isExpiringSoon] and
 * [UserAccess.accessRequestedAt]. All comparisons use UTC epoch milliseconds.
 */
object AccessExpiryReminderLogic {
    fun evaluate(
        access: UserAccess?,
        isDeveloperAdmin: Boolean,
        effectiveNowMs: Long,
        notifiedMilestonesForExpiry: Set<Int>,
        dismissedMilestonesForExpiry: Set<Int>,
    ): ExpiryReminderEvaluation {
        if (isDeveloperAdmin || access == null) {
            return ExpiryReminderEvaluation(shouldCancelNotification = true)
        }
        // Revoked, pending, or already expired -> clear any active reminder immediately.
        if (!access.isActiveApproved(effectiveNowMs)) {
            return ExpiryReminderEvaluation(shouldCancelNotification = true)
        }
        // Lifetime access never triggers expiry reminders.
        val expMs = access.accessExpiresAt?.toDate()?.time
            ?: return ExpiryReminderEvaluation(shouldCancelNotification = true)

        // Reuse AccessModels.isExpiringSoon with the 7-day outer threshold.
        if (!access.isExpiringSoon(nowMs = effectiveNowMs, withinDays = 7L)) {
            return ExpiryReminderEvaluation(
                expiresAtMs = expMs,
                remainingMs = expMs - effectiveNowMs,
                shouldCancelNotification = true,
            )
        }

        val remainingMs = (expMs - effectiveNowMs).coerceAtLeast(0L)
        val milestone = when {
            remainingMs <= ExpiryMilestone.DAYS_1.windowMs -> ExpiryMilestone.DAYS_1
            remainingMs <= ExpiryMilestone.DAYS_3.windowMs -> ExpiryMilestone.DAYS_3
            remainingMs <= ExpiryMilestone.DAYS_7.windowMs -> ExpiryMilestone.DAYS_7
            else -> return ExpiryReminderEvaluation(shouldCancelNotification = true)
        }

        val grantedMs = access.accessGrantedAt?.toDate()?.time ?: 0L
        val requestedMs = access.accessRequestedAt?.toDate()?.time ?: 0L
        // A renewal request counts for the current pass only if made after it was last granted.
        val renewalAlreadyRequested = requestedMs > 0L && requestedMs >= grantedMs

        return ExpiryReminderEvaluation(
            activeMilestone = milestone,
            expiresAtMs = expMs,
            remainingMs = remainingMs,
            shouldNotify = milestone.days !in notifiedMilestonesForExpiry,
            shouldShowBanner = milestone.days !in dismissedMilestonesForExpiry,
            shouldCancelNotification = false,
            renewalAlreadyRequested = renewalAlreadyRequested,
        )
    }

    /**
     * Marks [milestone] (and any less-urgent milestone already passed, e.g. 7 when entering at 3)
     * so jumping over a boundary never replays an older reminder.
     */
    fun markMilestoneHandled(existing: Set<Int>, milestone: ExpiryMilestone): Set<Int> {
        val passed = ExpiryMilestone.entries
            .filter { it.days >= milestone.days }
            .map { it.days }
        return existing + passed
    }
}

/** Persists notified/dismissed milestones per `(uid, expiresAtMs)` so renewals reset cleanly. */
class AccessExpiryReminderStore(private val prefs: SharedPreferences) {
    private fun key(prefix: String, uid: String, expiresAtMs: Long) = "${prefix}_${uid}_${expiresAtMs}"

    fun getNotified(uid: String, expiresAtMs: Long): Set<Int> = readSet(key("notified", uid, expiresAtMs))
    fun getDismissed(uid: String, expiresAtMs: Long): Set<Int> = readSet(key("dismissed", uid, expiresAtMs))

    fun markNotified(uid: String, expiresAtMs: Long, milestone: ExpiryMilestone) {
        val updated = AccessExpiryReminderLogic.markMilestoneHandled(getNotified(uid, expiresAtMs), milestone)
        writeSet(key("notified", uid, expiresAtMs), updated)
    }

    fun markDismissed(uid: String, expiresAtMs: Long, milestone: ExpiryMilestone) {
        val updated = AccessExpiryReminderLogic.markMilestoneHandled(getDismissed(uid, expiresAtMs), milestone)
        writeSet(key("dismissed", uid, expiresAtMs), updated)
    }

    private fun readSet(key: String): Set<Int> =
        prefs.getStringSet(key, emptySet())
            ?.mapNotNull { it.toIntOrNull() }
            ?.toSet()
            .orEmpty()

    private fun writeSet(key: String, values: Set<Int>) {
        prefs.edit().putStringSet(key, values.map { it.toString() }.toSet()).apply()
    }

    companion object {
        private const val PREF_NAME = "comet_access_expiry_reminders"

        fun create(context: Context): AccessExpiryReminderStore =
            AccessExpiryReminderStore(
                context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE),
            )
    }
}

object AccessExpiryNotifier {
    const val CHANNEL_ID = "comet_access_expiry"
    const val NOTIFICATION_ID = 4701

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.expiry_notif_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.expiry_notif_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    fun postReminder(context: Context, expiresAt: com.google.firebase.Timestamp?, effectiveNowMs: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)
        val remaining = formatRemainingDuration(expiresAt, effectiveNowMs) ?: return
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle(context.getString(R.string.expiry_notif_title, remaining))
            .setContentText(context.getString(R.string.expiry_notif_body))
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }
}
