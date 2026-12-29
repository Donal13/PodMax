package com.donnydon.podmax.data

import com.donnydon.podmax.data.db.FeedError
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.db.isPrivate

/** Something the listener should know about a feed that no longer updates. */
data class FeedProblem(val message: String, /** A new link or login could solve it. */ val needsNewLink: Boolean)

/** Hosts have bad days; most failures are only worth mentioning once they last this long. */
private const val GRACE_MS = 2 * 86_400_000L

/**
 * What to tell the listener about this podcast's feed, or null if all is well. A refused private
 * link or login is reported at once, anything else only when it persists.
 */
fun PodcastEntity.feedProblem(now: Long): FeedProblem? {
    val code = feedErrorCode
    if (code == FeedError.NONE) return null
    if (code == 401) {
        return FeedProblem(
            if (username != null) "The host no longer accepts your user name and password."
            else "This feed now needs a user name and password.",
            needsNewLink = true,
        )
    }
    val refused = code == 402 || code == 403
    val gone = code == 404 || code == 410
    if (isPrivate && (refused || gone)) {
        return FeedProblem(
            "The host refuses your private link. Your membership may have ended, or the link may have been replaced.",
            needsNewLink = true,
        )
    }
    if (now - feedErrorSince < GRACE_MS) return null
    return FeedProblem(
        when {
            refused -> "The host refuses access to this feed."
            gone -> "This feed is no longer at its address. The show may have moved or ended."
            code == FeedError.UNREADABLE -> "The feed can't be read, so new episodes don't show up."
            code == FeedError.UNREACHABLE -> "The podcast's host can't be reached."
            else -> "The podcast's host reports an error (HTTP $code)."
        },
        needsNewLink = refused || gone,
    )
}
