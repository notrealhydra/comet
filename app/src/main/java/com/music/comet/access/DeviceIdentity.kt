package com.music.comet.access

import android.content.Context
import android.os.Build
import java.security.MessageDigest
import java.util.UUID

object DeviceIdentity {
    private const val PREFS_NAME = "comet_device_identity"
    private const val KEY_DEVICE_SEED = "device_seed"
    private const val KEY_ACTIVE_SESSION = "active_session_id"

    fun getDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val seed = prefs.getString(KEY_DEVICE_SEED, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_DEVICE_SEED, it).apply()
        }
        val digest = MessageDigest.getInstance("SHA-256").digest("comet:$seed".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(64)
    }

    fun getDeviceName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val raw = when {
            model.isEmpty() -> "Android Device"
            manufacturer.isEmpty() -> model
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
        }
        return raw.take(80).ifBlank { "Android Device" }
    }

    fun getOrCreateSessionId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_ACTIVE_SESSION, null)
        if (!existing.isNullOrBlank() && existing.length in 16..128) return existing
        return rotateSessionId(context)
    }

    fun rotateSessionId(context: Context): String {
        val token = "sess_${UUID.randomUUID().toString().replace("-", "")}"
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACTIVE_SESSION, token)
            .apply()
        return token
    }

    fun clearSessionId(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ACTIVE_SESSION)
            .apply()
    }
}
