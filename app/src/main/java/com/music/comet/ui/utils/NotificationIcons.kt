package com.music.comet.ui.utils

import android.content.Context
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.music.comet.R

private const val TAG = "NotificationIcons"

/**
 * Resolves the small notification icon after verifying it can be inflated on
 * this device, falling back to a guaranteed framework drawable rather than
 * letting NotificationManagerService kill the process on startForeground.
 */
@DrawableRes
fun safeNotificationSmallIcon(
    context: Context,
    @DrawableRes preferredResId: Int = R.drawable.ic_notification_logo,
): Int {
    val valid = try {
        context.resources.getResourceName(preferredResId)
        ContextCompat.getDrawable(context, preferredResId) != null
    } catch (e: Exception) {
        Log.w(TAG, "Notification icon $preferredResId invalid, falling back", e)
        false
    }
    return if (valid) preferredResId else android.R.drawable.sym_def_app_icon
}
