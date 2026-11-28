package eu.kanade.tachiyomi.data.social.matrix.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.matrix.rustcomponents.sdk.Client

/**
 * Whether the Matrix session really works. The app restores a session from the phone without
 * asking the server, so it can show a connected account whose session the server has long since
 * dropped: then photos, messages and stories all fail without a word. This says which case it is.
 */
sealed interface SessionHealth {
    /** The server answered an authenticated request. */
    data object Healthy : SessionHealth

    /** No Matrix client is running (the restore did not complete). */
    data object NoClient : SessionHealth

    /** The server refuses the session: it was ended elsewhere or its token expired. Log in again. */
    data object Rejected : SessionHealth

    /** The server could not be reached (network, timeout). Nothing is wrong with the session. */
    data class Unreachable(val detail: String) : SessionHealth

    data class Unknown(val detail: String) : SessionHealth
}

object SessionHealthRules {

    /** Reads the message of a failed request. */
    fun classify(message: String?): SessionHealth {
        val text = message.orEmpty()
        val lower = text.lowercase()
        return when {
            // OAuth sessions end as "failed to refresh token ... invalid_grant": the refresh token
            // was revoked or expired, so no request can be signed any more.
            "invalid_grant" in lower || "failed to refresh token" in lower || "grant is invalid" in lower ||
                "unknown token" in lower || "m_unknown_token" in lower || "soft_logout" in lower ||
                "unauthorized" in lower || "unauthorised" in lower || "invalid token" in lower ||
                "invalid access token" in lower || "token has expired" in lower ->
                SessionHealth.Rejected
            "timed out" in lower || "timeout" in lower || "network" in lower || "connect" in lower ||
                "dns" in lower || "unreachable" in lower || "failed to lookup" in lower || "resolve" in lower ->
                SessionHealth.Unreachable(text)
            else -> SessionHealth.Unknown(text)
        }
    }
}

/** Asks the server for the user's own profile through the running client, the way every other call goes. */
class SessionHealthChecker(
    private val clientProvider: () -> Client?,
    private val selfMxid: () -> String?,
) {

    suspend fun check(): SessionHealth = withContext(Dispatchers.IO) {
        val client = clientProvider() ?: return@withContext SessionHealth.NoClient
        val self = selfMxid() ?: return@withContext SessionHealth.NoClient
        try {
            val answered = withTimeoutOrNull(TIMEOUT_MS) { client.getProfile(self) }
            if (answered != null) SessionHealth.Healthy else SessionHealth.Unreachable("délai dépassé")
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (t: Throwable) {
            SessionHealthRules.classify(t.message)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
    }
}
