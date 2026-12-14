package com.music.comet.access

import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import com.music.comet.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Date

class AccessRepository(private val db: FirebaseFirestore) {

    companion object {
        private const val COL_USER_ACCESS = "user_access"
        private const val COL_INVITES = "preapproved_invites"
        private const val COL_APP_CONFIG = "app_config"
        private const val DOC_PAYWALL = "paywall"
        private const val COL_ADMINS = "admins"

        fun create(context: Context): AccessRepository {
            val dbId = context.getString(R.string.firestore_database_id).trim()
            val firestore = if (dbId.isEmpty() || dbId == "(default)") {
                FirebaseFirestore.getInstance()
            } else {
                FirebaseFirestore.getInstance(dbId)
            }
            return AccessRepository(firestore)
        }
    }

    private fun requireUserId(): String =
        Firebase.auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in")

    fun isPrimaryDeveloper(user: FirebaseUser?): Boolean =
        user != null &&
            user.email.equals(PRIMARY_DEVELOPER_EMAIL, ignoreCase = true) &&
            user.isEmailVerified

    fun observeOwnAccess(uid: String): Flow<UserAccess?> {
        require(uid.isNotBlank()) { "uid must not be blank" }
        return db.collection(COL_USER_ACCESS)
            .document(uid)
            .snapshots()
            .map { snap -> snap.toUserAccessOrNull() }
    }

    fun observePaywallConfig(): Flow<PaywallConfig> =
        db.collection(COL_APP_CONFIG)
            .document(DOC_PAYWALL)
            .snapshots()
            .map { snap ->
                if (!snap.exists()) PaywallConfig()
                else snap.toObject(PaywallConfig::class.java) ?: PaywallConfig()
            }

    fun observeOwnAdminRole(uid: String): Flow<Boolean> {
        require(uid.isNotBlank()) { "uid must not be blank" }
        return db.collection(COL_ADMINS)
            .document(uid)
            .snapshots()
            .map { it.exists() }
    }

    fun observeAllUsers(): Flow<List<UserAccess>> =
        db.collection(COL_USER_ACCESS)
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { qs -> qs.documents.mapNotNull { it.toUserAccessOrNull() } }

    fun observeAllInvites(): Flow<List<PreApprovedInvite>> =
        db.collection(COL_INVITES)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { qs -> qs.documents.mapNotNull { it.toInviteOrNull() } }

    fun observeAllAdmins(): Flow<List<AdminRole>> =
        db.collection(COL_ADMINS)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { qs -> qs.documents.mapNotNull { it.toAdminRoleOrNull() } }

    suspend fun ensureUserRecordAndClaimSession(
        user: FirebaseUser,
        deviceId: String,
        deviceName: String,
        sessionId: String,
    ): Result<Unit> {
        val uid = user.uid
        if (uid.isBlank()) return Result.failure(IllegalStateException("User not signed in"))
        val email = user.email?.trim()?.lowercase().orEmpty()
        if (email.length < 3) return Result.failure(IllegalStateException("Account email is missing"))
        val displayName = (user.displayName?.trim().takeIf { !it.isNullOrEmpty() } ?: email.substringBefore("@")).take(120)
        val photoUrl = user.photoUrl?.toString()?.take(500)
        val userRef = db.collection(COL_USER_ACCESS).document(uid)
        val path = "$COL_USER_ACCESS/$uid"

        return try {
            val existingSnap = userRef.get().await()
            val inviteSnap = runCatching {
                db.collection(COL_INVITES).document(email).get().await()
            }.getOrNull()
            val invite = inviteSnap?.takeIf { it.exists() }?.toInviteOrNull()?.takeIf { !it.isConsumed }

            if (!existingSnap.exists()) {
                val payload = mutableMapOf<String, Any?>(
                    "userId" to uid,
                    "email" to email,
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "activeSessionId" to sessionId,
                    "boundDeviceId" to deviceId,
                    "boundDeviceName" to deviceName.take(80),
                    "deviceBoundAt" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                if (invite != null) {
                    applyInviteFields(payload, invite)
                } else {
                    payload["accessStatus"] = AccessStatus.PENDING.wireValue
                }
                userRef.set(payload.filterValues { it != null }).await()
                if (invite != null) {
                    markInviteConsumed(email, uid)
                }
            } else {
                val current = existingSnap.toUserAccessOrNull()
                val updateMap = mutableMapOf<String, Any?>(
                    "email" to email,
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "activeSessionId" to sessionId,
                    "boundDeviceId" to deviceId,
                    "boundDeviceName" to deviceName.take(80),
                    "deviceBoundAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                val shouldRedeem = current?.status == AccessStatus.PENDING && invite != null
                if (shouldRedeem && invite != null) {
                    applyInviteFields(updateMap, invite)
                }
                userRef.update(updateMap.filterValues { it != null }).await()
                if (shouldRedeem) {
                    markInviteConsumed(email, uid)
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, FirestoreOperationType.WRITE, path), e))
        }
    }

    private fun applyInviteFields(target: MutableMap<String, Any?>, invite: PreApprovedInvite) {
        target["accessStatus"] = AccessStatus.APPROVED.wireValue
        target["accessGrantedAt"] = FieldValue.serverTimestamp()
        target["durationLabel"] = invite.durationLabel.take(60)
        if (!invite.developerNote.isNullOrBlank()) {
            target["developerNote"] = invite.developerNote.take(300)
        }
        if (!invite.isLifetime) {
            val exp = invite.fixedExpiresAt ?: invite.durationSeconds?.let { secs ->
                Timestamp(Date(System.currentTimeMillis() + secs * 1000L))
            }
            if (exp != null) {
                target["accessExpiresAt"] = exp
            }
        }
    }

    private suspend fun markInviteConsumed(email: String, uid: String) {
        runCatching {
            db.collection(COL_INVITES).document(email).update(
                mapOf(
                    "consumedBy" to uid,
                    "consumedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
        }
    }

    suspend fun submitAccessRequestNote(note: String): Result<Unit> {
        val uid = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val path = "$COL_USER_ACCESS/$uid"
        val clean = note.trim().take(300)
        return try {
            val updates = mutableMapOf<String, Any>(
                "accessRequestedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (clean.isNotEmpty()) {
                updates["paymentNote"] = clean
            }
            db.collection(COL_USER_ACCESS).document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, FirestoreOperationType.UPDATE, path), e))
        }
    }

