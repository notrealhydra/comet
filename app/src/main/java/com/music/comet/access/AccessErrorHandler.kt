package com.music.comet.access

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import org.json.JSONObject

enum class FirestoreOperationType {
    CREATE,
    UPDATE,
    DELETE,
    LIST,
    GET,
    WRITE,
}

fun handleFirestoreError(
    error: Throwable,
    operationType: FirestoreOperationType,
    path: String?,
): String {
    val user = runCatching { Firebase.auth.currentUser }.getOrNull()
    val code = (error as? FirebaseFirestoreException)?.code?.name ?: error::class.java.simpleName
    val payload = JSONObject().apply {
        put("error", error.message ?: "Unknown Firestore error")
        put("code", code)
        put("operationType", operationType.name.lowercase())
        put("path", path ?: JSONObject.NULL)
        put(
            "authInfo",
            JSONObject().apply {
                put("userId", user?.uid ?: JSONObject.NULL)
                put("email", user?.email ?: JSONObject.NULL)
                put("emailVerified", user?.isEmailVerified ?: false)
                put("isAnonymous", user?.isAnonymous ?: false)
            },
        )
    }
    Log.e("CometFirestore", payload.toString(), error)
    return when ((error as? FirebaseFirestoreException)?.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Permission denied. Make sure you are signed in with the right account."
        FirebaseFirestoreException.Code.UNAVAILABLE ->
            "Unable to reach Comet servers. Check your internet connection."
        else -> error.message ?: "Something went wrong communicating with Comet servers."
    }
}
