package it.micheledg.materialious.player.playback

import java.io.IOException

/** Why a video did not start or stopped, in terms the screen can word without YouTube's jargon. */
class PlayerFailure(
    val kind: Kind,
    message: String,
    cause: Throwable? = null,
    /** YouTube's own words for why it will not play: the only text of a failure the screen shows. [message] is for logs. */
    val userReason: String? = null,
) : IOException(message, cause) {
    enum class Kind {
        /** YouTube asks for a sign-in or bot check (`LOGIN_REQUIRED`): try later. */
        BOT_CHECK,

        /** Private, removed, region-blocked, age-restricted. */
        UNAVAILABLE,

        /** A stream or premiere that is not on air (`LIVE_STREAM_OFFLINE`): try again once it starts. */
        UPCOMING,

        /** The backend refused the session: sign in again. */
        SIGN_IN,

        /** The network or the backend is unreachable or timed out: retry. */
        NETWORK,

        /** Anything else, with the technical message. */
        OTHER,
    }

    val retryable: Boolean get() = kind == Kind.NETWORK || kind == Kind.BOT_CHECK || kind == Kind.UPCOMING || kind == Kind.OTHER

    companion object {
        fun fromPlayability(status: String?, reason: String?): PlayerFailure {
            val text = reason?.takeIf { it.isNotBlank() }
            return when (status) {
                "LOGIN_REQUIRED" -> if (text?.contains("age", true) == true || text?.contains("private", true) == true) {
                    PlayerFailure(Kind.UNAVAILABLE, text, userReason = text)
                } else {
                    PlayerFailure(Kind.BOT_CHECK, text ?: "YouTube asked for a sign-in check", userReason = text)
                }
                "LIVE_STREAM_OFFLINE" -> PlayerFailure(Kind.UPCOMING, text ?: "This stream has not started", userReason = text)
                "UNPLAYABLE", "ERROR", "AGE_CHECK_REQUIRED", "CONTENT_CHECK_REQUIRED" ->
                    PlayerFailure(Kind.UNAVAILABLE, text ?: "This video is not available", userReason = text)
                else -> PlayerFailure(Kind.OTHER, text ?: "YouTube would not play this video ($status)", userReason = text)
            }
        }

        fun from(t: Throwable): PlayerFailure = when (t) {
            is PlayerFailure -> t
            is it.micheledg.materialious.network.BackendException ->
                if (t.code == 401 || t.code == 403) PlayerFailure(Kind.SIGN_IN, t.message ?: "Sign in again", t)
                else PlayerFailure(Kind.NETWORK, t.message ?: "The server did not answer", t)
            is IOException -> PlayerFailure(Kind.NETWORK, t.message ?: "Network error", t)
            else -> PlayerFailure(Kind.OTHER, t.message ?: t.javaClass.simpleName, t)
        }
    }
}
