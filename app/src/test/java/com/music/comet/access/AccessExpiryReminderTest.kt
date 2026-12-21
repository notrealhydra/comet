package com.music.comet.access

import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class AccessExpiryReminderTest {

    private val baseNowMs = 1_750_000_000_000L

    private fun approvedUser(
        expiresInMs: Long?,
        grantedAgoMs: Long = TimeUnit.DAYS.toMillis(20),
        requestedAgoMs: Long? = null,
    ): UserAccess = UserAccess(
        userId = "u1",
        email = "u1@example.com",
        accessStatus = AccessStatus.APPROVED.wireValue,
        accessExpiresAt = expiresInMs?.let { Timestamp(Date(baseNowMs + it)) },
        accessGrantedAt = Timestamp(Date(baseNowMs - grantedAgoMs)),
        accessRequestedAt = requestedAgoMs?.let { Timestamp(Date(baseNowMs - it)) },
    )

    @Test
    fun lifetimeAccess_neverRemindsAndCancelsNotification() {
        val eval = AccessExpiryReminderLogic.evaluate(
            access = approvedUser(expiresInMs = null),
            isDeveloperAdmin = false,
            effectiveNowMs = baseNowMs,
            notifiedMilestonesForExpiry = emptySet(),
            dismissedMilestonesForExpiry = emptySet(),
        )
        assertNull(eval.activeMilestone)
        assertFalse(eval.shouldNotify)
        assertFalse(eval.shouldShowBanner)
        assertTrue(eval.shouldCancelNotification)
    }

    @Test
    fun milestones_triggerAtSevenThreeAndOneDayOnceEach() {
        val at7d = AccessExpiryReminderLogic.evaluate(
            access = approvedUser(expiresInMs = TimeUnit.DAYS.toMillis(7)),
            isDeveloperAdmin = false,
            effectiveNowMs = baseNowMs,
            notifiedMilestonesForExpiry = emptySet(),
            dismissedMilestonesForExpiry = emptySet(),
        )
        assertEquals(ExpiryMilestone.DAYS_7, at7d.activeMilestone)
        assertTrue(at7d.shouldNotify)
        assertTrue(at7d.shouldShowBanner)

        val after7dSent = AccessExpiryReminderLogic.evaluate(
            access = approvedUser(expiresInMs = TimeUnit.DAYS.toMillis(6)),
            isDeveloperAdmin = false,
            effectiveNowMs = baseNowMs,
            notifiedMilestonesForExpiry = AccessExpiryReminderLogic.markMilestoneHandled(emptySet(), ExpiryMilestone.DAYS_7),
            dismissedMilestonesForExpiry = setOf(7),
        )
        assertEquals(ExpiryMilestone.DAYS_7, after7dSent.activeMilestone)
        assertFalse(after7dSent.shouldNotify)
        assertFalse(after7dSent.shouldShowBanner)

        val at3d = AccessExpiryReminderLogic.evaluate(
            access = approvedUser(expiresInMs = TimeUnit.DAYS.toMillis(3)),
            isDeveloperAdmin = false,
            effectiveNowMs = baseNowMs,
            notifiedMilestonesForExpiry = setOf(7),
            dismissedMilestonesForExpiry = setOf(7),
        )
        assertEquals(ExpiryMilestone.DAYS_3, at3d.activeMilestone)
        assertTrue(at3d.shouldNotify)
        assertTrue(at3d.shouldShowBanner)

        val at1d = AccessExpiryReminderLogic.evaluate(
            access = approvedUser(expiresInMs = TimeUnit.HOURS.toMillis(18)),
            isDeveloperAdmin = false,
            effectiveNowMs = baseNowMs,
            notifiedMilestonesForExpiry = setOf(7, 3),
            dismissedMilestonesForExpiry = setOf(7, 3),
        )
        assertEquals(ExpiryMilestone.DAYS_1, at1d.activeMilestone)
        assertTrue(at1d.shouldNotify)
        assertTrue(at1d.shouldShowBanner)
    }

    @Test
    fun revokedAndExpiredAndAdmin_cancelNotification() {
        val revoked = approvedUser(expiresInMs = TimeUnit.DAYS.toMillis(2))
            .copy(accessStatus = AccessStatus.REVOKED.wireValue)
        assertTrue(
            AccessExpiryReminderLogic.evaluate(revoked, false, baseNowMs, emptySet(), emptySet()).shouldCancelNotification,
        )

        val expired = approvedUser(expiresInMs = -1_000L)
        assertTrue(
            AccessExpiryReminderLogic.evaluate(expired, false, baseNowMs, emptySet(), emptySet()).shouldCancelNotification,
        )

        val admin = approvedUser(expiresInMs = TimeUnit.DAYS.toMillis(1))
        assertTrue(
            AccessExpiryReminderLogic.evaluate(admin, true, baseNowMs, emptySet(), emptySet()).shouldCancelNotification,
        )
    }

    @Test
    fun renewalRequested_onlyAppliesAfterCurrentGrant() {
        val requestedBeforeGrant = approvedUser(
            expiresInMs = TimeUnit.DAYS.toMillis(2),
            grantedAgoMs = TimeUnit.DAYS.toMillis(1),
            requestedAgoMs = TimeUnit.DAYS.toMillis(5),
        )
        assertFalse(
            AccessExpiryReminderLogic.evaluate(requestedBeforeGrant, false, baseNowMs, emptySet(), emptySet())
                .renewalAlreadyRequested,
        )

        val requestedAfterGrant = approvedUser(
            expiresInMs = TimeUnit.DAYS.toMillis(2),
            grantedAgoMs = TimeUnit.DAYS.toMillis(20),
            requestedAgoMs = TimeUnit.HOURS.toMillis(2),
        )
        assertTrue(
            AccessExpiryReminderLogic.evaluate(requestedAfterGrant, false, baseNowMs, emptySet(), emptySet())
                .renewalAlreadyRequested,
        )
    }

    @Test
    fun wrongDeviceClock_isCorrectedWithServerOffset() {
        val skewedDeviceMs = baseNowMs - TimeUnit.DAYS.toMillis(10) // phone clock is 10 days behind
        val offset = AccessExpiryClock.computeServerOffsetMs(baseNowMs, skewedDeviceMs)
        val effective = AccessExpiryClock.effectiveNowMs(skewedDeviceMs, offset)
        assertEquals(baseNowMs, effective)

        // Without correction, user expiring in 2 days would look like 12 days away.
        val user = approvedUser(expiresInMs = TimeUnit.DAYS.toMillis(2))
        val wrong = AccessExpiryReminderLogic.evaluate(user, false, skewedDeviceMs, emptySet(), emptySet())
        assertNull(wrong.activeMilestone)

        val corrected = AccessExpiryReminderLogic.evaluate(user, false, effective, emptySet(), emptySet())
        assertEquals(ExpiryMilestone.DAYS_3, corrected.activeMilestone)
    }

    @Test
    fun timeZoneChange_doesNotAffectRemainingMilestone() {
        val original = TimeZone.getDefault()
        try {
            val user = approvedUser(expiresInMs = TimeUnit.DAYS.toMillis(2))
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val ny = AccessExpiryReminderLogic.evaluate(user, false, baseNowMs, emptySet(), emptySet())

            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))
            val ist = AccessExpiryReminderLogic.evaluate(user, false, baseNowMs, emptySet(), emptySet())

            assertEquals(ny.activeMilestone, ist.activeMilestone)
            assertEquals(ny.remainingMs, ist.remainingMs)
        } finally {
            TimeZone.setDefault(original)
        }
    }
}
