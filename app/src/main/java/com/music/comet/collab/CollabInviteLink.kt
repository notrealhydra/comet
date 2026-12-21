package com.music.comet.collab

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI

/** Deep-link relay for `comet://playlist/<CODE>` collaborative playlist invites. */
object CollabInviteLink {
    private const val EXTRA_CONSUMED = "comet.collabInviteConsumed"
    private const val SCHEME = "comet"
    private const val HOST = "playlist"
    private val PATH_CODE = Regex("^/([A-Za-z0-9]{6,16})/?$")

    private val _pendingCode = MutableStateFlow<String?>(null)
    val pendingCode: StateFlow<String?> = _pendingCode.asStateFlow()

    fun consume(intent: Intent?): Boolean {
        if (
            intent == null ||
            intent.action != Intent.ACTION_VIEW ||
            intent.getBooleanExtra(EXTRA_CONSUMED, false)
        ) return false
        val code = parseCode(intent.dataString) ?: return false
        intent.putExtra(EXTRA_CONSUMED, true)
        _pendingCode.value = code
        return true
    }

    fun handled() {
        _pendingCode.value = null
    }

    fun buildLink(code: String): String = "comet://playlist/${code.uppercase()}"

    /** Extracts a normalized invite code from a `comet://playlist/<CODE>` URL or bare code. */
    fun parseCode(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val uri = runCatching { URI(text) }.getOrNull()
        if (uri != null && uri.scheme?.equals(SCHEME, ignoreCase = true) == true &&
            uri.host?.equals(HOST, ignoreCase = true) == true
        ) {
            val pathMatch = PATH_CODE.matchEntire(uri.path.orEmpty())
            val candidate = pathMatch?.groupValues?.getOrNull(1)
                ?: uri.rawQuery?.split('&')
                    ?.map { it.split('=', limit = 2) }
                    ?.firstOrNull { it[0].equals("code", ignoreCase = true) }
                    ?.getOrNull(1)
            return CollabInviteCodes.normalize(candidate)
        }
        return CollabInviteCodes.normalize(text)
    }
}