    suspend fun grantUserAccess(
        targetUid: String,
        durationSeconds: Long?,
        durationLabel: String,
        developerNote: String? = null,
    ): Result<Unit> {
        runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val path = "$COL_USER_ACCESS/$targetUid"
        return try {
            val updates = mutableMapOf<String, Any>(
                "accessStatus" to AccessStatus.APPROVED.wireValue,
                "accessGrantedAt" to FieldValue.serverTimestamp(),
                "durationLabel" to durationLabel.trim().take(60).ifEmpty { "Access Pass" },
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (durationSeconds == null) {
                updates["accessExpiresAt"] = FieldValue.delete()
            } else {
                val safeSecs = durationSeconds.coerceIn(60L, 315_360_000L)
                updates["accessExpiresAt"] = Timestamp(Date(System.currentTimeMillis() + safeSecs * 1000L))
            }
            if (developerNote != null) {
                val clean = developerNote.trim().take(300)
                updates["developerNote"] = if (clean.isEmpty()) FieldValue.delete() else clean
            }
            db.collection(COL_USER_ACCESS).document(targetUid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, FirestoreOperationType.UPDATE, path), e))
        }
    }

    suspend fun revokeUserAccess(targetUid: String): Result<Unit> {
        runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val path = "$COL_USER_ACCESS/$targetUid"
        return try {
            db.collection(COL_USER_ACCESS).document(targetUid).update(
                mapOf(
                    "accessStatus" to AccessStatus.REVOKED.wireValue,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, FirestoreOperationType.UPDATE, path), e))
        }
    }

    suspend fun updateDeveloperNote(targetUid: String, note: String): Result<Unit> {
        runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val path = "$COL_USER_ACCESS/$targetUid"
        val clean = note.trim().take(300)
        return try {
            db.collection(COL_USER_ACCESS).document(targetUid).update(
                mapOf(
                    "developerNote" to if (clean.isEmpty()) FieldValue.delete() else clean,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, FirestoreOperationType.UPDATE, path), e))
        }
    }

    suspend fun createInvite(
        emailRaw: String,
        durationSeconds: Long?,
        durationLabel: String,
        developerNote: String = "",
    ): Result<Unit> {
        val adminUid = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val email = emailRaw.trim().lowercase()
        if (email.length < 3 || !email.contains("@")) {
            return Result.failure(IllegalArgumentException("Enter a valid email address."))
        }
        val path = "$COL_INVITES/$email"
        return try {
            val isLifetime = durationSeconds == null
            val payload = mutableMapOf<String, Any?>(
                "email" to email,
                "isLifetime" to isLifetime,
                "durationLabel" to durationLabel.trim().take(60).ifEmpty { if (isLifetime) "Lifetime" else "30 Days" },
                "createdBy" to adminUid,
                "createdAt" to FieldValue.serverTimestamp(),
            )
            if (!isLifetime && durationSeconds != null) {
                payload["durationSeconds"] = durationSeconds.coerceIn(60L, 315_360_000L)
            }
            val cleanNote = developerNote.trim().take(300)
            if (cleanNote.isNotEmpty()) {
                payload["developerNote"] = cleanNote
            }
            db.collection(COL_INVITES).document(email).set(payload.filterValues { it != null }).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, FirestoreOperationType.CREATE, path), e))
        }
    }

    suspend fun deleteInvite(email: String): Result<Unit> {
        runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val key = email.trim().lowercase()
        val path = "$COL_INVITES/$key"
        return try {
            db.collection(COL_INVITES).document(key).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, FirestoreOperationType.DELETE, path), e))
        }
    }

    suspend fun addAdmin(targetUid: String, email: String, displayName: String?): Result<Unit> {
        val grantedBy = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val path = "$COL_ADMINS/$targetUid"
        return try {
            val payload = mutableMapOf<String, Any?>(
                "email" to email.trim().lowercase().take(320),
                "displayName" to displayName?.trim()?.take(120)?.ifEmpty { null },
                "grantedBy" to grantedBy,
                "createdAt" to FieldValue.serverTimestamp(),
            )
            db.collection(COL_ADMINS).document(targetUid).set(payload.filterValues { it != null }).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, FirestoreOperationType.CREATE, path), e))
        }
    }

    suspend fun removeAdmin(targetUid: String): Result<Unit> {
        val myUid = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        if (targetUid == myUid) {
            return Result.failure(IllegalArgumentException("You cannot remove your own admin role."))
        }
        val path = "$COL_ADMINS/$targetUid"
        return try {
            db.collection(COL_ADMINS).document(targetUid).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, FirestoreOperationType.DELETE, path), e))
        }
    }

    suspend fun savePaywallConfig(
        paywallEnabled: Boolean,
        priceLabel: String,
        headline: String,
        instructions: String,
        contactInfo: String,
    ): Result<Unit> {
        val adminUid = runCatching { requireUserId() }.getOrElse { return Result.failure(it) }
        val path = "$COL_APP_CONFIG/$DOC_PAYWALL"
        return try {
            val payload = mapOf(
                "paywallEnabled" to paywallEnabled,
                "priceLabel" to priceLabel.trim().take(60).ifEmpty { "Developer Access" },
                "headline" to headline.trim().take(120).ifEmpty { "Comet Developer Access" },
                "instructions" to instructions.trim().take(600).ifEmpty { "Contact the developer to unlock Comet." },
                "contactInfo" to contactInfo.trim().take(200).ifEmpty { "https://github.com/sshcomet" },
                "updatedBy" to adminUid,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            db.collection(COL_APP_CONFIG).document(DOC_PAYWALL).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(handleFirestoreError(e, FirestoreOperationType.WRITE, path), e))
        }
    }

    private fun DocumentSnapshot.toUserAccessOrNull(): UserAccess? {
        if (!exists()) return null
        return UserAccess(
            id = id,
            userId = getString("userId") ?: id,
            email = getString("email").orEmpty(),
            displayName = getString("displayName").orEmpty(),
            photoUrl = getString("photoUrl"),
            accessStatus = getString("accessStatus") ?: AccessStatus.PENDING.wireValue,
            accessExpiresAt = getTimestamp("accessExpiresAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            accessGrantedAt = getTimestamp("accessGrantedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            durationLabel = getString("durationLabel"),
            paymentNote = getString("paymentNote"),
            developerNote = getString("developerNote"),
            accessRequestedAt = getTimestamp("accessRequestedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            activeSessionId = getString("activeSessionId"),
            boundDeviceId = getString("boundDeviceId"),
            boundDeviceName = getString("boundDeviceName"),
            deviceBoundAt = getTimestamp("deviceBoundAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            updatedAt = getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
        )
    }

    private fun DocumentSnapshot.toInviteOrNull(): PreApprovedInvite? {
        if (!exists()) return null
        return PreApprovedInvite(
            id = id,
            email = getString("email") ?: id,
            isLifetime = getBoolean("isLifetime") ?: false,
            durationSeconds = (get("durationSeconds") as? Number)?.toLong(),
            fixedExpiresAt = getTimestamp("fixedExpiresAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            durationLabel = getString("durationLabel") ?: "30 Days",
            developerNote = getString("developerNote"),
            createdBy = getString("createdBy").orEmpty(),
            createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            consumedBy = getString("consumedBy"),
            consumedAt = getTimestamp("consumedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
        )
    }

    private fun DocumentSnapshot.toAdminRoleOrNull(): AdminRole? {
        if (!exists()) return null
        return AdminRole(
            id = id,
            email = getString("email").orEmpty(),
            displayName = getString("displayName"),
            grantedBy = getString("grantedBy").orEmpty(),
            createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
        )
    }
}
